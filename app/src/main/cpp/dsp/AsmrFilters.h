#pragma once

#include "Filters.h"
#include "Panner.h"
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

namespace asmr_detail {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

inline float sanitize(float x) {
    if (!std::isfinite(x)) return 0.0f;
    // Flush subnormals to zero for ARM mobile CPU efficiency.
    return (std::abs(x) < 1e-20f) ? 0.0f : x;
}

inline float dbToGain(float db) {
    return std::pow(10.0f, db * 0.05f);
}

inline size_t nextPow2(size_t v) {
    size_t p = 1;
    while (p < v) p <<= 1;
    return p;
}

/**
 * Lightweight stereo 2nd-order RBJ biquad supporting LP, HP, BP, Notch, Peaking, LowShelf, HighShelf.
 */
struct StereoBiquad {
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
    float a1 = 0.0f, a2 = 0.0f;
    float z1L = 0.0f, z2L = 0.0f;
    float z1R = 0.0f, z2R = 0.0f;

    void reset() {
        z1L = z2L = z1R = z2R = 0.0f;
    }

    void setLowpass(float sr, float freqHz, float q = 0.7071f) {
        const float fc = std::clamp(freqHz, 15.0f, 0.45f * sr);
        const float w0 = kTwoPi * fc / sr;
        const float cosW = std::cos(w0);
        const float alpha = std::sin(w0) / (2.0f * std::max(0.1f, q));
        const float invA0 = 1.0f / (1.0f + alpha);
        b0 = ((1.0f - cosW) * 0.5f) * invA0;
        b1 = (1.0f - cosW) * invA0;
        b2 = b0;
        a1 = (-2.0f * cosW) * invA0;
        a2 = (1.0f - alpha) * invA0;
    }

    void setHighpass(float sr, float freqHz, float q = 0.7071f) {
        const float fc = std::clamp(freqHz, 15.0f, 0.45f * sr);
        const float w0 = kTwoPi * fc / sr;
        const float cosW = std::cos(w0);
        const float alpha = std::sin(w0) / (2.0f * std::max(0.1f, q));
        const float invA0 = 1.0f / (1.0f + alpha);
        b0 = ((1.0f + cosW) * 0.5f) * invA0;
        b1 = (-(1.0f + cosW)) * invA0;
        b2 = b0;
        a1 = (-2.0f * cosW) * invA0;
        a2 = (1.0f - alpha) * invA0;
    }

    void setBandpass(float sr, float freqHz, float q = 1.5f) {
        const float fc = std::clamp(freqHz, 20.0f, 0.45f * sr);
        const float w0 = kTwoPi * fc / sr;
        const float cosW = std::cos(w0);
        const float alpha = std::sin(w0) / (2.0f * std::max(0.1f, q));
        const float invA0 = 1.0f / (1.0f + alpha);
        b0 = alpha * invA0;
        b1 = 0.0f;
        b2 = -alpha * invA0;
        a1 = (-2.0f * cosW) * invA0;
        a2 = (1.0f - alpha) * invA0;
    }

    void setPeaking(float sr, float freqHz, float q, float gainDb) {
        const float fc = std::clamp(freqHz, 20.0f, 0.45f * sr);
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW = std::cos(w0);
        const float alpha = std::sin(w0) / (2.0f * std::max(0.1f, q));
        const float a0 = 1.0f + alpha / A;
        const float invA0 = 1.0f / a0;
        b0 = (1.0f + alpha * A) * invA0;
        b1 = (-2.0f * cosW) * invA0;
        b2 = (1.0f - alpha * A) * invA0;
        a1 = (-2.0f * cosW) * invA0;
        a2 = (1.0f - alpha / A) * invA0;
    }

    void setLowShelf(float sr, float freqHz, float gainDb) {
        const float fc = std::clamp(freqHz, 20.0f, 0.45f * sr);
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW = std::cos(w0);
        const float sinW = std::sin(w0);
        const float alpha = sinW * 0.5f * std::sqrt(2.0f);
        const float twoSqrtAAlpha = 2.0f * std::sqrt(A) * alpha;
        const float a0 = (A + 1.0f) + (A - 1.0f) * cosW + twoSqrtAAlpha;
        const float invA0 = 1.0f / a0;
        b0 = A * ((A + 1.0f) - (A - 1.0f) * cosW + twoSqrtAAlpha) * invA0;
        b1 = 2.0f * A * ((A - 1.0f) - (A + 1.0f) * cosW) * invA0;
        b2 = A * ((A + 1.0f) - (A - 1.0f) * cosW - twoSqrtAAlpha) * invA0;
        a1 = -2.0f * ((A - 1.0f) + (A + 1.0f) * cosW) * invA0;
        a2 = ((A + 1.0f) + (A - 1.0f) * cosW - twoSqrtAAlpha) * invA0;
    }

    void setHighShelf(float sr, float freqHz, float gainDb) {
        const float fc = std::clamp(freqHz, 20.0f, 0.45f * sr);
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * fc / sr;
        const float cosW = std::cos(w0);
        const float sinW = std::sin(w0);
        const float alpha = sinW * 0.5f * std::sqrt(2.0f);
        const float twoSqrtAAlpha = 2.0f * std::sqrt(A) * alpha;
        const float a0 = (A + 1.0f) - (A - 1.0f) * cosW + twoSqrtAAlpha;
        const float invA0 = 1.0f / a0;
        b0 = A * ((A + 1.0f) + (A - 1.0f) * cosW + twoSqrtAAlpha) * invA0;
        b1 = -2.0f * A * ((A - 1.0f) + (A + 1.0f) * cosW) * invA0;
        b2 = A * ((A + 1.0f) + (A - 1.0f) * cosW - twoSqrtAAlpha) * invA0;
        a1 = 2.0f * ((A - 1.0f) - (A + 1.0f) * cosW) * invA0;
        a2 = ((A + 1.0f) - (A - 1.0f) * cosW - twoSqrtAAlpha) * invA0;
    }

    inline void processStereo(float& l, float& r) {
        const float outL = b0 * l + z1L;
        z1L = sanitize(b1 * l - a1 * outL + z2L);
        z2L = sanitize(b2 * l - a2 * outL);
        l = outL;

        const float outR = b0 * r + z1R;
        z1R = sanitize(b1 * r - a1 * outR + z2R);
        z2R = sanitize(b2 * r - a2 * outR);
        r = outR;
    }

    inline float processMonoL(float x) {
        const float out = b0 * x + z1L;
        z1L = sanitize(b1 * x - a1 * out + z2L);
        z2L = sanitize(b2 * x - a2 * out);
        return out;
    }

    inline float processMonoR(float x) {
        const float out = b0 * x + z1R;
        z1R = sanitize(b1 * x - a1 * out + z2R);
        z2R = sanitize(b2 * x - a2 * out);
        return out;
    }
};

/**
 * Simple 1-pole lowpass per channel for smooth head-shadow / air absorption.
 */
struct OnePoleLp {
    float z = 0.0f;
    float lastSr = 0.0f;
    float lastFc = -1.0f;
    float cachedAlpha = 1.0f;

    void reset() {
        z = 0.0f;
        lastSr = 0.0f;
        lastFc = -1.0f;
        cachedAlpha = 1.0f;
    }

    static inline float computeAlpha(float sr, float cutoffHz) {
        const float fc = std::clamp(cutoffHz, 20.0f, 0.45f * sr);
        return 1.0f - std::exp(-kTwoPi * fc / sr);
    }

    inline float processAlpha(float x, float alpha) {
        z = sanitize(z + alpha * (x - z));
        return z;
    }

    inline float process(float x, float sr, float cutoffHz) {
        if (sr != lastSr || std::abs(cutoffHz - lastFc) > 0.5f) {
            lastSr = sr;
            lastFc = cutoffHz;
            cachedAlpha = computeAlpha(sr, cutoffHz);
        }
        z = sanitize(z + cachedAlpha * (x - z));
        return z;
    }
};

/**
 * Power-of-two fractional circular delay line with linear interpolation.
 */
struct FracDelayLine {
    std::vector<float> buf;
    size_t mask = 0;
    size_t writePos = 0;

    void allocate(size_t minSamples) {
        const size_t cap = nextPow2(std::max<size_t>(16, minSamples + 4));
        buf.assign(cap, 0.0f);
        mask = cap - 1;
        writePos = 0;
    }

    inline void push(float x) {
        buf[writePos] = x;
        writePos = (writePos + 1) & mask;
    }

    inline float read(float delaySamples) const {
        if (buf.empty()) return 0.0f;
        const float clamped = std::clamp(delaySamples, 0.0f, static_cast<float>(mask - 2));
        const auto dInt = static_cast<size_t>(clamped);
        const float frac = clamped - static_cast<float>(dInt);
        // writePos points to next write slot, so most recent sample is at writePos - 1
        const size_t idx0 = (writePos - 1 - dInt) & mask;
        const size_t idx1 = (idx0 - 1) & mask;
        return buf[idx0] * (1.0f - frac) + buf[idx1] * frac;
    }
};

/**
 * Lock-free OS-entropy-seeded Xoshiro256++ RNG for organic noise / breath carrier / particle drift.
 */
struct FastRng {
    TrueRandomEngine engine;

