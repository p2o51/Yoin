// A song file decoded to stereo float by the system: its demuxer reads the bytes through a ByteSource, its codecs decode
// (all but plain PCM, which needs none), at the file's own rate and full resolution.
#pragma once

#include <multimedia/player_framework/native_avcodec_audiocodec.h>
#include <multimedia/player_framework/native_avdemuxer.h>
#include <multimedia/player_framework/native_avsource.h>

#include <string>
#include <vector>

#include "byte_source.h"
#include "pcm.h"
#include "pump.h"

namespace yoin::sing {

class Decoder : public PcmSource {
public:
    explicit Decoder(ByteSource *bytes) : bytes_(bytes) {}
    ~Decoder() override { Close(); }
    Decoder(const Decoder &) = delete;
    Decoder &operator=(const Decoder &) = delete;

    // Finds the audio track and starts its codec. kData: ready; otherwise what went wrong.
    Read Open();

    int rate() const override { return rate_; }
    // As the file says it, in milliseconds; 0 when it doesn't.
    int64_t durationMs() const { return durationMs_; }
    // For the error event and the log: a system error code, and what was being done.
    int error() const { return error_; }
    const std::string &what() const { return what_; }

    bool SeekTo(int64_t frame) override;
    Read ReadFrames(std::vector<float> *out, int64_t *first) override;

private:
    static int32_t ReadAt(OH_AVBuffer *data, int32_t length, int64_t at, void *user);

    Read OpenTrack();
    bool OpenCodec();
    void CloseCodec();
    void Close();
    // Fetches the next packet; kEnd at the end of the song.
    Read NextPacket(OH_AVBuffer *into);
    Read ReadRaw(std::vector<float> *out, int64_t *first);
    Read ReadDecoded(std::vector<float> *out, int64_t *first);
    void Take(const uint8_t *data, int bytes, int64_t pts, std::vector<float> *out, int64_t *first);
    void UpdateOutputFormat();
    Read Fail(const char *what, int error);

    ByteSource *const bytes_;
    int64_t size_ = -1;
    OH_AVDataSourceExt callbacks_{};
    OH_AVSource *source_ = nullptr;
    OH_AVDemuxer *demuxer_ = nullptr;
    OH_AVCodec *codec_ = nullptr;
    OH_AVBuffer *packet_ = nullptr;
    uint32_t track_ = 0;
    int rate_ = 0;
    int channels_ = 0;
    SampleFormat format_ = SampleFormat::kS16;
    int64_t durationMs_ = 0;
    // The song frame after the last one decoded; kUnplaced: the next packet's time says.
    static constexpr int64_t kUnplaced = INT64_MIN;
    int64_t at_ = kUnplaced;
    // Decoding must start no later than here (a seek may land too late); -1: anywhere.
    int64_t latest_ = -1;
    bool inputEnded_ = false;
    bool ended_ = false;
    // A read was broken off or failed: the demuxer may be left confused, so the next seek opens everything anew.
    bool broken_ = false;
    int error_ = 0;
    std::string what_;
};

} // namespace yoin::sing
