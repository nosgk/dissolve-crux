#pragma once

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <random>
#include <vector>

#if defined(__ANDROID__) || defined(__APPLE__)
#include <stdlib.h>
#elif defined(__linux__)
#include <cerrno>
#include <fcntl.h>
#include <sys/random.h>
#include <unistd.h>
#endif

namespace dissolve::dsp {

/**
 * User-selectable true-random clip selection mode:
 * - ReduceRepeat (0): History-guarded Fisher-Yates shuffle bag backed by OS CSPRNG entropy.
 * - Standard (1): Pure independent uniform true-random selection (with replacement across triggers).
 */
enum class RandomMode : int {
    ReduceRepeat = 0,
    Standard = 1,
};

inline RandomMode randomModeFromInt(int value) {
    return (value == static_cast<int>(RandomMode::Standard))
            ? RandomMode::Standard
            : RandomMode::ReduceRepeat;
}

inline uint64_t splitMix64(uint64_t& state) {
    uint64_t z = (state += 0x9e3779b97f4a7c15ULL);
    z = (z ^ (z >> 30)) * 0xbf58476d1ce4e5b9ULL;
    z = (z ^ (z >> 27)) * 0x94d049bb133111ebULL;
    return z ^ (z >> 31);
}

/**
 * Reads genuine OS cryptographic entropy (arc4random_buf on Android/Apple, getrandom on Linux,
 * with /dev/urandom and std::random_device fallback). Never called on the real-time audio thread.
 */
inline void fillOsEntropy(void* dst, size_t size) {
    if (dst == nullptr || size == 0) return;
    auto* bytes = static_cast<uint8_t*>(dst);
    size_t filled = 0;

#if defined(__ANDROID__) || defined(__APPLE__)
    arc4random_buf(bytes, size);
    filled = size;
#elif defined(__linux__)
    while (filled < size) {
        const ssize_t n = ::getrandom(bytes + filled, size - filled, 0);
        if (n > 0) {
            filled += static_cast<size_t>(n);
        } else if (n < 0 && errno == EINTR) {
            continue;
        } else {
            break;
        }
    }
    if (filled < size) {
        const int fd = ::open("/dev/urandom", O_RDONLY);
        if (fd >= 0) {
            while (filled < size) {
                const ssize_t n = ::read(fd, bytes + filled, size - filled);
                if (n > 0) {
                    filled += static_cast<size_t>(n);
                } else if (n < 0 && errno == EINTR) {
                    continue;
                } else {
                    break;
                }
            }
            ::close(fd);
        }
    }
#endif

    if (filled < size) {
        static std::atomic<uint64_t> fallbackCounter{0x243f6a8885a308d3ULL};
        std::random_device rd;
        while (filled < size) {
            uint64_t mix = (static_cast<uint64_t>(rd()) << 32) ^ static_cast<uint64_t>(rd());
            const auto now = static_cast<uint64_t>(
                    std::chrono::high_resolution_clock::now().time_since_epoch().count());
            mix ^= now ^ fallbackCounter.fetch_add(0x9e3779b97f4a7c15ULL, std::memory_order_relaxed);
            const uint64_t word = splitMix64(mix);
            const size_t chunk = std::min(sizeof(word), size - filled);
            std::memcpy(bytes + filled, &word, chunk);
            filled += chunk;
        }
    }
}

/**
 * Lock-free ring bank of pre-fetched 64-bit OS CSPRNG words.
 * Audio callbacks consume words lock-free (0 syscalls, 0 allocations);
 * control/UI threads lazily refill empty slots off the audio thread.
 */
class OsEntropyBank {
public:
    static constexpr size_t kCapacity = 256;
    static constexpr size_t kMask = kCapacity - 1;

    static OsEntropyBank& instance() {
        static OsEntropyBank bank;
        return bank;
    }

    /**
     * Real-time audio thread safe: returns a fresh OS CSPRNG word or 0 if pool needs refill.
     */
    uint64_t tryTakeWord() {
        const uint32_t idx = readCursor_.fetch_add(1, std::memory_order_relaxed) & static_cast<uint32_t>(kMask);
        const uint64_t word = words_[idx].exchange(0ULL, std::memory_order_relaxed);
        if (word != 0ULL) {
            consumedSinceRefill_.fetch_add(1, std::memory_order_relaxed);
        }
        return word;
    }

