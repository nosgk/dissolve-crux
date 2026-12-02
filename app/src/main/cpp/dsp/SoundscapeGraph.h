#pragma once

#include "AsmrFilters.h"
#include "Filters.h"
#include "Panner.h"
#include "PcmClip.h"
#include "Smoother.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <random>
#include <string>
#include <vector>

namespace dissolve::dsp {

/**
 * Sample-accurate random-interval polyphonic one-shot sound source.
 * Models Dissolve's IntervalSource without 100ms timer quantization or JS background drift.
 */
class IntervalSourceNode {
public:
    static constexpr size_t kMaxPolyphony = 16;

    IntervalSourceNode(
            std::string nodeId,
            std::string soundSetId,
            std::vector<std::shared_ptr<const PcmClip>> clips,
            uint64_t rngSeed = 0)
            : id_(std::move(nodeId)),
              soundSetId_(std::move(soundSetId)),
              clips_(std::move(clips)),
              rng_(rngSeed == 0 ? std::random_device{}() : rngSeed) {}

    bool isPreparedFor(float sampleRate) const {
        return prepared_ && std::abs(sampleRate - preparedSampleRate_) <= 1.0f;
    }

    void prepare(float sampleRate) {
        if (isPreparedFor(sampleRate)) return;
        const bool wasPrepared = prepared_;
        sampleRate_ = sampleRate;
        prepared_ = true;
        preparedSampleRate_ = sampleRate;
        applyPendingParams(!wasPrepared);
        gainScratch_.reserve(8192);
        if (!timerInitialized_) {
            const int64_t first = nextIntervalFrames();
            if (active_ && !effectiveMuted_) {
                std::uniform_real_distribution<float> startDist(0.15f, 0.85f);
                const int64_t cap = std::max<int64_t>(
                        1, static_cast<int64_t>(startDist(rng_) * sampleRate_));
                remainingFrames_ = std::min(first, cap);
            } else {
                remainingFrames_ = first;
            }
            timerInitialized_ = true;
        }
    }

    void setParameters(
            float volume,
            float intervalMinSec,
            float intervalMaxSec,
            float pitchMin,
            float pitchMax,
            float panMin,
            float panMax,
            bool active,
            bool effectiveMuted,
            float pitchMultiplier = 1.0f) {
        pendingVolume_.store(std::clamp(volume, 0.0f, 1.0f), std::memory_order_relaxed);
        pendingPitchMult_.store(std::clamp(pitchMultiplier, 0.25f, 4.0f), std::memory_order_relaxed);
        const float minInt = std::clamp(std::min(intervalMinSec, intervalMaxSec), 0.1f, 600.0f);
        const float maxInt = std::clamp(std::max(intervalMinSec, intervalMaxSec), 0.1f, 600.0f);
        pendingIntervalMinSec_.store(minInt, std::memory_order_relaxed);
        pendingIntervalMaxSec_.store(maxInt, std::memory_order_relaxed);
        pendingPitchMin_.store(std::clamp(std::min(pitchMin, pitchMax), 0.25f, 4.0f), std::memory_order_relaxed);
        pendingPitchMax_.store(std::clamp(std::max(pitchMin, pitchMax), 0.25f, 4.0f), std::memory_order_relaxed);
        pendingPanMin_.store(std::clamp(std::min(panMin, panMax), -1.0f, 1.0f), std::memory_order_relaxed);
        pendingPanMax_.store(std::clamp(std::max(panMin, panMax), -1.0f, 1.0f), std::memory_order_relaxed);
        pendingActive_.store(active, std::memory_order_relaxed);
        pendingEffectiveMuted_.store(effectiveMuted, std::memory_order_relaxed);
        paramsDirty_.store(true, std::memory_order_release);
    }

    bool clipsMatch(const std::vector<std::shared_ptr<const PcmClip>>& candidate) const {
        if (clips_.size() != candidate.size()) return false;
        for (size_t i = 0; i < clips_.size(); ++i) {
            if (clips_[i].get() != candidate[i].get()) return false;
        }
        return true;
    }

    /**
     * Replaces available variant clips. Must be called under AudioMixerEngine::sceneMutex_.
     */
    void setClips(std::vector<std::shared_ptr<const PcmClip>> clips) {
        const bool wasEmpty = clips_.empty();
        clips_ = std::move(clips);
        if (wasEmpty && !clips_.empty() && active_ && !effectiveMuted_) {
            const int64_t cap = std::max<int64_t>(1, static_cast<int64_t>(0.12f * sampleRate_));
            remainingFrames_ = std::min<int64_t>(std::max<int64_t>(0, remainingFrames_), cap);
        }
    }

