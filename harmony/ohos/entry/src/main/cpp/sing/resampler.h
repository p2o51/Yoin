// A streaming stereo resampler that always works on the song's own grid: output frame n is the song at n / outRate,
// whichever input frame the stream started from. So a decode that starts in the middle (a seek) gives the very samples
// the whole song would have there, once the filter has filled. Linear phase, no delay: Kaiser-windowed sinc, 32 zero
// crossings a side (flat to 20 kHz from 44.1 kHz, images and aliases below -90 dB).
#pragma once

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <numeric>
#include <vector>

namespace yoin::sing {

class Resampler {
public:
    Resampler(int inRate, int outRate) {
        const int g = std::gcd(inRate, outRate);
        up_ = outRate / g;
        down_ = inRate / g;
        if (identity()) return;
        // The cutoff is the lower rate's Nyquist; in input samples the filter widens with the ratio going down.
        const double stretch = std::max(1.0, static_cast<double>(down_) / up_);
        half_ = static_cast<int>(std::ceil(kCrossings * stretch));
        const int taps = 2 * half_;
        table_.resize(static_cast<size_t>(up_) * taps);
        const double i0 = Bessel(kBeta);
        for (int p = 0; p < up_; p++) {
            const double frac = static_cast<double>(p) / up_;
            double sum = 0;
            for (int k = 0; k < taps; k++) {
                // Input frame (floor + 1 - half_ + k) lies this far from the output's place, in input frames.
                const double d = (k + 1 - half_) - frac;
                const double x = d / stretch;
                const double w = d / half_;
                const double window = std::abs(w) >= 1 ? 0 : Bessel(kBeta * std::sqrt(1 - w * w)) / i0;
                const double sinc = std::abs(x) < 1e-12 ? 1 : std::sin(M_PI * x) / (M_PI * x);
                table_[static_cast<size_t>(p) * taps + k] = static_cast<float>(sinc * window);
                sum += sinc * window;
            }
            for (int k = 0; k < taps; k++) table_[static_cast<size_t>(p) * taps + k] /= static_cast<float>(sum);
        }
    }

    bool identity() const { return up_ == 1 && down_ == 1; }

    // Starts again at input frame `inFrame`; the first output is the first grid frame at or after it.
    void Reset(int64_t inFrame) {
        history_.clear();
        historyStart_ = inFrame;
        next_ = OutputAt(inFrame);
        if (!identity()) {
            // What came before is silence.
            history_.assign(static_cast<size_t>(half_) * 2, 0.0f);
            historyStart_ = inFrame - half_;
        }
    }

    // The next frame Process will write.
    int64_t nextOutput() const { return next_; }

    // ceil(inFrame * up / down): the first output frame at or after an input frame; also a length's output length.
    int64_t OutputAt(int64_t inFrame) const {
        const int64_t n = inFrame * up_;
        return n >= 0 ? (n + down_ - 1) / down_ : -((-n) / down_);
    }

    // The last input frame at or before an output frame.
    int64_t InputAt(int64_t outFrame) const {
        const int64_t n = outFrame * down_;
        return n >= 0 ? n / up_ : -((-n + up_ - 1) / up_);
    }

    // Takes `frames` of interleaved stereo and appends what can be computed to `out`.
    void Process(const float *in, int frames, std::vector<float> *out) {
        if (identity()) {
            out->insert(out->end(), in, in + static_cast<size_t>(frames) * 2);
            next_ += frames;
            return;
        }
        history_.insert(history_.end(), in, in + static_cast<size_t>(frames) * 2);
        const int taps = 2 * half_;
        const int64_t end = historyStart_ + static_cast<int64_t>(history_.size() / 2);
        while (true) {
            const int64_t num = next_ * down_;
            const int64_t base = InputAt(next_);
            const int phase = static_cast<int>(num - base * up_);
            const int64_t first = base + 1 - half_;
            if (first + taps > end) break;
            const float *x = history_.data() + (first - historyStart_) * 2;
            const float *h = table_.data() + static_cast<size_t>(phase) * taps;
            float l = 0, r = 0;
            for (int k = 0; k < taps; k++) {
                l += h[k] * x[2 * k];
                r += h[k] * x[2 * k + 1];
            }
            out->push_back(l);
            out->push_back(r);
            next_++;
        }
        // Keep only what later outputs read.
        const int64_t keep = InputAt(next_) + 1 - half_;
        if (keep > historyStart_ + kTrim) {
            history_.erase(history_.begin(), history_.begin() + (keep - historyStart_) * 2);
            historyStart_ = keep;
        }
    }

    // The song ends at input frame `endFrame`: writes the frames up to its end (silence follows it).
    void Finish(int64_t endFrame, std::vector<float> *out) {
        if (identity()) return;
        const int64_t last = OutputAt(endFrame);
        const std::vector<float> silence(static_cast<size_t>(half_ + 1) * 2, 0.0f);
        const size_t before = out->size() / 2;
        const int64_t at = next_;
        Process(silence.data(), half_ + 1, out);
        if (next_ > last) {
            out->resize((before + static_cast<size_t>(std::max<int64_t>(0, last - at))) * 2);
            next_ = std::max(at, last);
        }
    }

private:
    static constexpr int kCrossings = 32;
    static constexpr double kBeta = 9.0;
    static constexpr int64_t kTrim = 4096;

    static double Bessel(double x) {
        double sum = 1, term = 1;
        for (int k = 1; k < 60; k++) {
            term *= (x / (2 * k)) * (x / (2 * k));
            sum += term;
        }
        return sum;
    }

    int up_ = 1;
    int down_ = 1;
    int half_ = 0;
    std::vector<float> table_;
    std::vector<float> history_;
    int64_t historyStart_ = 0;
    int64_t next_ = 0;
};

} // namespace yoin::sing
