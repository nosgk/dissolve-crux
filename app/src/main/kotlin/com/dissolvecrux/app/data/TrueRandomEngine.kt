package com.dissolvecrux.app.data

import java.security.SecureRandom
import kotlin.random.Random

/**
 * User-selectable true-random selection algorithm shared between Kotlin randomizers
 * and the native C++ Oboe audio engine.
 */
enum class RandomAlgorithmMode(
    val code: String,
    val nativeCode: Int,
) {
    REDUCE_REPEAT("reduce_repeat", 0),
    STANDARD("standard", 1);

    companion object {
        fun fromCode(code: String?): RandomAlgorithmMode =
            entries.firstOrNull { it.code == code } ?: REDUCE_REPEAT
    }
}

/**
 * High-performance CSPRNG-backed Kotlin [Random] implementation.
 * Draws 256-byte entropy blocks from [SecureRandom] (OS `/dev/urandom` / BoringSSL CSPRNG)
 * into a lock-free ThreadLocal buffer, giving cryptographic true randomness with negligible CPU cost.
 */
object TrueRandom : Random() {
    private const val BUFFER_BYTES = 256

    private class LocalEntropyBuffer {
        val secureRandom = SecureRandom()
        val buf = ByteArray(BUFFER_BYTES)
        var pos = BUFFER_BYTES

        fun nextInt32(): Int {
            if (pos + 4 > BUFFER_BYTES) {
                secureRandom.nextBytes(buf)
                pos = 0
            }
            val b0 = buf[pos++].toInt() and 0xFF
            val b1 = buf[pos++].toInt() and 0xFF
            val b2 = buf[pos++].toInt() and 0xFF
            val b3 = buf[pos++].toInt() and 0xFF
            return (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }

    private val localBuffer = ThreadLocal.withInitial { LocalEntropyBuffer() }

    override fun nextBits(bitCount: Int): Int {
        val bits = localBuffer.get()!!.nextInt32()
        return bits.ushr(32 - bitCount) and (-bitCount shr 31)
    }

    override fun nextInt(): Int = localBuffer.get()!!.nextInt32()
}

/**
 * History-guarded Fisher-Yates shuffle bag for Kotlin randomization paths (random soundscapes,
 * random presets, preset names, and track auditioning) supporting both [RandomAlgorithmMode.REDUCE_REPEAT]
 * and [RandomAlgorithmMode.STANDARD].
 */
class AntiRepeatPool<T> {
    private val lock = Any()
    private val remainingBag = ArrayList<T>()
    private val recentHistory = ArrayDeque<T>()
    private var lastSignature: Set<T> = emptySet()

    fun draw(
        items: List<T>,
        count: Int,
        mode: RandomAlgorithmMode,
        rng: Random = TrueRandom,
    ): List<T> {
        if (items.isEmpty() || count <= 0) return emptyList()
        val distinctItems = items.distinct()
        val k = count.coerceAtMost(distinctItems.size)
        if (distinctItems.size == 1) return listOf(distinctItems.first())

        if (mode == RandomAlgorithmMode.STANDARD) {
            return if (k == 1) {
                listOf(distinctItems[rng.nextInt(distinctItems.size)])
            } else {
                distinctItems.shuffled(rng).take(k)
            }
        }

        synchronized(lock) {
            val validSet = distinctItems.toHashSet()
            if (validSet != lastSignature) {
                remainingBag.retainAll(validSet)
                // Add newly introduced items in random positions
                val inBag = remainingBag.toHashSet()
                val added = distinctItems.filter { it !in inBag }
                if (added.isNotEmpty()) {
                    remainingBag.addAll(added)
                    remainingBag.shuffle(rng)
                }
                recentHistory.retainAll(validSet)
                lastSignature = validSet
            }

            val picked = ArrayList<T>(k)
            val pickedSet = HashSet<T>(k)
            val maxHistory = (distinctItems.size / 2).coerceIn(1, 6)

            while (picked.size < k) {
                if (remainingBag.isEmpty()) {
                    refillBagLocked(distinctItems, pickedSet, maxHistory, rng)
                }
                val cand = remainingBag.removeAt(remainingBag.lastIndex)
                if (pickedSet.add(cand)) {
                    picked.add(cand)
                }
            }

            for (item in picked) {
                recentHistory.addLast(item)
                while (recentHistory.size > maxHistory) {
                    recentHistory.removeFirst()
                }
            }
            return picked
        }
    }

    fun drawOne(
        items: List<T>,
        mode: RandomAlgorithmMode,
        rng: Random = TrueRandom,
    ): T? = draw(items, 1, mode, rng).firstOrNull()

    fun clear() {
        synchronized(lock) {
            remainingBag.clear()
            recentHistory.clear()
            lastSignature = emptySet()
        }
    }

    private fun refillBagLocked(
        distinctItems: List<T>,
        alreadyPicked: Set<T>,
        recentWindow: Int,
        rng: Random,
    ) {
        // Items popped from the end of remainingBag, so keep avoided items near index 0 (popped last).
        val avoidSet = HashSet<T>(alreadyPicked)
        val recentCount = recentWindow.coerceAtMost(recentHistory.size)
        if (recentCount > 0) {
            val startIdx = (recentHistory.size - recentCount).coerceAtLeast(0)
            for (i in startIdx until recentHistory.size) {
                avoidSet.add(recentHistory[i])
            }
        }
        val fresh = distinctItems.filter { it !in avoidSet }.shuffled(rng)
        val cooled = distinctItems.filter { it in avoidSet }.shuffled(rng)
        remainingBag.clear()
        // Put cooled items first (popped last) and fresh items at the tail (popped first)
        remainingBag.addAll(cooled)
        remainingBag.addAll(fresh)
    }
}
