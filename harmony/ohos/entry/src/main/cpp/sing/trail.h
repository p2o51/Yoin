// Some files' times are a guess after a seek: a variable-rate MP3 is entered by a table of a hundred places, and what is
// there is given the time the table says, up to some tenths of a second off. Two players that sought different places
// then name the same sound differently. This remembers the packets read on from one place with their times, and finds
// out by how much another place's times differ, by the packets themselves.
#pragma once

#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <vector>

namespace yoin::sing {

// Whether a file's first bytes after its ID3 tag are such a file's: an MP3 with a variable-rate header, or bare AAC.
inline bool TimesAreGuessed(const uint8_t *head, size_t size) {
    if (size < 4 || head[0] != 0xFF) return false;
    if ((head[1] & 0xF6) == 0xF0) return true; // ADTS
    if ((head[1] & 0xE0) != 0xE0) return false;
    for (size_t i = 4; i + 4 <= size && i < 200; i++) {
        const uint8_t *p = head + i;
        if ((p[0] == 'X' && p[1] == 'i' && p[2] == 'n' && p[3] == 'g') ||
            (p[0] == 'V' && p[1] == 'B' && p[2] == 'R' && p[3] == 'I')) {
            return true;
        }
    }
    return false;
}

// How long the ID3v2 tag at a file's start is, from its first 10 bytes; 0 when there is none.
inline int64_t Id3Length(const uint8_t *head) {
    if (head[0] != 'I' || head[1] != 'D' || head[2] != '3') return 0;
    return 10 + (static_cast<int64_t>(head[6] & 0x7F) << 21 | (head[7] & 0x7F) << 14 | (head[8] & 0x7F) << 7 |
                    (head[9] & 0x7F));
}

class Trail {
public:
    struct Packet {
        uint64_t mark = 0;
        int64_t us = 0;
    };

    static Packet Of(const uint8_t *data, size_t size, int64_t us) {
        uint64_t h = 1469598103934665603u;
        for (size_t i = 0; i < size; i++) h = (h ^ data[i]) * 1099511628211u;
        return {h, us};
    }

    void Clear() { packets_.clear(); }
    void Add(const Packet &p) {
        if (packets_.size() >= kKept) packets_.erase(packets_.begin(), packets_.begin() + kKept / 4);
        packets_.push_back(p);
    }

    // `packets`: read on from another place. How much later they are named than here; false when they aren't found.
    // Alike packets (silence) are told apart by the ones that follow, or else the nearest is taken.
    bool Skew(const std::vector<Packet> &packets, int64_t *us) const {
        bool found = false;
        if (packets.size() < kRun) return false;
        for (size_t i = 0; i + packets.size() <= packets_.size(); i++) {
            size_t k = 0;
            while (k < packets.size() && packets_[i + k].mark == packets[k].mark) k++;
            if (k < packets.size()) continue;
            const int64_t apart = packets.back().us - packets_[i + k - 1].us;
            if (!found || std::llabs(apart) < std::llabs(*us)) *us = apart;
            found = true;
        }
        return found;
    }

    // So many are to be compared.
    static constexpr size_t kRun = 8;

private:
    static constexpr size_t kKept = 8192; // some three minutes
    std::vector<Packet> packets_;
};

} // namespace yoin::sing
