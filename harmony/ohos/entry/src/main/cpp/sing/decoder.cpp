#include "decoder.h"

#include <multimedia/player_framework/native_averrors.h>
#include <multimedia/player_framework/native_avbuffer.h>
#include <multimedia/player_framework/native_avformat.h>

#include <algorithm>
#include <cstring>

#include "log.h"

namespace yoin::sing {

namespace {

// A compressed song's decoder needs a few packets before what it gives is right.
constexpr int64_t kLeadMs = 200;
constexpr int32_t kRawPacket = 256 * 1024;
constexpr int64_t kOutputWaitUs = 5000;
constexpr int kMaxIdleRounds = 1000; // 5 s without a packet taken or a frame given

struct FormatDeleter {
    void operator()(OH_AVFormat *f) const { OH_AVFormat_Destroy(f); }
};
using Format = std::unique_ptr<OH_AVFormat, FormatDeleter>;

int IntOf(OH_AVFormat *f, const char *key, int missing) {
    int32_t v = 0;
    return OH_AVFormat_GetIntValue(f, key, &v) ? v : missing;
}

} // namespace

int32_t Decoder::ReadAt(OH_AVBuffer *data, int32_t length, int64_t at, void *user) {
    auto *self = static_cast<Decoder *>(user);
    length = std::min(length, OH_AVBuffer_GetCapacity(data));
    const int got = self->bytes_->Read(at, reinterpret_cast<char *>(OH_AVBuffer_GetAddr(data)), length);
    if (got < 0) self->broken_ = true;
    return got > 0 ? got : -1;
}

PcmSource::Read Decoder::Fail(const char *what, int error) {
    // What the bytes met is the cause, whatever the demuxer made of it.
    error_ = bytes_->error() != 0 ? bytes_->error() : error;
    what_ = what;
    return Read::kError;
}

void Decoder::Close() {
    if (codec_ != nullptr) OH_AudioCodec_Destroy(codec_);
    if (demuxer_ != nullptr) OH_AVDemuxer_Destroy(demuxer_);
    if (source_ != nullptr) OH_AVSource_Destroy(source_);
    if (packet_ != nullptr) OH_AVBuffer_Destroy(packet_);
    codec_ = nullptr;
    demuxer_ = nullptr;
    source_ = nullptr;
    packet_ = nullptr;
}

PcmSource::Read Decoder::Open() {
    if (size_ < 0) {
        size_ = bytes_->Open();
        if (size_ < 0) return bytes_->error() != 0 ? Fail("open", 0) : Read::kInterrupted;
    }
    broken_ = false;
    const Read result = OpenTrack();
    if (result == Read::kError && broken_ && bytes_->error() == 0) return Read::kInterrupted;
    return result;
}

PcmSource::Read Decoder::OpenTrack() {
    Close();
    at_ = 0;
    latest_ = -1;
    inputEnded_ = false;
    ended_ = false;
    callbacks_.size = size_;
    callbacks_.readAt = &Decoder::ReadAt;
    source_ = OH_AVSource_CreateWithDataSourceExt(&callbacks_, this);
    if (source_ == nullptr) return Fail("source", AV_ERR_UNSUPPORTED_FORMAT);
    demuxer_ = OH_AVDemuxer_CreateWithSource(source_);
    if (demuxer_ == nullptr) return Fail("demuxer", AV_ERR_UNSUPPORTED_FORMAT);

    const Format file(OH_AVSource_GetSourceFormat(source_));
    if (file == nullptr) return Fail("source format", AV_ERR_UNSUPPORTED_FORMAT);
    int64_t durationUs = 0;
    if (OH_AVFormat_GetLongValue(file.get(), OH_MD_KEY_DURATION, &durationUs)) durationMs_ = durationUs / 1000;
    const int tracks = IntOf(file.get(), OH_MD_KEY_TRACK_COUNT, 0);
    for (int i = 0; i < tracks; i++) {
        const Format track(OH_AVSource_GetTrackFormat(source_, static_cast<uint32_t>(i)));
        if (track == nullptr || IntOf(track.get(), OH_MD_KEY_TRACK_TYPE, -1) != MEDIA_TYPE_AUD) continue;
        track_ = static_cast<uint32_t>(i);
        rate_ = IntOf(track.get(), OH_MD_KEY_AUD_SAMPLE_RATE, 0);
        channels_ = IntOf(track.get(), OH_MD_KEY_AUD_CHANNEL_COUNT, 0);
        if (rate_ <= 0 || channels_ <= 0) return Fail("track format", AV_ERR_UNSUPPORTED_FORMAT);
        const OH_AVErrCode selected = OH_AVDemuxer_SelectTrackByID(demuxer_, track_);
        if (selected != AV_ERR_OK) return Fail("select track", selected);
        return OpenCodec(track.get()) ? Read::kData : Read::kError;
    }
    return Fail("no audio track", AV_ERR_UNSUPPORTED_FORMAT);
}

bool Decoder::OpenCodec(OH_AVFormat *track) {
    const char *mime = nullptr;
    if (!OH_AVFormat_GetStringValue(track, OH_MD_KEY_CODEC_MIME, &mime) || mime == nullptr) {
        Fail("mime", AV_ERR_UNSUPPORTED_FORMAT);
        return false;
    }
    if (strcmp(mime, OH_AVCODEC_MIMETYPE_AUDIO_RAW) == 0) {
        const int format = IntOf(track, OH_MD_KEY_AUDIO_SAMPLE_FORMAT, SAMPLE_S16LE);
        if (format < SAMPLE_U8 || format > SAMPLE_F32LE) {
            Fail("sample format", AV_ERR_UNSUPPORTED_FORMAT);
            return false;
        }
        format_ = static_cast<SampleFormat>(format);
        packet_ = OH_AVBuffer_Create(kRawPacket);
        return packet_ != nullptr;
    }
    codec_ = OH_AudioCodec_CreateByMime(mime, false);
    if (codec_ == nullptr) {
        Fail(mime, AV_ERR_UNSUPPORT);
        return false;
    }
    OH_AVFormat_SetIntValue(track, OH_MD_KEY_ENABLE_SYNC_MODE, 1);
    OH_AVErrCode r = OH_AudioCodec_Configure(codec_, track);
    if (r == AV_ERR_OK) r = OH_AudioCodec_Prepare(codec_);
    if (r == AV_ERR_OK) r = OH_AudioCodec_Start(codec_);
    if (r != AV_ERR_OK) {
        Fail("codec", r);
        return false;
    }
    UpdateOutputFormat();
    return true;
}

void Decoder::UpdateOutputFormat() {
    const Format f(OH_AudioCodec_GetOutputDescription(codec_));
    if (f == nullptr) return;
    channels_ = IntOf(f.get(), OH_MD_KEY_AUD_CHANNEL_COUNT, channels_);
    const int format = IntOf(f.get(), OH_MD_KEY_AUDIO_SAMPLE_FORMAT, SAMPLE_S16LE);
    if (format >= SAMPLE_U8 && format <= SAMPLE_F32LE) format_ = static_cast<SampleFormat>(format);
}

bool Decoder::SeekTo(int64_t frame) {
    if (broken_ || source_ == nullptr) {
        const Read opened = Open();
        if (opened != Read::kData) return false;
    }
    const int64_t ms = frame * 1000 / rate_ - (codec_ != nullptr ? kLeadMs : 0);
    if (ms <= 0) {
        latest_ = -1;
        if (at_ == 0 && !inputEnded_) return true; // untouched
    }
    if (OH_AVDemuxer_SeekToTime(demuxer_, std::max<int64_t>(0, ms), SEEK_MODE_PREVIOUS_SYNC) != AV_ERR_OK) {
        // It can't jump (or was broken off): from the start.
        if (Open() != Read::kData) return false;
        return true;
    }
    if (codec_ != nullptr) {
        OH_AVErrCode r = OH_AudioCodec_Flush(codec_);
        if (r == AV_ERR_OK) r = OH_AudioCodec_Start(codec_);
        if (r != AV_ERR_OK) {
            Fail("flush", r);
            return false;
        }
    }
    inputEnded_ = false;
    ended_ = false;
    at_ = ms <= 0 ? 0 : -1;
    latest_ = frame;
    return true;
}

PcmSource::Read Decoder::NextPacket(OH_AVBuffer *into) {
    const OH_AVErrCode r = OH_AVDemuxer_ReadSampleBuffer(demuxer_, track_, into);
    if (broken_) return bytes_->error() != 0 ? Fail("read", 0) : Read::kInterrupted;
    if (r != AV_ERR_OK) return Fail("read", r);
    OH_AVCodecBufferAttr attr{};
    OH_AVBuffer_GetBufferAttr(into, &attr);
    return (attr.flags & AVCODEC_BUFFER_FLAGS_EOS) != 0 ? Read::kEnd : Read::kData;
}

void Decoder::Take(const uint8_t *data, int bytes, int64_t pts, std::vector<float> *out, int64_t *first) {
    const int frames = bytes / (BytesPerSample(format_) * channels_);
    if (at_ < 0) at_ = std::max<int64_t>(0, (pts * rate_ + 500000) / 1000000);
    *first = at_;
    if (frames == 0) return;
    const size_t before = out->size();
    out->resize(before + static_cast<size_t>(frames) * 2);
    ToStereo(data, format_, channels_, frames, out->data() + before);
    at_ += frames;
}

PcmSource::Read Decoder::ReadFrames(std::vector<float> *out, int64_t *first) {
    if (broken_) return Read::kInterrupted;
    const size_t before = out->size();
    const Read got = codec_ != nullptr ? ReadDecoded(out, first) : ReadRaw(out, first);
    if (got == Read::kData && latest_ >= 0 && out->size() > before) {
        const bool late = *first > latest_;
        latest_ = -1;
        if (late) {
            // The seek landed after the place asked for: decode from the start up to it.
            out->resize(before);
            if (Open() != Read::kData) return broken_ ? Read::kInterrupted : Read::kError;
            *first = 0;
        }
    }
    return got;
}

PcmSource::Read Decoder::ReadRaw(std::vector<float> *out, int64_t *first) {
    const Read got = ended_ ? Read::kEnd : NextPacket(packet_);
    if (got == Read::kEnd) {
        ended_ = true;
        *first = std::max<int64_t>(0, at_);
        return got;
    }
    if (got != Read::kData) return got;
    OH_AVCodecBufferAttr attr{};
    OH_AVBuffer_GetBufferAttr(packet_, &attr);
    Take(OH_AVBuffer_GetAddr(packet_) + attr.offset, attr.size, attr.pts, out, first);
    return Read::kData;
}

PcmSource::Read Decoder::ReadDecoded(std::vector<float> *out, int64_t *first) {
    for (int idle = 0; idle < kMaxIdleRounds; idle++) {
        if (ended_) {
            *first = std::max<int64_t>(0, at_);
            return Read::kEnd;
        }
        bool fed = false;
        uint32_t index = 0;
        if (!inputEnded_) {
            OH_AVErrCode r = OH_AudioCodec_QueryInputBuffer(codec_, &index, 0);
            if (r == AV_ERR_OK) {
                OH_AVBuffer *into = OH_AudioCodec_GetInputBuffer(codec_, index);
                if (into == nullptr) return Fail("input buffer", AV_ERR_UNKNOWN);
                const Read got = NextPacket(into);
                if (got != Read::kData && got != Read::kEnd) return got;
                inputEnded_ = got == Read::kEnd;
                r = OH_AudioCodec_PushInputBuffer(codec_, index);
                if (r != AV_ERR_OK) return Fail("decode", r);
                fed = true;
            } else if (r != AV_ERR_TRY_AGAIN_LATER) {
                return Fail("input", r);
            }
        }
        const OH_AVErrCode r = OH_AudioCodec_QueryOutputBuffer(codec_, &index, fed ? 0 : kOutputWaitUs);
        if (r == AV_ERR_STREAM_CHANGED) {
            UpdateOutputFormat();
            continue;
        }
        if (r == AV_ERR_TRY_AGAIN_LATER) {
            if (fed) idle = 0;
            continue;
        }
        if (r != AV_ERR_OK) return Fail("output", r);
        OH_AVBuffer *from = OH_AudioCodec_GetOutputBuffer(codec_, index);
        if (from == nullptr) return Fail("output buffer", AV_ERR_UNKNOWN);
        OH_AVCodecBufferAttr attr{};
        OH_AVBuffer_GetBufferAttr(from, &attr);
        ended_ = (attr.flags & AVCODEC_BUFFER_FLAGS_EOS) != 0;
        const size_t before = out->size();
        if (attr.size > 0) Take(OH_AVBuffer_GetAddr(from) + attr.offset, attr.size, attr.pts, out, first);
        OH_AudioCodec_FreeOutputBuffer(codec_, index);
        if (out->size() > before) return Read::kData;
    }
    return Fail("decoder stopped", AV_ERR_TIMEOUT);
}

} // namespace yoin::sing
