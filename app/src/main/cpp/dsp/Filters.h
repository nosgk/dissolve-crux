#pragma once

#include "Fft.h"
#include "Smoother.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <complex>
#include <cstdint>
#include <memory>
#include <mutex>
#include <random>
#include <vector>

namespace dissolve::dsp {

/**
 * Base class for all Soundscape DSP filters with click-free 0.3s active/bypass crossfade.
 */
class DspFilter {
public:
    virtual ~DspFilter() = default;

    virtual void prepare(float sampleRate) {
        sampleRate_ = sampleRate;
        bypassSmoother_.configure(0.3f, sampleRate);
        bypassSmoother_.reset(active_ ? 1.0f : 0.0f);
        dryScratch_.reserve(8192);
    }

    virtual void setActive(bool active) {
        active_ = active;
        bypassSmoother_.setTarget(active ? 1.0f : 0.0f);
    }

    bool isActive() const { return active_; }

    /**
     * Processes stereo buffers in-place with smooth wet/bypass crossfade.
     */
    void process(float* left, float* right, int numFrames) {
        if (numFrames <= 0) return;

        // Fast bypass path once crossfade has completely settled to inactive.
        if (!active_ && bypassSmoother_.isSettled(1e-5f) && bypassSmoother_.current() < 1e-5f) {
            return;
        }

        dryScratch_.resize(static_cast<size_t>(numFrames) * 2);
        for (int i = 0; i < numFrames; ++i) {
            dryScratch_[static_cast<size_t>(i) * 2] = left[i];
            dryScratch_[static_cast<size_t>(i) * 2 + 1] = right[i];
        }

        processWet(left, right, numFrames);

        for (int i = 0; i < numFrames; ++i) {
            const float wetWeight = bypassSmoother_.next();
            const float dryWeight = 1.0f - wetWeight;
            const float dryL = dryScratch_[static_cast<size_t>(i) * 2];
            const float dryR = dryScratch_[static_cast<size_t>(i) * 2 + 1];
            left[i] = dryL * dryWeight + left[i] * wetWeight;
            right[i] = dryR * dryWeight + right[i] * wetWeight;
        }
    }

protected:
    virtual void processWet(float* left, float* right, int numFrames) = 0;

    float sampleRate_ = 48000.0f;
    bool active_ = true;
    ExpSmoother bypassSmoother_;

private:
    std::vector<float> dryScratch_;
};

/**
 * 2nd-order RBJ biquad Lowpass / Highpass filter (Q = 1.0 matching Web Audio default).
 */
class BiquadFilter final : public DspFilter {
public:
    enum class Mode { Lowpass, Highpass };

    explicit BiquadFilter(Mode mode, float initialCutoffHz = 1000.0f)
            : mode_(mode), targetCutoffHz_(initialCutoffHz) {}

    void prepare(float sampleRate) override {
        DspFilter::prepare(sampleRate);
        cutoffSmoother_.configure(0.04f, sampleRate);
        cutoffSmoother_.reset(clampCutoff(targetCutoffHz_));
        resetState();
        updateCoefficients(cutoffSmoother_.current());
    }

    void setCutoffHz(float hz) {
        targetCutoffHz_ = hz;
        cutoffSmoother_.setTarget(clampCutoff(hz));
    }

    float cutoffHz() const { return targetCutoffHz_; }

    void resetState() {
        z1L_ = z2L_ = 0.0f;
        z1R_ = z2R_ = 0.0f;
    }

    inline void processSample(float& inOutL, float& inOutR) {
        const float fc = cutoffSmoother_.next();
        if (std::abs(fc - lastComputedCutoff_) > 0.05f) {
            updateCoefficients(fc);
        }

        const float inL = inOutL;
        const float outL = b0_ * inL + z1L_;
        z1L_ = b1_ * inL - a1_ * outL + z2L_;
        z2L_ = b2_ * inL - a2_ * outL;
        inOutL = outL;

        const float inR = inOutR;
        const float outR = b0_ * inR + z1R_;
        z1R_ = b1_ * inR - a1_ * outR + z2R_;
        z2R_ = b2_ * inR - a2_ * outR;
        inOutR = outR;
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        for (int i = 0; i < numFrames; ++i) {
            processSample(left[i], right[i]);
        }
    }

private:
    Mode mode_;
    float targetCutoffHz_;
    float lastComputedCutoff_ = -1.0f;
    ExpSmoother cutoffSmoother_;

