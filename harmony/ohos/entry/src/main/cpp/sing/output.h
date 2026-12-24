// What the audio callback runs: takes frames from the feed in hand, takes the vocals out at the listener's level
// (live_mix.h) and applies the volume. It never waits, locks or allocates; everything it is told comes through atomics.
//
// Sound starts and stops only along a 10 ms edge, so nothing clicks: a seek (the old place fades out, the new one in,
// once it has enough prepared) and a feed that runs dry go to silence that way. The start of a song and its end are
// played as they are; a pause halts the output itself (player.cpp).
//
// Sing comes on while the normal player plays: then the output is held (silent) until it can start exactly where that
// one is, and fades in. Two counts follow: frames handed over (what the system's stamps speak of), and frames of sound
// made, which run ahead or behind once the line was moved (handover.h).
#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>

#include "feed.h"
#include "handover.h"
#include "live_mix.h"

namespace yoin::sing {

class Output {
public:
    static constexpr int kEdgeFrames = kRate / 100;
    static constexpr int kVolumeRampFrames = kRate / 50;
    // A feed is taken up once it holds this much, and again after it ran dry.
    static constexpr int64_t kPrimedFrames = kRate * 3 / 10;
    static constexpr int64_t kRefillFrames = kRate / 2;

    Output() { mix_.Configure(kRate); }

    // ---- told by the player's thread ----

    // Plays `feed` as soon as a callback finds it primed; the one before sounds on till then (unless CutOld), and is out
    // of use once Unused() says so.
    void SetFeed(Feed *feed) {
        cutOld_.store(false);
        pending_.store(feed);
    }
    // The new feed takes long: the old place goes silent now.
    void CutOld() { cutOld_.store(true); }
    void SetPlaying(bool playing) { playing_.store(playing); }
    // The output stands still and what it still held was thrown away: the next callback starts from silence.
    void StartFromSilence() { fromSilence_.store(true); }
    void SetVolume(float volume) { volumeTarget_.store(volume, std::memory_order_relaxed); }

    // The vocal level heads for `gain` over `ms`; `cutIn` starts it from 1.0 (Sing coming on).
    void SetLevel(float gain, int ms, RampCurve curve, bool cutIn) {
        uint32_t bits;
        memcpy(&bits, &gain, 4);
        levelSerial_ = (levelSerial_ + 1) & 0xFFF;
        level_.store(static_cast<uint64_t>(bits) << 32 | static_cast<uint64_t>(ms & 0xFFFF) << 16 |
                static_cast<uint64_t>(curve) << 13 | static_cast<uint64_t>(cutIn) << 12 | levelSerial_,
            std::memory_order_release);
    }

    // Before the first callback: silence, until Join().
    void Hold() { held_.store(true); }
    // Not to be joined after all: plays as without Hold().
    void LetGo() { held_.store(false); }
    // Held: starts as soon as it can, with the song frame `line` further than the output's own count (frames handed
    // over), and fades in over `fadeFrames`. May be corrected until then.
    void Join(int64_t line, int fadeFrames) {
        joinFade_.store(fadeFrames);
        line_.store(line);
    }
    bool held() const { return held_.load(std::memory_order_acquire); }
    // Held: not at that line after all; silent until the next Join().
    void Disarm() { line_.store(kNoLine); }
    // Everything heads for `level` (0 or 1) in a straight line over `frames`.
    void Fade(float level, int frames) {
        fadeSerial_ = (fadeSerial_ + 1) & 0xFF;
        fade_.store(static_cast<uint32_t>(frames) << 9 | static_cast<uint32_t>(level > 0.5f) << 8 | fadeSerial_);
    }
    // Moves the song `frames` further on (or back): unheard, over some seconds ...
    void Shift(int frames) {
        asked_.fetch_add(frames);
        shift_.fetch_add(frames);
    }
    // ... or as good as unheard, in a small part of that; what is left of a shift goes that way too.
    void Slide(int frames) {
        asked_.fetch_add(frames);
        slide_.fetch_add(frames);
        hurry_.store(true);
    }