    void resetCountdown() {
        remainingFrames_ = nextIntervalFrames();
        timerInitialized_ = true;
    }

    /**
     * Forces an immediate trigger on the next block (useful for deterministic unit tests).
     */
    void triggerNowForTest() {
        remainingFrames_ = 0;
        timerInitialized_ = true;
    }

    /**
     * Caps the next interval trigger wait to <=80ms (used when user solos a slow interval track).
     */
    void nudgeTriggerSoon() {
        nudgeSoon_.store(true, std::memory_order_release);
    }

    void render(float* outL, float* outR, int numFrames) {
        if (numFrames <= 0) return;
        if (paramsDirty_.exchange(false, std::memory_order_acquire)) {
            applyPendingParams(false);
        }
        if (nudgeSoon_.exchange(false, std::memory_order_acquire) && active_ && !effectiveMuted_) {
            const int64_t cap = std::max<int64_t>(1, static_cast<int64_t>(0.08f * sampleRate_));
            remainingFrames_ = std::min<int64_t>(std::max<int64_t>(0, remainingFrames_), cap);
        }

        // Precompute per-frame combined gain once (not per voice).
        gainScratch_.resize(static_cast<size_t>(numFrames));
        float maxGain = 0.0f;
        for (int i = 0; i < numFrames; ++i) {
            const float g = volumeSmoother_.next() * activeRamp_.next() * muteRamp_.next();
            gainScratch_[static_cast<size_t>(i)] = g;
            if (g > maxGain) maxGain = g;
        }

        // Handle sample-accurate trigger scheduling only when track is active and unmuted.
        if (active_ && !effectiveMuted_ && !clips_.empty()) {
            int64_t cursor = remainingFrames_;
            while (cursor < numFrames) {
                if (cursor >= 0) {
                    spawnVoice(static_cast<int>(cursor));
                }
                cursor += nextIntervalFrames();
            }
            remainingFrames_ = cursor - numFrames;
        }

        if (maxGain <= 1e-6f && !activeRamp_.isRamping() && !muteRamp_.isRamping()) {
            // Once disabled and fully faded out, retire ringing voices cleanly;
            // if only muted (e.g. Solo), advance silently so unmute never replays stale triggers.
            for (auto& v : voices_) {
                if (!v.active || !v.clip) continue;
                if (!active_) {
                    v.active = false;
                    v.clip.reset();
                    continue;
                }
                const int activeFrames = numFrames - v.startOffset;
                v.readPos += v.stepPerOutFrame * static_cast<double>(std::max(0, activeFrames));
                v.startOffset = 0;
                if (v.readPos >= static_cast<double>(v.clip->frameCount + 2)) {
                    v.active = false;
                    v.clip.reset();
                }
            }
            return;
        }

        for (auto& v : voices_) {
            if (!v.active || !v.clip) continue;
            const int start = std::clamp(v.startOffset, 0, numFrames);
            const int srcChannels = v.clip->channels;
            const int endLimit = v.clip->frameCount + 2;

            for (int i = start; i < numFrames; ++i) {
                if (v.readPos >= static_cast<double>(endLimit)) {
                    v.active = false;
                    v.clip.reset();
                    break;
                }
                float rawL = 0.0f, rawR = 0.0f;
                v.clip->sampleCubicHermite(v.readPos, false, rawL, rawR);

                float panL = 0.0f, panR = 0.0f;
                applyStereoPan(rawL, rawR, srcChannels, v.pan, panL, panR);

                const float g = gainScratch_[static_cast<size_t>(i)];
                outL[i] += panL * g;
                outR[i] += panR * g;
                v.readPos += v.stepPerOutFrame;
            }
            v.startOffset = 0;
        }
    }

    int activeVoiceCount() const {
        int count = 0;
        for (const auto& v : voices_) {
            if (v.active) ++count;
        }
        return count;
    }

    const std::string& id() const { return id_; }
    const std::string& soundSetId() const { return soundSetId_; }
    int64_t remainingFrames() const { return remainingFrames_; }
    float lastSampledIntervalSec() const { return lastSampledIntervalSec_; }
    float lastSampledPitch() const { return lastSampledPitch_; }
    float lastSampledPan() const { return lastSampledPan_; }

private:
    struct Voice {
        bool active = false;
        std::shared_ptr<const PcmClip> clip;
        double readPos = 0.0;
        double stepPerOutFrame = 1.0;
        float pan = 0.0f;
        int startOffset = 0;
        uint64_t birthOrder = 0;
    };

