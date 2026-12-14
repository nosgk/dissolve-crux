package com.dissolvecrux.unity;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;

/**
 * Hardware-accelerated Android MediaExtractor + MediaCodec decoder with persistent disk PCM cache.
 * Decodes .ogg/.mp3/.wav/.flac/.m4a from APK assets (StreamingAssets) or local file/content URIs
 * and registers int16 PCM directly into libdissolve_dsp.so via zero-overhead JNI!
 */
public final class DissolveAudioDecoder {
    private static final int CACHE_MAGIC = 0x44535031; // "DSP1"

    private DissolveAudioDecoder() {}

    public static boolean decodeAndRegisterAsset(Context ctx, String clipKey, String assetRelativePath) {
        if (ctx == null || clipKey == null || assetRelativePath == null) return false;
        if (tryLoadFromDiskCache(ctx, clipKey)) {
            return true;
        }
        MediaExtractor extractor = new MediaExtractor();
        File tempFallback = null;
        try {
            try (AssetFileDescriptor afd = ctx.getAssets().openFd(assetRelativePath)) {
                extractor.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            } catch (Throwable compressedEx) {
                // Fallback if APK compressed the entry: stream once to temp file
                tempFallback = File.createTempFile("dsrc_", ".ogg", ctx.getCacheDir());
                try (java.io.InputStream in = ctx.getAssets().open(assetRelativePath);
                     FileOutputStream out = new FileOutputStream(tempFallback)) {
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
                extractor.setDataSource(tempFallback.getAbsolutePath());
            }
            return decodeExtractorAndRegister(ctx, clipKey, extractor);
        } catch (Throwable t) {
            return false;
        } finally {
            try { extractor.release(); } catch (Throwable ignored) {}
            if (tempFallback != null) { try { tempFallback.delete(); } catch (Throwable ignored) {} }
        }
    }

    public static boolean decodeAndRegisterFileOrUri(Context ctx, String clipKey, String pathOrUri) {
        if (ctx == null || clipKey == null || pathOrUri == null) return false;
        if (tryLoadFromDiskCache(ctx, clipKey)) {
            return true;
        }
        MediaExtractor extractor = new MediaExtractor();
        try {
            if (pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://")) {
                extractor.setDataSource(ctx, Uri.parse(pathOrUri), null);
            } else {
                extractor.setDataSource(pathOrUri);
            }
            return decodeExtractorAndRegister(ctx, clipKey, extractor);
        } catch (Throwable t) {
            return false;
        } finally {
            try { extractor.release(); } catch (Throwable ignored) {}
        }
    }

    public static long getDiskCacheBytes(Context ctx) {
        if (ctx == null) return 0L;
        File dir = getCacheDir(ctx);
        if (!dir.exists()) return 0L;
        long total = 0L;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile()) total += f.length();
            }
        }
        return total;
    }

    public static long clearDiskCache(Context ctx) {
        if (ctx == null) return 0L;
        File dir = getCacheDir(ctx);
        long freed = 0L;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile()) {
                    long sz = f.length();
                    if (f.delete()) freed += sz;
                }
            }
        }
        return freed;
    }

    private static File getCacheDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "dissolve_pcm_cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static File getCacheFile(Context ctx, String clipKey) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(clipKey.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(40);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return new File(getCacheDir(ctx), sb.toString() + ".pcm");
        } catch (Throwable t) {
            return new File(getCacheDir(ctx), Integer.toHexString(clipKey.hashCode()) + ".pcm");
        }
    }

    private static boolean tryLoadFromDiskCache(Context ctx, String clipKey) {
        File f = getCacheFile(ctx, clipKey);
        if (!f.exists() || f.length() < 16) return false;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 32768))) {
            int magic = in.readInt();
            if (magic != CACHE_MAGIC) return false;
            int sr = in.readInt();
            int ch = in.readInt();
            int count = in.readInt();
            if (sr <= 0 || (ch != 1 && ch != 2) || count <= 0 || count > 25_000_000) return false;
            byte[] raw = new byte[count * 2];
            in.readFully(raw);
            short[] samples = new short[count];
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            DissolveNativeBridge.registerClipDirect(clipKey, samples, sr, ch);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void saveToDiskCache(Context ctx, String clipKey, short[] samples, int sr, int ch) {
        File f = getCacheFile(ctx, clipKey);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f), 32768))) {
            out.writeInt(CACHE_MAGIC);
            out.writeInt(sr);
            out.writeInt(ch);
            out.writeInt(samples.length);
            byte[] raw = new byte[samples.length * 2];
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples);
            out.write(raw);
        } catch (Throwable ignored) {}
    }

    private static boolean decodeExtractorAndRegister(Context ctx, String clipKey, MediaExtractor extractor) {
        int trackIdx = -1;
        MediaFormat format = null;
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat mf = extractor.getTrackFormat(i);
            String mime = mf.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                trackIdx = i;
                format = mf;
                break;
            }
        }
        if (trackIdx < 0 || format == null) return false;

        extractor.selectTrack(trackIdx);
        String mime = format.getString(MediaFormat.KEY_MIME);
        int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 48000;
        int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;

        MediaCodec codec = null;
        try {
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            ByteArrayOutputStream pcmBytes = new ByteArrayOutputStream(131072);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean sawInputEOS = false;
            boolean sawOutputEOS = false;
            int safetyIter = 0;

            while (!sawOutputEOS && safetyIter++ < 25000) {
                if (!sawInputEOS) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        int sampleSize = extractor.readSampleData(inBuf, 0);
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            sawInputEOS = true;
                        } else {
                            long pts = extractor.getSampleTime();
                            codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0);
                            extractor.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx >= 0) {
                    if (info.size > 0) {
                        ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                        if (outBuf != null) {
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            byte[] chunk = new byte[info.size];
                            outBuf.get(chunk);
                            pcmBytes.write(chunk);
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEOS = true;
                    }
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outFmt = codec.getOutputFormat();
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                }
            }

            byte[] all = pcmBytes.toByteArray();
            if (all.length < 4) return false;
            int shortCount = all.length / 2;
            short[] rawSamples = new short[shortCount];
            ByteBuffer.wrap(all, 0, shortCount * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(rawSamples);

            // Downmix >2ch gracefully to stereo if a surround clip is ever imported
            short[] finalSamples = rawSamples;
            int finalChannels = channels;
            if (channels > 2) {
                int frames = shortCount / channels;
                finalSamples = new short[frames * 2];
                for (int f = 0; f < frames; f++) {
                    finalSamples[f * 2] = rawSamples[f * channels];
                    finalSamples[f * 2 + 1] = rawSamples[f * channels + 1];
                }
                finalChannels = 2;
            } else if (channels < 1) {
                finalChannels = 1;
            }

            DissolveNativeBridge.registerClipDirect(clipKey, finalSamples, sampleRate, finalChannels);
            saveToDiskCache(ctx, clipKey, finalSamples, sampleRate, finalChannels);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Throwable ignored) {}
                try { codec.release(); } catch (Throwable ignored) {}
            }
        }
    }
}