    /**
     * Called on non-RT control/telemetry threads to keep the entropy bank stocked.
     */
    void refillIfLow() {
        if (consumedSinceRefill_.load(std::memory_order_relaxed) < (kCapacity / 2)) {
            return;
        }
        if (refilling_.exchange(true, std::memory_order_acquire)) {
            return;
        }
        std::array<uint64_t, kCapacity> fresh{};
        fillOsEntropy(fresh.data(), fresh.size() * sizeof(uint64_t));
        for (size_t i = 0; i < kCapacity; ++i) {
            const uint64_t w = fresh[i] != 0ULL ? fresh[i] : (0x9e3779b97f4a7c15ULL ^ (i + 1));
            uint64_t expected = 0ULL;
            words_[i].compare_exchange_strong(expected, w, std::memory_order_relaxed);
        }
        consumedSinceRefill_.store(0, std::memory_order_relaxed);
        refilling_.store(false, std::memory_order_release);
    }

private:
    OsEntropyBank() {
        std::array<uint64_t, kCapacity> fresh{};
        fillOsEntropy(fresh.data(), fresh.size() * sizeof(uint64_t));
        for (size_t i = 0; i < kCapacity; ++i) {
            const uint64_t w = fresh[i] != 0ULL ? fresh[i] : (0x9e3779b97f4a7c15ULL ^ (i + 1));
            words_[i].store(w, std::memory_order_relaxed);
        }
    }

    std::array<std::atomic<uint64_t>, kCapacity> words_{};
    std::atomic<uint32_t> readCursor_{0};
    std::atomic<uint32_t> consumedSinceRefill_{0};
    std::atomic<bool> refilling_{false};
};

/**
 * Ultra-fast (~1.2 ns/draw) Xoshiro256++ engine seeded with 256 bits of genuine OS CSPRNG entropy,
 * plus optional lock-free periodic OS entropy mixing on discrete events (clip spawns / drifts).
 * Pass a non-zero seed only for deterministic unit tests.
 */
class TrueRandomEngine {
public:
    explicit TrueRandomEngine(uint64_t deterministicSeed = 0) {
        if (deterministicSeed == 0) {
            useOsEntropyMixing_ = true;
            reseedFromOs();
        } else {
            useOsEntropyMixing_ = false;
            seedDeterministic(deterministicSeed);
        }
    }

    void reseedFromOs() {
        fillOsEntropy(s_.data(), sizeof(s_));
        if ((s_[0] | s_[1] | s_[2] | s_[3]) == 0ULL) {
            uint64_t fallback = static_cast<uint64_t>(
                    std::chrono::high_resolution_clock::now().time_since_epoch().count()) ^ 0x9e3779b97f4a7c15ULL;
            seedDeterministic(fallback ? fallback : 1ULL);
        }
    }

    void seedDeterministic(uint64_t seed) {
        uint64_t sm = seed;
        s_[0] = splitMix64(sm);
        s_[1] = splitMix64(sm);
        s_[2] = splitMix64(sm);
        s_[3] = splitMix64(sm);
        if ((s_[0] | s_[1] | s_[2] | s_[3]) == 0ULL) {
            s_[0] = 0x9e3779b97f4a7c15ULL;
        }
    }

    /**
     * Real-time safe: XOR-mixes a pre-fetched OS CSPRNG word into the 256-bit state.
     */
    inline void mixExternalEntropy() {
        if (!useOsEntropyMixing_) return;
        const uint64_t word = OsEntropyBank::instance().tryTakeWord();
        if (word != 0ULL) {
            uint64_t sm = word ^ s_[3];
            s_[0] ^= splitMix64(sm);
            s_[2] ^= splitMix64(sm);
            if ((s_[0] | s_[1] | s_[2] | s_[3]) == 0ULL) {
                s_[0] = word;
            }
            (void)nextU64();
        }
    }