    // ---- asked by the player's thread ----

    // Whether the callback can no longer touch `feed`, which SetFeed replaced when `epoch()` was `since`.
    bool Unused(const Feed *feed, uint32_t since) const {
        // First: a callback that could still have read it as pending is over (then `current_` says whether it took it).
        const uint32_t now = epoch_.load();
        if ((now & 1) != 0 && now == since) return false;
        return feed != pending_.load() && feed != current_.load();
    }
    uint32_t epoch() const { return epoch_.load(); }
    const Feed *current() const { return current_.load(); }
    // The feed in hand ran dry before the song's end and waits to be refilled.
    bool starving() const { return starving_.load(std::memory_order_acquire); }
    uint32_t starvations() const { return starvations_.load(std::memory_order_relaxed); }
    // The last frame of the song was handed over.
    bool finished() const { return finished_.load(std::memory_order_acquire); }
    // Vocals were taken out of what plays (the first time after a feed was taken up).
    bool engaged() const { return engaged_.load(std::memory_order_acquire); }
    // Frames handed over since the start, silence included.
    int64_t written() const { return written_.load(std::memory_order_acquire); }
    // Frames of sound made: what takenAt() and SongFrameAt() count in.
    int64_t made() const { return made_.load(std::memory_order_acquire); }
    // The frame made that was handed over as number `written`.
    int64_t MadeAt(int64_t written) const {
        const uint32_t end = pairCount_.load(std::memory_order_acquire);
        int64_t at = written;
        for (uint32_t i = end; i > 0 && end - i < kNotes - 8; i--) {
            const Pair &p = pairs_[(i - 1) % kNotes];
            const int64_t w = p.written.load(std::memory_order_relaxed);
            at = p.made.load(std::memory_order_relaxed) + written - w;
            if (w <= written) break;
        }
        std::atomic_thread_fence(std::memory_order_acquire);
        if (pairCount_.load(std::memory_order_relaxed) - end >= 8) return MadeAt(written);
        return at;
    }

    // How far the song is still to move after the frame made that was handed over as number `written`.
    int64_t ToMove(int64_t made, int64_t written) const { return asked_.load() - (made - written); }
    // It has moved as far as it was told to.
    bool settled() const { return std::llabs(asked_.load() - moved_.load(std::memory_order_acquire)) <= 1; }

    // Where in the sound made the feed in hand took over.
    int64_t takenAt() const { return takenAt_.load(std::memory_order_acquire); }

    // The song frame that is `made` frames into the sound, -1 before the first feed was taken up.
    int64_t SongFrameAt(int64_t made) const {
        const uint32_t end = noteCount_.load(std::memory_order_acquire);
        int64_t at = -1;
        for (uint32_t i = end; i > 0 && end - i < kNotes - 8; i--) {
            const Note &n = notes_[(i - 1) % kNotes];
            const int64_t w = n.made.load(std::memory_order_relaxed);
            const int64_t song = n.song.load(std::memory_order_relaxed);
            at = song;
            if (w <= made) {
                if (n.moving.load(std::memory_order_relaxed)) at += made - w;
                break;
            }
        }
        std::atomic_thread_fence(std::memory_order_acquire);
        // The callback went round while this was read: only the newest note is safe.
        if (noteCount_.load(std::memory_order_relaxed) - end >= 8) return SongFrameAt(made);
        return at;
    }

    // ---- the audio callback ----

    // Writes `frames` of interleaved stereo.
    void Render(float *out, int frames) {
        epoch_.fetch_add(1);
        const int64_t base = written_.load(std::memory_order_relaxed);
        // The old place's sound taken ahead goes with the rest of it.
        if (fromSilence_.load()) asked_.fetch_add(slider_.Drop());
        if (const int by = shift_.exchange(0); by != 0) shifter_.Shift(by);
        if (hurry_.exchange(false)) slider_.Slide(slide_.exchange(0) + shifter_.Rest());
        WritePair(base, PlayedOfMade());
        shifter_.Render(out, frames, [this](float *to, int n) {
            slider_.Render(to, n, [this](float *into, int m) { Make(into, m); });
        });
        Envelope(out, frames);
        written_.store(base + frames, std::memory_order_release);
        moved_.store(PlayedOfMade() - (base + frames), std::memory_order_release);
        epoch_.fetch_add(1);
    }