    explicit FastRng(uint64_t seed = 0) : engine(seed) {}

    inline uint64_t nextU64() {
        return engine.nextU64();
    }

    inline float nextBipolar() {
        return engine.nextBipolar();
    }
};

/**
 * Paul Kellet 3-stage pink noise filter for warm breath & underwater rumble beds.
 */
struct PinkNoiseGen {
    FastRng rng;
    float b0 = 0.0f, b1 = 0.0f, b2 = 0.0f;

    explicit PinkNoiseGen(uint64_t seed = 0) : rng(seed) {}

    inline float nextPink() {
        const float white = rng.nextBipolar();
        b0 = sanitize(0.99765f * b0 + white * 0.0990460f);
        b1 = sanitize(0.96300f * b1 + white * 0.2965164f);
        b2 = sanitize(0.57000f * b2 + white * 1.0526913f);
        return (b0 + b1 + b2 + white * 0.1848f) * 0.18f;
    }

    inline float nextWhite() {
        return rng.nextBipolar() * 0.35f;
    }
};

}  // namespace asmr_detail

/**
 * Common 4-parameter interface for all 15 native ASMR acoustic DSP effects.
 */
class AsmrDspFilter : public DspFilter {
public:
    AsmrDspFilter(float p0, float p1, float p2, float p3) {
        pending_[0].store(p0, std::memory_order_relaxed);
        pending_[1].store(p1, std::memory_order_relaxed);
        pending_[2].store(p2, std::memory_order_relaxed);
        pending_[3].store(p3, std::memory_order_relaxed);
        params_[0] = p0;
        params_[1] = p1;
        params_[2] = p2;
        params_[3] = p3;
    }

    virtual const char* asmrType() const = 0;

    void setParams(float p0, float p1, float p2, float p3) {
        pending_[0].store(p0, std::memory_order_relaxed);
        pending_[1].store(p1, std::memory_order_relaxed);
        pending_[2].store(p2, std::memory_order_relaxed);
        pending_[3].store(p3, std::memory_order_relaxed);
        dirty_.store(true, std::memory_order_release);
    }

protected:
    void syncTargetsOnAudioThread() override {
        DspFilter::syncTargetsOnAudioThread();
        if (dirty_.exchange(false, std::memory_order_acquire)) {
            for (int i = 0; i < 4; ++i) {
                params_[i] = pending_[i].load(std::memory_order_relaxed);
            }
            onParamsUpdated();
        }
    }

    virtual void onParamsUpdated() {}

    std::array<std::atomic<float>, 4> pending_{};
    std::atomic<bool> dirty_{false};
    std::array<float, 4> params_{};
};

// ============================================================================
// DIMENSION I: SPATIAL & MOTION TRAJECTORIES (1 - 4)
// ============================================================================

/**
 * 1. HRTF / Head-Shadow Binaural Orbit ("BinauralOrbit")
 * p0 = rateHz [0.02..1.0], p1 = depth [0..1], p2 = headShadow [0..1], p3 = mix [0..1]
 * Simulates physical horizontal-plane orbit around the skull using Woodworth ITD,
 * spherical ILD, ear-independent Head-Shadow LPF, and rear-hemisphere pinna warmth.
 */
class BinauralOrbitFilter final : public AsmrDspFilter {
public:
    BinauralOrbitFilter(float rateHz, float depth, float headShadow, float mix)
            : AsmrDspFilter(rateHz, depth, headShadow, mix) {}

    const char* asmrType() const override { return "BinauralOrbit"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        const size_t maxItdSamples = static_cast<size_t>(std::ceil(sampleRate * 0.004f)) + 8;
        delayL_.allocate(maxItdSamples);
        delayR_.allocate(maxItdSamples);
        shadowLpL_.reset();
        shadowLpR_.reset();
        mixSmoother_.configure(0.05f, sampleRate);
        mixSmoother_.reset(std::clamp(params_[3], 0.0f, 1.0f));
    }

protected:
    void onParamsUpdated() override {
        mixSmoother_.setTarget(std::clamp(params_[3], 0.0f, 1.0f));
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float rateHz = std::clamp(params_[0], 0.01f, 1.5f);
        const float depth = std::clamp(params_[1], 0.0f, 1.0f);
        const float headShadow = std::clamp(params_[2], 0.0f, 1.0f);
        const float phaseInc = asmr_detail::kTwoPi * rateHz / sampleRate_;
        // Spherical head radius a = 0.0875m, speed of sound c = 343m/s => max ITD ~0.65ms
        const float maxItdSamples = 0.00065f * sampleRate_ * depth;

        float dL = 0.0f, dR = 0.0f;
        float alphaL = 1.0f, alphaR = 1.0f;
        float gainL = 1.0f, gainR = 1.0f;

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];
            const float mix = mixSmoother_.next();

            // Mono-focused spatial core blended with original stereo cues
            const float mono = 0.5f * (inL + inR);
            const float side = 0.5f * (inL - inR) * (1.0f - 0.65f * depth);
            const float srcL = mono + side;
            const float srcR = mono - side;

            delayL_.push(srcL);
            delayR_.push(srcR);

            // Update slow-LFO spatial cues at control rate (every 16 samples ~0.33ms).
            if ((i & 15) == 0) {
                const float sinT = std::sin(phase_);
                const float cosT = std::cos(phase_);
                const float lat = sinT * depth;
                dL = std::max(0.0f, lat) * maxItdSamples;
                dR = std::max(0.0f, -lat) * maxItdSamples;

                const float rearFactor = std::max(0.0f, -cosT) * depth;
                const float shadowL = std::clamp(std::max(0.0f, lat) * 0.85f + rearFactor * 0.45f, 0.0f, 1.0f) * headShadow;
                const float shadowR = std::clamp(std::max(0.0f, -lat) * 0.85f + rearFactor * 0.45f, 0.0f, 1.0f) * headShadow;

                const float fcL = 16000.0f * std::pow(0.085f, shadowL);
                const float fcR = 16000.0f * std::pow(0.085f, shadowR);
                alphaL = asmr_detail::OnePoleLp::computeAlpha(sampleRate_, fcL);
                alphaR = asmr_detail::OnePoleLp::computeAlpha(sampleRate_, fcR);

                const float ildAngle = (lat + 1.0f) * (asmr_detail::kPi * 0.25f);
                const float rearAtten = 1.0f - 0.18f * rearFactor;
                gainL = (0.38f + 0.88f * std::cos(ildAngle)) * rearAtten;
                gainR = (0.38f + 0.88f * std::sin(ildAngle)) * rearAtten;
            }
            phase_ += phaseInc;
            if (phase_ >= asmr_detail::kTwoPi) phase_ -= asmr_detail::kTwoPi;

            float earL = shadowLpL_.processAlpha(delayL_.read(dL), alphaL) * gainL;
            float earR = shadowLpR_.processAlpha(delayR_.read(dR), alphaR) * gainR;

            left[i] = inL * (1.0f - mix) + earL * mix;
            right[i] = inR * (1.0f - mix) + earR * mix;
        }
    }

private:
    float phase_ = 0.0f;
    asmr_detail::FracDelayLine delayL_;
    asmr_detail::FracDelayLine delayR_;
    asmr_detail::OnePoleLp shadowLpL_;
    asmr_detail::OnePoleLp shadowLpR_;
    ExpSmoother mixSmoother_;
};

/**
 * 2. Proximity & Distance Pull ("ProximityPull")
 * p0 = distance [0=ear-pressed .. 1=far room], p1 = proximityWarmth [0..1],
 * p2 = breathRateHz [0..0.5], p3 = breathDepth [0..1]
 * Close => warm 170Hz proximity low-shelf + crisp full highs + dry signal.
 * Far   => air-absorption lowpass + gentle level drop + short early room reflections.
 */
class ProximityPullFilter final : public AsmrDspFilter {
public:
    ProximityPullFilter(float distance, float warmth, float rateHz, float depth)
            : AsmrDspFilter(distance, warmth, rateHz, depth) {}