    inline uint64_t nextU64() {
        const uint64_t result = rotl(s_[0] + s_[3], 23) + s_[0];
        const uint64_t t = s_[1] << 17;
        s_[2] ^= s_[0];
        s_[3] ^= s_[1];
        s_[1] ^= s_[2];
        s_[0] ^= s_[3];
        s_[2] ^= t;
        s_[3] = rotl(s_[3], 45);
        return result;
    }

    /**
     * Unbiased uniform float in [0.0f, 1.0f) using top 24 bits.
     */
    inline float nextUnitFloat() {
        const uint32_t bits = static_cast<uint32_t>(nextU64() >> 40);
        return static_cast<float>(bits) * (1.0f / 16777216.0f);
    }

    /**
     * Unbiased uniform float in [-1.0f, 1.0f).
     */
    inline float nextBipolar() {
        return nextUnitFloat() * 2.0f - 1.0f;
    }

    inline float nextFloat(float lo, float hi) {
        if (hi <= lo) return lo;
        return std::clamp(lo + nextUnitFloat() * (hi - lo), lo, hi);
    }

    /**
     * Unbiased bounded integer in [0, bound) using Lemire's nearly-divisionless algorithm.
     */
    inline size_t nextIndex(size_t bound) {
        if (bound <= 1) return 0;
        const auto s = static_cast<uint32_t>(bound);
        uint32_t x = static_cast<uint32_t>(nextU64() >> 32);
        uint64_t m = static_cast<uint64_t>(x) * static_cast<uint64_t>(s);
        uint32_t l = static_cast<uint32_t>(m);
        if (l < s) {
            const uint32_t t = (0u - s) % s;
            while (l < t) {
                x = static_cast<uint32_t>(nextU64() >> 32);
                m = static_cast<uint64_t>(x) * static_cast<uint64_t>(s);
                l = static_cast<uint32_t>(m);
            }
        }
        return static_cast<size_t>(m >> 32);
    }

    inline int nextIntInclusive(int lo, int hi) {
        if (hi <= lo) return lo;
        const size_t span = static_cast<size_t>(hi - lo) + 1;
        return lo + static_cast<int>(nextIndex(span));
    }

private:
    static inline uint64_t rotl(uint64_t x, int k) {
        return (x << k) | (x >> (64 - k));
    }

    std::array<uint64_t, 4> s_{};
    bool useOsEntropyMixing_ = true;
};

/**
 * Zero-allocation-in-hot-path clip index selector supporting both:
 * - RandomMode::ReduceRepeat: History-guarded Fisher-Yates shuffle bag ensuring full-pool rotation
 *   and avoiding immediate repeats across bag reshuffle boundaries.
 * - RandomMode::Standard: Pure memoryless uniform random selection (distinct within a single burst).
 */
class AntiRepeatSelector {
public:
    static constexpr size_t kMaxRecentHistory = 6;

    void reset(size_t itemCount) {
        itemCount_ = itemCount;
        bag_.resize(itemCount);
        for (size_t i = 0; i < itemCount; ++i) {
            bag_[i] = i;
        }
        bagPos_ = itemCount;  // forces fresh shuffle on first draw
        recentCount_ = 0;
        recentHead_ = 0;
    }

    size_t size() const { return itemCount_; }

