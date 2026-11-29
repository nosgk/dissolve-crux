#pragma once

#include <cmath>
#include <complex>
#include <cstddef>
#include <vector>

namespace dissolve::dsp {

/**
 * Lightweight in-place Radix-2 Cooley-Tukey FFT for partitioned convolution reverb.
 */
class ComplexFft {
public:
    explicit ComplexFft(size_t size) : size_(size), bitReverse_(size) {
        size_t log2n = 0;
        while ((size_t{1} << log2n) < size_) {
            ++log2n;
        }
        for (size_t i = 0; i < size_; ++i) {
            size_t rev = 0;
            for (size_t b = 0; b < log2n; ++b) {
                if (i & (size_t{1} << b)) {
                    rev |= (size_t{1} << (log2n - 1 - b));
                }
            }
            bitReverse_[i] = rev;
        }

        constexpr double kTwoPi = 6.28318530717958647692;
        twiddlesFwd_.resize(size_ / 2);
        twiddlesInv_.resize(size_ / 2);
        for (size_t k = 0; k < size_ / 2; ++k) {
            const double angle = -kTwoPi * static_cast<double>(k) / static_cast<double>(size_);
            twiddlesFwd_[k] = std::complex<float>(
                    static_cast<float>(std::cos(angle)),
                    static_cast<float>(std::sin(angle)));
            twiddlesInv_[k] = std::complex<float>(
                    static_cast<float>(std::cos(-angle)),
                    static_cast<float>(std::sin(-angle)));
        }
    }

    size_t size() const { return size_; }

    void forward(std::vector<std::complex<float>>& data) const {
        transform(data, twiddlesFwd_, false);
    }

    void inverse(std::vector<std::complex<float>>& data) const {
        transform(data, twiddlesInv_, true);
    }

private:
    size_t size_;
    std::vector<size_t> bitReverse_;
    std::vector<std::complex<float>> twiddlesFwd_;
    std::vector<std::complex<float>> twiddlesInv_;

    void transform(
            std::vector<std::complex<float>>& data,
            const std::vector<std::complex<float>>& twiddles,
            bool normalize) const {
        for (size_t i = 0; i < size_; ++i) {
            const size_t j = bitReverse_[i];
            if (i < j) {
                std::swap(data[i], data[j]);
            }
        }

        for (size_t len = 2; len <= size_; len <<= 1) {
            const size_t halfLen = len >> 1;
            const size_t step = size_ / len;
            for (size_t i = 0; i < size_; i += len) {
                for (size_t j = 0; j < halfLen; ++j) {
                    const std::complex<float> w = twiddles[j * step];
                    const std::complex<float> u = data[i + j];
                    const std::complex<float> v = w * data[i + j + halfLen];
                    data[i + j] = u + v;
                    data[i + j + halfLen] = u - v;
                }
            }
        }

        if (normalize) {
            const float invN = 1.0f / static_cast<float>(size_);
            for (auto& c : data) {
                c *= invN;
            }
        }
    }
};

}  // namespace dissolve::dsp
