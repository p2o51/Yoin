// What changing over between the normal player and Sing's needs, so that neither a gap nor an echo nor a jump is heard:
// to know the line each of them plays along (which place of the song is heard at which time), and to move Sing's by
// part of a millisecond to some tenths of a second without anybody noticing much.
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <optional>
#include <utility>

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

// The song's own line as a caller on another thread is told it. A seek is only word left for the player: from that moment
// on the line of the place before is nobody's business, or the normal player would be sent after it. One lock for all.
class ToldLine {
public:
    // A seek was asked for ...
    void Sent() {
        ahead_++;
        line_ = NAN;
    }
    // ... and the player's thread goes there.
    void Taken() { ahead_--; }
    bool sent() const { return ahead_ > 0; }
    void Set(double line) { line_ = ahead_ > 0 ? NAN : line; }
    void Move(double ms) { line_ += ms; }
    // NAN while it isn't known.
    double ms() const { return line_; }

private:
    int ahead_ = 0;
    double line_ = NAN;
};

// Plays a source a little faster or slower until it is a number of frames further on or back, then passes it through
// again bit for bit. `Source` writes frames of interleaved stereo: void(float *out, int frames).
class Shifter {
public:
    // 0.35 %: six cents, for no more than some seconds.
    static constexpr double kSpeed = 0.0035;
    // The most to be asked for at once.
    static constexpr int kMaxShift = kRate / 10;

    // Goes `frames` further (or back), on top of what is still to go. The callback's.
    void Shift(int frames) { left_ += frames; }
    // Hands over what is still to go, in whole frames: the Slider does it sooner.
    int Rest() {
        const double whole = std::trunc(left_);
        left_ -= whole;
        return static_cast<int>(whole);
    }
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

// The same in a fraction of the time, for when somebody waits: a tenth of a second takes less than one. The song leaves
// out (or says again) some 10 ms every so often, always as much as makes the two ends fit best, and the last bit where
// it shows least; between those places it is played as it is, at its own pitch.
class Slider {
public:
    static constexpr int kMaxSlide = kRate / 2;
    // From one such place to the next.
    static constexpr int kEvery = kRate * 8 / 100;

    // Goes `frames` further (or back), on top of what is still to go. The callback's.
    void Slide(int frames) {
        left_ += frames;
        at_ = -1;
    }
    bool idle() const { return left_ == 0 && have_ == 0; }
    // Frames taken from the source that weren't played yet.
    int ahead() const { return have_; }
    // Lets those go, unplayed; how many they were.
    int Drop() {
        at_ = -1;
        return std::exchange(have_, 0);
    }

    template <typename Source> void Render(float *out, int frames, Source &&source) {
        while (frames > 0) {
            if (idle()) {
                source(out, frames);
                Remember(out, frames);
                return;
            }
            int n = std::min(frames, kChunk);
            if (left_ != 0) {
                if (wait_ == 0 && at_ < 0) {
                    const int most = std::abs(left_) > kMost ? kMost : kWindow + std::max(0, left_);
                    Fetch(most + kFade, source);
                    Choose();
                }
                if (wait_ == 0 && at_ == 0) {
                    Splice();
                    continue;
                }
                n = std::min(n, wait_ > 0 ? wait_ : at_);
                Fetch(n, source);
            } else {
                n = std::min(n, have_);
            }
            memcpy(out, future(), n * 2 * sizeof(float));
            memmove(queue_, queue_ + n * 2, (kPast + have_ - n) * 2 * sizeof(float));
            have_ -= n;
            if (wait_ > 0) {
                wait_ -= std::min(wait_, n);
            } else if (at_ > 0) {
                at_ -= n;
            }
            out += n * 2;
            frames -= n;
        }
    }

private:
    static constexpr int kFade = kRate * 12 / 1000;
    // Left out or said again at one place: from half of this on, so that a whole number of any tone from 133 Hz up fits.
    static constexpr int kMost = kRate * 15 / 1000;
    static constexpr int kPast = kMost;
    // How far ahead the best place for the last bit is looked for.
    static constexpr int kWindow = kRate * 8 / 100;
    static constexpr int kChunk = 480;