    std::string id_;
    std::string soundSetId_;
    std::vector<std::shared_ptr<const PcmClip>> clips_;
    std::mt19937_64 rng_;

    float sampleRate_ = 48000.0f;
    bool prepared_ = false;
    float preparedSampleRate_ = 0.0f;

    std::atomic<float> pendingVolume_{1.0f};
    std::atomic<float> pendingPitchMult_{1.0f};
    std::atomic<float> pendingIntervalMinSec_{4.0f};
    std::atomic<float> pendingIntervalMaxSec_{6.0f};
    std::atomic<float> pendingPitchMin_{0.9f};
    std::atomic<float> pendingPitchMax_{1.1f};
    std::atomic<float> pendingPanMin_{-0.2f};
    std::atomic<float> pendingPanMax_{0.2f};
    std::atomic<bool> pendingActive_{true};
    std::atomic<bool> pendingEffectiveMuted_{false};
    std::atomic<bool> paramsDirty_{false};
    std::atomic<bool> nudgeSoon_{false};

    float volume_ = 1.0f;
    float pitchMult_ = 1.0f;
    float intervalMinSec_ = 4.0f;
    float intervalMaxSec_ = 6.0f;
    float pitchMin_ = 0.9f;
    float pitchMax_ = 1.1f;
    float panMin_ = -0.2f;
    float panMax_ = 0.2f;
    bool active_ = true;
    bool effectiveMuted_ = false;
    bool timerInitialized_ = false;

    int64_t remainingFrames_ = 0;
    uint64_t birthCounter_ = 0;

    float lastSampledIntervalSec_ = 0.0f;
    float lastSampledPitch_ = 1.0f;
    float lastSampledPan_ = 0.0f;

    ExpSmoother volumeSmoother_;
    LinearRamp activeRamp_;
    LinearRamp muteRamp_;
    std::vector<float> gainScratch_;
    std::array<Voice, kMaxPolyphony> voices_{};

    void applyPendingParams(bool isInitialReset) {
        const float targetVol = pendingVolume_.load(std::memory_order_acquire);
        const float targetPitchMult = pendingPitchMult_.load(std::memory_order_relaxed);
        const float rawIntA = pendingIntervalMinSec_.load(std::memory_order_relaxed);
        const float rawIntB = pendingIntervalMaxSec_.load(std::memory_order_relaxed);
        const float rawPitchA = pendingPitchMin_.load(std::memory_order_relaxed);
        const float rawPitchB = pendingPitchMax_.load(std::memory_order_relaxed);
        const float rawPanA = pendingPanMin_.load(std::memory_order_relaxed);
        const float rawPanB = pendingPanMax_.load(std::memory_order_relaxed);
        const bool desiredActive = pendingActive_.load(std::memory_order_relaxed);
        const bool desiredMuted = pendingEffectiveMuted_.load(std::memory_order_relaxed);
        paramsDirty_.store(false, std::memory_order_relaxed);

        volume_ = targetVol;
        pitchMult_ = std::clamp(targetPitchMult, 0.25f, 4.0f);
        intervalMinSec_ = std::min(rawIntA, rawIntB);
        intervalMaxSec_ = std::max(rawIntA, rawIntB);
        pitchMin_ = std::min(rawPitchA, rawPitchB);
        pitchMax_ = std::max(rawPitchA, rawPitchB);
        panMin_ = std::min(rawPanA, rawPanB);
        panMax_ = std::max(rawPanA, rawPanB);

        volumeSmoother_.configure(0.05f, sampleRate_);
        if (isInitialReset) {
            active_ = desiredActive;
            effectiveMuted_ = desiredMuted;
            volumeSmoother_.reset(volume_);
            activeRamp_.reset(active_ ? 1.0f : 0.0f);
            muteRamp_.reset(effectiveMuted_ ? 0.0f : 1.0f);
            return;
        }

        volumeSmoother_.setTarget(volume_);
        const bool becameActive = desiredActive && !active_;
        const bool becameUnmuted = !desiredMuted && effectiveMuted_;
        if (desiredActive != active_) {
            active_ = desiredActive;
            activeRamp_.rampTo(active_ ? 1.0f : 0.0f, 0.5f, sampleRate_);
        }
        if (desiredMuted != effectiveMuted_) {
            effectiveMuted_ = desiredMuted;
            muteRamp_.rampTo(effectiveMuted_ ? 0.0f : 1.0f, 0.05f, sampleRate_);
        }
        if ((becameActive || becameUnmuted) && active_ && !effectiveMuted_) {
            const int64_t cap = std::max<int64_t>(1, static_cast<int64_t>(0.12f * sampleRate_));
            remainingFrames_ = std::min<int64_t>(std::max<int64_t>(0, remainingFrames_), cap);
        }
    }