    const char* asmrType() const override { return "ProximityPull"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        erDelayL_.allocate(static_cast<size_t>(sampleRate * 0.06f));
        erDelayR_.allocate(static_cast<size_t>(sampleRate * 0.06f));
        proxShelf_.reset();
        airLpL_.reset();
        airLpR_.reset();
        distSmoother_.configure(0.06f, sampleRate);
        distSmoother_.reset(std::clamp(params_[0], 0.0f, 1.0f));
        updateCounter_ = 0;
    }

protected:
    void onParamsUpdated() override {
        distSmoother_.setTarget(std::clamp(params_[0], 0.0f, 1.0f));
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float warmth = std::clamp(params_[1], 0.0f, 1.0f);
        const float rateHz = std::clamp(params_[2], 0.0f, 0.5f);
        const float motionDepth = std::clamp(params_[3], 0.0f, 1.0f);
        const float phaseInc = asmr_detail::kTwoPi * rateHz / sampleRate_;
        const float ms = sampleRate_ * 0.001f;

        float airAlpha = 1.0f;
        float d = std::clamp(distSmoother_.current(), 0.0f, 1.0f);

        for (int i = 0; i < numFrames; ++i) {
            const float baseDist = distSmoother_.next();
            if ((updateCounter_++ & 31) == 0 || i == 0) {
                const float lfo = 0.5f - 0.5f * std::cos(phase_);  // 0 -> 1 -> 0 smooth pull
                d = std::clamp(baseDist + (lfo - 0.5f) * motionDepth, 0.0f, 1.0f);
                const float closeness = 1.0f - d;
                const float proxDb = closeness * warmth * 7.5f;  // up to +7.5dB warm proximity
                proxShelf_.setLowShelf(sampleRate_, 175.0f, proxDb);
                const float airFc = 18500.0f * std::pow(0.11f, d * d);  // 18.5kHz -> ~2.0kHz
                airAlpha = asmr_detail::OnePoleLp::computeAlpha(sampleRate_, airFc);
            }
            phase_ += phaseInc;
            if (phase_ >= asmr_detail::kTwoPi) phase_ -= asmr_detail::kTwoPi;

            float l = left[i];
            float r = right[i];

            // Apply warm proximity shelf when leaning close
            proxShelf_.processStereo(l, r);

            // Air absorption high-frequency rolloff as source steps away
            l = airLpL_.processAlpha(l, airAlpha);
            r = airLpR_.processAlpha(r, airAlpha);

            // Push into subtle early-reflection diffuser for far distance realism
            erDelayL_.push(l);
            erDelayR_.push(r);
            const float erL = 0.42f * erDelayL_.read(7.3f * ms) +
                              0.32f * erDelayR_.read(13.7f * ms) +
                              0.24f * erDelayL_.read(22.1f * ms);
            const float erR = 0.42f * erDelayR_.read(8.9f * ms) +
                              0.32f * erDelayL_.read(15.2f * ms) +
                              0.24f * erDelayR_.read(24.8f * ms);

            // Musical distance attenuation (-6.5 dB max at d=1) + dry/ER blend
            const float directGain = 1.0f - 0.48f * d;
            const float erGain = d * d * 0.38f;
            left[i] = l * directGain + erL * erGain;
            right[i] = r * directGain + erR * erGain;
        }
    }

private:
    float phase_ = 0.0f;
    int updateCounter_ = 0;
    ExpSmoother distSmoother_;
    asmr_detail::StereoBiquad proxShelf_;
    asmr_detail::OnePoleLp airLpL_;
    asmr_detail::OnePoleLp airLpR_;
    asmr_detail::FracDelayLine erDelayL_;
    asmr_detail::FracDelayLine erDelayR_;
};

/**
 * 3. Organic Drift / Spatial Particle Cloud ("OrganicDrift")
 * p0 = driftSpeed [0.05..2.0], p1 = spread [0..1], p2 = cloudMix [0..1], p3 = headShadow [0..1]
 * Replaces mechanical sine auto-pan with smooth multi-octave stochastic Brown walk
 * plus a 3-particle spatial cloud blooming around the head.
 */
class OrganicDriftFilter final : public AsmrDspFilter {
public:
    OrganicDriftFilter(float speed, float spread, float cloudMix, float headShadow)
            : AsmrDspFilter(speed, spread, cloudMix, headShadow) {}

    const char* asmrType() const override { return "OrganicDrift"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        bufL_.allocate(static_cast<size_t>(sampleRate * 0.18f));
        bufR_.allocate(static_cast<size_t>(sampleRate * 0.18f));
        lpL_.reset();
        lpR_.reset();
        cloudLpL_.reset();
        cloudLpR_.reset();
        for (int k = 0; k < 4; ++k) {
            walkPos_[k] = 0.0f;
            walkTarget_[k] = rng_.nextBipolar();
            walkCountdown_[k] = 0;
        }
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        const float speed = std::clamp(params_[0], 0.05f, 2.5f);
        const float spread = std::clamp(params_[1], 0.0f, 1.0f);
        const float cloudMix = std::clamp(params_[2], 0.0f, 1.0f);
        const float shadowAmt = std::clamp(params_[3], 0.0f, 1.0f);
        const float ms = sampleRate_ * 0.001f;
        const float maxItd = 0.00058f * sampleRate_ * spread;
        const float smoothAlpha = 1.0f - std::exp(-speed * 2.2f / sampleRate_);

        constexpr float kBaseDelaysMs[3] = {19.0f, 47.0f, 89.0f};

        const float cloudAlpha = asmr_detail::OnePoleLp::computeAlpha(sampleRate_, 5200.0f);
        StereoPanMatrix corePanMat{};
        std::array<StereoPanMatrix, 3> cloudPanMat{};
        float dL = 0.0f, dR = 0.0f;
        float alphaL = 1.0f, alphaR = 1.0f;
        std::array<float, 3> cloudDelay{};

        for (int i = 0; i < numFrames; ++i) {
            for (int k = 0; k < 4; ++k) {
                if (--walkCountdown_[k] <= 0) {
                    const float periodSec = (1.4f + 0.55f * static_cast<float>(k)) / speed;
                    walkCountdown_[k] = std::max(256, static_cast<int>(periodSec * sampleRate_ * (0.6f + 0.8f * std::abs(rng_.nextBipolar()))));
                    walkTarget_[k] = rng_.nextBipolar();
                }
                walkPos_[k] += smoothAlpha * (walkTarget_[k] - walkPos_[k]);
            }

            if ((i & 15) == 0) {
                const float pan = std::clamp(walkPos_[0] * spread, -1.0f, 1.0f);
                dL = std::max(0.0f, pan) * maxItd;
                dR = std::max(0.0f, -pan) * maxItd;
                corePanMat = computeStereoPanMatrix(2, pan * 0.85f);
                const float fcL = 16000.0f * std::pow(0.11f, std::max(0.0f, pan) * shadowAmt);
                const float fcR = 16000.0f * std::pow(0.11f, std::max(0.0f, -pan) * shadowAmt);
                alphaL = asmr_detail::OnePoleLp::computeAlpha(sampleRate_, fcL);
                alphaR = asmr_detail::OnePoleLp::computeAlpha(sampleRate_, fcR);
                if (cloudMix > 1e-4f) {
                    for (int p = 0; p < 3; ++p) {
                        const float pPan = std::clamp(walkPos_[p + 1] * spread, -1.0f, 1.0f);
                        cloudPanMat[p] = computeStereoPanMatrix(2, pPan);
                        cloudDelay[p] = (kBaseDelaysMs[p] + 7.5f * walkPos_[(p + 2) % 4]) * ms;
                    }
                }
            }

            const float inL = left[i];
            const float inR = right[i];
            bufL_.push(inL);
            bufR_.push(inR);

            float coreL = bufL_.read(dL);
            float coreR = bufR_.read(dR);

            float pannedL = 0.0f, pannedR = 0.0f;
            corePanMat.apply(coreL, coreR, pannedL, pannedR);
            pannedL = lpL_.processAlpha(pannedL, alphaL);
            pannedR = lpR_.processAlpha(pannedR, alphaR);

            // 3-particle spatial cloud
            float clL = 0.0f;
            float clR = 0.0f;
            if (cloudMix > 1e-4f) {
                for (int p = 0; p < 3; ++p) {
                    const float del = cloudDelay[p];
                    const float sL = bufL_.read(del);
                    const float sR = bufR_.read(del + 1.3f * ms);
                    float oL = 0.0f, oR = 0.0f;
                    cloudPanMat[p].apply(sL, sR, oL, oR);
                    clL += oL * 0.36f;
                    clR += oR * 0.36f;
                }
                clL = cloudLpL_.processAlpha(clL, cloudAlpha);
                clR = cloudLpR_.processAlpha(clR, cloudAlpha);
            }

            left[i] = pannedL * (1.0f - 0.35f * cloudMix) + clL * cloudMix;
            right[i] = pannedR * (1.0f - 0.35f * cloudMix) + clR * cloudMix;
        }
    }

private:
    asmr_detail::FastRng rng_;
    std::array<float, 4> walkPos_{};
    std::array<float, 4> walkTarget_{};
    std::array<int, 4> walkCountdown_{};
    asmr_detail::FracDelayLine bufL_;
    asmr_detail::FracDelayLine bufR_;
    asmr_detail::OnePoleLp lpL_;
    asmr_detail::OnePoleLp lpR_;
    asmr_detail::OnePoleLp cloudLpL_;
    asmr_detail::OnePoleLp cloudLpR_;
};

/**
 * 4. Doppler Brush / Ear-Sweep ("DopplerSweep")
 * p0 = sweepRateHz [0.05..1.5], p1 = dopplerIntensity [0..1], p2 = sweepWidth [0..1], p3 = mix [0..1]
 * Simulates a brush/feather/breeze sweeping close past the ear with physical Doppler delay-rate
 * pitch glide, air-brush filter sweep, and binaural pan.
 */
class DopplerSweepFilter final : public AsmrDspFilter {
public:
    DopplerSweepFilter(float rateHz, float intensity, float width, float mix)
            : AsmrDspFilter(rateHz, intensity, width, mix) {}

