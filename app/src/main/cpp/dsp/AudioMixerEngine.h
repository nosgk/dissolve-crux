#pragma once

#include "SoundscapeGraph.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

namespace dissolve::dsp {

/**
 * Pure C++20 multi-soundscape procedural audio mixer engine.
 * Can be driven either by Oboe hardware callbacks or deterministically in unit tests.
 */
class AudioMixerEngine {
public:
    explicit AudioMixerEngine(float initialSampleRate = 48000.0f)
            : sampleRate_(initialSampleRate) {
        masterVolumeSmoother_.configure(0.05f, sampleRate_);
        masterVolumeSmoother_.reset(1.0f);
        sleepTimerSmoother_.configure(0.10f, sampleRate_);
        sleepTimerSmoother_.reset(1.0f);
        playbackRamp_.reset(0.0f);
        mixL_.reserve(8192);
        mixR_.reserve(8192);
    }

    void setSampleRate(float sampleRate) {
        if (sampleRate <= 0.0f || std::abs(sampleRate - sampleRate_) < 1.0f) return;
        std::lock_guard<std::mutex> lock(sceneMutex_);
        sampleRate_ = sampleRate;
        masterVolumeSmoother_.configure(0.05f, sampleRate_);
        sleepTimerSmoother_.configure(0.10f, sampleRate_);
        for (auto& sc : soundscapes_) {
            sc->prepare(sampleRate_);
        }
    }

    float sampleRate() const { return sampleRate_; }

    void registerClip(std::shared_ptr<const PcmClip> clip) {
        if (!clip) return;
        std::lock_guard<std::mutex> lock(registryMutex_);
        clipRegistry_[clip->key] = std::move(clip);
    }

    std::vector<std::shared_ptr<const PcmClip>> resolveClips(const std::vector<std::string>& keys) const {
        std::lock_guard<std::mutex> lock(registryMutex_);
        std::vector<std::shared_ptr<const PcmClip>> out;
        out.reserve(keys.size());
        for (const auto& k : keys) {
            auto it = clipRegistry_.find(k);
            if (it != clipRegistry_.end()) {
                out.push_back(it->second);
            }
        }
        return out;
    }

    void replaceSoundscapes(std::vector<std::shared_ptr<SoundscapeNode>> nextSoundscapes) {
        for (auto& sc : nextSoundscapes) {
            sc->prepare(sampleRate_);
        }
        std::lock_guard<std::mutex> lock(sceneMutex_);
        soundscapes_ = std::move(nextSoundscapes);
    }

    void setMasterVolume(float volume) {
        masterVolumeTarget_.store(std::clamp(volume, 0.0f, 1.5f), std::memory_order_relaxed);
    }

    void setSleepTimerGain(float gain) {
        sleepGainTarget_.store(std::clamp(gain, 0.0f, 1.0f), std::memory_order_relaxed);
    }

    void setPlaying(bool playing, float rampSec = 0.08f) {
        playing_.store(playing, std::memory_order_relaxed);
        pendingPlaybackRampSec_.store(rampSec, std::memory_order_relaxed);
        playbackChangePending_.store(true, std::memory_order_release);
    }

    bool isPlaying() const { return playing_.load(std::memory_order_relaxed); }

    bool isPlaybackRampSettled() const {
        return !playbackRamp_.isRamping();
    }

    int totalActiveVoices() const {
        return lastObservedActiveVoices_.load(std::memory_order_relaxed);
    }

