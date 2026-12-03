package com.dissolvecrux.app.audio

import android.content.Context
import com.dissolvecrux.app.data.AudioClipSpec
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

data class DecodeCacheStats(
    val cachedFileCount: Int = 0,
    val totalBytes: Long = 0L,
)

/**
 * Atomic disk-backed 16-bit PCM decode cache ("DCPC" binary format).
 * Eliminates repeated MediaExtractor + MediaCodec cold-start decoding overhead while
 * keeping RAM footprint tiny (clips are streamed on demand from flash in <1 ms).
 */
object AudioDecodeCache {
    private const val CACHE_SUBDIR = "decoded_pcm_v1"
    private const val FILE_EXT = ".pcmc"
    private const val MAGIC = 0x44435043 // "DCPC"
    private const val FORMAT_VERSION = 1
    private const val HEADER_BYTES = 20
    private const val WRITE_CHUNK_SHORTS = 32 * 1024 // 64 KiB scratch buffer
    const val MIN_FREE_SPACE_BYTES: Long = 64L * 1024L * 1024L

    fun cacheDir(context: Context): File = File(context.cacheDir, CACHE_SUBDIR)

    fun cacheKeyFor(clip: AudioClipSpec): String {
        val localPath = clip.localFilePath
        val fingerprint = if (!localPath.isNullOrBlank()) {
            val f = File(localPath)
            "local|${clip.key}|${f.absolutePath}|${f.length()}|${f.lastModified()}"
        } else {
            "asset|${clip.key}|${clip.assetPath}|${clip.sizeBytes}"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(fingerprint.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(32)
        for (i in 0 until 16) {
            val b = digest[i].toInt() and 0xFF
            sb.append(HEX_CHARS[b ushr 4])
            sb.append(HEX_CHARS[b and 0x0F])
        }
        return sb.toString()
    }

    fun cacheFileFor(dir: File, clip: AudioClipSpec): File =
        File(dir, "${cacheKeyFor(clip)}$FILE_EXT")

    fun isCached(dir: File, clip: AudioClipSpec): Boolean {
        val file = cacheFileFor(dir, clip)
        return file.isFile && file.length() > HEADER_BYTES
    }

    fun read(dir: File, clip: AudioClipSpec): DecodedPcm? {
        val file = cacheFileFor(dir, clip)
        if (!file.isFile) return null
        val fileLen = file.length()
        if (fileLen <= HEADER_BYTES || fileLen > Int.MAX_VALUE.toLong()) {
            runCatching { file.delete() }
            return null
        }

        return try {
            val raw = ByteArray(fileLen.toInt())
            FileInputStream(file).use { fis ->
                var offset = 0
                while (offset < raw.size) {
                    val readNow = fis.read(raw, offset, raw.size - offset)
                    if (readNow <= 0) break
                    offset += readNow
                }
                if (offset != raw.size) {
                    runCatching { file.delete() }
                    return null
                }
            }

            val header = ByteBuffer.wrap(raw, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            val magic = header.int
            val version = header.int
            val sampleRateHz = header.int
            val channels = header.int
            val sampleCount = header.int

            val expectedSize = HEADER_BYTES.toLong() + sampleCount.toLong() * 2L
            if (magic != MAGIC ||
                version != FORMAT_VERSION ||
                sampleRateHz !in 8000..192000 ||
                channels !in 1..2 ||
                sampleCount <= 0 ||
                expectedSize != raw.size.toLong()
            ) {
                runCatching { file.delete() }
                return null
            }

            val samples = ShortArray(sampleCount)
            ByteBuffer.wrap(raw, HEADER_BYTES, raw.size - HEADER_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .asShortBuffer()
                .get(samples)

            DecodedPcm(
                samples = samples,
                sampleRateHz = sampleRateHz,
                channels = channels,
            )
        } catch (_: Throwable) {
            runCatching { file.delete() }
            null
        }
    }

    fun write(dir: File, clip: AudioClipSpec, decoded: DecodedPcm): Boolean {
        if (decoded.samples.isEmpty()) return false
        if (!dir.exists() && !dir.mkdirs()) return false

        val target = cacheFileFor(dir, clip)
        val tmp = File(dir, "${target.name}.${Thread.currentThread().id}.${System.nanoTime()}.tmp")
        var succeeded = false
        try {
            FileOutputStream(tmp).use { fos ->
                val header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(MAGIC)
                    putInt(FORMAT_VERSION)
                    putInt(decoded.sampleRateHz)
                    putInt(decoded.channels.coerceIn(1, 2))
                    putInt(decoded.samples.size)
                }
                fos.write(header.array())

                val totalShorts = decoded.samples.size
                val chunkBytes = ByteArray(minOf(totalShorts, WRITE_CHUNK_SHORTS) * 2)
                val chunkBuf = ByteBuffer.wrap(chunkBytes).order(ByteOrder.LITTLE_ENDIAN)
                val shortBuf = chunkBuf.asShortBuffer()
                var pos = 0
                while (pos < totalShorts) {
                    val count = minOf(WRITE_CHUNK_SHORTS, totalShorts - pos)
                    shortBuf.clear()
                    shortBuf.put(decoded.samples, pos, count)
                    fos.write(chunkBytes, 0, count * 2)
                    pos += count
                }
                fos.flush()
            }

            if (tmp.renameTo(target)) {
                succeeded = true
            } else {
                // Windows/some filesystems require removing destination before rename
                target.delete()
                succeeded = tmp.renameTo(target)
            }
        } catch (_: Throwable) {
            succeeded = false
        } finally {
            if (!succeeded && tmp.exists()) {
                runCatching { tmp.delete() }
            }
        }
        return succeeded
    }

    /**
     * Loads decoded PCM directly from disk cache when present; otherwise decodes via MediaCodec
     * and atomically saves the PCM into the disk cache for future fast startups.
     */
    fun decodeOrLoad(context: Context, clip: AudioClipSpec): DecodedPcm {
        val dir = cacheDir(context)
        read(dir, clip)?.let { return it }
        val decoded = OggAssetDecoder.decodeClip(context, clip)
        runCatching {
            if (hasSafeFreeSpace(dir)) {
                write(dir, clip, decoded)
            }
        }
        return decoded
    }

    /**
     * Ensures the clip is decoded and written to disk cache without retaining PCM in memory.
     * Returns true if freshly decoded or already cached, false if skipped due to low space.
     */
    fun ensurePrecached(context: Context, clip: AudioClipSpec): Boolean {
        val dir = cacheDir(context)
        if (isCached(dir, clip)) return true
        if (!hasSafeFreeSpace(dir)) return false
        val decoded = OggAssetDecoder.decodeClip(context, clip)
        return write(dir, clip, decoded)
    }

    fun hasSafeFreeSpace(dir: File): Boolean {
        val probe = if (dir.exists()) dir else (dir.parentFile ?: dir)
        val usable = runCatching { probe.usableSpace }.getOrDefault(Long.MAX_VALUE)
        return usable <= 0L || usable >= MIN_FREE_SPACE_BYTES
    }

    fun computeStats(context: Context): DecodeCacheStats = computeStats(cacheDir(context))

    fun computeStats(dir: File): DecodeCacheStats {
        if (!dir.isDirectory) return DecodeCacheStats()
        val files = dir.listFiles() ?: return DecodeCacheStats()
        var count = 0
        var total = 0L
        for (f in files) {
            if (f.isFile && f.name.endsWith(FILE_EXT)) {
                count++
                total += f.length()
            }
        }
        return DecodeCacheStats(cachedFileCount = count, totalBytes = total)
    }

    fun clear(context: Context): Long = clear(cacheDir(context))

    fun clear(dir: File): Long {
        if (!dir.isDirectory) return 0L
        val files = dir.listFiles() ?: return 0L
        var freed = 0L
        for (f in files) {
            if (f.isFile) {
                val len = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    freed += len
                }
            }
        }
        return freed
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