    const char* asmrType() const override { return "DopplerSweep"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        delayL_.allocate(static_cast<size_t>(sampleRate * 0.045f));
        delayR_.allocate(static_cast<size_t>(sampleRate * 0.045f));
        airLpL_.reset();
        airLpR_.reset();
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        const float rateHz = std::clamp(params_[0], 0.05f, 1.5f);
        const float doppler = std::clamp(params_[1], 0.0f, 1.0f);
        const float width = std::clamp(params_[2], 0.0f, 1.0f);
        const float mix = std::clamp(params_[3], 0.0f, 1.0f);
        const float phaseInc = asmr_detail::kTwoPi * rateHz / sampleRate_;
        const float ms = sampleRate_ * 0.001f;

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];
            delayL_.push(inL);
            delayR_.push(inR);

            // Tangent flyby coordinate x(t) in [-1, 1], closest approach at x=0
            const float x = std::sin(phase_) * width;
            phase_ += phaseInc;
            if (phase_ >= asmr_detail::kTwoPi) phase_ -= asmr_detail::kTwoPi;

            // Distance from ear plane: r = sqrt(x^2 + y_min^2)
            constexpr float kClosestY = 0.22f;
            const float dist = std::sqrt(x * x + kClosestY * kClosestY);  // ~0.22 .. 1.02
            const float dopplerDelayMs = 1.5f + dist * 16.0f * doppler;   // derivative creates real pitch shift!
            const float itdMs = x * 0.55f;

            const float dL = std::max(0.5f, dopplerDelayMs + std::max(0.0f, itdMs)) * ms;
            const float dR = std::max(0.5f, dopplerDelayMs + std::max(0.0f, -itdMs)) * ms;

            float wL = delayL_.read(dL);
            float wR = delayR_.read(dR);

            float pL = 0.0f, pR = 0.0f;
            applyStereoPan(wL, wR, 2, x, pL, pR);

            // Air-brush brightness peaks at closest ear pass (dist minimal)
            const float proximity = std::clamp(1.0f - (dist - kClosestY) / 0.85f, 0.0f, 1.0f);
            const float fc = 2400.0f + proximity * proximity * 14500.0f;
            pL = airLpL_.process(pL, sampleRate_, fc) * (0.72f + 0.38f * proximity);
            pR = airLpR_.process(pR, sampleRate_, fc) * (0.72f + 0.38f * proximity);

            left[i] = inL * (1.0f - mix) + pL * mix;
            right[i] = inR * (1.0f - mix) + pR * mix;
        }
    }

private:
    float phase_ = 0.0f;
    asmr_detail::FracDelayLine delayL_;
    asmr_detail::FracDelayLine delayR_;
    asmr_detail::OnePoleLp airLpL_;
    asmr_detail::OnePoleLp airLpR_;
};

// ============================================================================
// DIMENSION II: ACOUSTIC OCCLUSION & PHYSICAL CAVITIES (5 - 7)
// ============================================================================

/**
 * 5. Occlusion / Ear-Cupping / Underwater Filter ("OcclusionFilter")
 * p0 = depth [0=open air .. 0.5=blanket .. 0.75=ear-cup .. 1.0=deep underwater/in-utero],
 * p1 = warmth [0..1], p2 = pressureRumble [0..1], p3 = mix [0..1]
 * 24dB/oct cascaded 4th-order Butterworth lowpass + 60Hz internal pressure resonance + gentle womb bed.
 */
class OcclusionFilter final : public AsmrDspFilter {
public:
    OcclusionFilter(float depth, float warmth, float rumble, float mix)
            : AsmrDspFilter(depth, warmth, rumble, mix) {}

    const char* asmrType() const override { return "OcclusionFilter"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        lp1_.reset();
        lp2_.reset();
        bodyPeak_.reset();
        rumbleLp_.reset();
        depthSmoother_.configure(0.06f, sampleRate);
        depthSmoother_.reset(std::clamp(params_[0], 0.0f, 1.0f));
        updateCounter_ = 0;
    }

protected:
    void onParamsUpdated() override {
        depthSmoother_.setTarget(std::clamp(params_[0], 0.0f, 1.0f));
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float warmth = std::clamp(params_[1], 0.0f, 1.0f);
        const float rumbleAmt = std::clamp(params_[2], 0.0f, 1.0f);
        const float mix = std::clamp(params_[3], 0.0f, 1.0f);

        for (int i = 0; i < numFrames; ++i) {
            const float d = depthSmoother_.next();
            if ((updateCounter_++ & 31) == 0) {
                // Smooth perceptual exponential sweep: 18kHz (d=0) -> 1800Hz (d=0.55) -> 290Hz (d=1.0)
                const float cutoff = 18000.0f * std::pow(290.0f / 18000.0f, std::pow(d, 0.85f));
                lp1_.setLowpass(sampleRate_, cutoff, 0.5412f);
                lp2_.setLowpass(sampleRate_, cutoff, 1.3065f);
                bodyPeak_.setPeaking(sampleRate_, 68.0f, 1.1f, d * warmth * 6.5f);
                rumbleLp_.setLowpass(sampleRate_, 72.0f, 0.9f);
            }

            const float inL = left[i];
            const float inR = right[i];
            float wL = inL;
            float wR = inR;

            lp1_.processStereo(wL, wR);
            lp2_.processStereo(wL, wR);
            bodyPeak_.processStereo(wL, wR);

            if (rumbleAmt > 1e-4f && d > 0.05f) {
                // Gentle underwater/in-utero pressure rumble (40-80Hz), scaled to stay soothing
                float nL = pinkL_.nextPink();
                float nR = pinkR_.nextPink();
                rumbleLp_.processStereo(nL, nR);
                const float rGain = rumbleAmt * d * 0.16f;
                wL += nL * rGain;
                wR += nR * rGain;
            }

            left[i] = inL * (1.0f - mix) + wL * mix;
            right[i] = inR * (1.0f - mix) + wR * mix;
        }
    }

private:
    int updateCounter_ = 0;
    ExpSmoother depthSmoother_;
    asmr_detail::StereoBiquad lp1_;
    asmr_detail::StereoBiquad lp2_;
    asmr_detail::StereoBiquad bodyPeak_;
    asmr_detail::StereoBiquad rumbleLp_;
    asmr_detail::PinkNoiseGen pinkL_;
    asmr_detail::PinkNoiseGen pinkR_;
};

/**
 * 6. Bone Conduction & Ear-Canal Resonance ("BoneConduction")
 * p0 = cavitySize [0..1], p1 = bodyResonance [0..1], p2 = damping [0..1], p3 = mix [0..1]
 * Short internal skull/ear-canal waveguide (3..14ms) + 210Hz skull warmth + 2.6kHz canal formant.
 */
class BoneConductionFilter final : public AsmrDspFilter {
public:
    BoneConductionFilter(float cavitySize, float bodyRes, float damping, float mix)
            : AsmrDspFilter(cavitySize, bodyRes, damping, mix) {}

    const char* asmrType() const override { return "BoneConduction"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        cavL_.allocate(static_cast<size_t>(sampleRate * 0.025f));
        cavR_.allocate(static_cast<size_t>(sampleRate * 0.025f));
        bodyPeak_.reset();
        canalPeak_.reset();
        airCut_.reset();
        fbLpL_.reset();
        fbLpR_.reset();
        updateCoeffs();
    }

protected:
    void onParamsUpdated() override {
        if (prepared_) updateCoeffs();
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float size = std::clamp(params_[0], 0.0f, 1.0f);
        const float damping = std::clamp(params_[2], 0.0f, 1.0f);
        const float mix = std::clamp(params_[3], 0.0f, 1.0f);
        const float ms = sampleRate_ * 0.001f;

        const float dL = (3.2f + size * 9.5f) * ms;
        const float dR = (3.6f + size * 10.1f) * ms;
        const float fbGain = 0.28f + (1.0f - damping) * 0.34f;  // restrained safe feedback <= 0.62
        const float fbCutHz = 4200.0f - damping * 2900.0f;

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];

            const float tapL = cavL_.read(dL);
            const float tapR = cavR_.read(dR);
            const float dampL = fbLpL_.process(tapL, sampleRate_, fbCutHz);
            const float dampR = fbLpR_.process(tapR, sampleRate_, fbCutHz);

            // Slight cross-skull coupling (12%) gives intracranial cohesion
            cavL_.push(inL + (dampL * 0.88f + dampR * 0.12f) * fbGain);
            cavR_.push(inR + (dampR * 0.88f + dampL * 0.12f) * fbGain);

            float wL = inL * 0.55f + tapL * 0.55f;
            float wR = inR * 0.55f + tapR * 0.55f;
            bodyPeak_.processStereo(wL, wR);
            canalPeak_.processStereo(wL, wR);
            airCut_.processStereo(wL, wR);

            left[i] = inL * (1.0f - mix) + wL * mix;
            right[i] = inR * (1.0f - mix) + wR * mix;
        }
    }

private:
    asmr_detail::FracDelayLine cavL_;
    asmr_detail::FracDelayLine cavR_;
    asmr_detail::OnePoleLp fbLpL_;
    asmr_detail::OnePoleLp fbLpR_;
    asmr_detail::StereoBiquad bodyPeak_;
    asmr_detail::StereoBiquad canalPeak_;
    asmr_detail::StereoBiquad airCut_;

    void updateCoeffs() {
        const float size = std::clamp(params_[0], 0.0f, 1.0f);
        const float body = std::clamp(params_[1], 0.0f, 1.0f);
        const float damp = std::clamp(params_[2], 0.0f, 1.0f);
        bodyPeak_.setPeaking(sampleRate_, 230.0f - size * 65.0f, 1.0f, body * 7.0f);
        canalPeak_.setPeaking(sampleRate_, 2700.0f - size * 550.0f, 2.2f, body * 3.5f);
        airCut_.setLowpass(sampleRate_, 6800.0f - damp * 3200.0f, 0.707f);
    }
};

