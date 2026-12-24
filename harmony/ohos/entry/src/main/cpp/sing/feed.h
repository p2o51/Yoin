// The way from the worker that prepares sound to the audio callback: a lock-free ring of blocks, one writer and one
// reader. A feed is one uninterrupted run of the song from one place; a seek starts a new feed (output.h changes over).
#pragma once

#include <atomic>
#include <cstdint>
#include <memory>

namespace yoin::sing {

// Everything here runs at this rate: what the system's vocal separation takes, and what is played.
constexpr int kRate = 48000;

// Block::marks, per frame.
constexpr uint8_t kVocalIn = 1;   // the vocals of this frame are known
constexpr uint8_t kVocalWant = 2; // ... and of every frame for the availability ramp ahead

struct Block {
    static constexpr int kFrames = 480;
    int64_t start = 0; // song frame of the first one
    int frames = 0;
    float mix[kFrames * 2];
    float vocal[kFrames * 2];
    uint8_t marks[kFrames];
};

class Feed {
public:
    // `start`: the song frame this feed begins at; `seconds`: how much it holds.
    Feed(int64_t start, double seconds)
        : start_(start), count_(static_cast<uint32_t>(seconds * kRate / Block::kFrames) + 1),
          blocks_(new Block[count_]) {}

    int64_t start() const { return start_; }

    // ---- the worker ----

    // The block to fill next, or null while the feed is full.
    Block *Writable() {
        const uint32_t w = write_.load(std::memory_order_relaxed);
        return w - read_.load(std::memory_order_acquire) == count_ ? nullptr : &blocks_[w % count_];
    }
    void Push() {
        const uint32_t w = write_.load(std::memory_order_relaxed);
        const int64_t frames = blocks_[w % count_].frames;
        write_.store(w + 1, std::memory_order_release);
        // Counted after the block is in, so a reader never counts one it can't take.
        pushed_.store(pushed_.load(std::memory_order_relaxed) + frames, std::memory_order_release);
    }
    // The song ends with the last block pushed.
    void SetDone() { done_.store(true, std::memory_order_release); }

    // ---- the audio callback ----

    const Block *Front() const {
        const uint32_t r = read_.load(std::memory_order_relaxed);
        return r == write_.load(std::memory_order_acquire) ? nullptr : &blocks_[r % count_];
    }
    void Pop() {
        const uint32_t r = read_.load(std::memory_order_relaxed);
        popped_.store(popped_.load(std::memory_order_relaxed) + blocks_[r % count_].frames, std::memory_order_relaxed);
        read_.store(r + 1, std::memory_order_release);
    }

    // ---- either ----

    // Frames in whole blocks not yet popped. Read done() first: with it, this is all that is left of the song.
    int64_t Buffered() const {
        return pushed_.load(std::memory_order_acquire) - popped_.load(std::memory_order_relaxed);
    }
    bool done() const { return done_.load(std::memory_order_acquire); }

private:
    const int64_t start_;
    const uint32_t count_;
    const std::unique_ptr<Block[]> blocks_;
    alignas(64) std::atomic<uint32_t> write_{0};
    std::atomic<int64_t> pushed_{0};
    std::atomic<bool> done_{false};
    alignas(64) std::atomic<uint32_t> read_{0};
    std::atomic<int64_t> popped_{0};
};

} // namespace yoin::sing
