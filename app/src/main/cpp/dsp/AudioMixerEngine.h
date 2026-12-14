#pragma once

#include "SoundscapeGraph.h"

#include <algorithm>
#include <array>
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
    static constexpr int kScopePoints = 64;
    static constexpr int kTelemetryFloats = 6 + kScopePoints * 2;

    explicit AudioMixerEngine(float initialSampleRate = 48000.0f)
            : sampleRate_(initialSampleRate) {
        masterVolumeSmoother_.configure(0.05f, sampleRate_);
        masterVolumeSmoother_.reset(1.0f);
        leftTrimSmoother_.configure(0.05f, sampleRate_);
        leftTrimSmoother_.reset(1.0f);
        rightTrimSmoother_.configure(0.05f, sampleRate_);
        rightTrimSmoother_.reset(1.0f);
        sleepTimerSmoother_.configure(0.10f, sampleRate_);
        sleepTimerSmoother_.reset(1.0f);
        playbackRamp_.reset(0.0f);
        for (int i = 0; i < kScopePoints; ++i) {
            scopeL_[static_cast<size_t>(i)].store(0.0f, std::memory_order_relaxed);
            scopeR_[static_cast<size_t>(i)].store(0.0f, std::memory_order_relaxed);
        }
        mixL_.reserve(8192);
        mixR_.reserve(8192);
    }

    void setSampleRate(float sampleRate) {
        if (sampleRate <= 0.0f || std::abs(sampleRate - sampleRate_) < 1.0f) return;
        std::lock_guard<std::mutex> lock(sceneMutex_);
        sampleRate_ = sampleRate;
        masterVolumeSmoother_.configure(0.05f, sampleRate_);
        leftTrimSmoother_.configure(0.05f, sampleRate_);
        rightTrimSmoother_.configure(0.05f, sampleRate_);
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
        // Keep the lock-free OS CSPRNG entropy bank topped up off the real-time thread.
        OsEntropyBank::instance().refillIfLow();
        const RandomMode mode = randomMode();
        const bool nativePitchEnabled = nativePitch();
        // Precompute heavy reverb IRs off-lock before touching the audio scene mutex.
        for (auto& sc : nextSoundscapes) {
            sc->setRandomMode(mode);
            sc->setNativePitch(nativePitchEnabled);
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

    void setRandomMode(RandomMode mode) {
        randomMode_.store(static_cast<int>(mode), std::memory_order_relaxed);
        std::lock_guard<std::mutex> lock(sceneMutex_);
        for (auto& sc : soundscapes_) {
            sc->setRandomMode(mode);
        }
    }

    RandomMode randomMode() const {
        return randomModeFromInt(randomMode_.load(std::memory_order_relaxed));
    }

    void setNativePitch(bool enabled) {
        nativePitch_.store(enabled, std::memory_order_relaxed);
        std::lock_guard<std::mutex> lock(sceneMutex_);
        for (auto& sc : soundscapes_) {
            sc->setNativePitch(enabled);
        }
    }

    bool nativePitch() const {
        return nativePitch_.load(std::memory_order_relaxed);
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

    void setChannelTrim(float leftGain, float rightGain) {
        const float safeL = (std::isfinite(leftGain) && leftGain >= 0.0f)
                ? std::min(leftGain, 1.0e6f)
                : 1.0f;
        const float safeR = (std::isfinite(rightGain) && rightGain >= 0.0f)
                ? std::min(rightGain, 1.0e6f)
                : 1.0f;
        leftTrimTarget_.store(safeL, std::memory_order_relaxed);
        rightTrimTarget_.store(safeR, std::memory_order_relaxed);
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
     * Toggles real-time peak/RMS/correlation/scope telemetry collection in renderChunk().
     * Disabled in Power-Saving Lightweight Mode, off-tab, background, and offline audio export.
     */
    void setTelemetryEnabled(bool enabled) {
        telemetryEnabled_.store(enabled, std::memory_order_relaxed);
        if (!enabled) {
            telemetryPeakL_.store(0.0f, std::memory_order_relaxed);
            telemetryPeakR_.store(0.0f, std::memory_order_relaxed);
            telemetryRmsL_.store(0.0f, std::memory_order_relaxed);
            telemetryRmsR_.store(0.0f, std::memory_order_relaxed);
            telemetryCorrelation_.store(0.0f, std::memory_order_relaxed);
        }
    }

    bool isTelemetryEnabled() const {
        return telemetryEnabled_.load(std::memory_order_relaxed);
    }

    /**
     * Lock-free snapshot of real-time stereo peak, RMS, active polyphony, stereo correlation,
     * and 64-point decimated L/R waveform scope samples. Never locks or allocates.
     * Layout: [peakL, peakR, rmsL, rmsR, activeVoices, correlation, scopeL(64), scopeR(64)].
     */
    void pollTelemetry(float* outFloats, int length) {
        if (outFloats == nullptr || length < kTelemetryFloats) return;
        OsEntropyBank::instance().refillIfLow();

        const bool activeNow =
                playing_.load(std::memory_order_relaxed) ||
                previewActiveAtomic_.load(std::memory_order_relaxed) ||
                !isPlaybackRampSettled();

        if (!activeNow) {
            const float decayedPeakL = telemetryPeakL_.load(std::memory_order_relaxed) * 0.72f;
            const float decayedPeakR = telemetryPeakR_.load(std::memory_order_relaxed) * 0.72f;
            const float decayedRmsL = telemetryRmsL_.load(std::memory_order_relaxed) * 0.72f;
            const float decayedRmsR = telemetryRmsR_.load(std::memory_order_relaxed) * 0.72f;
            telemetryPeakL_.store(decayedPeakL < 1e-4f ? 0.0f : decayedPeakL, std::memory_order_relaxed);
            telemetryPeakR_.store(decayedPeakR < 1e-4f ? 0.0f : decayedPeakR, std::memory_order_relaxed);
            telemetryRmsL_.store(decayedRmsL < 1e-4f ? 0.0f : decayedRmsL, std::memory_order_relaxed);
            telemetryRmsR_.store(decayedRmsR < 1e-4f ? 0.0f : decayedRmsR, std::memory_order_relaxed);
        }

        // Consume held peak since previous UI poll while preserving smooth ballistic falloff.
        const float pL = telemetryPeakL_.load(std::memory_order_relaxed);
        const float pR = telemetryPeakR_.load(std::memory_order_relaxed);
        telemetryPeakL_.store(pL * 0.86f, std::memory_order_relaxed);
        telemetryPeakR_.store(pR * 0.86f, std::memory_order_relaxed);

        outFloats[0] = pL;
        outFloats[1] = pR;
        outFloats[2] = telemetryRmsL_.load(std::memory_order_relaxed);
        outFloats[3] = telemetryRmsR_.load(std::memory_order_relaxed);
        outFloats[4] = activeNow
                ? static_cast<float>(lastObservedActiveVoices_.load(std::memory_order_relaxed))
                : 0.0f;
        outFloats[5] = telemetryCorrelation_.load(std::memory_order_relaxed);

        const int cursor = scopeWriteCursor_.load(std::memory_order_relaxed) & (kScopePoints - 1);
        const float scopeScale = activeNow ? 1.0f : 0.0f;
        for (int k = 0; k < kScopePoints; ++k) {
            const int idx = (cursor + k) & (kScopePoints - 1);
            outFloats[6 + k] = scopeL_[static_cast<size_t>(idx)].load(std::memory_order_relaxed) * scopeScale;
            outFloats[6 + kScopePoints + k] =
                    scopeR_[static_cast<size_t>(idx)].load(std::memory_order_relaxed) * scopeScale;
        }
    }

    /**
     * Renders stereo interleaved Float32 frames. Safe for Oboe real-time audio callbacks.
     */
    void renderFrames(float* outInterleaved, int numFrames) {
        if (numFrames <= 0 || outInterleaved == nullptr) return;

        // Apply atomic parameter targets lock-free.
        masterVolumeSmoother_.setTarget(masterVolumeTarget_.load(std::memory_order_relaxed));
        leftTrimSmoother_.setTarget(leftTrimTarget_.load(std::memory_order_relaxed));
        rightTrimSmoother_.setTarget(rightTrimTarget_.load(std::memory_order_relaxed));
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
    std::atomic<float> leftTrimTarget_{1.0f};
    std::atomic<float> rightTrimTarget_{1.0f};
    std::atomic<float> sleepGainTarget_{1.0f};
    std::atomic<bool> playing_{false};
    std::atomic<float> pendingPlaybackRampSec_{0.08f};
    std::atomic<bool> playbackChangePending_{false};
    std::atomic<int> lastObservedActiveVoices_{0};
    std::atomic<bool> previewActiveAtomic_{false};
    std::atomic<int> randomMode_{static_cast<int>(RandomMode::ReduceRepeat)};
    std::atomic<bool> nativePitch_{false};
    std::atomic<bool> telemetryEnabled_{true};

    // Lock-free telemetry atomics updated on audio thread with memory_order_relaxed.
    std::atomic<float> telemetryPeakL_{0.0f};
    std::atomic<float> telemetryPeakR_{0.0f};
    std::atomic<float> telemetryRmsL_{0.0f};
    std::atomic<float> telemetryRmsR_{0.0f};
    std::atomic<float> telemetryCorrelation_{0.0f};
    std::array<std::atomic<float>, kScopePoints> scopeL_{};
    std::array<std::atomic<float>, kScopePoints> scopeR_{};
    std::atomic<int> scopeWriteCursor_{0};
    int scopeDecimCounter_ = 0;
    int scopeWriteIdx_ = 0;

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
    ExpSmoother leftTrimSmoother_;
    ExpSmoother rightTrimSmoother_;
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
            lastObservedActiveVoices_.store(0, std::memory_order_relaxed);
            telemetryPeakL_.store(0.0f, std::memory_order_relaxed);
            telemetryPeakR_.store(0.0f, std::memory_order_relaxed);
            telemetryRmsL_.store(0.0f, std::memory_order_relaxed);
            telemetryRmsR_.store(0.0f, std::memory_order_relaxed);
            return;
        }

        mixL_.assign(static_cast<size_t>(numFrames), 0.0f);
        mixR_.assign(static_cast<size_t>(numFrames), 0.0f);

        int activeVoices = 0;
        if (mainActive) {
            for (auto& sc : soundscapes_) {
                sc->render(mixL_.data(), mixR_.data(), numFrames);
                if (sc->isAudible()) {
                    for (const auto& src : sc->intervalSources_) {
                        activeVoices += src->activeVoiceCount();
                    }
                    for (const auto& src : sc->loopingSources_) {
                        if (src->isAudible()) activeVoices += src->activeVoiceCount();
                    }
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

        if (!telemetryEnabled_.load(std::memory_order_relaxed)) {
            for (int i = 0; i < numFrames; ++i) {
                const float trimL = leftTrimSmoother_.next();
                const float trimR = rightTrimSmoother_.next();
                outInterleaved[i * 2] = softLimit(mixL_[static_cast<size_t>(i)] * trimL);
                outInterleaved[i * 2 + 1] = softLimit(mixR_[static_cast<size_t>(i)] * trimR);
            }
            return;
        }

        float blockPeakL = 0.0f;
        float blockPeakR = 0.0f;
        double sumSqL = 0.0;
        double sumSqR = 0.0;
        double sumCross = 0.0;
        constexpr int kScopeStride = 12;

        for (int i = 0; i < numFrames; ++i) {
            const float trimL = leftTrimSmoother_.next();
            const float trimR = rightTrimSmoother_.next();
            const float outL = softLimit(mixL_[static_cast<size_t>(i)] * trimL);
            const float outR = softLimit(mixR_[static_cast<size_t>(i)] * trimR);
            outInterleaved[i * 2] = outL;
            outInterleaved[i * 2 + 1] = outR;

            const float absL = std::abs(outL);
            const float absR = std::abs(outR);
            if (absL > blockPeakL) blockPeakL = absL;
            if (absR > blockPeakR) blockPeakR = absR;
            sumSqL += static_cast<double>(outL) * static_cast<double>(outL);
            sumSqR += static_cast<double>(outR) * static_cast<double>(outR);
            sumCross += static_cast<double>(outL) * static_cast<double>(outR);

            if (++scopeDecimCounter_ >= kScopeStride) {
                scopeDecimCounter_ = 0;
                scopeL_[static_cast<size_t>(scopeWriteIdx_)].store(outL, std::memory_order_relaxed);
                scopeR_[static_cast<size_t>(scopeWriteIdx_)].store(outR, std::memory_order_relaxed);
                scopeWriteIdx_ = (scopeWriteIdx_ + 1) & (kScopePoints - 1);
            }
        }
        scopeWriteCursor_.store(scopeWriteIdx_, std::memory_order_relaxed);

        const float invN = 1.0f / static_cast<float>(numFrames);
        const float rmsL = std::sqrt(static_cast<float>(sumSqL) * invN);
        const float rmsR = std::sqrt(static_cast<float>(sumSqR) * invN);
        const double denom = std::sqrt(sumSqL * sumSqR);
        const float corr = (denom > 1e-9)
                ? std::clamp(static_cast<float>(sumCross / denom), -1.0f, 1.0f)
                : 0.0f;

        const float prevPeakL = telemetryPeakL_.load(std::memory_order_relaxed);
        const float prevPeakR = telemetryPeakR_.load(std::memory_order_relaxed);
        const float prevRmsL = telemetryRmsL_.load(std::memory_order_relaxed);
        const float prevRmsR = telemetryRmsR_.load(std::memory_order_relaxed);
        telemetryPeakL_.store(std::max(blockPeakL, prevPeakL * 0.94f), std::memory_order_relaxed);
        telemetryPeakR_.store(std::max(blockPeakR, prevPeakR * 0.94f), std::memory_order_relaxed);
        telemetryRmsL_.store(prevRmsL * 0.65f + rmsL * 0.35f, std::memory_order_relaxed);
        telemetryRmsR_.store(prevRmsR * 0.65f + rmsR * 0.35f, std::memory_order_relaxed);
        telemetryCorrelation_.store(corr, std::memory_order_relaxed);
    }
};

}  // namespace dissolve::dsp
