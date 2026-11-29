#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace dissolve::dsp {

/**
 * First-order exponential parameter smoother matching Web Audio setTargetAtTime.
 */
class ExpSmoother {
public:
    void configure(float tauSeconds, float sampleRate) {
        if (tauSeconds <= 0.0f || sampleRate <= 0.0f) {
            alpha_ = 1.0f;
        } else {
            alpha_ = 1.0f - std::exp(-1.0f / (tauSeconds * sampleRate));
        }
    }

    void reset(float value) {
        current_ = value;
        target_ = value;
    }

    void setTarget(float target) {
        target_ = target;
    }

    float next() {
        current_ += alpha_ * (target_ - current_);
        return current_;
    }

    float current() const { return current_; }
    float target() const { return target_; }

    bool isSettled(float eps = 1e-5f) const {
        return std::abs(target_ - current_) <= eps;
    }

private:
    float alpha_ = 1.0f;
    float current_ = 0.0f;
    float target_ = 0.0f;
};

/**
 * Sample-accurate linear gain ramp matching Web Audio linearRampToValueAtTime.
 */
class LinearRamp {
public:
    void reset(float value) {
        current_ = value;
        target_ = value;
        step_ = 0.0f;
        remainingSamples_ = 0;
    }

    void rampTo(float target, float durationSeconds, float sampleRate) {
        target_ = target;
        if (durationSeconds <= 0.0f || sampleRate <= 0.0f) {
            current_ = target;
            step_ = 0.0f;
            remainingSamples_ = 0;
            return;
        }
        const int64_t samples = static_cast<int64_t>(std::llround(durationSeconds * sampleRate));
        if (samples <= 0) {
            current_ = target;
            step_ = 0.0f;
            remainingSamples_ = 0;
            return;
        }
        remainingSamples_ = samples;
        step_ = (target_ - current_) / static_cast<float>(samples);
    }

    float next() {
        if (remainingSamples_ > 0) {
            current_ += step_;
            --remainingSamples_;
            if (remainingSamples_ == 0) {
                current_ = target_;
                step_ = 0.0f;
            }
        }
        return current_;
    }

    float current() const { return current_; }
    float target() const { return target_; }
    bool isRamping() const { return remainingSamples_ > 0; }

private:
    float current_ = 1.0f;
    float target_ = 1.0f;
    float step_ = 0.0f;
    int64_t remainingSamples_ = 0;
};

}  // namespace dissolve::dsp