/**
 * 7. Intimate Micro-Space Early-Reflection Reverb ("MicroSpaceReverb")
 * p0 = spaceType [0=Bedroom, 1=Tent, 2=RainyCar, 3=SmallBath, 4=WoodCabin],
 * p1 = roomTightness [0..1], p2 = damping [0..1], p3 = wetMix [0..0.5]
 * Ultra-short intimate micro-reflections (RT60 < 0.42s) keeping ASMR triggers crisp & grounded.
 */
class MicroSpaceReverbFilter final : public AsmrDspFilter {
public:
    MicroSpaceReverbFilter(float spaceType, float tightness, float damping, float wetMix)
            : AsmrDspFilter(spaceType, tightness, damping, wetMix) {}

    const char* asmrType() const override { return "MicroSpaceReverb"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        erBufL_.allocate(static_cast<size_t>(sampleRate * 0.12f));
        erBufR_.allocate(static_cast<size_t>(sampleRate * 0.12f));
        for (auto& d : fdn_) {
            d.allocate(static_cast<size_t>(sampleRate * 0.09f));
        }
        for (auto& lp : fdnLp_) lp.reset();
        wetLpL_.reset();
        wetLpR_.reset();
        wetSmoother_.configure(0.05f, sampleRate);
        wetSmoother_.reset(std::clamp(params_[3], 0.0f, 0.55f));
    }

protected:
    void onParamsUpdated() override {
        wetSmoother_.setTarget(std::clamp(params_[3], 0.0f, 0.55f));
    }

    void processWet(float* left, float* right, int numFrames) override {
        const int space = std::clamp(static_cast<int>(std::lround(params_[0])), 0, 4);
        const float tightness = std::clamp(params_[1], 0.0f, 1.0f);
        const float damping = std::clamp(params_[2], 0.0f, 1.0f);
        const float ms = sampleRate_ * 0.001f;

        // Space acoustic profiles: {scaleFactor, tailFeedback, baseCutoffHz}
        static constexpr float kProfiles[5][3] = {
                {1.00f, 0.34f, 3600.0f},  // 0: Late-Night Bedroom (soft textiles, warm)
                {0.62f, 0.22f, 2400.0f},  // 1: Inside Tent (very tight, fabric damped)
                {0.52f, 0.28f, 3100.0f},  // 2: Rainy Car Cabin (compact glass + seats)
                {0.82f, 0.56f, 6800.0f},  // 3: Small Tiled Bath (brighter short slap)
                {1.25f, 0.42f, 3200.0f},  // 4: Wood Cabin Fireside (rich woody warmth)
        };
        const float scale = kProfiles[space][0] * (1.28f - 0.55f * tightness);
        const float tailFb = std::clamp(kProfiles[space][1] * (1.15f - 0.35f * damping), 0.10f, 0.66f);
        const float cutHz = std::clamp(kProfiles[space][2] * (1.35f - 0.72f * damping), 900.0f, 11000.0f);

        static constexpr float kTapsL[6] = {3.7f, 7.9f, 13.1f, 19.7f, 28.3f, 37.9f};
        static constexpr float kTapsR[6] = {4.3f, 8.7f, 14.9f, 21.1f, 30.7f, 41.3f};
        static constexpr float kGains[6] = {0.34f, 0.27f, 0.21f, 0.16f, 0.11f, 0.08f};
        static constexpr float kFdnMs[4] = {17.3f, 23.9f, 31.7f, 41.9f};

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];
            const float wet = wetSmoother_.next();

            erBufL_.push(inL);
            erBufR_.push(inR);

            float erL = 0.0f;
            float erR = 0.0f;
            for (int t = 0; t < 6; ++t) {
                erL += erBufL_.read(kTapsL[t] * scale * ms) * kGains[t];
                erR += erBufR_.read(kTapsR[t] * scale * ms) * kGains[t];
            }

            // 4-channel Hadamard FDN for ultra-short natural micro-tail
            float d0 = fdnLp_[0].process(fdn_[0].read(kFdnMs[0] * scale * ms), sampleRate_, cutHz);
            float d1 = fdnLp_[1].process(fdn_[1].read(kFdnMs[1] * scale * ms), sampleRate_, cutHz);
            float d2 = fdnLp_[2].process(fdn_[2].read(kFdnMs[2] * scale * ms), sampleRate_, cutHz);
            float d3 = fdnLp_[3].process(fdn_[3].read(kFdnMs[3] * scale * ms), sampleRate_, cutHz);

            const float h0 = 0.5f * (d0 + d1 + d2 + d3);
            const float h1 = 0.5f * (d0 - d1 + d2 - d3);
            const float h2 = 0.5f * (d0 + d1 - d2 - d3);
            const float h3 = 0.5f * (d0 - d1 - d2 + d3);

            fdn_[0].push(erL * 0.5f + h0 * tailFb);
            fdn_[1].push(erR * 0.5f + h1 * tailFb);
            fdn_[2].push(inL * 0.35f + h2 * tailFb);
            fdn_[3].push(inR * 0.35f + h3 * tailFb);

            float tailL = wetLpL_.process(erL * 0.65f + (d0 + d2) * 0.35f, sampleRate_, cutHz);
            float tailR = wetLpR_.process(erR * 0.65f + (d1 + d3) * 0.35f, sampleRate_, cutHz);

            left[i] = inL + tailL * wet;
            right[i] = inR + tailR * wet;
        }
    }

private:
    asmr_detail::FracDelayLine erBufL_;
    asmr_detail::FracDelayLine erBufR_;
    std::array<asmr_detail::FracDelayLine, 4> fdn_{};
    std::array<asmr_detail::OnePoleLp, 4> fdnLp_{};
    asmr_detail::OnePoleLp wetLpL_;
    asmr_detail::OnePoleLp wetLpR_;
    ExpSmoother wetSmoother_;
};

// ============================================================================
// DIMENSION III: MICRO-TEXTURE & TACTILE SENSATION (8 - 10)
// ============================================================================

/**
 * 8. Parallel Intimate Compressor ("ParallelIntimateComp")
 * p0 = lift [0..1], p1 = detailMix [0..1], p2 = softness [0..1], p3 = noiseFloorGuard [0..1]
 * Preserves crisp untouched dry transient track while blending a heavily compressed parallel
 * micro-texture path underneath, with a gentle noise-floor guard to eliminate silence pumping.
 */
class ParallelIntimateCompFilter final : public AsmrDspFilter {
public:
    ParallelIntimateCompFilter(float lift, float detailMix, float softness, float floorGuard)
            : AsmrDspFilter(lift, detailMix, softness, floorGuard) {}

    const char* asmrType() const override { return "ParallelIntimateComp"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        env_ = 0.0f;
        gateEnv_ = 0.0f;
        presenceTilt_.reset();
        presenceTilt_.setHighShelf(sampleRate, 3200.0f, 1.8f);
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        const float lift = std::clamp(params_[0], 0.0f, 1.0f);
        const float detailMix = std::clamp(params_[1], 0.0f, 1.0f);
        const float softness = std::clamp(params_[2], 0.0f, 1.0f);
        const float floorGuard = std::clamp(params_[3], 0.0f, 1.0f);

        const float threshDb = -18.0f - lift * 18.0f;         // -18 dB .. -36 dB
        const float ratio = 4.0f + lift * 6.0f;               // 4:1 .. 10:1
        const float kneeDb = 4.0f + softness * 10.0f;         // soft knee
        const float makeupDb = lift * 11.0f;                  // brings micro-textures up
        const float gateThreshLin = asmr_detail::dbToGain(-72.0f + floorGuard * 24.0f);

        const float atkCoeff = 1.0f - std::exp(-1.0f / (0.005f * sampleRate_));
        const float relCoeff = 1.0f - std::exp(-1.0f / ((0.09f + softness * 0.16f) * sampleRate_));
        const float gateCoeff = 1.0f - std::exp(-1.0f / (0.04f * sampleRate_));

        for (int i = 0; i < numFrames; ++i) {
            const float dryL = left[i];
            const float dryR = right[i];
            const float level = std::max(std::abs(dryL), std::abs(dryR));

            const float coeff = (level > env_) ? atkCoeff : relCoeff;
            env_ = asmr_detail::sanitize(env_ + coeff * (level - env_));

            // Smooth noise-floor guard so room hiss isn't pulled up during silence
            const float gateTarget = (env_ > gateThreshLin) ? 1.0f : (env_ / std::max(1e-6f, gateThreshLin));
            gateEnv_ = asmr_detail::sanitize(gateEnv_ + gateCoeff * (gateTarget - gateEnv_));

            const float envDb = 20.0f * std::log10(std::max(1e-6f, env_));
            float gainRedDb = 0.0f;
            const float overDb = envDb - threshDb;
            if (2.0f * overDb > kneeDb) {
                gainRedDb = overDb * (1.0f - 1.0f / ratio);
            } else if (2.0f * std::abs(overDb) <= kneeDb) {
                const float x = overDb + kneeDb * 0.5f;
                gainRedDb = (1.0f - 1.0f / ratio) * (x * x) / (2.0f * kneeDb);
            }

            const float compGain = asmr_detail::dbToGain(makeupDb - gainRedDb) * gateEnv_;
            float pL = std::tanh(dryL * compGain);
            float pR = std::tanh(dryR * compGain);
            presenceTilt_.processStereo(pL, pR);

            // Preserve crisp dry path + blend lifted micro-texture parallel path
            const float dryScale = 1.0f - 0.25f * detailMix;
            const float wetScale = detailMix * 0.65f;
            left[i] = dryL * dryScale + pL * wetScale;
            right[i] = dryR * dryScale + pR * wetScale;
        }
    }

private:
    float env_ = 0.0f;
    float gateEnv_ = 0.0f;
    asmr_detail::StereoBiquad presenceTilt_;
};

