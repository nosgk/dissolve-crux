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
#include <unordered_set>
#include <vector>

namespace dissolve::dsp {

struct IntervalClipUpdate {
    std::shared_ptr<IntervalSourceNode> node;
    std::vector<std::shared_ptr<const PcmClip>> clips;
};

struct LoopingClipUpdate {
    std::shared_ptr<LoopingSourceNode> node;
    std::vector<std::shared_ptr<const PcmClip>> clips;
};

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

    std::shared_ptr<const PcmClip> resolveClip(const std::string& key) const {
        std::lock_guard<std::mutex> lock(registryMutex_);
        auto it = clipRegistry_.find(key);
        return (it != clipRegistry_.end()) ? it->second : nullptr;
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

    /**
     * Prunes decoded clips from the registry unless retained for active/recent scenes.
     * Existing voices/nodes holding shared_ptr copies remain valid until replaced.
     */
    void retainClips(const std::unordered_set<std::string>& keptKeys) {
        std::lock_guard<std::mutex> lock(registryMutex_);
        for (auto it = clipRegistry_.begin(); it != clipRegistry_.end();) {
            if (keptKeys.find(it->first) == keptKeys.end()) {
                it = clipRegistry_.erase(it);
            } else {
                ++it;
            }
        }
    }

    void commitScene(
            std::vector<std::shared_ptr<SoundscapeNode>> nextSoundscapes,
            std::vector<IntervalClipUpdate> intervalUpdates = {},
            std::vector<LoopingClipUpdate> loopingUpdates = {}) {
        // Precompute heavy reverb IRs off-lock before touching the audio scene mutex.
        for (auto& sc : nextSoundscapes) {
            sc->prepareOffLock(sampleRate_);
        }
        std::lock_guard<std::mutex> lock(sceneMutex_);
        for (auto& upd : intervalUpdates) {
            if (upd.node) {
                upd.node->setClips(std::move(upd.clips));
            }
        }
        for (auto& upd : loopingUpdates) {
            if (upd.node) {
                upd.node->setClips(std::move(upd.clips));
            }
        }
        for (auto& sc : nextSoundscapes) {
            sc->prepare(sampleRate_);
        }
        soundscapes_ = std::move(nextSoundscapes);
    }

    void replaceSoundscapes(std::vector<std::shared_ptr<SoundscapeNode>> nextSoundscapes) {
        commitScene(std::move(nextSoundscapes));
    }

    void triggerPreview(std::shared_ptr<const PcmClip> clip, float gain = 0.85f) {
        std::lock_guard<std::mutex> lock(sceneMutex_);
        if (!clip || clip->frameCount <= 0) {
            preview_.active = false;
            preview_.clip.reset();
            previewActiveAtomic_.store(false, std::memory_order_relaxed);
            return;
        }
        preview_.clip = std::move(clip);
        preview_.readPos = 0.0;
        preview_.gain = std::clamp(gain, 0.0f, 1.5f);
        preview_.active = true;
        preview_.fadingOut = false;
        preview_.ramp.reset(0.0f);
        preview_.ramp.rampTo(1.0f, 0.015f, sampleRate_);
        previewActiveAtomic_.store(true, std::memory_order_relaxed);
    }

    bool triggerPreviewByKey(const std::string& key, float gain = 0.85f) {
        auto clip = resolveClip(key);
        if (!clip) return false;
        triggerPreview(std::move(clip), gain);
        return true;
    }

    void stopPreview() {
        std::lock_guard<std::mutex> lock(sceneMutex_);
        if (preview_.active && !preview_.fadingOut) {
            preview_.fadingOut = true;
            preview_.ramp.rampTo(0.0f, 0.04f, sampleRate_);
        }
    }

    bool isPreviewActive() const {
        return previewActiveAtomic_.load(std::memory_order_relaxed);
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
    std::atomic<bool> previewActiveAtomic_{false};

    struct PreviewVoice {
        bool active = false;
        bool fadingOut = false;
        std::shared_ptr<const PcmClip> clip;
        double readPos = 0.0;
        float gain = 0.85f;
        LinearRamp ramp;
    };
    PreviewVoice preview_;

    ExpSmoother masterVolumeSmoother_;
    ExpSmoother sleepTimerSmoother_;
    LinearRamp playbackRamp_;
    std::vector<float> mixL_;
    std::vector<float> mixR_;

    void renderChunk(float* outInterleaved, int numFrames) {
        const float currentPlay = playbackRamp_.current();
        const bool mainActive =
                playing_.load(std::memory_order_relaxed) ||
                playbackRamp_.isRamping() ||
                currentPlay > 1e-6f;
        const bool prevActive =
                preview_.active && preview_.clip && preview_.clip->frameCount > 0;

        if (!mainActive && !prevActive) {
            for (int i = 0; i < numFrames * 2; ++i) {
                outInterleaved[i] = 0.0f;
            }
            return;
        }

        mixL_.assign(static_cast<size_t>(numFrames), 0.0f);
        mixR_.assign(static_cast<size_t>(numFrames), 0.0f);

        int activeVoices = 0;
        if (mainActive) {
            for (auto& sc : soundscapes_) {
                sc->render(mixL_.data(), mixR_.data(), numFrames);
                for (const auto& src : sc->intervalSources_) {
                    activeVoices += src->activeVoiceCount();
                }
            }
        }
        lastObservedActiveVoices_.store(activeVoices, std::memory_order_relaxed);

        for (int i = 0; i < numFrames; ++i) {
            const float g = mainActive
                    ? (masterVolumeSmoother_.next() *
                       sleepTimerSmoother_.next() *
                       playbackRamp_.next())
                    : 0.0f;
            mixL_[static_cast<size_t>(i)] *= g;
            mixR_[static_cast<size_t>(i)] *= g;
        }

        if (prevActive) {
            const auto& clip = preview_.clip;
            const double step = static_cast<double>(clip->sampleRateHz) / static_cast<double>(sampleRate_);
            const double endLimit = static_cast<double>(clip->frameCount);
            for (int i = 0; i < numFrames; ++i) {
                if (preview_.readPos >= endLimit) {
                    preview_.active = false;
                    preview_.clip.reset();
                    previewActiveAtomic_.store(false, std::memory_order_relaxed);
                    break;
                }
                if (preview_.fadingOut && !preview_.ramp.isRamping() && preview_.ramp.current() <= 1e-5f) {
                    preview_.active = false;
                    preview_.clip.reset();
                    previewActiveAtomic_.store(false, std::memory_order_relaxed);
                    break;
                }
                float pl = 0.0f, pr = 0.0f;
                clip->sampleCubicHermite(preview_.readPos, false, pl, pr);
                const float pg = preview_.gain * preview_.ramp.next();
                mixL_[static_cast<size_t>(i)] += pl * pg;
                mixR_[static_cast<size_t>(i)] += pr * pg;
                preview_.readPos += step;
            }
        }

        for (int i = 0; i < numFrames; ++i) {
            outInterleaved[i * 2] = softLimit(mixL_[static_cast<size_t>(i)]);
            outInterleaved[i * 2 + 1] = softLimit(mixR_[static_cast<size_t>(i)]);
        }
    }
};

}  // namespace dissolve::dsp
