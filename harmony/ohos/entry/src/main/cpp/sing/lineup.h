// Puts the song's frames and their vocals side by side: the vocals come later (the separation's delay), and a frame can
// only go out once it is known whether the vocals hold for the whole availability ramp after it (live_mix.h).
#pragma once

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <vector>

#include "feed.h"

namespace yoin::sing {

class Lineup {
public:
    // Frames of vocals looked ahead for kVocalWant.
    explicit Lineup(int lookahead) : lookahead_(lookahead) {}

    void Begin(int64_t start) {
        next_ = start;
        mix_.clear();
        vocal_.clear();
        good_.clear();
        end_ = -1;
        bad_ = start;
    }

    // The song from where the last call ended (the first: from `start`).
    void AddMix(const float *frames, int count) { mix_.insert(mix_.end(), frames, frames + count * 2); }

    // Its vocals, likewise; null: they are not known for these frames.
    void AddVocal(const float *frames, int count) {
        if (frames != nullptr) {
            vocal_.insert(vocal_.end(), frames, frames + count * 2);
        } else {
            vocal_.resize(vocal_.size() + count * 2, 0.0f);
        }
        good_.insert(good_.end(), count, frames != nullptr);
    }

    // The song ends before frame `end`.
    void End(int64_t end) { end_ = end; }

    int64_t next() const { return next_; }
    int64_t mixEnd() const { return next_ + static_cast<int64_t>(mix_.size() / 2); }
    int64_t vocalEnd() const { return next_ + static_cast<int64_t>(good_.size()); }
    bool ended() const { return end_ >= 0 && next_ >= end_; }

    // Fills the next block; false while more is needed, or at the end.
    bool Fill(Block *block) {
        int count = Block::kFrames;
        if (end_ >= 0) count = static_cast<int>(std::clamp<int64_t>(end_ - next_, 0, count));
        if (count == 0 || mixEnd() < next_ + count) return false;
        int64_t need = next_ + count + lookahead_;
        if (end_ >= 0) need = std::min(need, end_);
        if (vocalEnd() < need) return false;
        block->start = next_;
        block->frames = count;
        memcpy(block->mix, mix_.data(), count * 2 * sizeof(float));
        memcpy(block->vocal, vocal_.data(), count * 2 * sizeof(float));
        const int64_t limit = end_ >= 0 ? std::min(end_, vocalEnd()) : vocalEnd();
        for (int i = 0; i < count; i++) {
            const int64_t n = next_ + i;
            // The first frame at or after n whose vocals are missing (past the song's end none are).
            if (bad_ < n) bad_ = n;
            while (bad_ < limit && bad_ <= n + lookahead_ && good_[bad_ - next_] != 0) bad_++;
            const bool in = bad_ > n;
            const bool want = bad_ > n + lookahead_ || (end_ >= 0 && bad_ >= end_);
            block->marks[i] = (in ? kVocalIn : 0) | (in && want ? kVocalWant : 0);
        }
        mix_.erase(mix_.begin(), mix_.begin() + count * 2);
        vocal_.erase(vocal_.begin(), vocal_.begin() + count * 2);
        good_.erase(good_.begin(), good_.begin() + count);
        next_ += count;
        return true;
    }

private:
    const int lookahead_;
    int64_t next_ = 0;
    int64_t end_ = -1;
    int64_t bad_ = 0;
    std::vector<float> mix_;
    std::vector<float> vocal_;
    std::vector<uint8_t> good_;
};

} // namespace yoin::sing