/**
 * 9. Silky De-Esser & Air Sculptor ("SilkyDeEsser")
 * p0 = silkAmount [0..1], p1 = sibilanceFreqHz [4500..8500], p2 = airTilt [-1..1], p3 = warmth [0..1]
 * Dynamic 4.5-8.5kHz sibilance/scratch tamer + intimate 11.5kHz whisper air sculptor.
 */
class SilkyDeEsserFilter final : public AsmrDspFilter {
public:
    SilkyDeEsserFilter(float silk, float freqHz, float airTilt, float warmth)
            : AsmrDspFilter(silk, freqHz, airTilt, warmth) {}

    const char* asmrType() const override { return "SilkyDeEsser"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        sibDetect_.reset();
        airShelf_.reset();
        warmShelf_.reset();
        sibEnv_ = 0.0f;
        updateStaticFilters();
    }

protected:
    void onParamsUpdated() override {
        if (prepared_) updateStaticFilters();
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float silk = std::clamp(params_[0], 0.0f, 1.0f);
        const float atk = 1.0f - std::exp(-1.0f / (0.002f * sampleRate_));
        const float rel = 1.0f - std::exp(-1.0f / (0.045f * sampleRate_));
        const float thresh = 0.055f - silk * 0.042f;  // more sensitive at higher silk

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];

            // Extract harsh sibilant band
            float sibL = inL;
            float sibR = inR;
            sibDetect_.processStereo(sibL, sibR);

            const float sibLvl = std::max(std::abs(sibL), std::abs(sibR));
            const float c = (sibLvl > sibEnv_) ? atk : rel;
            sibEnv_ = asmr_detail::sanitize(sibEnv_ + c * (sibLvl - sibEnv_));

            // Dynamic subtraction of only the excess harsh sibilant peak
            float duck = 0.0f;
            if (sibEnv_ > thresh && silk > 1e-4f) {
                const float excess = (sibEnv_ - thresh) / (sibEnv_ + 1e-4f);
                duck = std::clamp(excess * silk * 1.15f, 0.0f, 0.88f);
            }

            float outL = inL - sibL * duck;
            float outR = inR - sibR * duck;

            airShelf_.processStereo(outL, outR);
            warmShelf_.processStereo(outL, outR);
            left[i] = outL;
            right[i] = outR;
        }
    }

private:
    float sibEnv_ = 0.0f;
    asmr_detail::StereoBiquad sibDetect_;
    asmr_detail::StereoBiquad airShelf_;
    asmr_detail::StereoBiquad warmShelf_;

    void updateStaticFilters() {
        const float sibHz = std::clamp(params_[1], 4000.0f, 9500.0f);
        const float airTilt = std::clamp(params_[2], -1.0f, 1.0f);
        const float warmth = std::clamp(params_[3], 0.0f, 1.0f);
        sibDetect_.setBandpass(sampleRate_, sibHz, 1.8f);
        // Intimate whisper air shelf (capped gently at +4dB / -6dB)
        airShelf_.setHighShelf(sampleRate_, 11500.0f, airTilt >= 0.0f ? airTilt * 4.0f : airTilt * 6.0f);
        warmShelf_.setLowShelf(sampleRate_, 220.0f, warmth * 3.5f);
    }
};

/**
 * 10. Tactile Sub-Bass & Warm Saturator ("TactileSubBass")
 * p0 = subDepth [0..1], p1 = tubeWarmth [0..1], p2 = subFreqHz [40..110], p3 = mix [0..1]
 * Envelope-tracked tactile sub-harmonic warmth + gentle even-harmonic tube saturation + safety cap.
 */
class TactileSubBassFilter final : public AsmrDspFilter {
public:
    TactileSubBassFilter(float subDepth, float tubeWarmth, float subFreqHz, float mix)
            : AsmrDspFilter(subDepth, tubeWarmth, subFreqHz, mix) {}

    const char* asmrType() const override { return "TactileSubBass"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        lowExtract_.reset();
        subSmooth_.reset();
        dcBlock_.reset();
        subEnv_ = 0.0f;
        subPhase_ = 0.0f;
        updateFilters();
    }

protected:
    void onParamsUpdated() override {
        if (prepared_) updateFilters();
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float subDepth = std::clamp(params_[0], 0.0f, 1.0f);
        const float warmth = std::clamp(params_[1], 0.0f, 1.0f);
        const float subHz = std::clamp(params_[2], 35.0f, 120.0f);
        const float mix = std::clamp(params_[3], 0.0f, 1.0f);

        const float phaseInc = asmr_detail::kTwoPi * subHz / sampleRate_;
        const float envAtk = 1.0f - std::exp(-1.0f / (0.015f * sampleRate_));
        const float envRel = 1.0f - std::exp(-1.0f / (0.140f * sampleRate_));
        const float drive = 1.0f + warmth * 2.4f;

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];

            float lowL = inL;
            float lowR = inR;
            lowExtract_.processStereo(lowL, lowR);
            const float lowMono = 0.5f * (lowL + lowR);

            // Track low-band envelope to synthesize clean tactile sub-bass pulse
            const float absLow = std::abs(lowMono);
            const float c = (absLow > subEnv_) ? envAtk : envRel;
            subEnv_ = asmr_detail::sanitize(subEnv_ + c * (absLow - subEnv_));

            const float subOsc = std::sin(subPhase_);
            subPhase_ += phaseInc;
            if (subPhase_ >= asmr_detail::kTwoPi) subPhase_ -= asmr_detail::kTwoPi;

            // Blend sub-sine with filtered full-wave rectified warmth, safely soft-limited
            const float rawSub = (subOsc * subEnv_ * 0.9f + lowMono * 0.5f);
            float subL = rawSub;
            float subR = rawSub;
            subSmooth_.processStereo(subL, subR);
            const float safeSubL = std::tanh(subL * subDepth * 1.45f) * 0.42f;
            const float safeSubR = std::tanh(subR * subDepth * 1.45f) * 0.42f;

            // Asymmetric tube soft saturation (adds warm 2nd even harmonic)
            const float bias = 0.14f * warmth;
            float satL = (std::tanh((inL + bias) * drive) - std::tanh(bias * drive)) / std::max(1.0f, drive * 0.72f);
            float satR = (std::tanh((inR + bias) * drive) - std::tanh(bias * drive)) / std::max(1.0f, drive * 0.72f);
            dcBlock_.processStereo(satL, satR);

            const float wL = inL * (1.0f - warmth * 0.55f) + satL * (warmth * 0.55f) + safeSubL;
            const float wR = inR * (1.0f - warmth * 0.55f) + satR * (warmth * 0.55f) + safeSubR;

            left[i] = inL * (1.0f - mix) + wL * mix;
            right[i] = inR * (1.0f - mix) + wR * mix;
        }
    }

private:
    float subEnv_ = 0.0f;
    float subPhase_ = 0.0f;
    asmr_detail::StereoBiquad lowExtract_;
    asmr_detail::StereoBiquad subSmooth_;
    asmr_detail::StereoBiquad dcBlock_;

    void updateFilters() {
        const float subHz = std::clamp(params_[2], 35.0f, 120.0f);
        lowExtract_.setLowpass(sampleRate_, 160.0f, 0.707f);
        subSmooth_.setLowpass(sampleRate_, subHz * 1.55f, 0.85f);
        dcBlock_.setHighpass(sampleRate_, 22.0f, 0.707f);
    }
};

// ============================================================================
// DIMENSION IV: TIME, LAYERING & HYPNOTIC RHYTHM (11 - 15)
// ============================================================================

/**
 * 11. Ping-Pong Layered Echo ("PingPongEcho")
 * p0 = delayMs [120..900], p1 = feedback [0..0.72], p2 = dampingHz [800..6000], p3 = wetMix [0..0.8]
 * Analog tape-damped left-right alternating call-and-response whisper echo.
 */
class PingPongEchoFilter final : public AsmrDspFilter {
public:
    PingPongEchoFilter(float delayMs, float feedback, float dampingHz, float wetMix)
            : AsmrDspFilter(delayMs, feedback, dampingHz, wetMix) {}