    float b0_ = 1.0f, b1_ = 0.0f, b2_ = 0.0f;
    float a1_ = 0.0f, a2_ = 0.0f;
    float z1L_ = 0.0f, z2L_ = 0.0f;
    float z1R_ = 0.0f, z2R_ = 0.0f;

    float clampCutoff(float hz) const {
        const float maxSafe = std::max(100.0f, 0.45f * sampleRate_);
        return std::clamp(hz, 10.0f, maxSafe);
    }

    void updateCoefficients(float fc) {
        lastComputedCutoff_ = fc;
        constexpr float kTwoPi = 6.28318530717958647692f;
        constexpr float kQ = 1.0f;
        const float w0 = kTwoPi * fc / sampleRate_;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * kQ);
        const float a0 = 1.0f + alpha;
        const float invA0 = 1.0f / a0;

        if (mode_ == Mode::Lowpass) {
            b0_ = ((1.0f - cosW0) * 0.5f) * invA0;
            b1_ = (1.0f - cosW0) * invA0;
            b2_ = b0_;
        } else {
            b0_ = ((1.0f + cosW0) * 0.5f) * invA0;
            b1_ = (-(1.0f + cosW0)) * invA0;
            b2_ = b0_;
        }
        a1_ = (-2.0f * cosW0) * invA0;
        a2_ = (1.0f - alpha) * invA0;
    }
};

/**
 * Mid/Side Stereo Width filter algebraically identical to Web Audio mono+stereo blend.
 */
class StereoWidthFilter final : public DspFilter {
public:
    explicit StereoWidthFilter(float width = 1.0f) : targetWidth_(width) {}

    void prepare(float sampleRate) override {
        DspFilter::prepare(sampleRate);
        widthSmoother_.configure(0.05f, sampleRate);
        widthSmoother_.reset(std::clamp(targetWidth_, 0.0f, 1.0f));
    }

    void setWidth(float width) {
        targetWidth_ = std::clamp(width, 0.0f, 1.0f);
        widthSmoother_.setTarget(targetWidth_);
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        for (int i = 0; i < numFrames; ++i) {
            const float w = widthSmoother_.next();
            const float l = left[i];
            const float r = right[i];
            const float mid = 0.5f * (l + r);
            const float side = 0.5f * (l - r);
            left[i] = mid + w * side;
            right[i] = mid - w * side;
        }
    }

private:
    float targetWidth_;
    ExpSmoother widthSmoother_;
};

/**
 * Independent L/R fractional delay filter (Haas / stereo offset, 1..1000ms).
 */
class DelayFilter final : public DspFilter {
public:
    DelayFilter(float leftDelayMs = 1.0f, float rightDelayMs = 50.0f)
            : targetLeftMs_(leftDelayMs), targetRightMs_(rightDelayMs) {}

    void prepare(float sampleRate) override {
        DspFilter::prepare(sampleRate);
        const size_t minCap = static_cast<size_t>(std::ceil(sampleRate * 1.05f)) + 4;
        size_t pow2 = 1;
        while (pow2 < minCap) pow2 <<= 1;
        bufL_.assign(pow2, 0.0f);
        bufR_.assign(pow2, 0.0f);
        mask_ = pow2 - 1;
        writePos_ = 0;

        leftDelaySmoother_.configure(0.3f, sampleRate);
        rightDelaySmoother_.configure(0.3f, sampleRate);
        leftDelaySmoother_.reset(std::clamp(targetLeftMs_, 0.0f, 1000.0f));
        rightDelaySmoother_.reset(std::clamp(targetRightMs_, 0.0f, 1000.0f));
    }

    void setDelaysMs(float leftMs, float rightMs) {
        targetLeftMs_ = std::clamp(leftMs, 0.0f, 1000.0f);
        targetRightMs_ = std::clamp(rightMs, 0.0f, 1000.0f);
        leftDelaySmoother_.setTarget(targetLeftMs_);
        rightDelaySmoother_.setTarget(targetRightMs_);
    }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        if (bufL_.empty()) return;
        const float msToSamples = sampleRate_ * 0.001f;
        const float maxSamples = static_cast<float>(mask_ - 2);

        for (int i = 0; i < numFrames; ++i) {
            bufL_[writePos_] = left[i];
            bufR_[writePos_] = right[i];

            const float dL = std::clamp(leftDelaySmoother_.next() * msToSamples, 0.0f, maxSamples);
            const float dR = std::clamp(rightDelaySmoother_.next() * msToSamples, 0.0f, maxSamples);

            left[i] = readInterpolated(bufL_, writePos_, dL, mask_);
            right[i] = readInterpolated(bufR_, writePos_, dR, mask_);

            writePos_ = (writePos_ + 1) & mask_;
        }
    }