    static bool Primed(const Feed *feed, int64_t frames) { return feed->done() || feed->Buffered() >= frames; }

private:
    static constexpr uint32_t kNotes = 64;
    struct Note {
        std::atomic<int64_t> made{0};
        std::atomic<int64_t> song{0};
        std::atomic<bool> moving{false};
    };
    struct Pair {
        std::atomic<int64_t> written{0};
        std::atomic<int64_t> made{0};
    };
    static constexpr int64_t kNoLine = INT64_MIN;

    // The frame made that goes out next: the shifter and the slider hold some that were taken ahead.
    int64_t PlayedOfMade() const {
        return made_.load(std::memory_order_relaxed) - std::llround(shifter_.ahead()) - slider_.ahead();
    }

    // The next frames of sound.
    void Make(float *out, int frames) {
        Feed *const pending = pending_.load();
        const bool playing = playing_.load();
        if (held_.load() && !Joined(pending)) {
            memset(out, 0, sizeof(float) * 2 * static_cast<size_t>(frames));
            made_.store(made_.load(std::memory_order_relaxed) + frames, std::memory_order_release);
            return;
        }
        if (fromSilence_.exchange(false)) edge_ = 0;
        TakeLevel();
        const float target = volumeTarget_.load(std::memory_order_relaxed);
        if (edge_ == 0) {
            // Nothing sounds: at once.
            volume_ = volumeEnd_ = target;
            volumeLeft_ = 0;
        } else if (target != volumeEnd_) {
            volumeEnd_ = target;
            volumeStep_ = (target - volume_) / kVolumeRampFrames;
            volumeLeft_ = kVolumeRampFrames;
        }
        Feed *feed = current_.load(std::memory_order_relaxed);
        const bool stale = pending != feed && pending != nullptr;
        const bool changing = stale && Primed(pending, kPrimedFrames);
        const bool cut = stale && cutOld_.load();
        bool done = feed != nullptr && feed->done();
        int64_t left = feed != nullptr ? feed->Buffered() - at_ : 0;
        if (starved_ && (done || left >= kRefillFrames)) starved_ = false;
        const int64_t base = made_.load(std::memory_order_relaxed);
        bool changed = !changing;
        for (int i = 0; i < frames; i++, out += 2) {
            if (volumeLeft_ > 0) volume_ = --volumeLeft_ == 0 ? volumeEnd_ : volume_ + volumeStep_;
            bool ended = done && left == 0;
            if (!changed && (edge_ == 0 || feed == nullptr || ended)) {
                // Silence (or the old song's end) reached: the new place starts here.
                feed = pending;
                takenAt_.store(base + i, std::memory_order_release);
                current_.store(feed);
                done = feed->done();
                left = feed->Buffered();
                ended = done && left == 0;
                at_ = 0;
                head_ = feed->start();
                changed = true;
                starved_ = false;
                finished_.store(false, std::memory_order_relaxed);
                engaged_.store(false, std::memory_order_relaxed);
                const Block *b = feed->Front();
                mix_.SetAvailability(b != nullptr && (b->marks[0] & kVocalWant) != 0 ? 1.0f : 0.0f);
                edge_ = playing && feed->start() == 0 ? kEdgeFrames : 0;
            }
            const bool dry = !done && left <= edge_;
            // An old place that fell silent stays silent.
            const bool over = stale && feed != pending && (cut || edge_ == 0);
            const bool sound = playing && changed && feed != nullptr && !starved_ && !dry && !ended && !over;
            if (sound && edge_ < kEdgeFrames) edge_++;
            if (!sound && edge_ > 0 && !ended) edge_--;
            const bool moving = feed != nullptr && !ended && left > 0 && (sound || edge_ > 0);
            if (feed != nullptr && !moving && !ended && dry && playing && changed && !starved_ && !over) {
                starved_ = true;
                starvations_.fetch_add(1, std::memory_order_relaxed);
            }
            if (moving != moving_ || feed != noted_) WriteNote(base + i, SongFrame(feed), moving);
            moving_ = moving;
            noted_ = feed;
            if (!moving) {
                out[0] = 0;
                out[1] = 0;
                continue;
            }
            const Block *b = feed->Front();
            const float *x = b->mix + 2 * at_;
            const uint8_t mark = b->marks[at_];
            const float s = mix_.Step((mark & kVocalWant) != 0, (mark & kVocalIn) != 0, true);
            float l = x[0], r = x[1];
            if (s != LiveMixCore::kPass) {
                const float *v = b->vocal + 2 * at_;
                l = MixSample(l, s, v[0]);
                r = MixSample(r, s, v[1]);
                if (s > 0) engaged_.store(true, std::memory_order_relaxed);
            }
            const float level = edge_ == kEdgeFrames ? volume_ : volume_ * static_cast<float>(edge_) / kEdgeFrames;
            out[0] = l * level;
            out[1] = r * level;
            head_ = b->start + at_ + 1;
            left--;
            if (++at_ == b->frames) {
                feed->Pop();
                at_ = 0;
            }
        }
        made_.store(base + frames, std::memory_order_release);
        starving_.store(starved_, std::memory_order_release);
        finished_.store(feed != nullptr && done && left == 0, std::memory_order_release);
    }

