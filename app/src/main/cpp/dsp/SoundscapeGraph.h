#pragma once

#include "AsmrFilters.h"
#include "Filters.h"
#include "Panner.h"
#include "PcmClip.h"
#include "Smoother.h"
#include "TrueRandom.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace dissolve::dsp {

/**
 * Sample-accurate random-interval polyphonic one-shot sound source.
 * Supports single-random default playback and optional multi-material overlay bursts
 * with configurable random count bounds [overlayMin, overlayMax], driven by OS-entropy
 * true randomness with selectable Reduce-Repeat or Standard Random clip selection.
 */
class IntervalSourceNode {
public:
    static constexpr size_t kMaxPolyphony = 32;
    static constexpr size_t kMaxOverlayCount = 8;

    IntervalSourceNode(
            std::string nodeId,
            std::string soundSetId,
            std::vector<std::shared_ptr<const PcmClip>> clips,
            uint64_t rngSeed = 0)
            : id_(std::move(nodeId)),
              soundSetId_(std::move(soundSetId)),
              clips_(std::move(clips)),
              rng_(rngSeed) {
        clipSelector_.reset(clips_.size());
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
        gainScratch_.reserve(8192);
        if (!timerInitialized_) {
            const int64_t first = nextIntervalFrames();
            if (active_ && !effectiveMuted_) {
                const int64_t cap = std::max<int64_t>(
                        1, static_cast<int64_t>(rng_.nextFloat(0.15f, 0.85f) * sampleRate_));
                remainingFrames_ = std::min(first, cap);
            } else {
                remainingFrames_ = first;
            }
            timerInitialized_ = true;
        }
    }

    void setRandomMode(RandomMode mode) {
        randomMode_.store(static_cast<int>(mode), std::memory_order_relaxed);
    }

    RandomMode randomMode() const {
        return randomModeFromInt(randomMode_.load(std::memory_order_relaxed));
    }

    void setNativePitch(bool enabled) {
        nativePitch_.store(enabled, std::memory_order_relaxed);
    }