    int64_t nextIntervalFrames() {
        std::uniform_real_distribution<float> dist(intervalMinSec_, intervalMaxSec_);
        lastSampledIntervalSec_ = dist(rng_);
        return std::max<int64_t>(1, static_cast<int64_t>(std::llround(
                static_cast<double>(lastSampledIntervalSec_) * sampleRate_)));
    }

    void spawnVoice(int startOffset) {
        if (clips_.empty()) return;

        size_t slot = 0;
        bool foundFree = false;
        uint64_t oldestOrder = UINT64_MAX;
        size_t oldestSlot = 0;

        for (size_t i = 0; i < kMaxPolyphony; ++i) {
            if (!voices_[i].active) {
                slot = i;
                foundFree = true;
                break;
            }
            if (voices_[i].birthOrder < oldestOrder) {
                oldestOrder = voices_[i].birthOrder;
                oldestSlot = i;
            }
        }
        if (!foundFree) {
            slot = oldestSlot;
        }

        std::uniform_int_distribution<size_t> clipDist(0, clips_.size() - 1);
        std::uniform_real_distribution<float> pitchDist(pitchMin_, pitchMax_);
        std::uniform_real_distribution<float> panDist(panMin_, panMax_);

        const auto& clip = clips_[clipDist(rng_)];
        const float sampledPitch = pitchDist(rng_);
        const float rate = std::clamp(sampledPitch * pitchMult_, 0.25f, 4.0f);
        const float pan = panDist(rng_);

        lastSampledPitch_ = sampledPitch;
        lastSampledPan_ = pan;

        Voice& v = voices_[slot];
        v.active = true;
        v.clip = clip;
        v.readPos = 0.0;
        v.stepPerOutFrame = static_cast<double>(rate) *
                (static_cast<double>(clip->sampleRateHz) / static_cast<double>(sampleRate_));
        v.pan = pan;
        v.startOffset = startOffset;
        v.birthOrder = ++birthCounter_;
    }
};

/**
 * Seamless looping background sound source using native Ogg loop boundaries,
 * now unified with full spatial pan range, organic pitch bounds, and multi-material
 * crossfade interval scheduling.
 */
class LoopingSourceNode {
public:
    LoopingSourceNode(
            std::string nodeId,
            std::string soundSetId,
            std::vector<std::shared_ptr<const PcmClip>> clips,
            uint64_t rngSeed = 0)
            : id_(std::move(nodeId)),
              soundSetId_(std::move(soundSetId)),
              clips_(std::move(clips)),
              rng_(rngSeed == 0 ? std::random_device{}() : rngSeed) {
        if (!clips_.empty()) {
            std::uniform_int_distribution<size_t> dist(0, clips_.size() - 1);
            activeClip_ = clips_[dist(rng_)];
        }
    }

    bool isPreparedFor(float sampleRate) const {
        return prepared_ && std::abs(sampleRate - preparedSampleRate_) <= 1.0f;
    }

    void prepare(float sampleRate) {
        if (isPreparedFor(sampleRate)) return;
        const bool wasPrepared = prepared_;
        sampleRate_ = sampleRate;
        prepared_ = true;
        preparedSampleRate_ = sampleRate;
        applyPendingParams(!wasPrepared);
        if (!driftTimerInit_) {
            driftRemainingFrames_ = nextDriftFrames();
            driftTimerInit_ = true;
        }
    }

    void setParameters(float volume, float pitch, bool active, bool effectiveMuted) {
        setParameters(volume, pitch, 4.0f, 6.0f, 1.0f, 1.0f, 0.0f, 0.0f, active, effectiveMuted);
    }