    // Held: whether this callback starts to play, with `feed` stood exactly at the line's place. What lies before that
    // place is let go meanwhile, so the worker goes on past it.
    bool Joined(Feed *feed) {
        if (feed != current_.load(std::memory_order_relaxed)) {
            current_.store(feed);
            at_ = 0;
            head_ = feed->start();
            moving_ = false;
            noted_ = nullptr;
        }
        const int64_t line = line_.load();
        if (line == kNoLine || feed == nullptr) return false;
        const bool done = feed->done();
        const int64_t base = made_.load(std::memory_order_relaxed);
        const int64_t place = base + line;
        const Block *b = feed->Front();
        while (b != nullptr && b->start + b->frames <= place) {
            head_ = b->start + b->frames;
            feed->Pop();
            b = feed->Front();
        }
        if (b == nullptr || b->start > place) return false;
        if (!done && b->start + feed->Buffered() < place + kPrimedFrames) return false;
        at_ = static_cast<int>(place - b->start);
        head_ = place;
        takenAt_.store(base, std::memory_order_release);
        starved_ = false;
        finished_.store(false, std::memory_order_relaxed);
        engaged_.store(false, std::memory_order_relaxed);
        mix_.SetAvailability((b->marks[at_] & kVocalWant) != 0 ? 1.0f : 0.0f);
        // The fade is the edge.
        edge_ = kEdgeFrames;
        volume_ = volumeEnd_ = volumeTarget_.load(std::memory_order_relaxed);
        volumeLeft_ = 0;
        fadeLevel_ = 0;
        fadeEnd_ = 1;
        fadeLeft_ = std::max(1, joinFade_.load());
        held_.store(false, std::memory_order_release);
        return true;
    }

    void Envelope(float *out, int frames) {
        if (const uint32_t fade = fade_.load(); fade != fadeSeen_) {
            fadeSeen_ = fade;
            fadeEnd_ = (fade >> 8 & 1) != 0 ? 1.0f : 0.0f;
            fadeLeft_ = std::max(1, static_cast<int>(fade >> 9));
        }
        if (fadeLeft_ == 0 && fadeLevel_ == 1) return;
        for (int i = 0; i < frames; i++, out += 2) {
            if (fadeLeft_ > 0) {
                fadeLevel_ += (fadeEnd_ - fadeLevel_) / static_cast<float>(fadeLeft_);
                if (--fadeLeft_ == 0) fadeLevel_ = fadeEnd_;
            }
            out[0] *= fadeLevel_;
            out[1] *= fadeLevel_;
        }
    }

