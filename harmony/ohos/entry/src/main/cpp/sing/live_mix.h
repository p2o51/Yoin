// Live Sing's arithmetic, frame by frame: the C++ port of :shared SingLiveMixCore and SingRampCurve, checked against
// the same golden vectors (shared/src/commonTest/resources/golden/sing-mix.json, harmony/test/sing/).
//
//     out = X - a * (1 - g) * V
//
// X is the song, V its vocals, g the vocal gain (the listener's level) and a the availability: 0 where V isn't in,
// 1 where it is. One thread (the audio callback); allocates nothing.
#pragma once

#include <algorithm>
#include <cstdint>

namespace yoin::sing {

enum class RampCurve : uint8_t { kLinear = 0, kEaseOutCubic = 1, kEaseInOut = 2 };

inline float EvaluateRamp(RampCurve curve, float t) {
    const float u = std::clamp(t, 0.0f, 1.0f);
    switch (curve) {
        case RampCurve::kLinear:
            return u;
        case RampCurve::kEaseOutCubic: {
            const float inv = 1.0f - u;
            return 1.0f - inv * inv * inv;
        }
        case RampCurve::kEaseInOut: {
            if (u < 0.5f) return 2.0f * u * u;
            const float k = -2.0f * u + 2.0f;
            return 1.0f - (k * k) * 0.5f;
        }
    }
    return u;
}

class LiveMixCore {
public:
    // Step()'s answer for a frame that plays the song untouched.
    static constexpr float kPass = -1.0f;
    // Availability (V in or not) glides over this long.
    static constexpr int kAvailabilityRampMs = 120;
    // Every slider move ramps over this long, so nothing clicks.
    static constexpr int kSliderRampMs = 20;
    // Sing on (1.0 to the vocal level) and off (back to 1.0).
    static constexpr int kCutInGlideMs = 950;
    static constexpr int kCutOutGlideMs = 750;

    void Configure(int rate) {
        if (rate <= 0) return;
        rate_ = rate;
        availabilityRampFrames_ = std::max(1, kAvailabilityRampMs * rate / 1000);
        availabilityStep_ = 1.0f / static_cast<float>(availabilityRampFrames_);
    }

    float gain() const { return gain_; }
    float availability() const { return availability_; }
    // Where V ends within this many frames, a starts down now.
    int availabilityRampFrames() const { return availabilityRampFrames_; }
    bool isRamping() const { return rampTotal_ > 0 && rampElapsed_ < rampTotal_; }

    // g is `value` at once, no glide.
    void SetGain(float value) {
        gain_ = value;
        rampStart_ = value;
        rampTarget_ = value;
        rampTotal_ = 0;
        rampElapsed_ = 0;
    }

    // g heads for `target` from where it is now; a glide too short for one frame lands at once.
    void StartRamp(float target, int ms, RampCurve curve) {
        const int samples = static_cast<int>(static_cast<int64_t>(ms) * rate_ / 1000);
        curve_ = curve;
        if (samples <= 0) {
            SetGain(target);
            return;
        }
        rampStart_ = gain_;
        rampTarget_ = target;
        rampTotal_ = samples;
        rampElapsed_ = 0;
    }

    // Sing cuts in: g from 1.0 (the song itself, so the switch is inaudible) down to `target`.
    void CutIn(float target) {
        gain_ = 1.0f;
        StartRamp(target, kCutInGlideMs, RampCurve::kEaseOutCubic);
    }

    // One frame: g and a move one step; the scale s = a * (1 - g) to take V out with, or kPass. `want`: V is in for
    // at least the ramp ahead. Where V isn't readable (`inVocal`) a falls to 0 at once: never subtract what isn't there.
    float Step(bool want, bool inVocal, bool inSong) {
        const float g = NextGain();
        availability_ = want ? std::min(1.0f, availability_ + availabilityStep_)
                             : std::max(0.0f, availability_ - availabilityStep_);
        if (availability_ > 0.0f && inVocal && inSong) return availability_ * (1.0f - g);
        if (availability_ > 0.0f && !inVocal) availability_ = 0.0f;
        return kPass;
    }

    // Availability at once, for a cut where nothing is heard (a new place in the song, faded in from silence).
    void SetAvailability(float value) { availability_ = value; }

private:
    float NextGain() {
        if (rampTotal_ > 0 && rampElapsed_ < rampTotal_) {
            rampElapsed_++;
            if (rampElapsed_ >= rampTotal_) {
                rampTotal_ = 0;
                gain_ = rampTarget_;
            } else {
                const float progress =
                    EvaluateRamp(curve_, static_cast<float>(rampElapsed_) / static_cast<float>(rampTotal_));
                gain_ = rampStart_ + (rampTarget_ - rampStart_) * progress;
            }
        }
        return gain_;
    }

    int rate_ = 0;
    float gain_ = 1.0f;
    float rampStart_ = 1.0f;
    float rampTarget_ = 1.0f;
    int rampTotal_ = 0;
    int rampElapsed_ = 0;
    RampCurve curve_ = RampCurve::kLinear;
    float availability_ = 0.0f;
    int availabilityRampFrames_ = 1;
    float availabilityStep_ = 1.0f;
};

// X - s * V, clipped to full scale.
inline float MixSample(float x, float scale, float vocal) { return std::clamp(x - scale * vocal, -1.0f, 1.0f); }

} // namespace yoin::sing