    float *future() { return queue_ + kPast * 2; }

    template <typename Source> void Fetch(int frames, Source &&source) {
        if (frames <= have_) return;
        source(future() + have_ * 2, frames - have_);
        have_ = frames;
    }

    // The last frames that went out: what is said again comes from there.
    void Remember(const float *out, int frames) {
        if (frames >= kPast) {
            memcpy(queue_, out + (frames - kPast) * 2, kPast * 2 * sizeof(float));
        } else {
            memmove(queue_, queue_ + frames * 2, (kPast - frames) * 2 * sizeof(float));
            memcpy(queue_ + (kPast - frames) * 2, out, frames * 2 * sizeof(float));
        }
    }

    // How the sound at `at` and the one `lag` further go together: `alike` is 1 for the same, 0 for strangers;
    // `apart` the size of what differs.
    struct Fit {
        float alike;
        float apart;
    };
    Fit Compare(int at, int lag, int stride) {
        const float *a = future() + at * 2;
        const float *b = a + lag * 2;
        float aa = 0, bb = 0, ab = 0;
        for (int i = 0; i < kFade * 2; i += stride * 2) {
            const float x = a[i] + a[i + 1], y = b[i] + b[i + 1];
            aa += x * x;
            bb += y * y;
            ab += x * y;
        }
        const float size = std::sqrt(aa * bb);
        return {size > 1e-9f ? ab / size : 1.0f, aa + bb - 2 * ab};
    }

    void Choose() {
        const int way = left_ < 0 ? -1 : 1;
        if (std::abs(left_) <= kMost) {
            // All that is left, to the frame: only the place can be chosen.
            lag_ = left_;
            at_ = 0;
            float best = INFINITY;
            for (int at = 0; at <= kWindow; at += kRate / 1000) {
                const float apart = Compare(at, lag_, 4).apart;
                if (apart < best) {
                    best = apart;
                    at_ = at;
                }
            }
            return;
        }
        at_ = 0;
        int lag = kMost;
        float best = -INFINITY;
        for (int l = kMost / 2; l <= kMost; l += 4) {
            const float alike = Compare(0, way * l, 4).alike;
            if (alike > best) {
                best = alike;
                lag = l;
            }
        }
        const int about = lag;
        best = -INFINITY;
        for (int l = std::max(kMost / 2, about - 3); l <= std::min(kMost, about + 3); l++) {
            const float alike = Compare(0, way * l, 1).alike;
            if (alike > best) {
                best = alike;
                lag = l;
            }
        }
        lag_ = way * lag;
    }

    // From here on the sound is the one `lag_` further, after a short crossfade.
    void Splice() {
        const float alike = std::clamp(Compare(0, lag_, 1).alike, 0.0f, 1.0f);
        const float *from = future();
        const float *to = from + lag_ * 2;
        for (int i = 0; i < kFade; i++) {
            const float b = (static_cast<float>(i) + 0.5f) / kFade;
            const float a = 1 - b;
            // As loud in between as at the ends, however alike they are.
            const float level = 1 / std::sqrt(a * a + b * b + 2 * a * b * alike);
            fade_[i * 2] = (from[i * 2] * a + to[i * 2] * b) * level;
            fade_[i * 2 + 1] = (from[i * 2 + 1] * a + to[i * 2 + 1] * b) * level;
        }
        // Back, that begins with what was played already.
        memmove(future(), to, (have_ - lag_) * 2 * sizeof(float));
        have_ -= lag_;
        memcpy(future(), fade_, sizeof fade_);
        left_ -= lag_;
        at_ = -1;
        wait_ = kEvery;
    }

    int left_ = 0;
    int have_ = 0;
    int at_ = -1; // the next splice, in frames from here; -1: not chosen yet
    int lag_ = 0;
    int wait_ = 0; // so much is played as it is first
    // kPast frames played already, then have_ frames of the source.
    float queue_[(kPast + kWindow + kMost * 2 + kFade + kChunk) * 2] = {};
    float fade_[kFade * 2];
};

} // namespace yoin::sing
