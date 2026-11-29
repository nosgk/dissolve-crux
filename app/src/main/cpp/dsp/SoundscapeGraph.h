#pragma once

#include "Filters.h"
#include "Panner.h"
#include "PcmClip.h"
#include "Smoother.h"

#include <algorithm>
#include <array>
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

    void prepare(float sampleRate) {
        sampleRate_ = sampleRate;
        volumeSmoother_.configure(0.05f, sampleRate);
        volumeSmoother_.reset(volume_);
        activeRamp_.reset(active_ ? 1.0f : 0.0f);
        muteRamp_.reset(effectiveMuted_ ? 0.0f : 1.0f);
        gainScratch_.reserve(8192);
        if (!timerInitialized_) {
            resetCountdown();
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
            bool effectiveMuted) {
        volume_ = std::clamp(volume, 0.0f, 1.0f);
        volumeSmoother_.setTarget(volume_);

        intervalMinSec_ = std::clamp(std::min(intervalMinSec, intervalMaxSec), 0.1f, 600.0f);
        intervalMaxSec_ = std::clamp(std::max(intervalMinSec, intervalMaxSec), 0.1f, 600.0f);
        pitchMin_ = std::clamp(std::min(pitchMin, pitchMax), 0.25f, 4.0f);
        pitchMax_ = std::clamp(std::max(pitchMin, pitchMax), 0.25f, 4.0f);
        panMin_ = std::clamp(std::min(panMin, panMax), -1.0f, 1.0f);
        panMax_ = std::clamp(std::max(panMin, panMax), -1.0f, 1.0f);

        if (active != active_) {
            active_ = active;
            activeRamp_.rampTo(active ? 1.0f : 0.0f, 0.5f, sampleRate_);
            if (active && remainingFrames_ <= 0) {
                resetCountdown();
            }
        }
        if (effectiveMuted != effectiveMuted_) {
            effectiveMuted_ = effectiveMuted;
            muteRamp_.rampTo(effectiveMuted ? 0.0f : 1.0f, 0.05f, sampleRate_);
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

    void render(float* outL, float* outR, int numFrames) {
        if (numFrames <= 0) return;

        // Precompute per-frame combined gain once (not per voice).
        gainScratch_.resize(static_cast<size_t>(numFrames));
        float maxGain = 0.0f;
        for (int i = 0; i < numFrames; ++i) {
            const float g = volumeSmoother_.next() * activeRamp_.next() * muteRamp_.next();
            gainScratch_[static_cast<size_t>(i)] = g;
            if (g > maxGain) maxGain = g;
        }

        // Handle sample-accurate trigger scheduling across the block.
        if (active_ && !clips_.empty()) {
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
            // Advance/retire voices quietly even if muted so unmute never replays stale triggers.
            for (auto& v : voices_) {
                if (!v.active || !v.clip) continue;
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
    float volume_ = 1.0f;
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
        const float rate = pitchDist(rng_);
        const float pan = panDist(rng_);

        lastSampledPitch_ = rate;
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
 * Seamless looping background sound source using native Ogg loop boundaries.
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
              clips_(std::move(clips)) {
        if (!clips_.empty()) {
            std::mt19937_64 rng(rngSeed == 0 ? std::random_device{}() : rngSeed);
            std::uniform_int_distribution<size_t> dist(0, clips_.size() - 1);
            activeClip_ = clips_[dist(rng)];
        }
    }

    void prepare(float sampleRate) {
        sampleRate_ = sampleRate;
        volumeSmoother_.configure(0.05f, sampleRate);
        volumeSmoother_.reset(volume_);
        pitchSmoother_.configure(0.05f, sampleRate);
        pitchSmoother_.reset(pitch_);
        activeRamp_.reset(active_ ? 1.0f : 0.0f);
        muteRamp_.reset(effectiveMuted_ ? 0.0f : 1.0f);
    }

    void setParameters(float volume, float pitch, bool active, bool effectiveMuted) {
        volume_ = std::clamp(volume, 0.0f, 1.0f);
        volumeSmoother_.setTarget(volume_);
        pitch_ = std::clamp(pitch, 0.25f, 4.0f);
        pitchSmoother_.setTarget(pitch_);

        if (active != active_) {
            active_ = active;
            activeRamp_.rampTo(active ? 1.0f : 0.0f, 0.5f, sampleRate_);
        }
        if (effectiveMuted != effectiveMuted_) {
            effectiveMuted_ = effectiveMuted;
            muteRamp_.rampTo(effectiveMuted ? 0.0f : 1.0f, 0.05f, sampleRate_);
        }
    }

    void render(float* outL, float* outR, int numFrames) {
        if (numFrames <= 0 || !activeClip_ || activeClip_->frameCount <= 0) return;

        // Idle power-saving skip when faded completely to 0.
        if ((!active_ || effectiveMuted_) &&
            !activeRamp_.isRamping() && !muteRamp_.isRamping() &&
            activeRamp_.current() * muteRamp_.current() <= 1e-6f) {
            return;
        }

        const double rateRatio =
                static_cast<double>(activeClip_->sampleRateHz) / static_cast<double>(sampleRate_);
        const double totalFrames = static_cast<double>(activeClip_->frameCount);

        for (int i = 0; i < numFrames; ++i) {
            const float gain = volumeSmoother_.next() * activeRamp_.next() * muteRamp_.next();
            const float rate = pitchSmoother_.next();

            float l = 0.0f, r = 0.0f;
            activeClip_->sampleCubicHermite(readPos_, true, l, r);
            outL[i] += l * gain;
            outR[i] += r * gain;

            readPos_ += static_cast<double>(rate) * rateRatio;
            if (readPos_ >= totalFrames) {
                readPos_ = std::fmod(readPos_, totalFrames);
            }
        }
    }

    const std::string& id() const { return id_; }
    const std::string& soundSetId() const { return soundSetId_; }
    double readPos() const { return readPos_; }

private:
    std::string id_;
    std::string soundSetId_;
    std::vector<std::shared_ptr<const PcmClip>> clips_;
    std::shared_ptr<const PcmClip> activeClip_;

    float sampleRate_ = 48000.0f;
    float volume_ = 1.0f;
    float pitch_ = 1.0f;
    bool active_ = true;
    bool effectiveMuted_ = false;
    double readPos_ = 0.0;

    ExpSmoother volumeSmoother_;
    ExpSmoother pitchSmoother_;
    LinearRamp activeRamp_;
    LinearRamp muteRamp_;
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

    void prepare(float sampleRate) {
        sampleRate_ = sampleRate;
        volumeSmoother_.configure(0.05f, sampleRate);
        volumeSmoother_.reset(volume_);
        muteRamp_.reset(effectiveMuted_ ? 0.0f : 1.0f);
        scratchL_.reserve(8192);
        scratchR_.reserve(8192);

        for (auto& src : intervalSources_) src->prepare(sampleRate);
        for (auto& src : loopingSources_) src->prepare(sampleRate);
        for (auto& f : filters_) f.dsp->prepare(sampleRate);
    }

    void setMixState(float volume, bool effectiveMuted) {
        volume_ = std::clamp(volume, 0.0f, 1.5f);
        volumeSmoother_.setTarget(volume_);
        if (effectiveMuted != effectiveMuted_) {
            effectiveMuted_ = effectiveMuted;
            muteRamp_.rampTo(effectiveMuted ? 0.0f : 1.0f, 0.05f, sampleRate_);
        }
    }

    void render(float* masterL, float* masterR, int numFrames) {
        if (numFrames <= 0) return;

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
    float volume_ = 1.0f;
    bool effectiveMuted_ = false;
    ExpSmoother volumeSmoother_;
    LinearRamp muteRamp_;
    std::vector<float> scratchL_;
    std::vector<float> scratchR_;
};

}  // namespace dissolve::dsp