    void setParameters(
            float volume,
            float pitch,
            float intervalMinSec,
            float intervalMaxSec,
            float pitchMin,
            float pitchMax,
            float panMin,
            float panMax,
            bool active,
            bool effectiveMuted) {
        pendingVolume_.store(std::clamp(volume, 0.0f, 1.0f), std::memory_order_relaxed);
        pendingPitch_.store(std::clamp(pitch, 0.25f, 4.0f), std::memory_order_relaxed);
        const float minInt = std::clamp(std::min(intervalMinSec, intervalMaxSec), 0.25f, 600.0f);
        const float maxInt = std::clamp(std::max(intervalMinSec, intervalMaxSec), 0.25f, 600.0f);
        pendingIntervalMinSec_.store(minInt, std::memory_order_relaxed);
        pendingIntervalMaxSec_.store(maxInt, std::memory_order_relaxed);
        pendingPitchMin_.store(std::clamp(std::min(pitchMin, pitchMax), 0.25f, 4.0f), std::memory_order_relaxed);
        pendingPitchMax_.store(std::clamp(std::max(pitchMin, pitchMax), 0.25f, 4.0f), std::memory_order_relaxed);
        pendingPanMin_.store(std::clamp(std::min(panMin, panMax), -1.0f, 1.0f), std::memory_order_relaxed);
        pendingPanMax_.store(std::clamp(std::max(panMin, panMax), -1.0f, 1.0f), std::memory_order_relaxed);
        pendingActive_.store(active, std::memory_order_relaxed);
        pendingEffectiveMuted_.store(effectiveMuted, std::memory_order_relaxed);
        paramsDirty_.store(true, std::memory_order_release);
    }

    bool clipsMatch(const std::vector<std::shared_ptr<const PcmClip>>& candidate) const {
        if (clips_.size() != candidate.size()) return false;
        for (size_t i = 0; i < clips_.size(); ++i) {
            if (clips_[i].get() != candidate[i].get()) return false;
        }
        return true;
    }

    /**
     * Replaces selected looping material clip(s). Must be called under AudioMixerEngine::sceneMutex_.
     */
    void setClips(std::vector<std::shared_ptr<const PcmClip>> clips) {
        clips_ = std::move(clips);
        fadeOutClip_.reset();
        fadeOutFramesLeft_ = 0;
        if (clips_.empty()) {
            activeClip_.reset();
            readPos_ = 0.0;
            return;
        }
        if (activeClip_) {
            for (const auto& c : clips_) {
                if (c.get() == activeClip_.get()) {
                    return;
                }
            }
        }
        activeClip_ = clips_[0];
        readPos_ = 0.0;
        if (prepared_ && active_) {
            activeRamp_.reset(0.0f);
            activeRamp_.rampTo(1.0f, 0.03f, sampleRate_);
        }
    }

    void render(float* outL, float* outR, int numFrames) {
        if (numFrames <= 0) return;
        if (paramsDirty_.exchange(false, std::memory_order_acquire)) {
            applyPendingParams(false);
        }
        if (!activeClip_ || activeClip_->frameCount <= 0) return;

        // Idle power-saving skip when faded completely to 0.
        if ((!active_ || effectiveMuted_) &&
            !activeRamp_.isRamping() && !muteRamp_.isRamping() &&
            activeRamp_.current() * muteRamp_.current() <= 1e-6f) {
            return;
        }

        // Advance organic drift / material crossfade timer
        if (active_ && !effectiveMuted_) {
            driftRemainingFrames_ -= numFrames;
            if (driftRemainingFrames_ <= 0) {
                sampleNextDriftState();
                driftRemainingFrames_ = nextDriftFrames();
            }
        }

        const double rateRatio =
                static_cast<double>(activeClip_->sampleRateHz) / static_cast<double>(sampleRate_);
        const double totalFrames = static_cast<double>(activeClip_->frameCount);
        const int srcChannels = activeClip_->channels;

        for (int i = 0; i < numFrames; ++i) {
            const float gain = volumeSmoother_.next() * activeRamp_.next() * muteRamp_.next();
            const float rate = std::clamp(pitchSmoother_.next(), 0.25f, 4.0f);
            const float pan = panSmoother_.next();

            float l = 0.0f, r = 0.0f;
            activeClip_->sampleCubicHermite(readPos_, true, l, r);

            if (fadeOutClip_ && fadeOutFramesLeft_ > 0 && fadeOutTotalFrames_ > 0) {
                const float fadeOutWeight =
                        static_cast<float>(fadeOutFramesLeft_) / static_cast<float>(fadeOutTotalFrames_);
                const float fadeInWeight = 1.0f - fadeOutWeight;
                float oldL = 0.0f, oldR = 0.0f;
                fadeOutClip_->sampleCubicHermite(fadeOutReadPos_, true, oldL, oldR);
                l = l * fadeInWeight + oldL * fadeOutWeight;
                r = r * fadeInWeight + oldR * fadeOutWeight;

                const double oldRatio =
                        static_cast<double>(fadeOutClip_->sampleRateHz) / static_cast<double>(sampleRate_);
                fadeOutReadPos_ += static_cast<double>(rate) * oldRatio;
                const double oldTotal = static_cast<double>(fadeOutClip_->frameCount);
                if (fadeOutReadPos_ >= oldTotal) {
                    fadeOutReadPos_ = std::fmod(fadeOutReadPos_, oldTotal);
                }
                if (--fadeOutFramesLeft_ <= 0) {
                    fadeOutClip_.reset();
                }
            }

            if (std::abs(pan) > 1e-4f) {
                float panL = 0.0f, panR = 0.0f;
                applyStereoPan(l, r, srcChannels, pan, panL, panR);
                outL[i] += panL * gain;
                outR[i] += panR * gain;
            } else {
                outL[i] += l * gain;
                outR[i] += r * gain;
            }

            readPos_ += static_cast<double>(rate) * rateRatio;
            if (readPos_ >= totalFrames) {
                readPos_ = std::fmod(readPos_, totalFrames);
            }
        }
    }

