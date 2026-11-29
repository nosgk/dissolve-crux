#pragma once

#include <algorithm>
#include <cmath>

namespace dissolve::dsp {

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
    constexpr float kPi = 3.14159265358979323846f;
    const float clamped = std::clamp(pan, -1.0f, 1.0f);

    if (srcChannels == 1) {
        const float angle = (clamped + 1.0f) * (kPi * 0.25f);
        outL = inL * std::cos(angle);
        outR = inL * std::sin(angle);
        return;
    }

    if (clamped <= 0.0f) {
        const float x = clamped + 1.0f;
        const float angle = x * (kPi * 0.5f);
        outL = inL + inR * std::cos(angle);
        outR = inR * std::sin(angle);
    } else {
        const float angle = clamped * (kPi * 0.5f);
        outL = inL * std::cos(angle);
        outR = inR + inL * std::sin(angle);
    }
}

}  // namespace dissolve::dsp
