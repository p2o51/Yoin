// Decoded PCM as stereo float: any sample format the system's decoders and demuxers hand out, folded down as
// Android's SingPcmDecoder.foldDown does (front pair, centre and rear at -3 dB, normalised so it can't clip).
#pragma once

#include <cmath>
#include <cstdint>
#include <cstring>

namespace yoin::sing {

// Interleaved layouts, numbered as OH_BitsPerSample; planar ones (from 5) are not used by the audio decoders.
enum class SampleFormat : int { kU8 = 0, kS16 = 1, kS24 = 2, kS32 = 3, kF32 = 4 };

inline int BytesPerSample(SampleFormat f) {
    switch (f) {
        case SampleFormat::kU8:
            return 1;
        case SampleFormat::kS16:
            return 2;
        case SampleFormat::kS24:
            return 3;
        case SampleFormat::kS32:
        case SampleFormat::kF32:
            return 4;
    }
    return 0;
}

inline float ReadSample(const uint8_t *p, SampleFormat f) {
    switch (f) {
        case SampleFormat::kU8:
            return (static_cast<int>(*p) - 128) / 128.0f;
        case SampleFormat::kS16: {
            int16_t v;
            memcpy(&v, p, 2);
            return v / 32768.0f;
        }
        case SampleFormat::kS24: {
            const int32_t v = static_cast<int32_t>((static_cast<uint32_t>(p[0]) << 8) |
                (static_cast<uint32_t>(p[1]) << 16) | (static_cast<uint32_t>(p[2]) << 24));
            return static_cast<float>(v / 2147483648.0);
        }
        case SampleFormat::kS32: {
            int32_t v;
            memcpy(&v, p, 4);
            return static_cast<float>(v / 2147483648.0);
        }
        case SampleFormat::kF32: {
            float v;
            memcpy(&v, p, 4);
            return std::isfinite(v) ? v : 0.0f;
        }
    }
    return 0.0f;
}

// 3 = L R C, 4 = L R Ls Rs, 5 = L R C Ls Rs, 6 and more = 5.1 (the LFE dropped).
inline void FoldDown(const float *s, int channels, float *left, float *right) {
    constexpr float kM3 = 0.70710678f;
    switch (channels) {
        case 1:
            *left = s[0];
            *right = s[0];
            return;
        case 2:
            *left = s[0];
            *right = s[1];
            return;
        case 3:
            *left = (s[0] + kM3 * s[2]) / (1.0f + kM3);
            *right = (s[1] + kM3 * s[2]) / (1.0f + kM3);
            return;
        case 4:
            *left = (s[0] + kM3 * s[2]) / (1.0f + kM3);
            *right = (s[1] + kM3 * s[3]) / (1.0f + kM3);
            return;
        case 5:
            *left = (s[0] + kM3 * s[2] + kM3 * s[3]) / (1.0f + 2 * kM3);
            *right = (s[1] + kM3 * s[2] + kM3 * s[4]) / (1.0f + 2 * kM3);
            return;
        default:
            *left = (s[0] + kM3 * s[2] + kM3 * s[4]) / (1.0f + 2 * kM3);
            *right = (s[1] + kM3 * s[2] + kM3 * s[5]) / (1.0f + 2 * kM3);
            return;
    }
}

constexpr int kMaxChannels = 16;

// `frames` interleaved frames of `channels` as interleaved stereo float.
inline void ToStereo(const uint8_t *in, SampleFormat format, int channels, int frames, float *out) {
    const int bytes = BytesPerSample(format);
    float s[kMaxChannels];
    for (int f = 0; f < frames; f++) {
        for (int c = 0; c < channels; c++) {
            const float v = ReadSample(in, format);
            if (c < kMaxChannels) s[c] = v;
            in += bytes;
        }
        FoldDown(s, channels, out, out + 1);
        out += 2;
    }
}

} // namespace yoin::sing