    const char* asmrType() const override { return "PingPongEcho"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        const size_t cap = static_cast<size_t>(std::ceil(sampleRate * 1.1f));
        lineL_.allocate(cap);
        lineR_.allocate(cap);
        dampLpL_.reset();
        dampLpR_.reset();
        mudHp_.reset();
        mudHp_.setHighpass(sampleRate, 120.0f, 0.707f);
        delayMsSmoother_.configure(0.08f, sampleRate);
        delayMsSmoother_.reset(std::clamp(params_[0], 80.0f, 1000.0f));
    }

protected:
    void onParamsUpdated() override {
        delayMsSmoother_.setTarget(std::clamp(params_[0], 80.0f, 1000.0f));
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float feedback = std::clamp(params_[1], 0.0f, 0.75f);
        const float dampHz = std::clamp(params_[2], 600.0f, 8000.0f);
        const float wetMix = std::clamp(params_[3], 0.0f, 0.85f);
        const float ms = sampleRate_ * 0.001f;

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];
            const float dSamples = delayMsSmoother_.next() * ms;

            const float tapL = lineL_.read(dSamples);
            const float tapR = lineR_.read(dSamples);

            // Tape-style progressive high-frequency softening & low mud trim per repeat
            float fbL = dampLpL_.process(tapL, sampleRate_, dampHz);
            float fbR = dampLpR_.process(tapR, sampleRate_, dampHz);
            mudHp_.processStereo(fbL, fbR);

            // Cross-feed L -> R -> L for natural alternating ear ping-pong
            const float monoSeed = 0.5f * (inL + inR);
            lineL_.push(monoSeed * 0.7f + inL * 0.3f + fbR * feedback);
            lineR_.push(fbL * feedback + inR * 0.2f);

            left[i] = inL + tapL * wetMix;
            right[i] = inR + tapR * wetMix;
        }
    }

private:
    ExpSmoother delayMsSmoother_;
    asmr_detail::FracDelayLine lineL_;
    asmr_detail::FracDelayLine lineR_;
    asmr_detail::OnePoleLp dampLpL_;
    asmr_detail::OnePoleLp dampLpR_;
    asmr_detail::StereoBiquad mudHp_;
};

/**
 * 12. Slowed + Pitch-Drop / Granular Melt ("GranularMelt")
 * p0 = pitchRatio [0.50..1.0], p1 = grainMs [40..240], p2 = meltWash [0..0.85], p3 = wetMix [0..1]
 * 4 overlapping Hann-windowed granular read heads creating syrupy slowed pitch-drop & dreamy cloud wash.
 */
class GranularMeltFilter final : public AsmrDspFilter {
public:
    GranularMeltFilter(float pitchRatio, float grainMs, float meltWash, float wetMix)
            : AsmrDspFilter(pitchRatio, grainMs, meltWash, wetMix) {}

    const char* asmrType() const override { return "GranularMelt"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        ringL_.allocate(static_cast<size_t>(sampleRate * 0.65f));
        ringR_.allocate(static_cast<size_t>(sampleRate * 0.65f));
        washLpL_.reset();
        washLpR_.reset();
        for (int g = 0; g < kNumGrains; ++g) {
            grainPhase_[g] = static_cast<float>(g) / static_cast<float>(kNumGrains);
            grainDelay_[g] = 480.0f + 90.0f * static_cast<float>(g);
        }
        prevWashL_ = prevWashR_ = 0.0f;
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        const float pitchRatio = std::clamp(params_[0], 0.50f, 1.0f);
        const float grainSec = std::clamp(params_[1], 35.0f, 260.0f) * 0.001f;
        const float meltWash = std::clamp(params_[2], 0.0f, 0.85f);
        const float wetMix = std::clamp(params_[3], 0.0f, 1.0f);

        const float grainSamples = std::max(256.0f, grainSec * sampleRate_);
        const float phaseStep = 1.0f / grainSamples;
        // Reading slower than write speed => delay grows by (1 - pitchRatio) per sample
        const float delayStep = 1.0f - pitchRatio;
        const float maxSafeDelay = static_cast<float>(ringL_.mask - 8);
        const float fbGain = meltWash * 0.56f;

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];

            ringL_.push(inL + prevWashL_ * fbGain);
            ringR_.push(inR + prevWashR_ * fbGain);

            float sumL = 0.0f;
            float sumR = 0.0f;
            for (int g = 0; g < kNumGrains; ++g) {
                grainPhase_[g] += phaseStep;
                if (grainPhase_[g] >= 1.0f) {
                    grainPhase_[g] -= 1.0f;
                    // Re-seed near recent audio with subtle stereo micro-offset
                    grainDelay_[g] = (12.0f + 6.0f * static_cast<float>(g) +
                                      10.0f * meltWash * std::abs(rng_.nextBipolar())) * (sampleRate_ * 0.001f);
                }
                const float win = 0.5f * (1.0f - std::cos(asmr_detail::kTwoPi * grainPhase_[g]));
                const float d = std::clamp(grainDelay_[g], 2.0f, maxSafeDelay);
                const float sL = ringL_.read(d);
                const float sR = ringR_.read(std::clamp(d + (g % 2 == 0 ? 48.0f : -36.0f), 2.0f, maxSafeDelay));
                sumL += sL * win;
                sumR += sR * win;
                grainDelay_[g] += delayStep;
            }

            // 4 Hann windows spaced 0.25 apart sum to constant 2.0
            sumL *= 0.5f;
            sumR *= 0.5f;

            const float meltCut = 8800.0f - meltWash * 5600.0f;
            prevWashL_ = washLpL_.process(sumL, sampleRate_, meltCut);
            prevWashR_ = washLpR_.process(sumR, sampleRate_, meltCut);

            left[i] = inL * (1.0f - wetMix) + prevWashL_ * wetMix;
            right[i] = inR * (1.0f - wetMix) + prevWashR_ * wetMix;
        }
    }

private:
    static constexpr int kNumGrains = 4;
    std::array<float, kNumGrains> grainPhase_{};
    std::array<float, kNumGrains> grainDelay_{};
    asmr_detail::FracDelayLine ringL_;
    asmr_detail::FracDelayLine ringR_;
    asmr_detail::OnePoleLp washLpL_;
    asmr_detail::OnePoleLp washLpR_;
    asmr_detail::FastRng rng_;
    float prevWashL_ = 0.0f;
    float prevWashR_ = 0.0f;
};

/**
 * 13. Breathing Envelope Modulator ("BreathingModulator")
 * p0 = breathsPerMin [3.5..12.0], p1 = inhaleRatio [0.25..0.60], p2 = depth [0..1], p3 = toneSweep [0..1]
 * Asymmetric deep-breathing tidal LFO (default 4s inhale / 6s exhale) softly co-modulating
 * lowpass brightness, stereo width bloom, and subtle volume wave.
 */
class BreathingModulatorFilter final : public AsmrDspFilter {
public:
    BreathingModulatorFilter(float bpm, float inhaleRatio, float depth, float toneSweep)
            : AsmrDspFilter(bpm, inhaleRatio, depth, toneSweep) {}

    const char* asmrType() const override { return "BreathingModulator"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        lpL_.reset();
        lpR_.reset();
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        const float bpm = std::clamp(params_[0], 3.0f, 15.0f);
        const float inhaleRatio = std::clamp(params_[1], 0.25f, 0.65f);
        const float depth = std::clamp(params_[2], 0.0f, 1.0f);
        const float toneSweep = std::clamp(params_[3], 0.0f, 1.0f);

        const float freqHz = bpm / 60.0f;
        const float phaseStep = freqHz / sampleRate_;

        float breath = 0.5f;
        float width = 1.0f;
        float lpAlpha = 1.0f;
        float amp = 1.0f;

        for (int i = 0; i < numFrames; ++i) {
            if ((i & 31) == 0) {
                // Smooth asymmetric breath curve in [0 (exhaled/warm) .. 1 (inhaled/open)]
                if (phase_ < inhaleRatio) {
                    const float u = phase_ / inhaleRatio;
                    breath = 0.5f - 0.5f * std::cos(asmr_detail::kPi * u);
                } else {
                    const float u = (phase_ - inhaleRatio) / (1.0f - inhaleRatio);
                    breath = 0.5f + 0.5f * std::cos(asmr_detail::kPi * u);
                }
                width = 1.0f - depth * 0.45f * (1.0f - breath);
                const float darkAmt = depth * toneSweep * (1.0f - breath);
                const float fc = 16500.0f * std::pow(0.095f, darkAmt);
                lpAlpha = asmr_detail::OnePoleLp::computeAlpha(sampleRate_, fc);
                amp = 1.0f - depth * 0.30f * (1.0f - breath);
            }
            phase_ += phaseStep;
            if (phase_ >= 1.0f) phase_ -= 1.0f;

            const float inL = left[i];
            const float inR = right[i];

            const float mid = 0.5f * (inL + inR);
            const float side = 0.5f * (inL - inR);
            float wL = lpL_.processAlpha(mid + side * width, lpAlpha);
            float wR = lpR_.processAlpha(mid - side * width, lpAlpha);

            left[i] = wL * amp;
            right[i] = wR * amp;
        }
    }

private:
    float phase_ = 0.0f;
    asmr_detail::OnePoleLp lpL_;
    asmr_detail::OnePoleLp lpR_;
};