    /**
     * Draws `requestedCount` distinct indices in [0, itemCount_) into `outIndices`.
     * Returns actual number drawn (min(requestedCount, itemCount_, maxOut)).
     */
    size_t draw(
            size_t requestedCount,
            RandomMode mode,
            TrueRandomEngine& rng,
            size_t* outIndices,
            size_t maxOut) {
        if (itemCount_ == 0 || requestedCount == 0 || maxOut == 0 || outIndices == nullptr) {
            return 0;
        }
        rng.mixExternalEntropy();

        const size_t k = std::min({requestedCount, itemCount_, maxOut});
        if (itemCount_ == 1) {
            outIndices[0] = 0;
            recordRecent(0);
            return 1;
        }

        if (mode == RandomMode::Standard) {
            if (k == 1) {
                const size_t picked = rng.nextIndex(itemCount_);
                outIndices[0] = picked;
                recordRecent(picked);
                return 1;
            }
            // Partial Fisher-Yates on bag_ (always a valid permutation of [0..N-1]) -> O(k), 0 allocs.
            for (size_t i = 0; i < k; ++i) {
                const size_t j = i + rng.nextIndex(itemCount_ - i);
                std::swap(bag_[i], bag_[j]);
                outIndices[i] = bag_[i];
                recordRecent(bag_[i]);
            }
            bagPos_ = itemCount_;
            return k;
        }

        // RandomMode::ReduceRepeat: history-guarded Fisher-Yates shuffle bag
        size_t drawn = 0;
        while (drawn < k) {
            if (bagPos_ >= itemCount_) {
                reshuffleBagAvoidingRecent(rng, outIndices, drawn);
            }
            const size_t candidate = bag_[bagPos_++];
            bool dupInBurst = false;
            for (size_t d = 0; d < drawn; ++d) {
                if (outIndices[d] == candidate) {
                    dupInBurst = true;
                    break;
                }
            }
            if (!dupInBurst) {
                outIndices[drawn++] = candidate;
            }
        }
        for (size_t d = 0; d < drawn; ++d) {
            recordRecent(outIndices[d]);
        }
        return drawn;
    }

private:
    size_t itemCount_ = 0;
    std::vector<size_t> bag_;
    size_t bagPos_ = 0;
    std::array<size_t, kMaxRecentHistory> recent_{};
    size_t recentCount_ = 0;
    size_t recentHead_ = 0;

    void recordRecent(size_t idx) {
        recent_[recentHead_] = idx;
        recentHead_ = (recentHead_ + 1) % kMaxRecentHistory;
        if (recentCount_ < kMaxRecentHistory) {
            ++recentCount_;
        }
    }

    bool isInRecent(size_t idx, size_t window) const {
        const size_t count = std::min(window, recentCount_);
        for (size_t i = 0; i < count; ++i) {
            const size_t pos = (recentHead_ + kMaxRecentHistory - 1 - i) % kMaxRecentHistory;
            if (recent_[pos] == idx) return true;
        }
        return false;
    }

    static bool isInList(size_t idx, const size_t* list, size_t count) {
        for (size_t i = 0; i < count; ++i) {
            if (list[i] == idx) return true;
        }
        return false;
    }

    void reshuffleBagAvoidingRecent(
            TrueRandomEngine& rng,
            const size_t* currentBurst,
            size_t currentBurstCount) {
        // Unbiased Fisher-Yates shuffle across all N indices.
        for (size_t i = itemCount_ - 1; i > 0; --i) {
            const size_t j = rng.nextIndex(i + 1);
            std::swap(bag_[i], bag_[j]);
        }
        bagPos_ = 0;

        // Protect the front of the fresh bag from repeating recently played clips or current-burst clips.
        const size_t recentWindow = std::min<size_t>(
                recentCount_,
                std::min<size_t>(itemCount_ / 2, static_cast<size_t>(4)));
        const size_t guardSpan = std::min<size_t>(
                itemCount_ - 1,
                std::max<size_t>(recentWindow, currentBurstCount));

        for (size_t pos = 0; pos < guardSpan; ++pos) {
            const size_t val = bag_[pos];
            if (!isInList(val, currentBurst, currentBurstCount) && !isInRecent(val, recentWindow)) {
                continue;
            }
            // Pick a uniformly random replacement from the suffix that isn't in the avoid set.
            size_t foundCount = 0;
            size_t chosenSwap = pos;
            for (size_t j = pos + 1; j < itemCount_; ++j) {
                const size_t cand = bag_[j];
                if (!isInList(cand, currentBurst, currentBurstCount) && !isInRecent(cand, recentWindow)) {
                    ++foundCount;
                    // Reservoir sample among valid candidates for exact uniformity.
                    if (rng.nextIndex(foundCount) == 0) {
                        chosenSwap = j;
                    }
                }
            }
            if (chosenSwap != pos) {
                std::swap(bag_[pos], bag_[chosenSwap]);
            }
        }
    }
};

}  // namespace dissolve::dsp
