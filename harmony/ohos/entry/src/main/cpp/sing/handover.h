// What changing over between the normal player and Sing's needs, so that neither a gap nor an echo nor a jump is heard:
// to know the line each of them plays along (which place of the song is heard at which time), and to move Sing's by
// part of a millisecond to some tens of them without anybody noticing.
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <optional>

#include "feed.h"

namespace yoin::sing {

// The output's line: the frame heard at clock zero, in ms, from the output's stamps. A stamp is renewed every 20 ms and
// is as old as its time says or older, never younger: the furthest line of several is the right one.
class LineMeter {
public:
    void Clear() { count_ = 0; }

    // `frame` was heard at `atNs`; `nowNs`: when it was asked.
    void Add(int64_t frame, int64_t atNs, int64_t nowNs) {
        Sample &s = samples_[count_ % kSamples];
        s.line = static_cast<double>(frame) * 1000 / kRate - static_cast<double>(atNs) / 1e6;
        s.asked = nowNs;
        count_++;
    }

    // Nothing until there is enough to go by.
    std::optional<double> LineMs(int64_t nowNs) const {
        double line = -INFINITY;
        int64_t first = nowNs;
        int used = 0;
        for (int64_t i = count_; i > 0 && count_ - i < kSamples; i--) {
            const Sample &s = samples_[(i - 1) % kSamples];
            if (nowNs - s.asked > kWindowNs) break;
            line = std::max(line, s.line);
            first = s.asked;
            used++;
        }
        if (used < kLeast || nowNs - first < kLeastNs) return std::nullopt;
        return line;
    }

private:
    static constexpr int kSamples = 128;
    static constexpr int kLeast = 12;
    static constexpr int64_t kLeastNs = 120000000;
    static constexpr int64_t kWindowNs = 300000000;
    struct Sample {
        double line = 0;
        int64_t asked = 0;
    };
    Sample samples_[kSamples];
    int64_t count_ = 0;
};

// Plays a source a little faster or slower until it is a number of frames further on or back, then passes it through
// again bit for bit. `Source` writes frames of interleaved stereo: void(float *out, int frames).
class Shifter {
public:
    // 0.35 %: six cents, for no more than some seconds.
    static constexpr double kSpeed = 0.0035;
    static constexpr int kMaxShift = kRate / 10;

    // Goes `frames` further (or back), on top of what is still to go. The callback's.
    void Shift(int frames) { left_ += std::clamp(frames, -kMaxShift, kMaxShift); }
    bool idle() const { return left_ == 0 && speed_ == 0 && have_ == 0; }
    // Frames taken from the source that weren't played yet.
    double ahead() const { return have_ > 0 ? have_ - at_ : 0; }

    template <typename Source> void Render(float *out, int frames, Source &&source) {
        while (frames > 0) {
            if (idle()) {
                source(out, frames);
                Remember(out, frames);
                return;
            }
            const int n = std::min(frames, kChunk);
            Move(out, n, source);
            out += n * 2;
            frames -= n;
        }
    }

private:
    static constexpr int kHalf = 16;
    static constexpr int kPhases = 256;
    static constexpr int kChunk = 480;
    // A quarter of a second from standing still to full speed.
    static constexpr double kAcceleration = kSpeed / (kRate / 4);

    struct Table {
        float h[kPhases + 1][kHalf * 2];
        Table() {
            for (int p = 0; p <= kPhases; p++) {
                double sum = 0;
                double w[kHalf * 2];
                for (int k = 0; k < kHalf * 2; k++) {
                    // From the frame at k to the place asked for, which lies between kHalf - 1 and kHalf.
                    const double x = k - (kHalf - 1) - static_cast<double>(p) / kPhases;
                    const double sinc = std::fabs(x) < 1e-9 ? 1 : std::sin(M_PI * x) / (M_PI * x);
                    const double u = x / kHalf;
                    const double window = std::fabs(u) >= 1 ? 0 : 0.42 + 0.5 * std::cos(M_PI * u) + 0.08 * std::cos(2 * M_PI * u);
                    w[k] = sinc * window;
                    sum += w[k];
                }
                for (int k = 0; k < kHalf * 2; k++) h[p][k] = static_cast<float>(w[k] / sum);
            }
        }
    };

    // The last frames that went out: the filter looks back at them.
    void Remember(const float *out, int frames) {
        if (frames >= kHalf) {
            memcpy(past_, out + (frames - kHalf) * 2, sizeof past_);
        } else {
            memmove(past_, past_ + frames * 2, (kHalf - frames) * 2 * sizeof(float));
            memcpy(past_ + (kHalf - frames) * 2, out, frames * 2 * sizeof(float));
        }
    }

    // queue_: kHalf frames played already, then have_ frames of the source, of which at_ are behind.
    template <typename Source> void Move(float *out, int frames, Source &&source) {
        if (have_ == 0) {
            memcpy(queue_, past_, sizeof past_);
            at_ = 0;
        }
        const bool moving = left_ != 0 || speed_ != 0;
        const int need = moving ? static_cast<int>(at_ + frames * (1 + kSpeed)) + kHalf + 2 : static_cast<int>(at_) + frames;
        if (need > have_) {
            source(queue_ + (kHalf + have_) * 2, need - have_);
            have_ = need;
        }
        for (int i = 0; i < frames; i++, out += 2) {
            const int whole = static_cast<int>(at_);
            const double part = at_ - whole;
            const float *q = queue_ + (whole + 1) * 2;
            if (part == 0) {
                out[0] = q[(kHalf - 1) * 2];
                out[1] = q[(kHalf - 1) * 2 + 1];
            } else {
                const double p = part * kPhases;
                const int row = static_cast<int>(p);
                const auto mix = static_cast<float>(p - row);
                const float *a = table_.h[row], *b = table_.h[row + 1];
                float l = 0, r = 0;
                for (int k = 0; k < kHalf * 2; k++) {
                    const float c = a[k] + (b[k] - a[k]) * mix;
                    l += c * q[k * 2];
                    r += c * q[k * 2 + 1];
                }
                out[0] = l;
                out[1] = r;
            }
            at_ += 1 + Step();
            if (left_ == 0 && speed_ == 0) at_ = std::round(at_);
        }
        // What is behind goes, but for what the filter looks back at.
        const int gone = std::min(static_cast<int>(at_), have_);
        memmove(queue_, queue_ + gone * 2, (kHalf + have_ - gone) * 2 * sizeof(float));
        have_ -= gone;
        at_ -= gone;
        if (have_ == 0) memcpy(past_, queue_, sizeof past_);
    }

    // How much faster the next frame goes; takes it off what is left.
    double Step() {
        if (left_ == 0 && speed_ == 0) return 0;
        const double way = left_ < 0 ? -1 : 1;
        const double brake = std::sqrt(2 * kAcceleration * std::fabs(left_));
        const double speed = std::min({speed_ * way + kAcceleration, kSpeed, brake});
        speed_ = way * std::max(speed, kAcceleration);
        if (std::fabs(speed_) >= std::fabs(left_)) {
            const double last = left_;
            left_ = 0;
            speed_ = 0;
            return last;
        }
        left_ -= speed_;
        return speed_;
    }

    const Table table_;
    double left_ = 0;
    double speed_ = 0;
    float past_[kHalf * 2] = {};
    float queue_[(kHalf * 3 + kChunk * 2 + 8) * 2] = {};
    int have_ = 0;
    double at_ = 0;
};

} // namespace yoin::sing