    void TakeLevel() {
        const uint64_t level = level_.load(std::memory_order_acquire);
        if (level == levelSeen_) return;
        levelSeen_ = level;
        const uint32_t bits = static_cast<uint32_t>(level >> 32);
        float gain;
        memcpy(&gain, &bits, 4);
        const int ms = static_cast<int>(level >> 16 & 0xFFFF);
        const auto curve = static_cast<RampCurve>(level >> 13 & 3);
        if ((level >> 12 & 1) != 0) mix_.SetGain(1.0f);
        mix_.StartRamp(gain, ms, curve);
    }

    // The next frame of the song this feed plays.
    int64_t SongFrame(const Feed *feed) const {
        if (feed == nullptr) return -1;
        const Block *b = feed->Front();
        return b != nullptr ? b->start + at_ : head_;
    }

    void WritePair(int64_t written, int64_t made) {
        const uint32_t i = pairCount_.load(std::memory_order_relaxed);
        std::atomic_thread_fence(std::memory_order_release);
        Pair &p = pairs_[i % kNotes];
        p.written.store(written, std::memory_order_relaxed);
        p.made.store(made, std::memory_order_relaxed);
        pairCount_.store(i + 1, std::memory_order_release);
    }

    void WriteNote(int64_t made, int64_t song, bool moving) {
        const uint32_t i = noteCount_.load(std::memory_order_relaxed);
        std::atomic_thread_fence(std::memory_order_release);
        Note &n = notes_[i % kNotes];
        n.made.store(made, std::memory_order_relaxed);
        n.song.store(song, std::memory_order_relaxed);
        n.moving.store(moving, std::memory_order_relaxed);
        noteCount_.store(i + 1, std::memory_order_release);
    }

    // Told.
    std::atomic<Feed *> pending_{nullptr};
    std::atomic<bool> cutOld_{false};
    std::atomic<bool> playing_{false};
    std::atomic<bool> fromSilence_{false};
    std::atomic<float> volumeTarget_{1.0f};
    std::atomic<uint64_t> level_{0};
    uint32_t levelSerial_ = 0;
    std::atomic<bool> held_{false};
    std::atomic<int64_t> line_{kNoLine};
    std::atomic<int> joinFade_{0};
    std::atomic<uint32_t> fade_{0};
    uint32_t fadeSerial_ = 0;
    std::atomic<int> shift_{0};
    std::atomic<int> slide_{0};
    std::atomic<bool> hurry_{false};
    // All of both, ever.
    std::atomic<int64_t> asked_{0};

    // Said.
    std::atomic<uint32_t> epoch_{0};
    std::atomic<Feed *> current_{nullptr};
    std::atomic<bool> starving_{false};
    std::atomic<uint32_t> starvations_{0};
    std::atomic<bool> finished_{false};
    std::atomic<bool> engaged_{false};
    std::atomic<int64_t> written_{0};
    std::atomic<int64_t> made_{0};
    // How much further on the song is than it would have been.
    std::atomic<int64_t> moved_{0};
    std::atomic<int64_t> takenAt_{0};
    std::atomic<uint32_t> noteCount_{0};
    Note notes_[kNotes];
    std::atomic<uint32_t> pairCount_{0};
    Pair pairs_[kNotes];

    // The callback's own.
    LiveMixCore mix_;
    uint64_t levelSeen_ = 0;
    int at_ = 0;           // frames of the front block already taken
    int edge_ = 0;         // 0 silent .. kEdgeFrames full
    bool starved_ = false;
    bool moving_ = false;
    const Feed *noted_ = nullptr;
    int64_t head_ = 0; // after the last frame handed over
    float volume_ = 1.0f;
    float volumeEnd_ = 1.0f;
    float volumeStep_ = 0;
    int volumeLeft_ = 0;
    uint32_t fadeSeen_ = 0;
    float fadeLevel_ = 1.0f;
    float fadeEnd_ = 1.0f;
    int fadeLeft_ = 0;
    Shifter shifter_;
    Slider slider_;
};

} // namespace yoin::sing