private:
    float targetLeftMs_;
    float targetRightMs_;
    ExpSmoother leftDelaySmoother_;
    ExpSmoother rightDelaySmoother_;
    std::vector<float> bufL_;
    std::vector<float> bufR_;
    size_t mask_ = 0;
    size_t writePos_ = 0;

    static inline float readInterpolated(
            const std::vector<float>& buf,
            size_t writePos,
            float delaySamples,
            size_t mask) {
        const auto intDelay = static_cast<size_t>(delaySamples);
        const float frac = delaySamples - static_cast<float>(intDelay);
        const size_t idx0 = (writePos - intDelay) & mask;
        const size_t idx1 = (idx0 - 1) & mask;
        return buf[idx0] * (1.0f - frac) + buf[idx1] * frac;
    }
};

/**
 * Precomputed partitioned frequency-domain impulse response for soundbank-reverb.
 */
struct ReverbIr {
    static constexpr size_t kBlockSize = 512;
    static constexpr size_t kFftSize = 1024;

    float sampleRate = 48000.0f;
    float timeSec = 1.0f;
    float decayRate = 1.0f;
    size_t numPartitions = 1;
    std::vector<std::complex<float>> spectraL;  // numPartitions * kFftSize
    std::vector<std::complex<float>> spectraR;  // numPartitions * kFftSize
};

/**
 * Generates normalized soundbank-reverb impulse response off the audio thread.
 */
inline std::shared_ptr<const ReverbIr> buildReverbIr(
        float sampleRate,
        float timeSec,
        float decayRate,
        uint64_t seed = 0x517cc1b727220a95ULL) {
    const float clampedTime = std::clamp(timeSec, 0.05f, 5.0f);
    const float clampedDecay = std::clamp(decayRate, 0.05f, 5.0f);
    const size_t irSamples = std::max<size_t>(
            1, static_cast<size_t>(std::llround(static_cast<double>(sampleRate) * clampedTime)));

    std::vector<float> irL(irSamples);
    std::vector<float> irR(irSamples);

    std::mt19937_64 rng(seed);
    std::uniform_real_distribution<float> dist(-1.0f, 1.0f);

    double sumPower = 0.0;
    const double invLen = 1.0 / static_cast<double>(irSamples);
    for (size_t i = 0; i < irSamples; ++i) {
        const double env = std::pow(std::max(0.0, 1.0 - static_cast<double>(i) * invLen), clampedDecay);
        const float l = static_cast<float>(dist(rng) * env);
        const float r = static_cast<float>(dist(rng) * env);
        irL[i] = l;
        irR[i] = r;
        sumPower += static_cast<double>(l) * l + static_cast<double>(r) * r;
    }

    // Exact W3C ConvolverNode RMS normalization formula.
    constexpr float kGainCalibration = 0.00125f;
    constexpr float kCalibrationRate = 44100.0f;
    constexpr float kMinPower = 0.000125f;

    float meanPower = static_cast<float>(std::sqrt(sumPower / (2.0 * static_cast<double>(irSamples))));
    if (meanPower < kMinPower) {
        meanPower = kMinPower;
    }
    const float scale = (kGainCalibration / meanPower) * (kCalibrationRate / sampleRate);

    for (size_t i = 0; i < irSamples; ++i) {
        irL[i] *= scale;
        irR[i] *= scale;
    }

    const size_t numPartitions = (irSamples + ReverbIr::kBlockSize - 1) / ReverbIr::kBlockSize;
    auto result = std::make_shared<ReverbIr>();
    result->sampleRate = sampleRate;
    result->timeSec = clampedTime;
    result->decayRate = clampedDecay;
    result->numPartitions = numPartitions;
    result->spectraL.resize(numPartitions * ReverbIr::kFftSize);
    result->spectraR.resize(numPartitions * ReverbIr::kFftSize);

    ComplexFft fft(ReverbIr::kFftSize);
    std::vector<std::complex<float>> workL(ReverbIr::kFftSize);
    std::vector<std::complex<float>> workR(ReverbIr::kFftSize);

    for (size_t p = 0; p < numPartitions; ++p) {
        std::fill(workL.begin(), workL.end(), std::complex<float>{0.0f, 0.0f});
        std::fill(workR.begin(), workR.end(), std::complex<float>{0.0f, 0.0f});

        const size_t offset = p * ReverbIr::kBlockSize;
        const size_t count = std::min(ReverbIr::kBlockSize, irSamples - offset);
        for (size_t k = 0; k < count; ++k) {
            workL[k] = std::complex<float>(irL[offset + k], 0.0f);
            workR[k] = std::complex<float>(irR[offset + k], 0.0f);
        }
        fft.forward(workL);
        fft.forward(workR);

        std::copy(workL.begin(), workL.end(), result->spectraL.begin() + static_cast<ptrdiff_t>(p * ReverbIr::kFftSize));
        std::copy(workR.begin(), workR.end(), result->spectraR.begin() + static_cast<ptrdiff_t>(p * ReverbIr::kFftSize));
    }

    return result;
}