    const std::string& id() const { return id_; }
    const std::string& soundSetId() const { return soundSetId_; }
    double readPos() const { return readPos_; }
    float currentPan() const { return panSmoother_.current(); }

    bool isAudible() const {
        return activeClip_ != nullptr && activeClip_->frameCount > 0 &&
               ((active_ && !effectiveMuted_) || activeRamp_.isRamping() || muteRamp_.isRamping() ||
                activeRamp_.current() * muteRamp_.current() > 1e-6f);
    }

private:
    std::string id_;
    std::string soundSetId_;
    std::vector<std::shared_ptr<const PcmClip>> clips_;
    std::shared_ptr<const PcmClip> activeClip_;
    std::shared_ptr<const PcmClip> fadeOutClip_;
    std::mt19937_64 rng_;

    float sampleRate_ = 48000.0f;
    bool prepared_ = false;
    float preparedSampleRate_ = 0.0f;

    std::atomic<float> pendingVolume_{1.0f};
    std::atomic<float> pendingPitch_{1.0f};
    std::atomic<float> pendingIntervalMinSec_{4.0f};
    std::atomic<float> pendingIntervalMaxSec_{6.0f};
    std::atomic<float> pendingPitchMin_{1.0f};
    std::atomic<float> pendingPitchMax_{1.0f};
    std::atomic<float> pendingPanMin_{0.0f};
    std::atomic<float> pendingPanMax_{0.0f};
    std::atomic<bool> pendingActive_{true};
    std::atomic<bool> pendingEffectiveMuted_{false};
    std::atomic<bool> paramsDirty_{false};

    float volume_ = 1.0f;
    float pitch_ = 1.0f;
    float intervalMinSec_ = 4.0f;
    float intervalMaxSec_ = 6.0f;
    float pitchMin_ = 1.0f;
    float pitchMax_ = 1.0f;
    float panMin_ = 0.0f;
    float panMax_ = 0.0f;
    float sampledPitchFactor_ = 1.0f;
    float sampledPan_ = 0.0f;
    bool active_ = true;
    bool effectiveMuted_ = false;
    bool driftTimerInit_ = false;
    int64_t driftRemainingFrames_ = 0;

    double readPos_ = 0.0;
    double fadeOutReadPos_ = 0.0;
    int fadeOutFramesLeft_ = 0;
    int fadeOutTotalFrames_ = 0;

    ExpSmoother volumeSmoother_;
    ExpSmoother pitchSmoother_;
    ExpSmoother panSmoother_;
    LinearRamp activeRamp_;
    LinearRamp muteRamp_;

    int64_t nextDriftFrames() {
        std::uniform_real_distribution<float> dist(intervalMinSec_, intervalMaxSec_);
        const float sec = dist(rng_);
        return std::max<int64_t>(256, static_cast<int64_t>(std::llround(
                static_cast<double>(sec) * sampleRate_)));
    }