    bool nativePitch() const {
        return nativePitch_.load(std::memory_order_relaxed);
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
            float pitchMultiplier = 1.0f,
            bool overlayEnabled = false,
            int overlayMin = 2,
            int overlayMax = 3) {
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
        const int clampedLo = std::clamp(std::min(overlayMin, overlayMax), 1, static_cast<int>(kMaxOverlayCount));
        const int clampedHi = std::clamp(std::max(overlayMin, overlayMax), clampedLo, static_cast<int>(kMaxOverlayCount));
        pendingOverlayEnabled_.store(overlayEnabled, std::memory_order_relaxed);
        pendingOverlayMin_.store(clampedLo, std::memory_order_relaxed);
        pendingOverlayMax_.store(clampedHi, std::memory_order_relaxed);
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
     * Replaces available material clips. Must be called under AudioMixerEngine::sceneMutex_.
     */
    void setClips(std::vector<std::shared_ptr<const PcmClip>> clips) {
        const bool wasEmpty = clips_.empty();
        clips_ = std::move(clips);
        clipSelector_.reset(clips_.size());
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
        for (auto& v : voices_) {
            v.active = false;
            v.clip.reset();
        }
        remainingFrames_ = 0;
        timerInitialized_ = true;
    }

    /**
     * Caps the next interval trigger wait to <=80ms (used when user solos a slow interval track).
     */
    void nudgeTriggerSoon() {
        nudgeSoon_.store(true, std::memory_order_release);
    }

    bool hasActiveVoices() const {
        for (const auto& v : voices_) {
            if (v.active && v.clip) return true;
        }
        return false;
    }

    void render(float* outL, float* outR, int numFrames) {
        if (numFrames <= 0) return;
        if (paramsDirty_.exchange(false, std::memory_order_acquire)) {
            applyPendingParams(false);
        }
        if (nudgeSoon_.exchange(false, std::memory_order_acquire) &&
            active_ && !effectiveMuted_ && !hasActiveVoices()) {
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

        const bool silentSkip =
                (maxGain <= 1e-6f && !activeRamp_.isRamping() && !muteRamp_.isRamping());
        if (!active_ && silentSkip) {
            // Once disabled and fully faded out, retire ringing voices cleanly.
            for (auto& v : voices_) {
                if (v.active) {
                    v.active = false;
                    v.clip.reset();
                }
            }
            return;
        }

        const bool bypassPitch = nativePitch_.load(std::memory_order_relaxed);

        // Sample-accurate post-finish interval scheduler:
        // The random trigger interval starts counting ONLY after the LAST active voice finishes.
        int pos = 0;
        while (pos < numFrames) {
            int64_t maxRemainingVoiceFrames = 0;
            bool anyActive = false;
            for (auto& v : voices_) {
                if (!v.active || !v.clip) continue;
                const double endLimit = static_cast<double>(v.clip->frameCount + 2);
                if (v.readPos >= endLimit) {
                    v.active = false;
                    v.clip.reset();
                    continue;
                }
                const double clipRatio =
                        static_cast<double>(v.clip->sampleRateHz) / static_cast<double>(sampleRate_);
                const double step = (bypassPitch ? 1.0 : static_cast<double>(v.pitchRate)) * clipRatio;
                v.stepPerOutFrame = step;
                const int64_t rem = (step > 1e-9)
                        ? std::max<int64_t>(1, static_cast<int64_t>(std::ceil((endLimit - v.readPos) / step)))
                        : 1;
                if (rem > maxRemainingVoiceFrames) {
                    maxRemainingVoiceFrames = rem;
                }
                anyActive = true;
            }

            if (anyActive) {
                const int segEnd = static_cast<int>(std::min<int64_t>(
                        static_cast<int64_t>(numFrames),
                        static_cast<int64_t>(pos) + maxRemainingVoiceFrames));
                if (silentSkip) {
                    // Track is active but muted (e.g. Solo): advance silently so unmute never replays stale triggers.
                    const int segFrames = segEnd - pos;
                    for (auto& v : voices_) {
                        if (!v.active || !v.clip) continue;
                        v.readPos += v.stepPerOutFrame * static_cast<double>(segFrames);
                        if (v.readPos >= static_cast<double>(v.clip->frameCount + 2)) {
                            v.active = false;
                            v.clip.reset();
                        }
                    }
                } else {
                    for (auto& v : voices_) {
                        if (!v.active || !v.clip) continue;
                        const double endLimit = static_cast<double>(v.clip->frameCount + 2);
                        const float vGain = v.voiceGain;
                        const double step = v.stepPerOutFrame;
                        const StereoPanMatrix panMat = v.panMatrix;
                        const PcmClip& clip = *v.clip;

                        for (int i = pos; i < segEnd; ++i) {
                            if (v.readPos >= endLimit) {
                                v.active = false;
                                v.clip.reset();
                                break;
                            }
                            float rawL = 0.0f, rawR = 0.0f;
                            clip.sampleCubicHermite(v.readPos, false, rawL, rawR);

                            float panL = 0.0f, panR = 0.0f;
                            panMat.apply(rawL, rawR, panL, panR);

                            const float g = gainScratch_[static_cast<size_t>(i)] * vGain;
                            outL[i] += panL * g;
                            outR[i] += panR * g;
                            v.readPos += step;
                            if (v.readPos >= endLimit) {
                                v.active = false;
                                v.clip.reset();
                                break;
                            }
                        }
                    }
                }
                pos = segEnd;

                // All voices from the last trigger have finished -> start interval countdown from this exact sample.
                if (!hasActiveVoices()) {
                    remainingFrames_ = nextIntervalFrames();
                }
            } else {
                if (!active_ || effectiveMuted_ || clips_.empty()) {
                    break;
                }
                const int64_t wait = std::max<int64_t>(0, remainingFrames_);
                if (static_cast<int64_t>(pos) + wait >= static_cast<int64_t>(numFrames)) {
                    remainingFrames_ = wait - static_cast<int64_t>(numFrames - pos);
                    break;
                }
                pos += static_cast<int>(wait);
                remainingFrames_ = 0;
                spawnVoices(0);
                if (!hasActiveVoices()) {
                    remainingFrames_ = nextIntervalFrames();
                    break;
                }
            }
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
    float lastEffectivePitchRate() const { return lastEffectivePitchRate_; }
    float lastSampledPan() const { return lastSampledPan_; }
    int lastSpawnedCount() const { return lastSpawnedCount_; }
    size_t lastSampledClipIndex() const { return lastSampledClipIndex_; }

private:
    struct Voice {
        bool active = false;
        std::shared_ptr<const PcmClip> clip;
        double readPos = 0.0;
        float pitchRate = 1.0f;
        double stepPerOutFrame = 1.0;
        float pan = 0.0f;
        StereoPanMatrix panMatrix{};
        float voiceGain = 1.0f;
        int startOffset = 0;
        uint64_t birthOrder = 0;
    };

    std::string id_;
    std::string soundSetId_;
    std::vector<std::shared_ptr<const PcmClip>> clips_;
    TrueRandomEngine rng_;
    AntiRepeatSelector clipSelector_;
    std::atomic<int> randomMode_{static_cast<int>(RandomMode::ReduceRepeat)};
    std::atomic<bool> nativePitch_{false};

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
    std::atomic<bool> pendingOverlayEnabled_{false};
    std::atomic<int> pendingOverlayMin_{2};
    std::atomic<int> pendingOverlayMax_{3};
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
    bool overlayEnabled_ = false;
    int overlayMin_ = 2;
    int overlayMax_ = 3;
    bool active_ = true;
    bool effectiveMuted_ = false;
    bool timerInitialized_ = false;

    int64_t remainingFrames_ = 0;
    uint64_t birthCounter_ = 0;

    float lastSampledIntervalSec_ = 0.0f;
    float lastSampledPitch_ = 1.0f;
    float lastEffectivePitchRate_ = 1.0f;
    float lastSampledPan_ = 0.0f;
    int lastSpawnedCount_ = 0;
    size_t lastSampledClipIndex_ = 0;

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
        const bool desiredOverlay = pendingOverlayEnabled_.load(std::memory_order_relaxed);
        const int rawOvMin = pendingOverlayMin_.load(std::memory_order_relaxed);
        const int rawOvMax = pendingOverlayMax_.load(std::memory_order_relaxed);
        const bool desiredActive = pendingActive_.load(std::memory_order_relaxed);
        const bool desiredMuted = pendingEffectiveMuted_.load(std::memory_order_relaxed);
        paramsDirty_.store(false, std::memory_order_relaxed);

        const bool becameOverlayEnabled = !overlayEnabled_ && desiredOverlay;
        volume_ = targetVol;
        pitchMult_ = std::clamp(targetPitchMult, 0.25f, 4.0f);
        intervalMinSec_ = std::min(rawIntA, rawIntB);
        intervalMaxSec_ = std::max(rawIntA, rawIntB);
        pitchMin_ = std::min(rawPitchA, rawPitchB);
        pitchMax_ = std::max(rawPitchA, rawPitchB);
        panMin_ = std::min(rawPanA, rawPanB);
        panMax_ = std::max(rawPanA, rawPanB);
        overlayEnabled_ = desiredOverlay;
        overlayMin_ = std::clamp(std::min(rawOvMin, rawOvMax), 1, static_cast<int>(kMaxOverlayCount));
        overlayMax_ = std::clamp(std::max(rawOvMin, rawOvMax), overlayMin_, static_cast<int>(kMaxOverlayCount));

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
        } else if (becameOverlayEnabled && active_ && !effectiveMuted_) {
            const int64_t cap = std::max<int64_t>(1, static_cast<int64_t>(0.25f * sampleRate_));
            remainingFrames_ = std::min<int64_t>(std::max<int64_t>(0, remainingFrames_), cap);
        }
        // Keep idle countdown bounded when user shortens interval range live.
        if (timerInitialized_ && !hasActiveVoices()) {
            const int64_t maxFrames = std::max<int64_t>(
                    1, static_cast<int64_t>(std::llround(static_cast<double>(intervalMaxSec_) * sampleRate_)));
            if (remainingFrames_ > maxFrames) {
                remainingFrames_ = maxFrames;
            }
        }
        if (lastSampledIntervalSec_ > 0.0f) {
            lastSampledIntervalSec_ = std::clamp(lastSampledIntervalSec_, intervalMinSec_, intervalMaxSec_);
        }
    }

    int64_t nextIntervalFrames() {
        lastSampledIntervalSec_ = rng_.nextFloat(intervalMinSec_, intervalMaxSec_);
        return std::max<int64_t>(1, static_cast<int64_t>(std::llround(
                static_cast<double>(lastSampledIntervalSec_) * sampleRate_)));
    }

    size_t acquireVoiceSlot() {
        uint64_t oldestOrder = UINT64_MAX;
        size_t oldestSlot = 0;
        for (size_t i = 0; i < kMaxPolyphony; ++i) {
            if (!voices_[i].active) {
                return i;
            }
            if (voices_[i].birthOrder < oldestOrder) {
                oldestOrder = voices_[i].birthOrder;
                oldestSlot = i;
            }
        }
        return oldestSlot;
    }

    void spawnVoices(int startOffset) {
        if (clips_.empty()) return;

        // Default is single-random (1 material per trigger); when overlay is enabled, draw k in [min, max].
        size_t desiredCount = 1;
        if (overlayEnabled_) {
            desiredCount = static_cast<size_t>(rng_.nextIntInclusive(overlayMin_, overlayMax_));
        }

        std::array<size_t, kMaxOverlayCount> picked{};
        const RandomMode mode = randomModeFromInt(randomMode_.load(std::memory_order_relaxed));
        const size_t actualCount = clipSelector_.draw(
                desiredCount, mode, rng_, picked.data(), kMaxOverlayCount);
        if (actualCount == 0) return;

        lastSpawnedCount_ = static_cast<int>(actualCount);
        const float burstGain = (actualCount > 1)
                ? (1.0f / std::sqrt(static_cast<float>(actualCount)))
                : 1.0f;

        for (size_t k = 0; k < actualCount; ++k) {
            const size_t clipIdx = picked[k];
            const auto& clip = clips_[clipIdx];
            if (!clip || clip->frameCount <= 0) continue;

            const size_t slot = acquireVoiceSlot();
            const float sampledPitch = rng_.nextFloat(pitchMin_, pitchMax_);
            const float configuredRate = std::clamp(sampledPitch * pitchMult_, 0.25f, 4.0f);
            const bool bypassPitch = nativePitch_.load(std::memory_order_relaxed);
            const float effectiveRate = bypassPitch ? 1.0f : configuredRate;
            const float pan = rng_.nextFloat(panMin_, panMax_);

            lastSampledPitch_ = sampledPitch;
            lastEffectivePitchRate_ = effectiveRate;
            lastSampledPan_ = pan;
            lastSampledClipIndex_ = clipIdx;

            Voice& v = voices_[slot];
            v.active = true;
            v.clip = clip;
            v.readPos = 0.0;
            v.pitchRate = configuredRate;
            v.stepPerOutFrame = static_cast<double>(effectiveRate) *
                    (static_cast<double>(clip->sampleRateHz) / static_cast<double>(sampleRate_));
            v.pan = pan;
            v.panMatrix = computeStereoPanMatrix(clip->channels, pan);
            v.voiceGain = burstGain;
            v.startOffset = startOffset;
            v.birthOrder = ++birthCounter_;
        }
    }
};

/**
 * Seamless looping background sound source with unified spatial pan range, organic pitch bounds,
 * single-random default playback, and optional multi-material simultaneous overlay playback
 * with configurable random count range [overlayMin, overlayMax].
 */
class LoopingSourceNode {
public:
    static constexpr size_t kMaxLoopLayers = 8;
    static constexpr size_t kMaxLoopVoices = 16;

    LoopingSourceNode(
            std::string nodeId,
            std::string soundSetId,
            std::vector<std::shared_ptr<const PcmClip>> clips,
            uint64_t rngSeed = 0)
            : id_(std::move(nodeId)),
              soundSetId_(std::move(soundSetId)),
              clips_(std::move(clips)),
              rng_(rngSeed) {
        clipSelector_.reset(clips_.size());
        if (!clips_.empty()) {
            size_t firstIdx = 0;
            if (clipSelector_.draw(1, RandomMode::ReduceRepeat, rng_, &firstIdx, 1) == 1) {
                LoopVoice& v = voices_[0];
                v.active = true;
                v.fadingOut = false;
                v.clip = clips_[firstIdx];
                v.clipIndex = firstIdx;
                v.readPos = 0.0;
                v.pitchFactor = 1.0f;
                v.pan = 0.0f;
                v.fadeRamp.reset(1.0f);
                lastSampledClipIndex_ = firstIdx;
                currentOverlayCount_ = 1;
            }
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
        gainScratch_.reserve(8192);
        basePitchScratch_.reserve(8192);
        for (auto& v : voices_) {
            v.pitchFactorSmoother.configure(0.18f, sampleRate_);
            v.panSmoother.configure(0.35f, sampleRate_);
            if (!wasPrepared) {
                v.pitchFactorSmoother.reset(v.pitchFactor);
                v.panSmoother.reset(v.pan);
            }
        }
        applyPendingParams(!wasPrepared);
        if (!driftTimerInit_) {
            driftRemainingFrames_ = nextDriftFrames();
            driftTimerInit_ = true;
        }
    }

    void setRandomMode(RandomMode mode) {
        randomMode_.store(static_cast<int>(mode), std::memory_order_relaxed);
    }

    RandomMode randomMode() const {
        return randomModeFromInt(randomMode_.load(std::memory_order_relaxed));
    }

    void setNativePitch(bool enabled) {
        pendingNativePitch_.store(enabled, std::memory_order_relaxed);
        paramsDirty_.store(true, std::memory_order_release);
    }

    bool nativePitch() const {
        return pendingNativePitch_.load(std::memory_order_relaxed);
    }

    void setParameters(float volume, float pitch, bool active, bool effectiveMuted) {
        setParameters(volume, pitch, 4.0f, 6.0f, 1.0f, 1.0f, 0.0f, 0.0f, active, effectiveMuted, false, 2, 3);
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
            bool effectiveMuted,
            bool overlayEnabled = false,
            int overlayMin = 2,
            int overlayMax = 3) {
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
        const int clampedLo = std::clamp(std::min(overlayMin, overlayMax), 1, static_cast<int>(kMaxLoopLayers));
        const int clampedHi = std::clamp(std::max(overlayMin, overlayMax), clampedLo, static_cast<int>(kMaxLoopLayers));
        pendingOverlayEnabled_.store(overlayEnabled, std::memory_order_relaxed);
        pendingOverlayMin_.store(clampedLo, std::memory_order_relaxed);
        pendingOverlayMax_.store(clampedHi, std::memory_order_relaxed);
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
        clipSelector_.reset(clips_.size());

        if (clips_.empty()) {
            for (auto& v : voices_) {
                v.active = false;
                v.fadingOut = false;
                v.clip.reset();
                v.readPos = 0.0;
            }
            currentOverlayCount_ = 0;
            return;
        }

        // Preserve any currently playing non-fading voices whose clip is still in the new pool.
        size_t keptCount = 0;
        for (auto& v : voices_) {
            if (!v.active || v.fadingOut || !v.clip) {
                v.active = false;
                v.fadingOut = false;
                v.clip.reset();
                continue;
            }
            bool found = false;
            for (size_t i = 0; i < clips_.size(); ++i) {
                if (clips_[i].get() == v.clip.get()) {
                    v.clipIndex = i;
                    found = true;
                    ++keptCount;
                    break;
                }
            }
            if (!found) {
                v.active = false;
                v.fadingOut = false;
                v.clip.reset();
            }
        }

        const size_t desiredMin = overlayEnabled_
                ? std::min<size_t>(static_cast<size_t>(overlayMin_), std::min(clips_.size(), kMaxLoopLayers))
                : 1;
        const size_t desiredMax = overlayEnabled_
                ? std::min<size_t>(static_cast<size_t>(overlayMax_), std::min(clips_.size(), kMaxLoopLayers))
                : 1;

        if (keptCount >= desiredMin && keptCount <= desiredMax) {
            currentOverlayCount_ = static_cast<int>(keptCount);
            const float norm = (keptCount > 1) ? (1.0f / std::sqrt(static_cast<float>(keptCount))) : 1.0f;
            if (prepared_) {
                overlayGainSmoother_.setTarget(norm);
            } else {
                overlayGainSmoother_.reset(norm);
            }
            return;
        }

        // Otherwise select fresh true-random clip(s) for the current mode.
        if (keptCount == 0 && prepared_ && active_) {
            activeRamp_.reset(0.0f);
            activeRamp_.rampTo(1.0f, 0.03f, sampleRate_);
        }
        rebalanceOverlayVoices(/*immediateReset=*/!prepared_, /*crossfadeSec=*/0.05f);
    }

    void render(float* outL, float* outR, int numFrames) {
        if (numFrames <= 0) return;
        if (paramsDirty_.exchange(false, std::memory_order_acquire)) {
            applyPendingParams(false);
        }
        if (clips_.empty()) return;

        // Idle power-saving skip when faded completely to 0.
        if ((!active_ || effectiveMuted_) &&
            !activeRamp_.isRamping() && !muteRamp_.isRamping() &&
            activeRamp_.current() * muteRamp_.current() <= 1e-6f) {
            return;
        }

        // Advance organic drift / material crossfade & overlay rebalance timer
        if (active_ && !effectiveMuted_) {
            driftRemainingFrames_ -= numFrames;
            if (driftRemainingFrames_ <= 0) {
                sampleNextDriftState();
                driftRemainingFrames_ = nextDriftFrames();
            }
        }

        gainScratch_.resize(static_cast<size_t>(numFrames));
        basePitchScratch_.resize(static_cast<size_t>(numFrames));
        for (int i = 0; i < numFrames; ++i) {
            gainScratch_[static_cast<size_t>(i)] =
                    volumeSmoother_.next() * activeRamp_.next() * muteRamp_.next() * overlayGainSmoother_.next();
            basePitchScratch_[static_cast<size_t>(i)] = pitchSmoother_.next();
        }

        for (auto& v : voices_) {
            if (!v.active || !v.clip || v.clip->frameCount <= 0) continue;

            const double rateRatio =
                    static_cast<double>(v.clip->sampleRateHz) / static_cast<double>(sampleRate_);
            const double totalFrames = static_cast<double>(v.clip->frameCount);
            const int srcChannels = v.clip->channels;
            const PcmClip& clip = *v.clip;

            // Fast block-level pan matrix when pan smoother has settled (eliminates cos/sin per sample).
            const bool panSettled = v.panSmoother.isSettled(1e-4f);
            const float settledPan = panSettled ? v.panSmoother.current() : 0.0f;
            const bool settledPanActive = panSettled && (std::abs(settledPan) > 1e-4f);
            const StereoPanMatrix settledPanMat = settledPanActive
                    ? computeStereoPanMatrix(srcChannels, settledPan)
                    : StereoPanMatrix{};

            for (int i = 0; i < numFrames; ++i) {
                const float voiceFade = v.fadeRamp.next();
                if (v.fadingOut && !v.fadeRamp.isRamping() && voiceFade <= 1e-5f) {
                    v.active = false;
                    v.fadingOut = false;
                    v.clip.reset();
                    break;
                }

                const float gain = gainScratch_[static_cast<size_t>(i)] * voiceFade;
                const float rate = std::clamp(
                        basePitchScratch_[static_cast<size_t>(i)] * v.pitchFactorSmoother.next(),
                        0.25f,
                        4.0f);

                float l = 0.0f, r = 0.0f;
                clip.sampleCubicHermite(v.readPos, true, l, r);

                if (panSettled) {
                    if (settledPanActive) {
                        float panL = 0.0f, panR = 0.0f;
                        settledPanMat.apply(l, r, panL, panR);
                        outL[i] += panL * gain;
                        outR[i] += panR * gain;
                    } else {
                        outL[i] += l * gain;
                        outR[i] += r * gain;
                    }
                } else {
                    const float pan = v.panSmoother.next();
                    if (std::abs(pan) > 1e-4f) {
                        float panL = 0.0f, panR = 0.0f;
                        applyStereoPan(l, r, srcChannels, pan, panL, panR);
                        outL[i] += panL * gain;
                        outR[i] += panR * gain;
                    } else {
                        outL[i] += l * gain;
                        outR[i] += r * gain;
                    }
                }

                v.readPos += static_cast<double>(rate) * rateRatio;
                while (v.readPos >= totalFrames) {
                    v.readPos -= totalFrames;
                }
            }
        }
    }

    const std::string& id() const { return id_; }
    const std::string& soundSetId() const { return soundSetId_; }

    double readPos() const {
        for (const auto& v : voices_) {
            if (v.active && !v.fadingOut) return v.readPos;
        }
        return 0.0;
    }

    float currentPan() const {
        for (const auto& v : voices_) {
            if (v.active && !v.fadingOut) return v.panSmoother.current();
        }
        return 0.0f;
    }

    int activeVoiceCount() const {
        int count = 0;
        for (const auto& v : voices_) {
            if (v.active && v.clip && v.clip->frameCount > 0) {
                ++count;
            }
        }
        return count;
    }

    int nonFadingVoiceCount() const {
        int count = 0;
        for (const auto& v : voices_) {
            if (v.active && !v.fadingOut && v.clip && v.clip->frameCount > 0) {
                ++count;
            }
        }
        return count;
    }

    int currentOverlayCount() const { return currentOverlayCount_; }
    size_t lastSampledClipIndex() const { return lastSampledClipIndex_; }

    bool isAudible() const {
        return activeVoiceCount() > 0 &&
               ((active_ && !effectiveMuted_) || activeRamp_.isRamping() || muteRamp_.isRamping() ||
                activeRamp_.current() * muteRamp_.current() > 1e-6f);
    }

private:
    struct LoopVoice {
        bool active = false;
        bool fadingOut = false;
        std::shared_ptr<const PcmClip> clip;
        size_t clipIndex = 0;
        double readPos = 0.0;
        float pitchFactor = 1.0f;
        float pan = 0.0f;
        ExpSmoother pitchFactorSmoother;
        ExpSmoother panSmoother;
        LinearRamp fadeRamp;
    };

    std::string id_;
    std::string soundSetId_;
    std::vector<std::shared_ptr<const PcmClip>> clips_;
    TrueRandomEngine rng_;
    AntiRepeatSelector clipSelector_;
    std::atomic<int> randomMode_{static_cast<int>(RandomMode::ReduceRepeat)};
    std::array<LoopVoice, kMaxLoopVoices> voices_{};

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
    std::atomic<bool> pendingOverlayEnabled_{false};
    std::atomic<int> pendingOverlayMin_{2};
    std::atomic<int> pendingOverlayMax_{3};
    std::atomic<bool> pendingActive_{true};
    std::atomic<bool> pendingEffectiveMuted_{false};
    std::atomic<bool> pendingNativePitch_{false};
    std::atomic<bool> paramsDirty_{false};

    float volume_ = 1.0f;
    float pitch_ = 1.0f;
    float intervalMinSec_ = 4.0f;
    float intervalMaxSec_ = 6.0f;
    float pitchMin_ = 1.0f;
    float pitchMax_ = 1.0f;
    float panMin_ = 0.0f;
    float panMax_ = 0.0f;
    bool overlayEnabled_ = false;
    int overlayMin_ = 2;
    int overlayMax_ = 3;
    bool active_ = true;
    bool effectiveMuted_ = false;
    bool nativePitch_ = false;
    bool driftTimerInit_ = false;
    int64_t driftRemainingFrames_ = 0;

    int currentOverlayCount_ = 0;
    size_t lastSampledClipIndex_ = 0;

    ExpSmoother volumeSmoother_;
    ExpSmoother pitchSmoother_;
    ExpSmoother overlayGainSmoother_;
    LinearRamp activeRamp_;
    LinearRamp muteRamp_;
    std::vector<float> gainScratch_;
    std::vector<float> basePitchScratch_;

    int64_t nextDriftFrames() {
        const float sec = rng_.nextFloat(intervalMinSec_, intervalMaxSec_);
        return std::max<int64_t>(256, static_cast<int64_t>(std::llround(
                static_cast<double>(sec) * sampleRate_)));
    }

    size_t acquireLoopVoiceSlot() {
        for (size_t i = 0; i < kMaxLoopVoices; ++i) {
            if (!voices_[i].active) return i;
        }
        // Prefer stealing the quietest fading-out voice before touching any active voice.
        size_t quietestSlot = 0;
        float quietestLevel = 2.0f;
        for (size_t i = 0; i < kMaxLoopVoices; ++i) {
            if (voices_[i].fadingOut && voices_[i].fadeRamp.current() < quietestLevel) {
                quietestLevel = voices_[i].fadeRamp.current();
                quietestSlot = i;
            }
        }
        return quietestSlot;
    }

    float sampleVoicePitchFactor() {
        if (pitchMax_ > pitchMin_ + 1e-4f) {
            return rng_.nextFloat(pitchMin_, pitchMax_);
        }
        return pitchMin_;
    }

    float sampleVoicePan() {
        if (panMax_ > panMin_ + 1e-4f) {
            return rng_.nextFloat(panMin_, panMax_);
        }
        return panMin_;
    }

    void rebalanceOverlayVoices(bool immediateReset, float crossfadeSec) {
        if (clips_.empty()) return;

        size_t desiredCount = 1;
        if (overlayEnabled_) {
            desiredCount = static_cast<size_t>(rng_.nextIntInclusive(overlayMin_, overlayMax_));
        }

        std::array<size_t, kMaxLoopLayers> targetIndices{};
        const RandomMode mode = randomModeFromInt(randomMode_.load(std::memory_order_relaxed));
        const size_t actualCount = clipSelector_.draw(
                desiredCount, mode, rng_, targetIndices.data(), kMaxLoopLayers);
        if (actualCount == 0) return;

        currentOverlayCount_ = static_cast<int>(actualCount);
        lastSampledClipIndex_ = targetIndices[actualCount - 1];

        std::array<bool, kMaxLoopLayers> matched{};
        for (auto& v : voices_) {
            if (!v.active || v.fadingOut || !v.clip) continue;
            bool keep = false;
            for (size_t t = 0; t < actualCount; ++t) {
                if (!matched[t] && clips_[targetIndices[t]].get() == v.clip.get()) {
                    matched[t] = true;
                    v.clipIndex = targetIndices[t];
                    v.pitchFactor = sampleVoicePitchFactor();
                    const float effVoicePitch = nativePitch_ ? 1.0f : v.pitchFactor;
                    v.pan = sampleVoicePan();
                    if (immediateReset) {
                        v.pitchFactorSmoother.reset(effVoicePitch);
                        v.panSmoother.reset(v.pan);
                        v.fadeRamp.reset(1.0f);
                    } else {
                        v.pitchFactorSmoother.setTarget(effVoicePitch);
                        v.panSmoother.setTarget(v.pan);
                    }
                    keep = true;
                    break;
                }
            }
            if (!keep) {
                if (immediateReset) {
                    v.active = false;
                    v.fadingOut = false;
                    v.clip.reset();
                } else {
                    v.fadingOut = true;
                    v.fadeRamp.rampTo(0.0f, crossfadeSec, sampleRate_);
                }
            }
        }

        for (size_t t = 0; t < actualCount; ++t) {
            if (matched[t]) continue;
            const size_t clipIdx = targetIndices[t];
            const auto& clip = clips_[clipIdx];
            if (!clip || clip->frameCount <= 0) continue;

            const size_t slot = acquireLoopVoiceSlot();
            LoopVoice& v = voices_[slot];
            v.active = true;
            v.fadingOut = false;
            v.clip = clip;
            v.clipIndex = clipIdx;
            // Randomize starting loop phase for secondary overlaid layers to avoid phase-locked bursts.
            v.readPos = (actualCount > 1 && t > 0 && clip->frameCount > 1)
                    ? (static_cast<double>(rng_.nextUnitFloat()) * static_cast<double>(clip->frameCount))
                    : 0.0;
            v.pitchFactor = sampleVoicePitchFactor();
            const float effVoicePitch = nativePitch_ ? 1.0f : v.pitchFactor;
            v.pan = sampleVoicePan();
            v.pitchFactorSmoother.configure(0.18f, sampleRate_);
            v.panSmoother.configure(0.35f, sampleRate_);
            v.pitchFactorSmoother.reset(effVoicePitch);
            v.panSmoother.reset(v.pan);
            if (immediateReset) {
                v.fadeRamp.reset(1.0f);
            } else {
                v.fadeRamp.reset(0.0f);
                v.fadeRamp.rampTo(1.0f, crossfadeSec, sampleRate_);
            }
        }

        const float normGain = (actualCount > 1)
                ? (1.0f / std::sqrt(static_cast<float>(actualCount)))
                : 1.0f;
        if (immediateReset) {
            overlayGainSmoother_.reset(normGain);
        } else {
            overlayGainSmoother_.setTarget(normGain);
        }
    }

    void sampleNextDriftState() {
        if (clips_.size() > 1) {
            rebalanceOverlayVoices(/*immediateReset=*/false, /*crossfadeSec=*/0.25f);
            return;
        }
        // Single-clip folder: only drift pitch & pan organically without restarting loop phase.
        for (auto& v : voices_) {
            if (!v.active || v.fadingOut) continue;
            v.pitchFactor = sampleVoicePitchFactor();
            v.pan = sampleVoicePan();
            v.pitchFactorSmoother.setTarget(nativePitch_ ? 1.0f : v.pitchFactor);
            v.panSmoother.setTarget(v.pan);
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
        const bool desiredOverlay = pendingOverlayEnabled_.load(std::memory_order_relaxed);
        const int rawOvMin = pendingOverlayMin_.load(std::memory_order_relaxed);
        const int rawOvMax = pendingOverlayMax_.load(std::memory_order_relaxed);
        const bool desiredActive = pendingActive_.load(std::memory_order_relaxed);
        const bool desiredMuted = pendingEffectiveMuted_.load(std::memory_order_relaxed);
        const bool desiredNativePitch = pendingNativePitch_.load(std::memory_order_relaxed);
        paramsDirty_.store(false, std::memory_order_relaxed);

        const int nextOvMin = std::clamp(std::min(rawOvMin, rawOvMax), 1, static_cast<int>(kMaxLoopLayers));
        const int nextOvMax = std::clamp(std::max(rawOvMin, rawOvMax), nextOvMin, static_cast<int>(kMaxLoopLayers));
        const bool overlayConfigChanged =
                (desiredOverlay != overlayEnabled_) ||
                (desiredOverlay && (nextOvMin != overlayMin_ || nextOvMax != overlayMax_));

        volume_ = targetVol;
        pitch_ = targetPitch;
        intervalMinSec_ = std::min(rawIntA, rawIntB);
        intervalMaxSec_ = std::max(rawIntA, rawIntB);
        pitchMin_ = std::min(rawPitchA, rawPitchB);
        pitchMax_ = std::max(rawPitchA, rawPitchB);
        panMin_ = std::min(rawPanA, rawPanB);
        panMax_ = std::max(rawPanA, rawPanB);
        overlayEnabled_ = desiredOverlay;
        overlayMin_ = nextOvMin;
        overlayMax_ = nextOvMax;
        nativePitch_ = desiredNativePitch;

        const float effBasePitch = nativePitch_ ? 1.0f : pitch_;

        volumeSmoother_.configure(0.05f, sampleRate_);
        pitchSmoother_.configure(0.18f, sampleRate_);
        overlayGainSmoother_.configure(0.08f, sampleRate_);

        if (isInitialReset) {
            active_ = desiredActive;
            effectiveMuted_ = desiredMuted;
            volumeSmoother_.reset(volume_);
            pitchSmoother_.reset(effBasePitch);
            activeRamp_.reset(active_ ? 1.0f : 0.0f);
            muteRamp_.reset(effectiveMuted_ ? 0.0f : 1.0f);

            const float midPitch = 0.5f * (pitchMin_ + pitchMax_);
            const float effMidPitch = nativePitch_ ? 1.0f : midPitch;
            const float midPan = 0.5f * (panMin_ + panMax_);
            for (auto& v : voices_) {
                if (!v.active) continue;
                v.pitchFactor = midPitch;
                v.pan = midPan;
                v.pitchFactorSmoother.configure(0.18f, sampleRate_);
                v.panSmoother.configure(0.35f, sampleRate_);
                v.pitchFactorSmoother.reset(effMidPitch);
                v.panSmoother.reset(midPan);
            }
            if (overlayEnabled_ && clips_.size() > 1) {
                rebalanceOverlayVoices(/*immediateReset=*/true, /*crossfadeSec=*/0.25f);
            } else {
                const int activeCnt = std::max(1, nonFadingVoiceCount());
                overlayGainSmoother_.reset(activeCnt > 1 ? 1.0f / std::sqrt(static_cast<float>(activeCnt)) : 1.0f);
            }
            return;
        }

        volumeSmoother_.setTarget(volume_);
        pitchSmoother_.setTarget(effBasePitch);
        for (auto& v : voices_) {
            if (!v.active) continue;
            if (!v.fadingOut) {
                v.pitchFactor = std::clamp(v.pitchFactor, pitchMin_, pitchMax_);
                v.pan = std::clamp(v.pan, panMin_, panMax_);
                v.panSmoother.setTarget(v.pan);
            }
            v.pitchFactorSmoother.setTarget(nativePitch_ ? 1.0f : v.pitchFactor);
        }

        if (desiredActive != active_) {
            active_ = desiredActive;
            activeRamp_.rampTo(active_ ? 1.0f : 0.0f, 0.5f, sampleRate_);
        }
        if (desiredMuted != effectiveMuted_) {
            effectiveMuted_ = desiredMuted;
            muteRamp_.rampTo(effectiveMuted_ ? 0.0f : 1.0f, 0.05f, sampleRate_);
        }
        if (overlayConfigChanged && clips_.size() > 1) {
            rebalanceOverlayVoices(/*immediateReset=*/false, /*crossfadeSec=*/0.25f);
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

    void setRandomMode(RandomMode mode) {
        for (auto& src : intervalSources_) src->setRandomMode(mode);
        for (auto& src : loopingSources_) src->setRandomMode(mode);
    }

    void setNativePitch(bool enabled) {
        for (auto& src : intervalSources_) src->setNativePitch(enabled);
        for (auto& src : loopingSources_) src->setNativePitch(enabled);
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

        // Thermal/CPU optimization: completely skip rendering muted soundscapes once faded out.
        if (!isAudible()) {
            return;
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
