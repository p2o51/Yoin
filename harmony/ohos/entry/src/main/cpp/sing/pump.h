// The worker's side of Sing: reads the song, brings it to 48 kHz, runs it through the vocal separation and fills a feed,
// a few seconds ahead of what is heard. The song always goes out; where the vocals can't be had (the separation failed,
// or can't keep up) it goes out as it is.
#pragma once

#include <algorithm>
#include <chrono>
#include <cstdint>
#include <memory>
#include <vector>

#include "feed.h"
#include "lineup.h"
#include "live_mix.h"
#include "resampler.h"

namespace yoin::sing {

// The song, decoded: stereo float on its own sample grid.
class PcmSource {
public:
    enum class Read { kData, kEnd, kError, kInterrupted };
    virtual ~PcmSource() = default;
    virtual int rate() const = 0;
    // Reads on from a place at or shortly before `frame`; false when that failed (error or interrupted).
    virtual bool SeekTo(int64_t frame) = 0;
    // Appends the next frames to `out`; `first` is the song frame of the first one. kEnd: nothing more, and `first` is
    // the song's length in frames.
    virtual Read ReadFrames(std::vector<float> *out, int64_t *first) = 0;
};

// The vocal separation, a step at a time.
class Separator {
public:
    static constexpr int kStep = 960;
    // Vocals come out this much later than the song went in.
    static constexpr int kDelay = 2048;
    // The vocals are good once this much went in (they are silent, then rough, at first).
    static constexpr int kWarmUp = kRate / 2;
    virtual ~Separator() = default;
    // Ready for a new run; false when it can't be had.
    virtual bool Start() = 0;
    // kStep frames in, kStep frames of vocals out. False: failed, Start() again.
    virtual bool Process(const float *song, float *vocals) = 0;
};

class Pump {
public:
    enum class Step {
        kMore,        // did something: call again
        kFull,        // the feed is full
        kDone,        // the song's end is in the feed
        kFailed,      // the song can't be read
        kInterrupted, // the read was broken off
    };

    Pump(PcmSource *source, Separator *separator)
        : source_(source), separator_(separator), resampler_(source->rate(), kRate),
          lineup_(LiveMixCore::kAvailabilityRampMs * kRate / 1000) {}

    // Fills `feed` from its start on. False when the source can't go there.
    bool Begin(Feed *feed) {
        feed_ = feed;
        lineup_.Begin(feed->start());
        song_.clear();
        // The separation warms up (and the resampler's filter fills) on what comes before; ahead of the song's first
        // frame that is silence.
        songAt_ = feed->start() - Separator::kWarmUp;
        ended_ = false;
        end_ = -1;
        failures_ = 0;
        // Slow at the old place says nothing about this one, which may lie before it.
        skipUntil_ = INT64_MIN;
        stepMs_ = 0;
        const int64_t from = resampler_.InputAt(std::max<int64_t>(0, songAt_));
        placed_ = false;
        warmFrom_ = songAt_;
        running_ = separator_ != nullptr && separator_->Start();
        return source_->SeekTo(from);
    }

    Step Run() {
        Block *block = feed_->Writable();
        if (block == nullptr) return Step::kFull;
        if (lineup_.Fill(block)) {
            feed_->Push();
            return Step::kMore;
        }
        if (lineup_.ended()) {
            feed_->SetDone();
            return Step::kDone;
        }
        if (static_cast<int>(song_.size() / 2) >= Separator::kStep) {
            Separate();
            return Step::kMore;
        }
        if (ended_) {
            // Silence after the end brings the last vocals out.
            song_.resize(Separator::kStep * 2, 0.0f);
            Separate();
            return Step::kMore;
        }
        return ReadOn();
    }

    // The song's length in frames at 48 kHz, once its end was read; -1 before.
    int64_t length() const { return end_; }
    // The separation was given up: the rest of the song plays as it is.
    bool vocalsLost() const { return failures_ >= kMaxFailures; }
    int64_t separatedSteps() const { return steps_; }
    double worstStepMs() const { return worstMs_; }

private:
    static constexpr int kMaxFailures = 3;
    // The feed is about to run dry while a step takes longer than it lasts: go without vocals for a while.
    static constexpr int64_t kBehindFrames = kRate / 4;
    static constexpr double kSlowStepMs = 16;
    static constexpr int64_t kSkipFrames = kRate * 10;

    Step ReadOn() {
        raw_.clear();
        int64_t first = 0;
        const PcmSource::Read got = source_->ReadFrames(&raw_, &first);
        if (got == PcmSource::Read::kError) return Step::kFailed;
        if (got == PcmSource::Read::kInterrupted) return Step::kInterrupted;
        if (got == PcmSource::Read::kEnd) {
            // Asked for a place past the end: nothing left to read.
            if (!placed_) return EndAt(first);
            const size_t before = song_.size() / 2;
            resampler_.Finish(first, &song_);
            Trim(before);
            return EndAt(first);
        }
        if (raw_.empty()) return Step::kMore;
        if (!placed_ && !Place(first)) return Step::kFailed;
        const size_t before = song_.size() / 2;
        resampler_.Process(raw_.data(), static_cast<int>(raw_.size() / 2), &song_);
        Trim(before);
        return Step::kMore;
    }