    void sampleNextDriftState() {
        if (pitchMax_ > pitchMin_ + 1e-4f) {
            std::uniform_real_distribution<float> pDist(pitchMin_, pitchMax_);
            sampledPitchFactor_ = pDist(rng_);
        } else {
            sampledPitchFactor_ = pitchMin_;
        }
        pitchSmoother_.setTarget(std::clamp(pitch_ * sampledPitchFactor_, 0.25f, 4.0f));

        if (panMax_ > panMin_ + 1e-4f) {
            std::uniform_real_distribution<float> panDist(panMin_, panMax_);
            sampledPan_ = panDist(rng_);
        } else {
            sampledPan_ = panMin_;
        }
        panSmoother_.setTarget(sampledPan_);

        // Crossfade seamlessly to another enabled material when multiple clips are linked
        if (clips_.size() > 1 && activeClip_) {
            std::uniform_int_distribution<size_t> cDist(0, clips_.size() - 1);
            const auto& nextClip = clips_[cDist(rng_)];
            if (nextClip && nextClip.get() != activeClip_.get() && nextClip->frameCount > 0) {
                fadeOutClip_ = activeClip_;
                fadeOutReadPos_ = readPos_;
                fadeOutTotalFrames_ = std::max(64, static_cast<int>(0.25f * sampleRate_));
                fadeOutFramesLeft_ = fadeOutTotalFrames_;
                activeClip_ = nextClip;
                readPos_ = 0.0;
            }
        }
    }

    void applyPendingParams(bool isInitialReset) {
        const float targetVol = pendingVolume_.load(std::memory_order_acquire);
        const float targetPitch = pendingPitch_.load(std::memory_order_relaxed);
        const float rawIntA = pendingIntervalMinSec_.load(std::memory_order_relaxed);
        const float rawIntB = pendingIntervalMaxSec_.load(std::memory_order_relaxed);
        const float rawPitchA = pendingPitchMin_.load(std::memory_order_relaxed);
        const float rawPitchB = pendingPitchMax_.load(std::memory_order_relaxed);
        const float rawPanA = pendingPanMin_.load(std::memory_order_relaxed);
        const float rawPanB = pendingPanMax_.load(std::memory_order_relaxed);
        const bool desiredActive = pendingActive_.load(std::memory_order_relaxed);
        const bool desiredMuted = pendingEffectiveMuted_.load(std::memory_order_relaxed);
        paramsDirty_.store(false, std::memory_order_relaxed);

        volume_ = targetVol;
        pitch_ = targetPitch;
        intervalMinSec_ = std::min(rawIntA, rawIntB);
        intervalMaxSec_ = std::max(rawIntA, rawIntB);
        pitchMin_ = std::min(rawPitchA, rawPitchB);
        pitchMax_ = std::max(rawPitchA, rawPitchB);
        panMin_ = std::min(rawPanA, rawPanB);
        panMax_ = std::max(rawPanA, rawPanB);

        sampledPitchFactor_ = std::clamp(sampledPitchFactor_, pitchMin_, pitchMax_);
        sampledPan_ = std::clamp(sampledPan_, panMin_, panMax_);
        const float effectivePitch = std::clamp(pitch_ * sampledPitchFactor_, 0.25f, 4.0f);

        volumeSmoother_.configure(0.05f, sampleRate_);
        pitchSmoother_.configure(0.18f, sampleRate_);
        panSmoother_.configure(0.35f, sampleRate_);

        if (isInitialReset) {
            active_ = desiredActive;
            effectiveMuted_ = desiredMuted;
            sampledPitchFactor_ = 0.5f * (pitchMin_ + pitchMax_);
            sampledPan_ = 0.5f * (panMin_ + panMax_);
            volumeSmoother_.reset(volume_);
            pitchSmoother_.reset(std::clamp(pitch_ * sampledPitchFactor_, 0.25f, 4.0f));
            panSmoother_.reset(sampledPan_);
            activeRamp_.reset(active_ ? 1.0f : 0.0f);
            muteRamp_.reset(effectiveMuted_ ? 0.0f : 1.0f);
            return;
        }

        volumeSmoother_.setTarget(volume_);
        pitchSmoother_.setTarget(effectivePitch);
        panSmoother_.setTarget(sampledPan_);
        if (desiredActive != active_) {
            active_ = desiredActive;
            activeRamp_.rampTo(active_ ? 1.0f : 0.0f, 0.5f, sampleRate_);
        }
        if (desiredMuted != effectiveMuted_) {
            effectiveMuted_ = desiredMuted;
            muteRamp_.rampTo(effectiveMuted_ ? 0.0f : 1.0f, 0.05f, sampleRate_);
        }
    }
};

/**
 * Filter slot storing node ID + DSP instance for dynamic parameter updates.
 */
struct FilterSlot {
    std::string id;
    std::string type;
    std::shared_ptr<DspFilter> dsp;
};

/**
 * Soundscape mix bus: sums child sources -> processes filter chain -> applies soundscape gain.
 */
class SoundscapeNode {
public:
    SoundscapeNode(std::string id, std::string name)
            : id_(std::move(id)), name_(std::move(name)) {}