/**
 * Uniform partitioned FFT convolution reverb matching soundbank-reverb topology:
 * dry + wet -> ConvolverNode -> 20kHz lowpass -> sum.
 */
class PartitionedReverbFilter final : public DspFilter {
public:
    PartitionedReverbFilter(float timeSec = 1.0f, float decayRate = 1.0f, float dryMix = 1.0f, float wetMix = 0.5f)
            : timeSec_(timeSec),
              decayRate_(decayRate),
              targetDry_(dryMix),
              targetWet_(wetMix),
              fft_(ReverbIr::kFftSize),
              wetLowpass_(BiquadFilter::Mode::Lowpass, 20000.0f) {}

    void prepare(float sampleRate) override {
        DspFilter::prepare(sampleRate);
        drySmoother_.configure(0.3f, sampleRate);
        wetSmoother_.configure(0.3f, sampleRate);
        drySmoother_.reset(std::clamp(targetDry_, 0.0f, 1.0f));
        wetSmoother_.reset(std::clamp(targetWet_, 0.0f, 1.0f));

        wetLowpass_.prepare(sampleRate);
        wetLowpass_.setCutoffHz(std::min(20000.0f, 0.45f * sampleRate));

        const size_t maxPartitions = static_cast<size_t>((5.0f * sampleRate) / ReverbIr::kBlockSize) + 4;
        fdlCapacity_ = maxPartitions;
        fdlL_.assign(fdlCapacity_ * ReverbIr::kFftSize, std::complex<float>{0.0f, 0.0f});
        fdlR_.assign(fdlCapacity_ * ReverbIr::kFftSize, std::complex<float>{0.0f, 0.0f});
        fdlHead_ = 0;

        overlapInL_.assign(ReverbIr::kFftSize, 0.0f);
        overlapInR_.assign(ReverbIr::kFftSize, 0.0f);
        wetQueueL_.assign(ReverbIr::kBlockSize, 0.0f);
        wetQueueR_.assign(ReverbIr::kBlockSize, 0.0f);
        workSpecL_.assign(ReverbIr::kFftSize, std::complex<float>{0.0f, 0.0f});
        workSpecR_.assign(ReverbIr::kFftSize, std::complex<float>{0.0f, 0.0f});
        accumSpecL_.assign(ReverbIr::kFftSize, std::complex<float>{0.0f, 0.0f});
        accumSpecR_.assign(ReverbIr::kFftSize, std::complex<float>{0.0f, 0.0f});
        blockCursor_ = 0;

        if (!ir_ || std::abs(ir_->sampleRate - sampleRate) > 1.0f) {
            ir_ = buildReverbIr(sampleRate, timeSec_, decayRate_);
        }
    }

    void setMix(float dryMix, float wetMix) {
        targetDry_ = std::clamp(dryMix, 0.0f, 1.0f);
        targetWet_ = std::clamp(wetMix, 0.0f, 1.0f);
        drySmoother_.setTarget(targetDry_);
        wetSmoother_.setTarget(targetWet_);
    }

    void setPreparedIr(std::shared_ptr<const ReverbIr> newIr) {
        if (!newIr) return;
        std::lock_guard<std::mutex> lock(pendingIrMutex_);
        pendingIr_ = std::move(newIr);
        hasPendingIr_.store(true, std::memory_order_release);
    }