    Step EndAt(int64_t length) {
        end_ = std::max<int64_t>(0, resampler_.OutputAt(length));
        ended_ = true;
        lineup_.End(end_);
        return Step::kMore;
    }

    // The first frames after a seek say where they are; what is missing up to there is silence. False: they are nowhere
    // near the place asked for.
    bool Place(int64_t first) {
        placed_ = true;
        resampler_.Reset(first);
        const int64_t gap = resampler_.nextOutput() - songAt_;
        if (gap > kMaxGap) return false;
        if (gap > 0) song_.resize(song_.size() + static_cast<size_t>(gap) * 2, 0.0f);
        skip_ = std::max<int64_t>(0, -gap);
        return true;
    }

    // Drops what lies before the place asked for (it only filled the filter).
    void Trim(size_t from) {
        if (skip_ <= 0) return;
        const size_t have = song_.size() / 2 - from;
        const size_t drop = std::min(have, static_cast<size_t>(skip_));
        song_.erase(song_.begin() + from * 2, song_.begin() + (from + drop) * 2);
        skip_ -= static_cast<int64_t>(drop);
    }

    void Separate() {
        const float *in = song_.data();
        const int64_t at = songAt_;
        bool good = false;
        if (at >= skipUntil_) {
            if (skipUntil_ != INT64_MIN) {
                // Went without for a while: how fast it is now is measured anew.
                skipUntil_ = INT64_MIN;
                stepMs_ = 0;
            }
            if (Behind()) skipUntil_ = at + kSkipFrames;
        }
        if (at < skipUntil_) {
            // Warm again after the gap.
            warmFrom_ = at + Separator::kStep;
        } else {
            if (!running_ && !vocalsLost() && separator_ != nullptr) {
                running_ = separator_->Start();
                if (!running_) failures_++;
                warmFrom_ = at;
            }
            if (running_) {
                const auto t0 = std::chrono::steady_clock::now();
                good = separator_->Process(in, vocals_);
                const double ms =
                    std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
                stepMs_ += (ms - stepMs_) / 8;
                worstMs_ = std::max(worstMs_, ms);
                steps_++;
                if (good) {
                    if (++since_ > kForgiveSteps) failures_ = 0;
                } else {
                    running_ = false;
                    since_ = 0;
                    failures_++;
                    warmFrom_ = at + Separator::kStep;
                }
            }
        }
        // The song from the feed's start on.
        const int64_t mixFrom = std::max(at, lineup_.mixEnd());
        const int64_t mixTo = end_ >= 0 ? std::min(at + Separator::kStep, end_) : at + Separator::kStep;
        if (mixTo > mixFrom) lineup_.AddMix(in + (mixFrom - at) * 2, static_cast<int>(mixTo - mixFrom));
        // These vocals belong to frames [out, out + step).
        const int64_t out = at - Separator::kDelay;
        const int64_t to = out + Separator::kStep;
        const int64_t goodFrom = warmFrom_ + Separator::kWarmUp;
        for (int64_t n = lineup_.vocalEnd(); n < to;) {
            const bool known = good && n >= goodFrom;
            const int64_t change = known || !good ? to : std::min(to, goodFrom);
            lineup_.AddVocal(known ? vocals_ + (n - out) * 2 : nullptr, static_cast<int>(change - n));
            n = change;
        }
        song_.erase(song_.begin(), song_.begin() + Separator::kStep * 2);
        songAt_ += Separator::kStep;
    }

    bool Behind() const {
        return stepMs_ > kSlowStepMs && lineup_.next() - feed_->start() > Block::kFrames * 4 &&
            feed_->Buffered() < kBehindFrames;
    }

    static constexpr int64_t kMaxGap = kRate * 5;
    static constexpr int kForgiveSteps = 500;

    PcmSource *const source_;
    Separator *const separator_;
    Resampler resampler_;
    Lineup lineup_;
    Feed *feed_ = nullptr;
    std::vector<float> raw_;
    // Frames at 48 kHz not yet separated, the first at songAt_.
    std::vector<float> song_;
    int64_t songAt_ = 0;
    int64_t skip_ = 0;
    int64_t end_ = -1;
    bool placed_ = false;
    bool ended_ = false;
    bool running_ = false;
    int64_t warmFrom_ = 0;
    int64_t skipUntil_ = INT64_MIN;
    int failures_ = 0;
    int since_ = 0;
    int64_t steps_ = 0;
    double stepMs_ = 0;
    double worstMs_ = 0;
    float vocals_[Separator::kStep * 2];
};

} // namespace yoin::sing