    void prepareOffLock(float sampleRate) {
        for (auto& f : filters_) {
            f.dsp->prepareOffLock(sampleRate);
        }
    }

    void prepare(float sampleRate) {
        if (!prepared_ || std::abs(sampleRate - preparedSampleRate_) > 1.0f) {
            const bool wasPrepared = prepared_;
            sampleRate_ = sampleRate;
            prepared_ = true;
            preparedSampleRate_ = sampleRate;
            applyPendingParams(!wasPrepared);
            scratchL_.reserve(8192);
            scratchR_.reserve(8192);
        }

        for (auto& src : intervalSources_) src->prepare(sampleRate);
        for (auto& src : loopingSources_) src->prepare(sampleRate);
        for (auto& f : filters_) f.dsp->prepare(sampleRate);
    }

    void setMixState(float volume, bool effectiveMuted) {
        pendingVolume_.store(std::clamp(volume, 0.0f, 1.5f), std::memory_order_relaxed);
        pendingEffectiveMuted_.store(effectiveMuted, std::memory_order_relaxed);
        paramsDirty_.store(true, std::memory_order_release);
    }

    bool isAudible() const {
        return !effectiveMuted_ || muteRamp_.isRamping() || muteRamp_.current() > 1e-6f;
    }

    void render(float* masterL, float* masterR, int numFrames) {
        if (numFrames <= 0) return;
        if (paramsDirty_.exchange(false, std::memory_order_acquire)) {
            applyPendingParams(false);
        }

        scratchL_.assign(static_cast<size_t>(numFrames), 0.0f);
        scratchR_.assign(static_cast<size_t>(numFrames), 0.0f);

        for (auto& src : intervalSources_) {
            src->render(scratchL_.data(), scratchR_.data(), numFrames);
        }
        for (auto& src : loopingSources_) {
            src->render(scratchL_.data(), scratchR_.data(), numFrames);
        }

        for (auto& f : filters_) {
            f.dsp->process(scratchL_.data(), scratchR_.data(), numFrames);
        }

        for (int i = 0; i < numFrames; ++i) {
            const float g = volumeSmoother_.next() * muteRamp_.next();
            masterL[i] += scratchL_[static_cast<size_t>(i)] * g;
            masterR[i] += scratchR_[static_cast<size_t>(i)] * g;
        }
    }

    std::string id_;
    std::string name_;
    std::vector<std::shared_ptr<IntervalSourceNode>> intervalSources_;
    std::vector<std::shared_ptr<LoopingSourceNode>> loopingSources_;
    std::vector<FilterSlot> filters_;

private:
    float sampleRate_ = 48000.0f;
    bool prepared_ = false;
    float preparedSampleRate_ = 0.0f;
    std::atomic<float> pendingVolume_{1.0f};
    std::atomic<bool> pendingEffectiveMuted_{false};
    std::atomic<bool> paramsDirty_{false};

    float volume_ = 1.0f;
    bool effectiveMuted_ = false;
    ExpSmoother volumeSmoother_;
    LinearRamp muteRamp_;
    std::vector<float> scratchL_;
    std::vector<float> scratchR_;

    void applyPendingParams(bool isInitialReset) {
        const float targetVol = pendingVolume_.load(std::memory_order_acquire);
        const bool desiredMuted = pendingEffectiveMuted_.load(std::memory_order_relaxed);
        paramsDirty_.store(false, std::memory_order_relaxed);

        volume_ = targetVol;
        volumeSmoother_.configure(0.05f, sampleRate_);
        if (isInitialReset) {
            effectiveMuted_ = desiredMuted;
            volumeSmoother_.reset(volume_);
            muteRamp_.reset(effectiveMuted_ ? 0.0f : 1.0f);
            return;
        }
        volumeSmoother_.setTarget(volume_);
        if (desiredMuted != effectiveMuted_) {
            effectiveMuted_ = desiredMuted;
            muteRamp_.rampTo(effectiveMuted_ ? 0.0f : 1.0f, 0.05f, sampleRate_);
        }
    }
};

}  // namespace dissolve::dsp
