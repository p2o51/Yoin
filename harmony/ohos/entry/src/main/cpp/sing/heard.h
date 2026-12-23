// How far into what was written the listener is, from the output's own position stamps. Those start at zero with every
// output, again when it is flushed, and perhaps again when the sound moves to another device; the place in the song
// must not notice.
#pragma once

#include <algorithm>
#include <cstdint>

#include "feed.h"

namespace yoin::sing {

class HeardClock {
public:
    // The stamps count from what is written next.
    void Restart(int64_t written) {
        offset_ = written;
        last_ = 0;
        settled_ = false;
    }

    // `stamp`: the frame the output says left it `ageNs` ago; `written`: all that was handed over.
    int64_t At(int64_t written, int64_t stamp, int64_t ageNs) {
        const bool beyond = offset_ + stamp > written + kSlack;
        if (!settled_ && beyond && written - offset_ < kRate) return offset_; // still counts as before the restart
        if (stamp < last_ - kSlack || beyond) offset_ = written - delay_ - stamp; // began anew: just as far behind
        last_ = stamp;
        settled_ = true;
        // At zero nothing has left yet, however old the stamp; and one that isn't renewed stands still.
        const int64_t age = stamp == 0 ? 0 : std::clamp<int64_t>(ageNs, 0, kOldestNs);
        const int64_t at = offset_ + stamp + age * kRate / 1000000000;
        const int64_t heard = std::clamp<int64_t>(at, std::min(offset_, written), written);
        delay_ = written - heard;
        return heard;
    }

    // Of the stamps' zero in what was written.
    int64_t offset() const { return offset_; }

private:
    static constexpr int64_t kSlack = kRate / 50;
    static constexpr int64_t kOldestNs = 100000000;
    int64_t offset_ = 0;
    int64_t last_ = 0;
    int64_t delay_ = 0;
    bool settled_ = false;
};

} // namespace yoin::sing