    /**
     * Renders stereo interleaved Float32 frames. Safe for Oboe real-time audio callbacks.
     */
    void renderFrames(float* outInterleaved, int numFrames) {
        if (numFrames <= 0 || outInterleaved == nullptr) return;

        // Apply atomic parameter targets lock-free.
        masterVolumeSmoother_.setTarget(masterVolumeTarget_.load(std::memory_order_relaxed));
        sleepTimerSmoother_.setTarget(sleepGainTarget_.load(std::memory_order_relaxed));

        if (playbackChangePending_.exchange(false, std::memory_order_acquire)) {
            const bool play = playing_.load(std::memory_order_relaxed);
            const float rampSec = pendingPlaybackRampSec_.load(std::memory_order_relaxed);
            playbackRamp_.rampTo(play ? 1.0f : 0.0f, rampSec, sampleRate_);
        }

        // Non-blocking try_lock guarantees real-time callback never stalls on UI updates.
        std::unique_lock<std::mutex> sceneLock(sceneMutex_, std::try_to_lock);
        if (!sceneLock.owns_lock()) {
            std::fill_n(outInterleaved, numFrames * 2, 0.0f);
            return;
        }

        // Split oversized hardware callbacks into bounded chunks.
        int rendered = 0;
        while (rendered < numFrames) {
            const int chunk = std::min(4096, numFrames - rendered);
            renderChunk(outInterleaved + rendered * 2, chunk);
            rendered += chunk;
        }
    }

    /**
     * Soft peak limiter preventing harsh digital clipping when stacking tracks.
     */
    static inline float softLimit(float x) {
        constexpr float kThreshold = 0.95f;
        constexpr float kHeadroom = 0.05f;
        const float absX = std::abs(x);
        if (absX <= kThreshold) {
            return x;
        }
        const float sign = (x >= 0.0f) ? 1.0f : -1.0f;
        const float excess = (absX - kThreshold) / kHeadroom;
        return std::clamp(sign * (kThreshold + kHeadroom * std::tanh(excess)), -1.0f, 1.0f);
    }

private:
    float sampleRate_ = 48000.0f;

    mutable std::mutex registryMutex_;
    std::unordered_map<std::string, std::shared_ptr<const PcmClip>> clipRegistry_;

    mutable std::mutex sceneMutex_;
    std::vector<std::shared_ptr<SoundscapeNode>> soundscapes_;

    std::atomic<float> masterVolumeTarget_{1.0f};
    std::atomic<float> sleepGainTarget_{1.0f};
    std::atomic<bool> playing_{false};
    std::atomic<float> pendingPlaybackRampSec_{0.08f};
    std::atomic<bool> playbackChangePending_{false};
    std::atomic<int> lastObservedActiveVoices_{0};

    ExpSmoother masterVolumeSmoother_;
    ExpSmoother sleepTimerSmoother_;
    LinearRamp playbackRamp_;
    std::vector<float> mixL_;
    std::vector<float> mixR_;

    void renderChunk(float* outInterleaved, int numFrames) {
        const float currentPlay = playbackRamp_.current();
        if (!playing_.load(std::memory_order_relaxed) &&
            !playbackRamp_.isRamping() &&
            currentPlay <= 1e-6f) {
            for (int i = 0; i < numFrames * 2; ++i) {
                outInterleaved[i] = 0.0f;
            }
            return;
        }

        mixL_.assign(static_cast<size_t>(numFrames), 0.0f);
        mixR_.assign(static_cast<size_t>(numFrames), 0.0f);

        int activeVoices = 0;
        for (auto& sc : soundscapes_) {
            sc->render(mixL_.data(), mixR_.data(), numFrames);
            for (const auto& src : sc->intervalSources_) {
                activeVoices += src->activeVoiceCount();
            }
        }
        lastObservedActiveVoices_.store(activeVoices, std::memory_order_relaxed);

        for (int i = 0; i < numFrames; ++i) {
            const float g =
                    masterVolumeSmoother_.next() *
                    sleepTimerSmoother_.next() *
                    playbackRamp_.next();
            outInterleaved[i * 2] = softLimit(mixL_[static_cast<size_t>(i)] * g);
            outInterleaved[i * 2 + 1] = softLimit(mixR_[static_cast<size_t>(i)] * g);
        }
    }
};

}  // namespace dissolve::dsp
