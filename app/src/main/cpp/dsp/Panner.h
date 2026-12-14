#pragma once

#include <algorithm>
#include <cmath>

namespace dissolve::dsp {

/**
 * Precomputed 2x2 panning matrix matching W3C Web Audio StereoPannerNode equal-power panning law.
 * Avoids recomputing std::cos/std::sin on every sample when pan is constant for a voice or block.
 */
struct StereoPanMatrix {
    float ll = 1.0f;
    float rl = 0.0f;
    float lr = 0.0f;
    float rr = 1.0f;

    inline void apply(float inL, float inR, float& outL, float& outR) const {
        outL = inL * ll + inR * rl;
        outR = inL * lr + inR * rr;
    }
};

inline StereoPanMatrix computeStereoPanMatrix(int srcChannels, float pan) {
    constexpr float kPi = 3.14159265358979323846f;
    const float clamped = std::clamp(pan, -1.0f, 1.0f);

    if (srcChannels == 1) {
        const float angle = (clamped + 1.0f) * (kPi * 0.25f);
        return StereoPanMatrix{std::cos(angle), 0.0f, std::sin(angle), 0.0f};
    }

    if (clamped <= 0.0f) {
        const float x = clamped + 1.0f;
        const float angle = x * (kPi * 0.5f);
        return StereoPanMatrix{1.0f, std::cos(angle), 0.0f, std::sin(angle)};
    } else {
        const float angle = clamped * (kPi * 0.5f);
        return StereoPanMatrix{std::cos(angle), 0.0f, std::sin(angle), 1.0f};
    }
}

/**
 * Exact W3C Web Audio StereoPannerNode equal-power panning law.
 */
inline void applyStereoPan(
        float inL,
        float inR,
        int srcChannels,
        float pan,
        float& outL,
        float& outR) {
    const StereoPanMatrix m = computeStereoPanMatrix(srcChannels, pan);
    m.apply(inL, inR, outL, outR);
}

}  // namespace dissolve::dsp