/**
 * 14. Subtle Binaural Beats Layer ("BinauralBeats")
 * p0 = carrierHz [100..300], p1 = beatHz [1.0..14.0], p2 = level [0..0.25], p3 = warmth [0..1]
 * Injects warm low-carrier stereo pure tones (L = fc - df/2, R = fc + df/2) underneath the soundscape.
 */
class BinauralBeatsFilter final : public AsmrDspFilter {
public:
    BinauralBeatsFilter(float carrierHz, float beatHz, float level, float warmth)
            : AsmrDspFilter(carrierHz, beatHz, level, warmth) {}

    const char* asmrType() const override { return "BinauralBeats"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        levelSmoother_.configure(0.10f, sampleRate);
        levelSmoother_.reset(std::clamp(params_[2], 0.0f, 0.25f));
    }

protected:
    void onParamsUpdated() override {
        levelSmoother_.setTarget(std::clamp(params_[2], 0.0f, 0.25f));
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float carrier = std::clamp(params_[0], 80.0f, 350.0f);
        const float beat = std::clamp(params_[1], 0.5f, 18.0f);
        const float warmth = std::clamp(params_[3], 0.0f, 1.0f);

        const float freqL = std::max(40.0f, carrier - 0.5f * beat);
        const float freqR = carrier + 0.5f * beat;
        const float incL = asmr_detail::kTwoPi * freqL / sampleRate_;
        const float incR = asmr_detail::kTwoPi * freqR / sampleRate_;

        // Complex phasor recurrence eliminates 4x std::sin() per sample.
        float cL = std::cos(phaseL_), sL = std::sin(phaseL_);
        float cR = std::cos(phaseR_), sR = std::sin(phaseR_);
        const float dCL = std::cos(incL), dSL = std::sin(incL);
        const float dCR = std::cos(incR), dSR = std::sin(incR);
        const float harmGain = warmth * 0.28f;  // sin(2*p) = 2*sin(p)*cos(p)

        for (int i = 0; i < numFrames; ++i) {
            const float lvl = levelSmoother_.next();
            const float toneL = sL + harmGain * (sL * cL);
            const float toneR = sR + harmGain * (sR * cR);

            const float nextCL = cL * dCL - sL * dSL;
            const float nextSL = sL * dCL + cL * dSL;
            cL = nextCL;
            sL = nextSL;

            const float nextCR = cR * dCR - sR * dSR;
            const float nextSR = sR * dCR + cR * dSR;
            cR = nextCR;
            sR = nextSR;

            left[i] += toneL * lvl;
            right[i] += toneR * lvl;
        }
        phaseL_ = std::fmod(phaseL_ + incL * static_cast<float>(numFrames), asmr_detail::kTwoPi);
        phaseR_ = std::fmod(phaseR_ + incR * static_cast<float>(numFrames), asmr_detail::kTwoPi);
    }

private:
    float phaseL_ = 0.0f;
    float phaseR_ = 0.0f;
    ExpSmoother levelSmoother_;
};

/**
 * 15. Noise-Carrier Whisperizer Vocoder ("Whisperizer")
 * p0 = whisperMix [0..1], p1 = breathColor [0=warm pink..1=airy white],
 * p2 = articulation [0..1], p3 = airBoost [0..1]
 * 12-band Bark-spaced filterbank vocoder mapping input spectral envelopes onto stereo breath noise.
 */
class WhisperizerFilter final : public AsmrDspFilter {
public:
    WhisperizerFilter(float whisperMix, float breathColor, float articulation, float airBoost)
            : AsmrDspFilter(whisperMix, breathColor, articulation, airBoost) {}

    const char* asmrType() const override { return "Whisperizer"; }

    void prepare(float sampleRate) override {
        if (isPreparedFor(sampleRate)) return;
        DspFilter::prepare(sampleRate);
        static constexpr float kBandFreqs[kBands] = {
                180.0f, 320.0f, 500.0f, 760.0f, 1120.0f, 1600.0f,
                2250.0f, 3100.0f, 4200.0f, 5600.0f, 7400.0f, 9600.0f,
        };
        for (int b = 0; b < kBands; ++b) {
            analysis_[b].reset();
            synthesis_[b].reset();
            analysis_[b].setBandpass(sampleRate, kBandFreqs[b], 3.2f);
            synthesis_[b].setBandpass(sampleRate, kBandFreqs[b], 3.2f);
            envL_[b] = 0.0f;
            envR_[b] = 0.0f;
        }
        airShelf_.reset();
        updateAirShelf();
    }

protected:
    void onParamsUpdated() override {
        if (prepared_) updateAirShelf();
    }

    void processWet(float* left, float* right, int numFrames) override {
        const float mix = std::clamp(params_[0], 0.0f, 1.0f);
        const float color = std::clamp(params_[1], 0.0f, 1.0f);
        const float artic = std::clamp(params_[2], 0.0f, 1.0f);

        const float atkMs = 12.0f - artic * 9.0f;   // 3..12ms
        const float relMs = 45.0f - artic * 28.0f;  // 17..45ms
        const float atk = 1.0f - std::exp(-1.0f / (atkMs * 0.001f * sampleRate_));
        const float rel = 1.0f - std::exp(-1.0f / (relMs * 0.001f * sampleRate_));

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];

            const float carrierL = noiseL_.nextPink() * (1.0f - color) + noiseL_.nextWhite() * color;
            const float carrierR = noiseR_.nextPink() * (1.0f - color) + noiseR_.nextWhite() * color;

            float sumL = 0.0f;
            float sumR = 0.0f;
            for (int b = 0; b < kBands; ++b) {
                const float aL = std::abs(analysis_[b].processMonoL(inL));
                const float aR = std::abs(analysis_[b].processMonoR(inR));

                envL_[b] = asmr_detail::sanitize(envL_[b] + ((aL > envL_[b]) ? atk : rel) * (aL - envL_[b]));
                envR_[b] = asmr_detail::sanitize(envR_[b] + ((aR > envR_[b]) ? atk : rel) * (aR - envR_[b]));

                const float cL = synthesis_[b].processMonoL(carrierL);
                const float cR = synthesis_[b].processMonoR(carrierR);

                sumL += cL * envL_[b];
                sumR += cR * envR_[b];
            }

            // Compensate filterbank energy so whisper sits naturally alongside dry audio
            float wL = std::tanh(sumL * 4.8f);
            float wR = std::tanh(sumR * 4.8f);
            airShelf_.processStereo(wL, wR);

            left[i] = inL * (1.0f - mix) + wL * mix;
            right[i] = inR * (1.0f - mix) + wR * mix;
        }
    }

private:
    static constexpr int kBands = 12;
    std::array<asmr_detail::StereoBiquad, kBands> analysis_{};
    std::array<asmr_detail::StereoBiquad, kBands> synthesis_{};
    std::array<float, kBands> envL_{};
    std::array<float, kBands> envR_{};
    asmr_detail::PinkNoiseGen noiseL_;
    asmr_detail::PinkNoiseGen noiseR_;
    asmr_detail::StereoBiquad airShelf_;

    void updateAirShelf() {
        const float air = std::clamp(params_[3], 0.0f, 1.0f);
        airShelf_.setHighShelf(sampleRate_, 5500.0f, air * 5.5f);
    }
};

/**
 * Factory creating any of the 15 ASMR acoustic DSP filters by canonical type string.
 */
inline std::shared_ptr<AsmrDspFilter> createAsmrFilter(
        const std::string& type,
        float p0,
        float p1,
        float p2,
        float p3) {
    if (type == "BinauralOrbit") return std::make_shared<BinauralOrbitFilter>(p0, p1, p2, p3);
    if (type == "ProximityPull") return std::make_shared<ProximityPullFilter>(p0, p1, p2, p3);
    if (type == "OrganicDrift") return std::make_shared<OrganicDriftFilter>(p0, p1, p2, p3);
    if (type == "DopplerSweep") return std::make_shared<DopplerSweepFilter>(p0, p1, p2, p3);
    if (type == "OcclusionFilter") return std::make_shared<OcclusionFilter>(p0, p1, p2, p3);
    if (type == "BoneConduction") return std::make_shared<BoneConductionFilter>(p0, p1, p2, p3);
    if (type == "MicroSpaceReverb") return std::make_shared<MicroSpaceReverbFilter>(p0, p1, p2, p3);
    if (type == "ParallelIntimateComp") return std::make_shared<ParallelIntimateCompFilter>(p0, p1, p2, p3);
    if (type == "SilkyDeEsser") return std::make_shared<SilkyDeEsserFilter>(p0, p1, p2, p3);
    if (type == "TactileSubBass") return std::make_shared<TactileSubBassFilter>(p0, p1, p2, p3);
    if (type == "PingPongEcho") return std::make_shared<PingPongEchoFilter>(p0, p1, p2, p3);
    if (type == "GranularMelt") return std::make_shared<GranularMeltFilter>(p0, p1, p2, p3);
    if (type == "BreathingModulator") return std::make_shared<BreathingModulatorFilter>(p0, p1, p2, p3);
    if (type == "BinauralBeats") return std::make_shared<BinauralBeatsFilter>(p0, p1, p2, p3);
    if (type == "Whisperizer") return std::make_shared<WhisperizerFilter>(p0, p1, p2, p3);
    return nullptr;
}

}  // namespace dissolve::dsp
