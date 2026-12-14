#pragma once

#include <cmath>
#include <cstdint>
#include <string>
#include <vector>

namespace dissolve::dsp {

/**
 * Immutable decoded 16-bit PCM audio buffer stored at native source sample rate.
 */
struct PcmClip {
    std::string key;
    int sampleRateHz = 44100;
    int channels = 2;
    int frameCount = 0;
    std::vector<int16_t> samples;

    static constexpr float kInvInt16 = 1.0f / 32768.0f;

    void readFrame(int64_t index, bool loopWrap, float& outL, float& outR) const {
        if (frameCount <= 0) {
            outL = 0.0f;
            outR = 0.0f;
            return;
        }

        int64_t idx = index;
        if (loopWrap) {
            idx = ((idx % frameCount) + frameCount) % frameCount;
        } else if (idx < 0 || idx >= frameCount) {
            outL = 0.0f;
            outR = 0.0f;
            return;
        }

        if (channels == 1) {
            const float v = static_cast<float>(samples[static_cast<size_t>(idx)]) * kInvInt16;
            outL = v;
            outR = v;
        } else {
            const size_t base = static_cast<size_t>(idx) * 2;
            outL = static_cast<float>(samples[base]) * kInvInt16;
            outR = static_cast<float>(samples[base + 1]) * kInvInt16;
        }
    }

    /**
     * 4-point Catmull-Rom cubic Hermite interpolation for pitch-shifted varispeed playback.
     */
    inline void sampleCubicHermite(double pos, bool loopWrap, float& outL, float& outR) const {
        if (frameCount <= 0) {
            outL = 0.0f;
            outR = 0.0f;
            return;
        }

        const int64_t i0 = (pos >= 0.0) ? static_cast<int64_t>(pos) : static_cast<int64_t>(std::floor(pos));
        const float t = static_cast<float>(pos - static_cast<double>(i0));

        // Fast interior path: avoids 4x bounds/modulo checks for >99.9% of samples.
        if (i0 >= 1 && i0 + 2 < frameCount) {
            const int16_t* data = samples.data();
            if (channels == 1) {
                const float ym1 = static_cast<float>(data[i0 - 1]);
                const float y0 = static_cast<float>(data[i0]);
                const float y1 = static_cast<float>(data[i0 + 1]);
                const float y2 = static_cast<float>(data[i0 + 2]);
                const float v = hermite(ym1, y0, y1, y2, t) * kInvInt16;
                outL = v;
                outR = v;
            } else {
                const size_t base = static_cast<size_t>(i0 - 1) * 2;
                outL = hermite(
                        static_cast<float>(data[base]),
                        static_cast<float>(data[base + 2]),
                        static_cast<float>(data[base + 4]),
                        static_cast<float>(data[base + 6]),
                        t) * kInvInt16;
                outR = hermite(
                        static_cast<float>(data[base + 1]),
                        static_cast<float>(data[base + 3]),
                        static_cast<float>(data[base + 5]),
                        static_cast<float>(data[base + 7]),
                        t) * kInvInt16;
            }
            return;
        }

        float lM1 = 0.0f, rM1 = 0.0f;
        float l0 = 0.0f, r0 = 0.0f;
        float l1 = 0.0f, r1 = 0.0f;
        float l2 = 0.0f, r2 = 0.0f;

        readFrame(i0 - 1, loopWrap, lM1, rM1);
        readFrame(i0, loopWrap, l0, r0);
        readFrame(i0 + 1, loopWrap, l1, r1);
        readFrame(i0 + 2, loopWrap, l2, r2);

        outL = hermite(lM1, l0, l1, l2, t);
        if (channels == 1) {
            outR = outL;
        } else {
            outR = hermite(rM1, r0, r1, r2, t);
        }
    }

private:
    static inline float hermite(float ym1, float y0, float y1, float y2, float t) {
        const float a = -0.5f * ym1 + 1.5f * y0 - 1.5f * y1 + 0.5f * y2;
        const float b = ym1 - 2.5f * y0 + 2.0f * y1 - 0.5f * y2;
        const float c = -0.5f * ym1 + 0.5f * y1;
        return ((a * t + b) * t + c) * t + y0;
    }
};

}  // namespace dissolve::dsp