    float timeSec() const { return timeSec_; }
    float decayRate() const { return decayRate_; }

protected:
    void processWet(float* left, float* right, int numFrames) override {
        if (hasPendingIr_.load(std::memory_order_acquire)) {
            std::unique_lock<std::mutex> lock(pendingIrMutex_, std::try_to_lock);
            if (lock.owns_lock() && pendingIr_) {
                timeSec_ = pendingIr_->timeSec;
                decayRate_ = pendingIr_->decayRate;
                ir_ = std::move(pendingIr_);
                hasPendingIr_.store(false, std::memory_order_release);
            }
        }
        if (!ir_ || fdlCapacity_ == 0) return;

        for (int i = 0; i < numFrames; ++i) {
            const float inL = left[i];
            const float inR = right[i];

            const float dryGain = drySmoother_.next();
            const float wetGain = wetSmoother_.next();

            overlapInL_[ReverbIr::kBlockSize + blockCursor_] = inL;
            overlapInR_[ReverbIr::kBlockSize + blockCursor_] = inR;

            float wetOutL = wetQueueL_[blockCursor_];
            float wetOutR = wetQueueR_[blockCursor_];
            wetLowpass_.processSample(wetOutL, wetOutR);

            left[i] = inL * dryGain + wetOutL * wetGain;
            right[i] = inR * dryGain + wetOutR * wetGain;

            ++blockCursor_;
            if (blockCursor_ == ReverbIr::kBlockSize) {
                convolveBlock();
                blockCursor_ = 0;
            }
        }
    }

private:
    float timeSec_;
    float decayRate_;
    float targetDry_;
    float targetWet_;
    ExpSmoother drySmoother_;
    ExpSmoother wetSmoother_;

    ComplexFft fft_;
    BiquadFilter wetLowpass_;
    std::shared_ptr<const ReverbIr> ir_;
    std::mutex pendingIrMutex_;
    std::shared_ptr<const ReverbIr> pendingIr_;
    std::atomic<bool> hasPendingIr_{false};

    size_t fdlCapacity_ = 0;
    size_t fdlHead_ = 0;
    std::vector<std::complex<float>> fdlL_;
    std::vector<std::complex<float>> fdlR_;

    std::vector<float> overlapInL_;
    std::vector<float> overlapInR_;
    std::vector<float> wetQueueL_;
    std::vector<float> wetQueueR_;
    size_t blockCursor_ = 0;

    std::vector<std::complex<float>> workSpecL_;
    std::vector<std::complex<float>> workSpecR_;
    std::vector<std::complex<float>> accumSpecL_;
    std::vector<std::complex<float>> accumSpecR_;

    void convolveBlock() {
        for (size_t k = 0; k < ReverbIr::kFftSize; ++k) {
            workSpecL_[k] = std::complex<float>(overlapInL_[k], 0.0f);
            workSpecR_[k] = std::complex<float>(overlapInR_[k], 0.0f);
        }
        fft_.forward(workSpecL_);
        fft_.forward(workSpecR_);

        // Shift second half into first half for next overlap-save block.
        std::copy(
                overlapInL_.begin() + static_cast<ptrdiff_t>(ReverbIr::kBlockSize),
                overlapInL_.end(),
                overlapInL_.begin());
        std::copy(
                overlapInR_.begin() + static_cast<ptrdiff_t>(ReverbIr::kBlockSize),
                overlapInR_.end(),
                overlapInR_.begin());

        // Store input block spectrum in FDL.
        const size_t slotOffset = fdlHead_ * ReverbIr::kFftSize;
        std::copy(workSpecL_.begin(), workSpecL_.end(), fdlL_.begin() + static_cast<ptrdiff_t>(slotOffset));
        std::copy(workSpecR_.begin(), workSpecR_.end(), fdlR_.begin() + static_cast<ptrdiff_t>(slotOffset));

        std::fill(accumSpecL_.begin(), accumSpecL_.end(), std::complex<float>{0.0f, 0.0f});
        std::fill(accumSpecR_.begin(), accumSpecR_.end(), std::complex<float>{0.0f, 0.0f});

        const size_t parts = std::min(ir_->numPartitions, fdlCapacity_);
        for (size_t p = 0; p < parts; ++p) {
            const size_t fdlIdx = (fdlHead_ + fdlCapacity_ - p) % fdlCapacity_;
            const size_t xBase = fdlIdx * ReverbIr::kFftSize;
            const size_t hBase = p * ReverbIr::kFftSize;
            for (size_t bin = 0; bin < ReverbIr::kFftSize; ++bin) {
                accumSpecL_[bin] += fdlL_[xBase + bin] * ir_->spectraL[hBase + bin];
                accumSpecR_[bin] += fdlR_[xBase + bin] * ir_->spectraR[hBase + bin];
            }
        }

        fft_.inverse(accumSpecL_);
        fft_.inverse(accumSpecR_);

        for (size_t k = 0; k < ReverbIr::kBlockSize; ++k) {
            wetQueueL_[k] = accumSpecL_[ReverbIr::kBlockSize + k].real();
            wetQueueR_[k] = accumSpecR_[ReverbIr::kBlockSize + k].real();
        }

        fdlHead_ = (fdlHead_ + 1) % fdlCapacity_;
    }
};

}  // namespace dissolve::dsp
