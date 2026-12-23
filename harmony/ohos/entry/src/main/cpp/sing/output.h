// What the audio callback runs: takes frames from the feed in hand, takes the vocals out at the listener's level
// (live_mix.h) and applies the volume. It never waits, locks or allocates; everything it is told comes through atomics.
//
// Sound starts and stops only along a 10 ms edge, so nothing clicks: a seek (the old place fades out, the new one in,
// once it has enough prepared) and a feed that runs dry go to silence that way. The start of a song and its end are
// played as they are; a pause halts the output itself (player.cpp).
#pragma once

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>

#include "feed.h"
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

    // Where in the output the feed in hand took over.
    int64_t takenAt() const { return takenAt_.load(std::memory_order_acquire); }

    // The song frame that is `written` frames into the output, -1 before the first feed was taken up.
    int64_t SongFrameAt(int64_t written) const {
        const uint32_t end = noteCount_.load(std::memory_order_acquire);
        int64_t at = -1;
        for (uint32_t i = end; i > 0 && end - i < kNotes - 8; i--) {
            const Note &n = notes_[(i - 1) % kNotes];
            const int64_t w = n.written.load(std::memory_order_relaxed);
            const int64_t song = n.song.load(std::memory_order_relaxed);
            at = song;
            if (w <= written) {
                if (n.moving.load(std::memory_order_relaxed)) at += written - w;
                break;
            }
        }
        std::atomic_thread_fence(std::memory_order_acquire);
        // The callback went round while this was read: only the newest note is safe.
        if (noteCount_.load(std::memory_order_relaxed) - end >= 8) return SongFrameAt(written);
        return at;
    }

    // ---- the audio callback ----

    // Writes `frames` of interleaved stereo.
    void Render(float *out, int frames) {
        epoch_.fetch_add(1);
        Feed *const pending = pending_.load();
        const bool playing = playing_.load();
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
        const int64_t base = written_.load(std::memory_order_relaxed);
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
        written_.store(base + frames, std::memory_order_release);
        starving_.store(starved_, std::memory_order_release);
        finished_.store(feed != nullptr && done && left == 0, std::memory_order_release);
        epoch_.fetch_add(1);
    }

    static bool Primed(const Feed *feed, int64_t frames) { return feed->done() || feed->Buffered() >= frames; }

private:
    static constexpr uint32_t kNotes = 64;
    struct Note {
        std::atomic<int64_t> written{0};
        std::atomic<int64_t> song{0};
        std::atomic<bool> moving{false};
    };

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

    void WriteNote(int64_t written, int64_t song, bool moving) {
        const uint32_t i = noteCount_.load(std::memory_order_relaxed);
        std::atomic_thread_fence(std::memory_order_release);
        Note &n = notes_[i % kNotes];
        n.written.store(written, std::memory_order_relaxed);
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

    // Said.
    std::atomic<uint32_t> epoch_{0};
    std::atomic<Feed *> current_{nullptr};
    std::atomic<bool> starving_{false};
    std::atomic<uint32_t> starvations_{0};
    std::atomic<bool> finished_{false};
    std::atomic<bool> engaged_{false};
    std::atomic<int64_t> written_{0};
    std::atomic<int64_t> takenAt_{0};
    std::atomic<uint32_t> noteCount_{0};
    Note notes_[kNotes];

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
};

} // namespace yoin::sing
