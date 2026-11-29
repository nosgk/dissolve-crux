package com.dissolvecrux.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class DecodedPcm(
    val samples: ShortArray,
    val sampleRateHz: Int,
    val channels: Int,
)

/**
 * Hardware/OS-accelerated Vorbis/Ogg decoder backed by Android MediaExtractor + MediaCodec.
 * Reads uncompressed APK assets directly via AssetFileDescriptor without temporary disk writes.
 */
object OggAssetDecoder {
    private const val DECODE_WAIT_US = 2_000L

    fun decodeAsset(context: Context, assetPath: String): DecodedPcm {
        val extractor = MediaExtractor()
        return context.assets.openFd(assetPath).use { afd ->
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            decodeFromExtractor(extractor, assetPath)
        }
    }

    fun decodeUri(context: Context, uri: Uri): DecodedPcm {
        val extractor = MediaExtractor()
        return context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            extractor.setDataSource(pfd.fileDescriptor)
            decodeFromExtractor(extractor, uri.toString())
        } ?: error("Cannot open audio URI: $uri")
    }

    private fun decodeFromExtractor(extractor: MediaExtractor, label: String): DecodedPcm {
        var codec: MediaCodec? = null
        try {
            val trackIdx = (0 until extractor.trackCount).firstOrNull { idx ->
                val mime = extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME) ?: ""
                mime.startsWith("audio/")
            } ?: error("No audio track found in $label")

            extractor.selectTrack(trackIdx)
            val inputFormat = extractor.getTrackFormat(trackIdx)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: error("Missing MIME type in $label")

            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            val rawOut = ByteArrayOutputStream(128 * 1024)
            var sawInputEos = false
            var sawOutputEos = false

            while (!sawOutputEos) {
                var madeProgress = false

                while (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(0L)
                    if (inIdx < 0) break
                    madeProgress = true
                    val inBuf = codec.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            sawInputEos = true
                        } else {
                            codec.queueInputBuffer(
                                inIdx, 0, sampleSize, extractor.sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }

                while (!sawOutputEos) {
                    val waitUs = if (madeProgress) 0L else DECODE_WAIT_US
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, waitUs)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            madeProgress = true
                            val fmt = codec.outputFormat
                            if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outIdx >= 0 -> {
                            madeProgress = true
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val chunk = ByteArray(bufferInfo.size)
                                outBuf.get(chunk)
                                rawOut.write(chunk)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                        else -> break
                    }
                }
            }

            val bytes = rawOut.toByteArray()
            val samples = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                floatBytesToShortArray(bytes)
            } else {
                pcm16BytesToShortArray(bytes)
            }
            return DecodedPcm(
                samples = samples,
                sampleRateHz = sampleRate,
                channels = channels.coerceIn(1, 2),
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun pcm16BytesToShortArray(bytes: ByteArray): ShortArray {
        val count = bytes.size / 2
        val out = ShortArray(count)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }

    private fun floatBytesToShortArray(bytes: ByteArray): ShortArray {
        val count = bytes.size / 4
        val floats = FloatArray(count)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
        return ShortArray(count) { i ->
            (floats[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
        }
    }
}
