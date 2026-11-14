// Phase 2 (decode) of the Apple Music native spike: fMP4 HLS segments -> Apple's Pastis decryptSample
// (in place, in memory) -> OH_AudioCodec AAC -> PCM statistics. Feasibility spike only, personal builds
// only (docs/applemusic.md). Decrypted bytes live only in this process's memory for the length of one
// call: nothing is written to disk, logged or returned — the report carries counts and levels only.
//
// The same access units are decoded twice: once still encrypted (control: a broken stream) and once
// decrypted. Clean decoding with music-like levels only in the second run is the evidence that
// decryption works.

#include <napi/native_api.h>
#include <multimedia/player_framework/native_avbuffer.h>
#include <multimedia/player_framework/native_avcodec_audiocodec.h>
#include <multimedia/player_framework/native_avcodec_base.h>
#include <multimedia/player_framework/native_avformat.h>
#include <ohaudio/native_audiorenderer.h>
#include <ohaudio/native_audiostreambuilder.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <deque>
#include <initializer_list>
#include <mutex>
#include <string>
#include <utility>
#include <vector>

int FhDecryptSample(unsigned char *data, unsigned size, unsigned *clearLen, std::string *error);

namespace {

// ---- big-endian readers and boxes ----------------------------------------------------------------

uint16_t U16(const uint8_t *p) { return static_cast<uint16_t>((p[0] << 8) | p[1]); }
uint32_t U32(const uint8_t *p) {
    return (static_cast<uint32_t>(p[0]) << 24) | (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8) | p[3];
}
uint64_t U64(const uint8_t *p) { return (static_cast<uint64_t>(U32(p)) << 32) | U32(p + 4); }
constexpr uint32_t Cc(const char (&s)[5]) {
    return (static_cast<uint32_t>(static_cast<uint8_t>(s[0])) << 24) |
           (static_cast<uint32_t>(static_cast<uint8_t>(s[1])) << 16) |
           (static_cast<uint32_t>(static_cast<uint8_t>(s[2])) << 8) | static_cast<uint8_t>(s[3]);
}
std::string CcStr(uint32_t t) {
    char s[5] = {static_cast<char>(t >> 24), static_cast<char>(t >> 16), static_cast<char>(t >> 8), static_cast<char>(t), 0};
    for (int i = 0; i < 4; ++i)
        if (s[i] < 32 || s[i] > 126) s[i] = '?';
    return s;
}

struct Box {
    uint32_t type = 0;
    const uint8_t *start = nullptr; // the box header
    const uint8_t *data = nullptr;  // the payload
    size_t size = 0;                // payload size
};

bool NextBox(const uint8_t *&p, const uint8_t *end, Box &box) {
    if (end - p < 8) return false;
    uint64_t size = U32(p);
    const uint32_t type = U32(p + 4);
    size_t header = 8;
    if (size == 1) {
        if (end - p < 16) return false;
        size = U64(p + 8);
        header = 16;
    } else if (size == 0) {
        size = static_cast<uint64_t>(end - p);
    }
    if (size < header || size > static_cast<uint64_t>(end - p)) return false;
    box.type = type;
    box.start = p;
    box.data = p + header;
    box.size = static_cast<size_t>(size - header);
    p += size;
    return true;
}

bool Child(const uint8_t *p, size_t n, uint32_t type, Box &out) {
    const uint8_t *end = p + n;
    Box b;
    while (NextBox(p, end, b)) {
        if (b.type == type) {
            out = b;
            return true;
        }
    }
    return false;
}

bool Path(const uint8_t *p, size_t n, std::initializer_list<uint32_t> path, Box &out) {
    Box cur{0, p, p, n};
    for (uint32_t t : path) {
        if (!Child(cur.data, cur.size, t, cur)) return false;
    }
    out = cur;
    return true;
}

// MPEG-4 descriptor length (1-4 bytes, 7 bits each).
bool DescLen(const uint8_t *&p, const uint8_t *end, size_t &len) {
    len = 0;
    for (int i = 0; i < 4; ++i) {
        if (p >= end) return false;
        const uint8_t b = *p++;
        len = (len << 7) | (b & 0x7F);
        if (!(b & 0x80)) return true;
    }
    return true;
}

// esds payload (after version/flags) -> AudioSpecificConfig.
bool ParseEsds(const uint8_t *p, size_t n, std::vector<uint8_t> &asc, int &objectType) {
    const uint8_t *end = p + n;
    if (n < 4) return false;
    p += 4;
    while (p < end) {
        const uint8_t tag = *p++;
        size_t len = 0;
        if (!DescLen(p, end, len) || len > static_cast<size_t>(end - p)) return false;
        const uint8_t *body = p;
        if (tag == 0x03) { // ES_Descriptor: descend
            if (len < 3) return false;
            const uint8_t flags = body[2];
            size_t skip = 3;
            if (flags & 0x80) skip += 2;
            if (flags & 0x40) skip += 1 + (len > skip ? body[skip] : 0);
            if (flags & 0x20) skip += 2;
            p = body + skip;
            end = body + len;
            continue;
        }
        if (tag == 0x04) { // DecoderConfigDescriptor: object type, then descend
            if (len < 13) return false;
            objectType = body[0];
            p = body + 13;
            end = body + len;
            continue;
        }
        if (tag == 0x05) { // DecoderSpecificInfo
            asc.assign(body, body + len);
            return true;
        }
        p = body + len;
    }
    return false;
}

// ---- init segment ---------------------------------------------------------------------------------

struct Track {
    uint32_t entryType = 0;
    uint32_t originalFormat = 0;
    uint32_t scheme = 0;
    bool isProtected = false;
    int perSampleIvSize = -1;
    int constantIvSize = 0;
    int sampleRate = 0;
    int channels = 0;
    int objectType = 0;
    std::vector<uint8_t> asc;
    uint32_t timescale = 0;
    uint32_t trexDuration = 0;
    uint32_t trexSize = 0;
};

bool ParseInit(const uint8_t *p, size_t n, Track &t, std::string &err) {
    Box moov, mdhd, stsd, trex;
    if (!Child(p, n, Cc("moov"), moov)) { err = "no moov"; return false; }
    if (Path(moov.data, moov.size, {Cc("trak"), Cc("mdia"), Cc("mdhd")}, mdhd) && mdhd.size >= 24) {
        t.timescale = mdhd.data[0] == 1 ? U32(mdhd.data + 20) : U32(mdhd.data + 12);
    }
    if (Path(moov.data, moov.size, {Cc("mvex"), Cc("trex")}, trex) && trex.size >= 24) {
        t.trexDuration = U32(trex.data + 12);
        t.trexSize = U32(trex.data + 16);
    }
    if (!Path(moov.data, moov.size, {Cc("trak"), Cc("mdia"), Cc("minf"), Cc("stbl"), Cc("stsd")}, stsd) || stsd.size < 8) {
        err = "no stsd";
        return false;
    }
    const uint8_t *q = stsd.data + 8;
    Box entry;
    if (!NextBox(q, stsd.data + stsd.size, entry) || entry.size < 28) { err = "bad sample entry"; return false; }
    t.entryType = entry.type;
    const uint16_t version = U16(entry.data + 8);
    t.channels = U16(entry.data + 16);
    t.sampleRate = static_cast<int>(U32(entry.data + 24) >> 16);
    size_t childrenAt = 28 + (version == 1 ? 16 : version == 2 ? 36 : 0);
    if (childrenAt > entry.size) { err = "short sample entry"; return false; }
    const uint8_t *c = entry.data + childrenAt;
    const size_t cn = entry.size - childrenAt;
    Box esds, sinf;
    if (Child(c, cn, Cc("esds"), esds)) ParseEsds(esds.data, esds.size, t.asc, t.objectType);
    if (Child(c, cn, Cc("sinf"), sinf)) {
        Box frma, schm, tenc;
        if (Child(sinf.data, sinf.size, Cc("frma"), frma) && frma.size >= 4) t.originalFormat = U32(frma.data);
        if (Child(sinf.data, sinf.size, Cc("schm"), schm) && schm.size >= 8) t.scheme = U32(schm.data + 4);
        if (Path(sinf.data, sinf.size, {Cc("schi"), Cc("tenc")}, tenc) && tenc.size >= 24) {
            t.isProtected = tenc.data[6] != 0;
            t.perSampleIvSize = tenc.data[7];
            if (t.isProtected && t.perSampleIvSize == 0 && tenc.size >= 25) t.constantIvSize = tenc.data[24];
        }
    }
    if (t.asc.empty()) { err = "no AudioSpecificConfig"; return false; }
    return true;
}

// ---- media segments -------------------------------------------------------------------------------

struct Unit {
    std::vector<uint8_t> bytes;
    int64_t ptsUs = 0;
};

struct SegmentStats {
    int moofs = 0;
    int samples = 0;
    int sencBoxes = 0;
    int subsampleSamples = 0;
    bool absoluteBase = false;
};

bool ParseSegment(const uint8_t *p, size_t n, const Track &t, int64_t &decodeTime, std::vector<Unit> &units,
                  SegmentStats &st, std::string &err) {
    const uint8_t *end = p + n;
    Box top;
    const uint8_t *cursor = p;
    while (NextBox(cursor, end, top)) {
        if (top.type != Cc("moof")) continue;
        st.moofs++;
        const uint8_t *moofStart = top.start;
        Box traf, tfhd, trun, tfdt, senc;
        if (!Child(top.data, top.size, Cc("traf"), traf)) { err = "moof without traf"; return false; }
        if (!Child(traf.data, traf.size, Cc("tfhd"), tfhd) || tfhd.size < 8) { err = "no tfhd"; return false; }
        if (!Child(traf.data, traf.size, Cc("trun"), trun) || trun.size < 8) { err = "no trun"; return false; }
        if (Child(traf.data, traf.size, Cc("tfdt"), tfdt) && tfdt.size >= 8) {
            decodeTime = tfdt.data[0] == 1 && tfdt.size >= 12 ? static_cast<int64_t>(U64(tfdt.data + 4))
                                                               : static_cast<int64_t>(U32(tfdt.data + 4));
        }
        if (Child(traf.data, traf.size, Cc("senc"), senc)) {
            st.sencBoxes++;
            if (U32(senc.data) & 0x2) st.subsampleSamples++;
        }
        // tfhd
        const uint32_t tf = U32(tfhd.data) & 0xFFFFFF;
        size_t o = 8;
        uint32_t defDuration = t.trexDuration, defSize = t.trexSize;
        if (tf & 0x1) { st.absoluteBase = true; o += 8; }
        if (tf & 0x2) o += 4;
        if (tf & 0x8) { if (o + 4 <= tfhd.size) defDuration = U32(tfhd.data + o); o += 4; }
        if (tf & 0x10) { if (o + 4 <= tfhd.size) defSize = U32(tfhd.data + o); o += 4; }
        // trun
        const uint32_t rf = U32(trun.data) & 0xFFFFFF;
        const uint32_t count = U32(trun.data + 4);
        size_t r = 8;
        int32_t dataOffset = 0;
        if (rf & 0x1) { dataOffset = static_cast<int32_t>(U32(trun.data + r)); r += 4; }
        if (rf & 0x4) r += 4;
        const uint8_t *data = moofStart + dataOffset;
        for (uint32_t i = 0; i < count; ++i) {
            uint32_t duration = defDuration, size = defSize;
            if (rf & 0x100) { if (r + 4 > trun.size) break; duration = U32(trun.data + r); r += 4; }
            if (rf & 0x200) { if (r + 4 > trun.size) break; size = U32(trun.data + r); r += 4; }
            if (rf & 0x400) r += 4;
            if (rf & 0x800) r += 4;
            if (size == 0 || data + size > end) { err = "sample outside the segment"; return false; }
            Unit u;
            u.bytes.assign(data, data + size);
            u.ptsUs = t.timescale ? decodeTime * 1000000 / t.timescale : 0;
            units.push_back(std::move(u));
            data += size;
            decodeTime += duration;
            st.samples++;
        }
    }
    return true;
}

// ---- decode ---------------------------------------------------------------------------------------

struct DecodeRun {
    std::mutex m;
    std::condition_variable cv;
    std::deque<std::pair<uint32_t, OH_AVBuffer *>> inputs;
    bool eos = false;
    int32_t error = 0;
    int errors = 0;
    uint64_t outBuffers = 0;
    uint64_t outCallbacks = 0;
    uint64_t needInputs = 0;
    bool streamChanged = false;
    std::vector<int16_t> *pcm = nullptr; // optional sink for the decoded audio (memory only)
    uint64_t samples = 0; // int16 values (all channels)
    double sumSq = 0;
    int peak = 0;
    int outRate = 0;
    int outChannels = 0;
};

void OnError(OH_AVCodec *, int32_t code, void *user) {
    auto *run = static_cast<DecodeRun *>(user);
    std::lock_guard<std::mutex> lock(run->m);
    run->error = code;
    run->errors++;
    run->cv.notify_all();
}

void OnStreamChanged(OH_AVCodec *, OH_AVFormat *format, void *user) {
    auto *run = static_cast<DecodeRun *>(user);
    std::lock_guard<std::mutex> lock(run->m);
    OH_AVFormat_GetIntValue(format, OH_MD_KEY_AUD_SAMPLE_RATE, &run->outRate);
    OH_AVFormat_GetIntValue(format, OH_MD_KEY_AUD_CHANNEL_COUNT, &run->outChannels);
    run->streamChanged = true;
}

void OnNeedInput(OH_AVCodec *, uint32_t index, OH_AVBuffer *buffer, void *user) {
    auto *run = static_cast<DecodeRun *>(user);
    std::lock_guard<std::mutex> lock(run->m);
    run->inputs.emplace_back(index, buffer);
    run->needInputs++;
    run->cv.notify_all();
}

void OnNewOutput(OH_AVCodec *codec, uint32_t index, OH_AVBuffer *buffer, void *user) {
    auto *run = static_cast<DecodeRun *>(user);
    OH_AVCodecBufferAttr attr{};
    OH_AVBuffer_GetBufferAttr(buffer, &attr);
    const uint8_t *addr = OH_AVBuffer_GetAddr(buffer);
    {
        std::lock_guard<std::mutex> lock(run->m);
        run->outCallbacks++;
        if (addr && attr.size > 0) {
            const auto *pcm = reinterpret_cast<const int16_t *>(addr + attr.offset);
            const size_t count = static_cast<size_t>(attr.size) / 2;
            for (size_t i = 0; i < count; ++i) {
                const int v = pcm[i];
                run->sumSq += static_cast<double>(v) * v;
                const int a = v < 0 ? -v : v;
                if (a > run->peak) run->peak = a;
            }
            run->samples += count;
            run->outBuffers++;
            if (run->pcm) run->pcm->insert(run->pcm->end(), pcm, pcm + count);
        }
        if (attr.flags & AVCODEC_BUFFER_FLAGS_EOS) run->eos = true;
        run->cv.notify_all();
    }
    OH_AudioCodec_FreeOutputBuffer(codec, index);
}

std::string Db(double rms) {
    char s[32];
    if (rms <= 0) return "-inf dBFS";
    std::snprintf(s, sizeof s, "%.1f dBFS", 20.0 * std::log10(rms / 32768.0));
    return s;
}

// Decodes [units] and reports levels. Returns a one-line summary.
// ADTS header for one raw AAC frame (protection absent), from the AudioSpecificConfig.
void AdtsHeader(const std::vector<uint8_t> &asc, size_t payload, uint8_t out[7]) {
    const int aot = asc.size() >= 1 ? asc[0] >> 3 : 2;
    const int sf = asc.size() >= 2 ? ((asc[0] & 7) << 1) | (asc[1] >> 7) : 4;
    const int ch = asc.size() >= 2 ? (asc[1] >> 3) & 0xF : 2;
    const size_t len = payload + 7;
    out[0] = 0xFF;
    out[1] = 0xF1;
    out[2] = static_cast<uint8_t>((((aot - 1) & 3) << 6) | ((sf & 0xF) << 2) | ((ch >> 2) & 1));
    out[3] = static_cast<uint8_t>(((ch & 3) << 6) | ((len >> 11) & 3));
    out[4] = static_cast<uint8_t>((len >> 3) & 0xFF);
    out[5] = static_cast<uint8_t>(((len & 7) << 5) | 0x1F);
    out[6] = 0xFC;
}

std::string Decode(const Track &t, const std::vector<Unit> &units, const char *label, bool adts = false,
                   std::vector<int16_t> *pcmOut = nullptr) {
    DecodeRun run;
    run.pcm = pcmOut;
    OH_AVCodec *codec = OH_AudioCodec_CreateByMime(OH_AVCODEC_MIMETYPE_AUDIO_AAC, false);
    if (!codec) return std::string(label) + ": no AAC decoder";
    OH_AVCodecCallback cb{OnError, OnStreamChanged, OnNeedInput, OnNewOutput};
    OH_AudioCodec_RegisterCallback(codec, cb, &run);
    OH_AVFormat *format = OH_AVFormat_Create();
    OH_AVFormat_SetIntValue(format, OH_MD_KEY_AUD_SAMPLE_RATE, t.sampleRate);
    OH_AVFormat_SetIntValue(format, OH_MD_KEY_AUD_CHANNEL_COUNT, t.channels);
    OH_AVFormat_SetIntValue(format, OH_MD_KEY_AAC_IS_ADTS, adts ? 1 : 0);
    OH_AVFormat_SetIntValue(format, OH_MD_KEY_AUDIO_SAMPLE_FORMAT, SAMPLE_S16LE);
    if (!adts) OH_AVFormat_SetBuffer(format, OH_MD_KEY_CODEC_CONFIG, t.asc.data(), t.asc.size());
    int rcConf = OH_AudioCodec_Configure(codec, format);
    OH_AVFormat_Destroy(format);
    int rcPrep = OH_AudioCodec_Prepare(codec);
    int rcStart = OH_AudioCodec_Start(codec);
    if (rcConf != AV_ERR_OK || rcPrep != AV_ERR_OK || rcStart != AV_ERR_OK) {
        OH_AudioCodec_Destroy(codec);
        return std::string(label) + ": decoder setup failed (" + std::to_string(rcConf) + "/" + std::to_string(rcPrep) +
               "/" + std::to_string(rcStart) + ")";
    }
    int pushed = 0;
    bool stalled = false;
    auto take = [&](std::pair<uint32_t, OH_AVBuffer *> &slot) -> bool {
        std::unique_lock<std::mutex> lock(run.m);
        if (!run.cv.wait_for(lock, std::chrono::seconds(3), [&] { return !run.inputs.empty() || run.errors > 20; }))
            return false;
        if (run.inputs.empty()) return false;
        slot = run.inputs.front();
        run.inputs.pop_front();
        return true;
    };
    for (const Unit &u : units) {
        std::pair<uint32_t, OH_AVBuffer *> slot;
        if (!take(slot)) { stalled = true; break; }
        uint8_t *dst = OH_AVBuffer_GetAddr(slot.second);
        const int32_t cap = OH_AVBuffer_GetCapacity(slot.second);
        const size_t head = adts ? 7 : 0;
        const int32_t want = static_cast<int32_t>(u.bytes.size() + head);
        const int32_t size = want < cap ? want : cap;
        if (adts) AdtsHeader(t.asc, u.bytes.size(), dst);
        std::memcpy(dst + head, u.bytes.data(), static_cast<size_t>(size) - head);
        OH_AVCodecBufferAttr attr{u.ptsUs, size, 0, AVCODEC_BUFFER_FLAGS_NONE};
        OH_AVBuffer_SetBufferAttr(slot.second, &attr);
        OH_AudioCodec_PushInputBuffer(codec, slot.first);
        pushed++;
    }
    if (!stalled) {
        std::pair<uint32_t, OH_AVBuffer *> slot;
        if (take(slot)) {
            OH_AVCodecBufferAttr attr{0, 0, 0, AVCODEC_BUFFER_FLAGS_EOS};
            OH_AVBuffer_SetBufferAttr(slot.second, &attr);
            OH_AudioCodec_PushInputBuffer(codec, slot.first);
            std::unique_lock<std::mutex> lock(run.m);
            run.cv.wait_for(lock, std::chrono::seconds(3), [&] { return run.eos; });
        }
    }
    OH_AudioCodec_Stop(codec);
    OH_AudioCodec_Destroy(codec);

    std::lock_guard<std::mutex> lock(run.m);
    const double rms = run.samples ? std::sqrt(run.sumSq / static_cast<double>(run.samples)) : 0;
    const int ch = run.outChannels > 0 ? run.outChannels : t.channels;
    const int rate = run.outRate > 0 ? run.outRate : t.sampleRate;
    char seconds[32];
    std::snprintf(seconds, sizeof seconds, "%.2f",
                  ch > 0 && rate > 0 ? static_cast<double>(run.samples) / ch / rate : 0.0);
    return std::string(label) + ": pushed " + std::to_string(pushed) + "/" + std::to_string(units.size()) +
           (stalled ? " (stalled)" : "") + ", out buffers " + std::to_string(run.outBuffers) + ", " + seconds +
           " s PCM @" + std::to_string(rate) + "x" + std::to_string(ch) + ", rms " + Db(rms) + ", peak " +
           std::to_string(run.peak) + ", codec errors " + std::to_string(run.errors) +
           (run.errors ? " (last " + std::to_string(run.error) + ")" : "") + (run.eos ? ", eos" : ", no eos") +
           ", callbacks out " + std::to_string(run.outCallbacks) + " / need-input " + std::to_string(run.needInputs) +
           (run.streamChanged ? ", stream changed" : "");
}

// ---- render ---------------------------------------------------------------------------------------

struct RenderRun {
    const std::vector<int16_t> *pcm = nullptr;
    size_t cursor = 0;
    size_t end = 0;
    std::mutex m;
    std::condition_variable cv;
    bool drained = false;
    int errors = 0;
};

int32_t OnWriteData(OH_AudioRenderer *, void *user, void *buffer, int32_t length) {
    auto *run = static_cast<RenderRun *>(user);
    auto *out = static_cast<int16_t *>(buffer);
    const size_t want = static_cast<size_t>(length) / 2;
    std::lock_guard<std::mutex> lock(run->m);
    const size_t have = run->end > run->cursor ? run->end - run->cursor : 0;
    const size_t n = have < want ? have : want;
    if (n) std::memcpy(out, run->pcm->data() + run->cursor, n * 2);
    if (n < want) std::memset(out + n, 0, (want - n) * 2);
    run->cursor += n;
    if (run->cursor >= run->end) {
        run->drained = true;
        run->cv.notify_all();
    }
    return 0;
}

int32_t OnRenderError(OH_AudioRenderer *, void *user, OH_AudioStream_Result) {
    auto *run = static_cast<RenderRun *>(user);
    std::lock_guard<std::mutex> lock(run->m);
    run->errors++;
    return 0;
}

/// Plays [seconds] of [pcm] through OHAudio at [volume] (stream volume, never the system's).
std::string Render(const std::vector<int16_t> &pcm, int rate, int channels, double seconds, float volume) {
    RenderRun run;
    run.pcm = &pcm;
    run.end = std::min(pcm.size(), static_cast<size_t>(seconds * rate * channels));
    OH_AudioStreamBuilder *builder = nullptr;
    if (OH_AudioStreamBuilder_Create(&builder, AUDIOSTREAM_TYPE_RENDERER) != AUDIOSTREAM_SUCCESS) return "render: no builder";
    OH_AudioStreamBuilder_SetSamplingRate(builder, rate);
    OH_AudioStreamBuilder_SetChannelCount(builder, channels);
    OH_AudioStreamBuilder_SetSampleFormat(builder, AUDIOSTREAM_SAMPLE_S16LE);
    OH_AudioStreamBuilder_SetEncodingType(builder, AUDIOSTREAM_ENCODING_TYPE_RAW);
    OH_AudioStreamBuilder_SetRendererInfo(builder, AUDIOSTREAM_USAGE_MUSIC);
    OH_AudioRenderer_Callbacks callbacks{};
    callbacks.OH_AudioRenderer_OnWriteData = OnWriteData;
    callbacks.OH_AudioRenderer_OnError = OnRenderError;
    OH_AudioStreamBuilder_SetRendererCallback(builder, callbacks, &run);
    OH_AudioRenderer *renderer = nullptr;
    const auto gen = OH_AudioStreamBuilder_GenerateRenderer(builder, &renderer);
    OH_AudioStreamBuilder_Destroy(builder);
    if (gen != AUDIOSTREAM_SUCCESS || !renderer) return "render: GenerateRenderer failed " + std::to_string(gen);
    OH_AudioRenderer_SetVolume(renderer, volume);
    const auto started = OH_AudioRenderer_Start(renderer);
    {
        std::unique_lock<std::mutex> lock(run.m);
        run.cv.wait_for(lock, std::chrono::milliseconds(static_cast<int>((seconds + 3) * 1000)), [&] { return run.drained; });
    }
    int64_t frames = 0;
    OH_AudioRenderer_GetFramesWritten(renderer, &frames);
    OH_AudioRenderer_Stop(renderer);
    OH_AudioRenderer_Release(renderer);
    char line[160];
    std::snprintf(line, sizeof line, "render: start %d, %lld frames written (%.2f s) at volume %.2f, drained %d, errors %d",
                  static_cast<int>(started), static_cast<long long>(frames), rate ? static_cast<double>(frames) / rate : 0.0,
                  volume, run.drained ? 1 : 0, run.errors);
    return line;
}

// ---- NAPI -----------------------------------------------------------------------------------------

bool Bytes(napi_env env, napi_value v, const uint8_t *&p, size_t &n) {
    void *data = nullptr;
    if (napi_get_arraybuffer_info(env, v, &data, &n) != napi_ok) return false;
    p = static_cast<const uint8_t *>(data);
    return true;
}

// p2Decode(init: ArrayBuffer, segments: ArrayBuffer[]): string — the report (no audio content).
napi_value P2DecodeJs(napi_env env, napi_callback_info info) {
    size_t argc = 4;
    napi_value a[4] = {};
    napi_get_cb_info(env, info, &argc, a, nullptr, nullptr);
    std::string report;
    auto done = [&]() {
        napi_value r = nullptr;
        napi_create_string_utf8(env, report.c_str(), report.size(), &r);
        return r;
    };
    const uint8_t *init = nullptr;
    size_t initLen = 0;
    if (argc < 2 || !Bytes(env, a[0], init, initLen)) {
        report = "p2Decode(init, segments) needs an init ArrayBuffer";
        return done();
    }
    Track t;
    std::string err;
    if (!ParseInit(init, initLen, t, err)) {
        report = "init: " + err;
        return done();
    }
    report += "init: entry " + CcStr(t.entryType) + " (orig " + CcStr(t.originalFormat) + "), scheme " + CcStr(t.scheme) +
              ", protected " + std::to_string(t.isProtected) + ", per-sample IV " + std::to_string(t.perSampleIvSize) +
              ", constant IV " + std::to_string(t.constantIvSize) + ", " + std::to_string(t.sampleRate) + " Hz x" +
              std::to_string(t.channels) + ", objectType " + std::to_string(t.objectType) + ", ASC " +
              std::to_string(t.asc.size()) + " B, timescale " + std::to_string(t.timescale) + "\n";

    uint32_t segCount = 0;
    napi_get_array_length(env, a[1], &segCount);
    std::vector<Unit> units;
    SegmentStats st;
    int64_t decodeTime = 0;
    for (uint32_t i = 0; i < segCount; ++i) {
        napi_value seg = nullptr;
        napi_get_element(env, a[1], i, &seg);
        const uint8_t *p = nullptr;
        size_t n = 0;
        if (!Bytes(env, seg, p, n)) continue;
        if (!ParseSegment(p, n, t, decodeTime, units, st, err)) {
            report += "segment " + std::to_string(i) + ": " + err + "\n";
            break;
        }
    }
    report += "segments: " + std::to_string(segCount) + ", moofs " + std::to_string(st.moofs) + ", samples " +
              std::to_string(st.samples) + ", senc " + std::to_string(st.sencBoxes) + " (with subsamples " +
              std::to_string(st.subsampleSamples) + ")" + (st.absoluteBase ? ", ABSOLUTE base offsets" : "") + "\n";
    if (units.empty()) {
        report += "no samples";
        return done();
    }
    report += "pts: " + std::to_string(units.front().ptsUs) + " .. " + std::to_string(units.back().ptsUs) + " us\n";

    // Shape check without looking at content: a stereo AAC-LC raw_data_block starts with a CPE
    // (id_syn_ele 001 in the top 3 bits of byte 0).
    auto cpeShare = [&](const std::vector<Unit> &us) {
        int n = 0;
        for (const Unit &u : us)
            if (!u.bytes.empty() && (u.bytes[0] >> 5) == 1) n++;
        return std::to_string(n) + "/" + std::to_string(us.size());
    };
    std::vector<std::vector<uint8_t>> heads;
    for (const Unit &u : units) heads.emplace_back(u.bytes.begin(), u.bytes.begin() + std::min<size_t>(16, u.bytes.size()));
    report += "before decrypt: CPE-shaped " + cpeShare(units) + "\n";

    // Control: the encrypted stream as is.
    report += Decode(t, units, "encrypted") + "\n";

    // Decrypt in place (copies of the samples, in memory only).
    int ok = 0, failed = 0, shorter = 0;
    std::string firstError;
    for (Unit &u : units) {
        unsigned clear = 0;
        std::string e;
        if (FhDecryptSample(u.bytes.data(), static_cast<unsigned>(u.bytes.size()), &clear, &e) != 0) {
            failed++;
            if (firstError.empty()) firstError = e;
            continue;
        }
        ok++;
        if (clear > 0 && clear < u.bytes.size()) {
            u.bytes.resize(clear);
            shorter++;
        }
    }
    int changed = 0;
    for (size_t i = 0; i < units.size(); ++i)
        if (!std::equal(heads[i].begin(), heads[i].end(), units[i].bytes.begin())) changed++;
    for (auto &h : heads) std::fill(h.begin(), h.end(), 0);
    report += "after decrypt: CPE-shaped " + cpeShare(units) + ", first 16 bytes changed in " + std::to_string(changed) + "\n";
    report += "decrypt: ok " + std::to_string(ok) + ", failed " + std::to_string(failed) + ", shortened " +
              std::to_string(shorter) + (firstError.empty() ? "" : " (first error: " + firstError + ")") + "\n";
    report += Decode(t, units, "decrypted raw+config") + "\n";
    std::vector<int16_t> pcm;
    report += Decode(t, units, "decrypted ADTS", true, &pcm);
    double renderSeconds = 0;
    double volume = 0;
    if (argc >= 3) napi_get_value_double(env, a[2], &renderSeconds);
    if (argc >= 4) napi_get_value_double(env, a[3], &volume);
    if (renderSeconds > 0 && !pcm.empty()) {
        report += "\n" + Render(pcm, t.sampleRate, t.channels, renderSeconds, static_cast<float>(std::max(0.0, std::min(1.0, volume))));
    }
    std::fill(pcm.begin(), pcm.end(), 0);
    // Drop the clear bytes now.
    for (Unit &u : units) std::fill(u.bytes.begin(), u.bytes.end(), 0);
    return done();
}

} // namespace

void RegisterPhase2(napi_env env, napi_value exports) {
    napi_property_descriptor desc[] = {
        {"p2Decode", nullptr, P2DecodeJs, nullptr, nullptr, nullptr, napi_default, nullptr},
    };
    napi_define_properties(env, exports, sizeof desc / sizeof desc[0], desc);
}
