// Host tests of Sing's native core (ohos/entry/src/main/cpp/sing/*.h: everything but the system's decoder, separation
// and renderer). sing_native_core_test.dart compiles this and runs one case per process: `sing_core_test CASE`.
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <iostream>
#include <map>
#include <memory>
#include <string>
#include <thread>
#include <vector>

#include "feed.h"
#include "heard.h"
#include "http_source.h"
#include "lineup.h"
#include "live_mix.h"
#include "output.h"
#include "pcm.h"
#include "pump.h"
#include "resampler.h"
#include "trail.h"

using namespace yoin::sing;

namespace {

#define CHECK(condition, ...)                                         \
    do {                                                              \
        if (!(condition)) {                                           \
            printf("%s:%d: %s\n  ", __FILE__, __LINE__, #condition);  \
            printf("" __VA_ARGS__);                                   \
            printf("\n");                                             \
            exit(1);                                                  \
        }                                                             \
    } while (0)

// ---- the golden vectors, handed over by the Dart test ----

RampCurve CurveOf(const std::string &name) {
    if (name == "Linear") return RampCurve::kLinear;
    if (name == "EaseOutCubic") return RampCurve::kEaseOutCubic;
    CHECK(name == "EaseInOut", "curve %s", name.c_str());
    return RampCurve::kEaseInOut;
}

// In: "NAME T" lines. Out: the curve at T.
void ReplayCurves() {
    std::string name;
    float t;
    while (std::cin >> name >> t) printf("%.9g\n", EvaluateRamp(CurveOf(name), t));
}

// In: "RATE INITIAL FRAMES", then per frame its event (`-`, `cutIn G`, `ramp G MS CURVE`, `set G`), the flags
// want/inVocal/inSong and XL XR VL VR. Out per frame: gain, availability, left, right.
void ReplayLive() {
    int rate, frames;
    float initial;
    std::cin >> rate >> initial >> frames;
    LiveMixCore core;
    core.Configure(rate);
    core.SetGain(initial);
    for (int n = 0; n < frames; n++) {
        std::string op;
        std::cin >> op;
        float g = 0;
        if (op == "cutIn") {
            std::cin >> g;
            core.CutIn(g);
        } else if (op == "ramp") {
            int ms;
            std::string curve;
            std::cin >> g >> ms >> curve;
            core.StartRamp(g, ms, CurveOf(curve));
        } else if (op == "set") {
            std::cin >> g;
            core.SetGain(g);
        }
        int want, inVocal, inSong;
        float x[2], v[2];
        std::cin >> want >> inVocal >> inSong >> x[0] >> x[1] >> v[0] >> v[1];
        CHECK(std::cin.good() || n == frames - 1, "frame %d", n);
        const float s = core.Step(want != 0, inVocal != 0, inSong != 0);
        for (int c = 0; c < 2; c++) {
            if (s != LiveMixCore::kPass) x[c] = MixSample(x[c], s, v[c]);
        }
        printf("%.9g %.9g %.9g %.9g\n", core.gain(), core.availability(), x[0], x[1]);
    }
}

void PrintConstants() {
    printf("%d %d %d %d\n", LiveMixCore::kAvailabilityRampMs, LiveMixCore::kSliderRampMs, LiveMixCore::kCutInGlideMs,
        LiveMixCore::kCutOutGlideMs);
}

// ---- samples and channels ----

void SampleFormats() {
    float out[2];
    auto one = [&out](std::vector<uint8_t> bytes, SampleFormat f) {
        ToStereo(bytes.data(), f, 1, 1, out);
        CHECK(out[0] == out[1], "mono plays on both sides");
        return out[0];
    };
    CHECK(one({0x80}, SampleFormat::kU8) == 0.0f);
    CHECK(one({0x00}, SampleFormat::kU8) == -1.0f);
    CHECK(one({0x00, 0x80}, SampleFormat::kS16) == -1.0f);
    CHECK(one({0x00, 0x40}, SampleFormat::kS16) == 0.5f);
    CHECK(one({0x00, 0x00, 0x40}, SampleFormat::kS24) == 0.5f);
    CHECK(one({0x01, 0x00, 0x80}, SampleFormat::kS24) == static_cast<float>(-8388607 / 8388608.0));
    CHECK(one({0x00, 0x00, 0x00, 0xC0}, SampleFormat::kS32) == -0.5f);
    CHECK(one({0x00, 0x00, 0x80, 0x3E}, SampleFormat::kF32) == 0.25f);
    CHECK(one({0x00, 0x00, 0xC0, 0x7F}, SampleFormat::kF32) == 0.0f, "not a number is silence");
}

// Android SingCodecsTest: a full-scale signal on every channel comes out at full scale, and each channel lands where
// it belongs.
void FoldDowns() {
    constexpr float kM3 = 0.70710678f;
    auto fold = [](std::vector<float> s) {
        float l, r;
        FoldDown(s.data(), static_cast<int>(s.size()), &l, &r);
        return std::pair(l, r);
    };
    for (int n = 1; n <= 8; n++) {
        const auto [l, r] = fold(std::vector<float>(n, 1.0f));
        CHECK(std::abs(l - 1) < 1e-6 && std::abs(r - 1) < 1e-6, "%d channels: %f %f", n, l, r);
    }
    CHECK(fold({1, 0, 0}) == std::pair(1 / (1 + kM3), 0.0f), "3: left stays left");
    CHECK(fold({0, 0, 1}) == std::pair(kM3 / (1 + kM3), kM3 / (1 + kM3)), "3: the centre goes to both");
    CHECK(fold({0, 0, 1, 0}) == std::pair(kM3 / (1 + kM3), 0.0f), "4: the third is left rear");
    CHECK(fold({0, 0, 0, 1, 0}) == std::pair(kM3 / (1 + 2 * kM3), 0.0f), "5: the fourth is left rear");
    CHECK(fold({0, 0, 0, 1, 0, 0}) == std::pair(0.0f, 0.0f), "5.1: the LFE is dropped");
    CHECK(fold({0, 0, 0, 0, 1, 0}) == std::pair(kM3 / (1 + 2 * kM3), 0.0f), "5.1: the fifth is left rear");
    CHECK(fold({0, 0, 0, 0, 0, 1}) == std::pair(0.0f, kM3 / (1 + 2 * kM3)), "5.1: the sixth is right rear");
}

// ---- the resampler ----

std::vector<float> Tone(double hz, int rate, int64_t from, int frames) {
    std::vector<float> out;
    for (int64_t n = from; n < from + frames; n++) {
        out.push_back(static_cast<float>(0.5 * std::sin(2 * M_PI * hz * n / rate)));
        out.push_back(static_cast<float>(0.5 * std::cos(2 * M_PI * hz * n / rate)));
    }
    return out;
}

std::vector<float> Resample(Resampler *r, const std::vector<float> &in, int64_t first, int piece, bool finish = true) {
    std::vector<float> out;
    r->Reset(first);
    const int frames = static_cast<int>(in.size() / 2);
    for (int at = 0; at < frames; at += piece) r->Process(in.data() + at * 2, std::min(piece, frames - at), &out);
    if (finish) r->Finish(first + frames, &out);
    return out;
}

void ResamplerKeepsTones() {
    for (int rate : {8000, 22050, 32000, 44100, 48000, 88200, 96000, 192000}) {
        for (double hz : {60.0, 1000.0, 0.42 * std::min(rate, kRate)}) {
            Resampler r(rate, kRate);
            const auto out = Resample(&r, Tone(hz, rate, 0, rate), 0, 777);
            CHECK(static_cast<int>(out.size() / 2) == kRate, "%d Hz: a second is %zu frames", rate, out.size() / 2);
            const auto want = Tone(hz, kRate, 0, kRate);
            double error = 0, power = 0;
            for (int n = kRate / 10; n < kRate * 9 / 10; n++) {
                for (int c = 0; c < 2; c++) {
                    const double d = out[n * 2 + c] - want[n * 2 + c];
                    error += d * d;
                    power += want[n * 2 + c] * want[n * 2 + c];
                }
            }
            const double db = 10 * std::log10(error / power + 1e-30);
            CHECK(db < -85, "%d Hz, a %.0f Hz tone: %.1f dB of error", rate, hz, db);
        }
    }
}

void ResamplerDropsWhatDoesNotFit() {
    // 30 kHz from a 96 kHz song can't be played at 48 kHz: it must not fold back to 18 kHz.
    Resampler r(96000, kRate);
    const auto out = Resample(&r, Tone(30000, 96000, 0, 96000), 0, 4096);
    double power = 0;
    for (int n = kRate / 10; n < kRate * 9 / 10; n++) power += out[n * 2] * out[n * 2];
    const double db = 10 * std::log10(power / (kRate * 0.8) / 0.125 + 1e-30);
    CHECK(db < -85, "%.1f dB left", db);
}

void ResamplerStartsAnywhere() {
    // From the middle of the song it gives the samples the whole song has there.
    for (int rate : {44100, 48000, 96000, 11025}) {
        const auto song = Tone(441.7, rate, 0, rate * 2);
        Resampler whole(rate, kRate);
        const auto all = Resample(&whole, song, 0, 1000);
        const int64_t from = rate * 3 / 4 + 123;
        Resampler part(rate, kRate);
        const auto some = Resample(&part, {song.begin() + from * 2, song.end()}, from, 333);
        const int64_t first = part.OutputAt(from);
        CHECK(all.size() / 2 == static_cast<size_t>(first) + some.size() / 2, "%d Hz: the end is the same", rate);
        for (size_t n = 2000; n < some.size() / 2; n++) {
            CHECK(some[n * 2] == all[(first + n) * 2], "%d Hz: frame %zu", rate, n);
        }
    }
}

// ---- song and vocals side by side ----

std::vector<Block> Drain(Lineup *lineup) {
    std::vector<Block> out;
    Block b;
    while (lineup->Fill(&b)) out.push_back(b);
    return out;
}

void LineupLooksAhead() {
    Lineup lineup(1000);
    lineup.Begin(4800);
    const std::vector<float> x(10000 * 2, 0.5f);
    lineup.AddMix(x.data(), 10000);
    CHECK(Drain(&lineup).empty(), "nothing goes out before its vocals are known");
    // In for 3000 frames, missing for 500, in again to the end.
    lineup.AddVocal(x.data(), 3000);
    auto blocks = Drain(&lineup);
    CHECK(blocks.size() == 4, "%zu blocks: only what the ramp ahead of is known", blocks.size());
    lineup.AddVocal(nullptr, 500);
    lineup.AddVocal(x.data(), 6500);
    lineup.End(4800 + 10000);
    for (const auto &b : Drain(&lineup)) blocks.push_back(b);
    CHECK(lineup.ended());
    int64_t n = 0;
    for (const auto &b : blocks) {
        CHECK(b.start == 4800 + n);
        for (int i = 0; i < b.frames; i++, n++) {
            const bool in = n < 3000 || n >= 3500;
            // One frame either side: the ramp takes the 1000 frames up to the gap.
            const bool want = n < 3000 - 1000 || n >= 3500;
            CHECK(((b.marks[i] & kVocalIn) != 0) == in, "frame %lld", static_cast<long long>(n));
            CHECK(((b.marks[i] & kVocalWant) != 0) == want, "frame %lld", static_cast<long long>(n));
        }
    }
    CHECK(n == 10000, "%lld frames", static_cast<long long>(n));
}

// ---- the worker ----

// A song of `length` frames whose left channel counts frames and right is a tone; its decoder lands `early` frames
// before the place asked for, as a compressed file's does.
struct FakeSong : PcmSource {
    int hz = kRate;
    int64_t length = 0;
    int64_t early = 0;
    int64_t at = 0;
    int64_t failAt = -1;
    int piece = 1152;
    int64_t seekedTo = -1;

    static float Left(int64_t n) { return static_cast<float>(n % 40000) / 65536.0f; }
    static float Right(int64_t n) { return static_cast<float>(0.4 * std::sin(n * 0.05)); }

    int rate() const override { return hz; }
    bool SeekTo(int64_t frame) override {
        seekedTo = frame;
        at = std::min(length, std::max<int64_t>(0, frame - early));
        return true;
    }
    Read ReadFrames(std::vector<float> *out, int64_t *first) override {
        if (failAt >= 0 && at >= failAt) return Read::kError;
        if (at >= length) {
            *first = length;
            return Read::kEnd;
        }
        *first = at;
        for (int i = 0; i < piece && at < length; i++, at++) {
            out->push_back(Left(at));
            out->push_back(Right(at));
        }
        return Read::kData;
    }
};

// "Vocals" are half the song, late by kDelay, silent for 170 ms and wrong for half a second after a start, as the
// system's are.
struct FakeSeparator : Separator {
    std::vector<float> line;
    int64_t in = 0;
    int starts = 0;
    int64_t failAtStep = -1;
    int64_t steps = 0;
    bool broken = false;
    int sleepMs = 0;

    bool Start() override {
        if (broken) return false;
        starts++;
        in = 0;
        line.assign(kDelay * 2, 0.0f);
        return true;
    }
    bool Process(const float *song, float *vocals) override {
        if (steps++ == failAtStep) return false;
        if (sleepMs > 0) std::this_thread::sleep_for(std::chrono::milliseconds(sleepMs));
        line.insert(line.end(), song, song + kStep * 2);
        for (int i = 0; i < kStep; i++, in++) {
            const int64_t frame = in - kDelay; // since the start
            const float wrong = frame < kRate / 6 ? 0.0f : frame < kWarmUp ? 3.0f : 0.5f;
            vocals[i * 2] = line[i * 2] * wrong;
            vocals[i * 2 + 1] = line[i * 2 + 1] * wrong;
        }
        line.erase(line.begin(), line.begin() + kStep * 2);
        return true;
    }
};

// Pumps to the end, taking everything out as it comes.
std::vector<Block> PumpAll(Pump *pump, Feed *feed, Pump::Step end = Pump::Step::kDone) {
    std::vector<Block> out;
    CHECK(pump->Begin(feed));
    for (int i = 0; i < 1000000; i++) {
        const Pump::Step step = pump->Run();
        while (const Block *b = feed->Front()) {
            out.push_back(*b);
            feed->Pop();
        }
        if (step == Pump::Step::kMore || step == Pump::Step::kFull) continue;
        CHECK(step == end, "ended with %d", static_cast<int>(step));
        return out;
    }
    CHECK(false, "never ended");
    return out;
}

void PumpGivesTheSongExactly() {
    for (int64_t early : {0, 5000}) {
        for (int64_t start : {0, 7, 30000, 123456}) {
            FakeSong song;
            song.length = 200001;
            song.early = early;
            FakeSeparator separator;
            Pump pump(&song, &separator);
            Feed feed(start, 1);
            int64_t n = start;
            for (const Block &b : PumpAll(&pump, &feed)) {
                CHECK(b.start == n);
                for (int i = 0; i < b.frames; i++, n++) {
                    CHECK(b.mix[i * 2] == FakeSong::Left(n) && b.mix[i * 2 + 1] == FakeSong::Right(n),
                        "from %lld: frame %lld", static_cast<long long>(start), static_cast<long long>(n));
                    CHECK((b.marks[i] & kVocalWant) != 0, "from %lld: frame %lld has its vocals",
                        static_cast<long long>(start), static_cast<long long>(n));
                    CHECK(b.vocal[i * 2] == b.mix[i * 2] * 0.5f, "from %lld: vocals of frame %lld, %g of %g",
                        static_cast<long long>(start), static_cast<long long>(n), b.vocal[i * 2], b.mix[i * 2]);
                }
            }
            CHECK(n == song.length, "%lld frames", static_cast<long long>(n));
            CHECK(pump.length() == song.length);
            CHECK(feed.done());
        }
    }
}

void PumpPlaysOnWhenSeparationFails() {
    FakeSong song;
    song.length = kRate * 10;
    FakeSeparator separator;
    separator.failAtStep = 150; // 3 s in, less the half second before the song
    Pump pump(&song, &separator);
    Feed feed(0, 1);
    int64_t n = 0, without = 0, wrong = 0;
    for (const Block &b : PumpAll(&pump, &feed)) {
        for (int i = 0; i < b.frames; i++, n++) {
            CHECK(b.mix[i * 2] == FakeSong::Left(n), "frame %lld", static_cast<long long>(n));
            if ((b.marks[i] & kVocalIn) == 0) without++;
            else if (b.vocal[i * 2] != b.mix[i * 2] * 0.5f) wrong++;
        }
    }
    CHECK(n == song.length);
    CHECK(wrong == 0, "%lld frames with vocals of the warm-up", static_cast<long long>(wrong));
    CHECK(separator.starts == 2);
    CHECK(without > kRate / 2 && without < kRate, "%lld frames without", static_cast<long long>(without));
    CHECK(!pump.vocalsLost());
}

void PumpGivesUpOnABrokenSeparation() {
    FakeSong song;
    song.length = kRate;
    FakeSeparator separator;
    separator.broken = true;
    Pump pump(&song, &separator);
    Feed feed(0, 1);
    int64_t n = 0;
    for (const Block &b : PumpAll(&pump, &feed)) {
        for (int i = 0; i < b.frames; i++, n++) CHECK(b.mix[i * 2] == FakeSong::Left(n) && b.marks[i] == 0);
    }
    CHECK(n == song.length);
    CHECK(pump.vocalsLost());
}

void PumpGoesWithoutWhenBehind() {
    // 25 ms for every 20 ms of song, into a feed that is nearly empty: the song must not wait for that.
    FakeSong song;
    song.length = kRate * 12;
    FakeSeparator separator;
    separator.sleepMs = 25;
    Pump pump(&song, &separator);
    Feed feed(0, 0.2);
    int64_t without = 0;
    for (const Block &b : PumpAll(&pump, &feed)) {
        for (int i = 0; i < b.frames; i++) without += (b.marks[i] & kVocalIn) == 0;
    }
    CHECK(without > kRate * 8, "%lld frames without", static_cast<long long>(without));
    CHECK(separator.steps < 150, "%lld steps", static_cast<long long>(separator.steps));
}

void PumpForgetsThatItWasSlow() {
    // Slow for a while, so it goes without; then a seek back, or on, and all is well again: the vocals are there from
    // the start.
    for (int64_t start : {int64_t{0}, int64_t{kRate * 3}}) {
        FakeSong song;
        song.length = kRate * 8;
        FakeSeparator separator;
        separator.sleepMs = 25;
        Pump pump(&song, &separator);
        Feed feed(kRate, 0.2);
        int64_t without = 0;
        for (const Block &b : PumpAll(&pump, &feed)) {
            for (int i = 0; i < b.frames; i++) without += (b.marks[i] & kVocalIn) == 0;
        }
        CHECK(without > kRate * 4, "%lld frames without", static_cast<long long>(without));
        separator.sleepMs = 0;
        Feed again(start, 0.2);
        for (const Block &b : PumpAll(&pump, &again)) {
            for (int i = 0; i < b.frames; i++) {
                CHECK((b.marks[i] & kVocalIn) != 0, "frame %lld", static_cast<long long>(b.start + i));
            }
        }
    }
    // After a while without, the speed is measured anew: one slow stretch doesn't cost the rest of the song.
    FakeSong song;
    song.length = kRate * 40;
    FakeSeparator separator;
    separator.sleepMs = 25;
    Pump pump(&song, &separator);
    Feed feed(0, 0.2);
    CHECK(pump.Begin(&feed));
    int64_t without = 0;
    for (Pump::Step step = Pump::Step::kMore; step != Pump::Step::kDone;) {
        step = pump.Run();
        while (const Block *b = feed.Front()) {
            for (int i = 0; i < b->frames; i++) without += (b->marks[i] & kVocalIn) == 0;
            if (b->start > kRate * 3) separator.sleepMs = 0;
            feed.Pop();
        }
    }
    CHECK(without > kRate * 9 && without < kRate * 12, "%lld frames without", static_cast<long long>(without));
}

void PumpReportsWhatItMeets() {
    FakeSong song;
    song.length = kRate * 2;
    song.failAt = kRate;
    FakeSeparator separator;
    Pump pump(&song, &separator);
    Feed feed(0, 1);
    PumpAll(&pump, &feed, Pump::Step::kFailed);
    // Past the end of the song: nothing to play, and it is done.
    song.failAt = -1;
    Feed past(kRate * 3, 1);
    CHECK(PumpAll(&pump, &past).empty());
    CHECK(past.done());
    // An empty feed says so, a full one too.
    Feed small(0, 0.05);
    CHECK(pump.Begin(&small));
    Pump::Step step = Pump::Step::kMore;
    for (int i = 0; i < 10000 && step == Pump::Step::kMore; i++) step = pump.Run();
    CHECK(step == Pump::Step::kFull);
}

void PumpResamples() {
    FakeSong song;
    song.hz = 44100;
    song.length = 44100 * 3;
    FakeSeparator separator;
    Pump pump(&song, &separator);
    Feed whole(0, 1);
    std::vector<float> all;
    for (const Block &b : PumpAll(&pump, &whole)) all.insert(all.end(), b.mix, b.mix + b.frames * 2);
    CHECK(all.size() / 2 == static_cast<size_t>(kRate) * 3, "%zu frames", all.size() / 2);
    Feed part(77777, 1);
    size_t n = 77777;
    for (const Block &b : PumpAll(&pump, &part)) {
        for (int i = 0; i < b.frames; i++, n++) CHECK(b.mix[i * 2] == all[n * 2], "frame %zu", n);
    }
    CHECK(n == all.size() / 2);
}

// ---- the bytes over HTTP ----

// A server on threads of its own, one per request.
struct FakeServer : HttpTransport {
    std::string body;
    bool ranges = true;
    bool length = true;
    int status = 200;
    size_t chunk = 16384;
    int chunkMs = 0;
    // Answers that stop after this many bytes, and requests that say nothing.
    std::map<int, size_t> stopAfter;
    std::map<int, bool> silent;
    // Requests that get a page of the server's own, with this status, this many bytes and no Content-Range.
    std::map<int, std::pair<int, size_t>> page;

    std::mutex m;
    std::vector<int64_t> asked;
    std::vector<bool> cancelled;
    std::vector<std::thread> threads;
    std::atomic<int64_t> sent{0};

    ~FakeServer() override {
        for (auto &t : threads) t.join();
    }
    int Get(const std::string &, const HttpHeaders &, int64_t from, std::shared_ptr<HttpAnswer> answer) override {
        const std::lock_guard<std::mutex> lock(m);
        const int n = static_cast<int>(asked.size());
        asked.push_back(from);
        cancelled.push_back(false);
        if (silent.count(n) != 0) return n;
        threads.emplace_back([this, n, from, answer] { Serve(n, from, answer.get()); });
        return n;
    }
    void Cancel(int request) override {
        const std::lock_guard<std::mutex> lock(m);
        cancelled[static_cast<size_t>(request)] = true;
    }
    bool Gone(int n) {
        const std::lock_guard<std::mutex> lock(m);
        return cancelled[static_cast<size_t>(n)];
    }
    void Serve(int n, int64_t from, HttpAnswer *answer) {
        if (status >= 400) {
            answer->OnHead("", 9);
            answer->OnData("not here!", 9);
            answer->OnEnd(status, 0);
            return;
        }
        if (page.count(n) != 0) {
            const auto [code, size] = page[n];
            answer->OnHead("", length ? static_cast<int64_t>(size) : -1);
            const std::string html(size, '<');
            answer->OnData(html.data(), html.size());
            answer->OnEnd(code, 0);
            return;
        }
        size_t at = ranges ? static_cast<size_t>(from) : 0;
        answer->OnHead(ranges ? "bytes " + std::to_string(at) + "-" + std::to_string(body.size() - 1) + "/" +
                    std::to_string(body.size()) : "",
            length ? static_cast<int64_t>(body.size() - at) : -1);
        const size_t end = stopAfter.count(n) != 0 ? std::min(body.size(), at + stopAfter[n]) : body.size();
        while (at < end && !Gone(n)) {
            if (chunkMs > 0) std::this_thread::sleep_for(std::chrono::milliseconds(chunkMs));
            const size_t k = std::min(chunk, end - at);
            answer->OnData(body.data() + at, k);
            at += k;
            sent += static_cast<int64_t>(k);
        }
        answer->OnEnd(ranges ? 206 : 200, end < body.size() ? 18 : 0);
    }
};

std::string Body(size_t size) {
    std::string out(size, 0);
    uint32_t v = 1;
    for (auto &c : out) c = static_cast<char>((v = v * 1664525 + 1013904223) >> 24);
    return out;
}

const HttpSource::Timing kQuick{200, 5, 400};

HttpSource Source(FakeServer *server, HttpSource::Timing timing = kQuick) {
    return HttpSource(server, "http://test/song", {}, "/tmp", timing);
}

// Reads and compares; answers what Read said.
int ReadAt(HttpSource *source, const FakeServer &server, int64_t at, int length) {
    std::vector<char> into(static_cast<size_t>(length));
    const int got = source->Read(at, into.data(), length);
    if (got > 0) CHECK(server.body.compare(static_cast<size_t>(at), got, into.data(), got) == 0, "at %lld", (long long)at);
    return got;
}

void HttpReadsStraightThrough() {
    FakeServer server;
    server.body = Body(3 << 20);
    HttpSource source = Source(&server);
    CHECK(source.Open() == 3 << 20);
    for (int64_t at = 0; at < 3 << 20; at += 100000) {
        CHECK(ReadAt(&source, server, at, 100000) == std::min<int64_t>(100000, (3 << 20) - at));
    }
    CHECK(ReadAt(&source, server, 3 << 20, 10) == ByteSource::kEnd);
    CHECK(server.asked == std::vector<int64_t>{0}, "one request, %zu made", server.asked.size());
}

void HttpJumpsAround() {
    // The start, an index at the end, the start again, then a far place: as a demuxer does. Slow, so that waiting for
    // the first request to get there would take 30 s.
    FakeServer server;
    server.body = Body(24 << 20);
    server.chunk = 65536;
    server.chunkMs = 80;
    HttpSource source = Source(&server, {5000, 5, 5000});
    CHECK(source.Open() == 24 << 20);
    const auto t0 = std::chrono::steady_clock::now();
    CHECK(ReadAt(&source, server, 0, 4096) == 4096);
    CHECK(ReadAt(&source, server, (24 << 20) - 5000, 9000) == 5000);
    CHECK(ReadAt(&source, server, 4096, 200000) == 200000);
    CHECK(ReadAt(&source, server, 12 << 20, 100000) == 100000);
    CHECK(ReadAt(&source, server, 10, 200000) == 200000);
    const double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    CHECK(s < 3, "%.1f s", s);
    CHECK(server.asked.size() <= 6, "%zu requests", server.asked.size());
}

void HttpWithoutRanges() {
    for (bool length : {true, false}) {
        FakeServer server;
        server.body = Body(1 << 20);
        server.ranges = false;
        server.length = length;
        HttpSource source = Source(&server);
        CHECK(source.Open() == 1 << 20);
        CHECK(ReadAt(&source, server, 900000, 1000) == 1000);
        CHECK(ReadAt(&source, server, 0, 1000) == 1000);
        CHECK(ReadAt(&source, server, (1 << 20) - 10, 1000) == 10);
        CHECK(server.asked.size() == 1);
    }
    FakeServer server; // smaller than what makes an answer sure
    server.body = Body(1000);
    server.ranges = false;
    HttpSource source = Source(&server);
    CHECK(source.Open() == 1000);
    CHECK(ReadAt(&source, server, 0, 2000) == 1000);
}

void HttpAsksAgain() {
    for (bool ranges : {true, false}) {
        FakeServer server;
        server.body = Body(2 << 20);
        server.ranges = ranges;
        server.stopAfter = {{0, 300000}, {1, 700000}};
        server.silent = {{2, true}};
        HttpSource source = Source(&server, {200, 5, 2000});
        CHECK(source.Open() == 2 << 20);
        CHECK(ReadAt(&source, server, 0, 2 << 20) == 2 << 20);
        CHECK(server.asked.size() == 4, "%zu requests", server.asked.size());
        CHECK(server.asked[1] == (ranges ? 300000 : 0) && server.asked[3] == (ranges ? 1000000 : 0));
        CHECK(source.error() == 0);
    }
}

void HttpErrorPages() {
    // The server restarts in the middle of the song: a page of its own comes instead, whatever its status and size.
    for (int status : {502, 200}) {
        for (bool length : {true, false}) {
            for (size_t size : {size_t{2000}, size_t{100000}}) {
                // So large, and it doesn't say how long it is: nobody can tell.
                if (!length && size > 65536) continue;
                FakeServer server;
                server.body = Body(4 << 20);
                server.length = length;
                server.page = {{1, {status, size}}};
                for (int i = 0; i < 50; i++) server.stopAfter[i] = 400000;
                HttpSource source = Source(&server, {2000, 5, 4000});
                CHECK(source.Open() == 4 << 20);
                CHECK(ReadAt(&source, server, 390000, 20000) == 20000, "%d, %zu bytes", status, size);
                CHECK(ReadAt(&source, server, 0, 5000) == 5000);
                CHECK(ReadAt(&source, server, 3 << 20, 5000) == 5000);
                CHECK(ReadAt(&source, server, 0, 4 << 20) == 4 << 20);
                CHECK(server.asked[2] == 400000, "asked on at %lld", static_cast<long long>(server.asked[2]));
            }
        }
    }
    {
        FakeServer server; // the very first answer is one
        server.body = Body(1 << 20);
        server.page = {{0, {503, 2000}}};
        server.stopAfter = {{1, 300000}};
        HttpSource source = Source(&server);
        CHECK(source.Open() == 1 << 20);
        CHECK(ReadAt(&source, server, 0, 1 << 20) == 1 << 20);
        CHECK(server.asked[2] == 300000, "ranges are used again");
    }
    {
        FakeServer server; // a transcode, asked again from its start: what is there stays
        server.body = Body(1 << 20);
        server.ranges = false;
        server.stopAfter = {{0, 400000}};
        server.page = {{1, {502, 2000}}};
        HttpSource source = Source(&server);
        CHECK(source.Open() == 1 << 20);
        CHECK(ReadAt(&source, server, 500000, 5000) == 5000);
        CHECK(ReadAt(&source, server, 0, 1 << 20) == 1 << 20);
    }
    {
        FakeServer server; // nothing but pages: it ends
        for (int i = 0; i < 100; i++) server.page[i] = {502, 2000};
        server.body = Body(1000);
        HttpSource source = Source(&server, {200, 1, 60000});
        CHECK(source.Open() == -1);
        CHECK(source.error() == 502);
        CHECK(server.asked.size() < 20, "%zu requests", server.asked.size());
    }
}

void HttpWrongLength() {
    // A transcode that names more bytes than it sends ends where it ends.
    FakeServer server;
    server.body = Body(500000);
    server.ranges = false;
    server.stopAfter = {{0, 400000}, {1, 400000}, {2, 400000}};
    HttpSource source = Source(&server);
    CHECK(source.Open() == 500000);
    CHECK(ReadAt(&source, server, 0, 500000) == 400000);
    CHECK(source.error() == 0);
}

void HttpFailures() {
    {
        FakeServer server;
        server.status = 404;
        server.ranges = false;
        HttpSource source = Source(&server);
        CHECK(source.Open() == -1);
        CHECK(source.error() == 404);
        CHECK(server.asked.size() == 1, "asking again for what isn't there");
    }
    {
        FakeServer server; // says nothing, ever
        for (int i = 0; i < 100; i++) server.silent[i] = true;
        HttpSource source = Source(&server, {400, 5, 1000});
        const auto t0 = std::chrono::steady_clock::now();
        CHECK(source.Open() == -1);
        CHECK(source.error() == -1);
        const double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        CHECK(s >= 1 && s < 2, "gave up after %.1f s", s);
    }
    {
        FakeServer server; // goes away in the middle: what came is still good, the rest is a failure and not the end
        server.body = Body(1 << 20);
        server.stopAfter = {{0, 300000}};
        for (int i = 1; i < 100; i++) server.silent[i] = true;
        HttpSource source = Source(&server, {100, 5, 300});
        CHECK(source.Open() == 1 << 20);
        CHECK(ReadAt(&source, server, 0, 300000) == 300000);
        CHECK(ReadAt(&source, server, 299000, 5000) == ByteSource::kFailed);
        CHECK(ReadAt(&source, server, 1000, 5000) == 5000);
        // It comes back.
        server.silent.clear();
        source.Resume();
        CHECK(ReadAt(&source, server, 299000, 5000) == 5000);
    }
}

void HttpInterrupted() {
    FakeServer server;
    server.body = Body(1 << 20);
    server.stopAfter = {{0, 100000}};
    server.silent = {{1, true}};
    HttpSource source = Source(&server, {5000, 5, 5000});
    CHECK(source.Open() == 1 << 20);
    std::thread other([&source] {
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
        source.Interrupt();
    });
    const auto t0 = std::chrono::steady_clock::now();
    CHECK(ReadAt(&source, server, 500, 200000) == ByteSource::kInterrupted);
    CHECK(std::chrono::steady_clock::now() - t0 < std::chrono::seconds(1));
    CHECK(ReadAt(&source, server, 500, 50000) == 50000, "what is there can still be read");
    source.Resume();
    CHECK(source.error() == 0);
    other.join();
}

// ---- the audio callback ----

// A feed of `frames` at a constant level: any step in the output is a click.
std::unique_ptr<Feed> Flat(int64_t start, int64_t frames, float level, bool done, float vocal = 0, double seconds = 60) {
    auto feed = std::make_unique<Feed>(start, seconds);
    while (frames > 0) {
        Block *b = feed->Writable();
        CHECK(b != nullptr);
        b->start = start;
        b->frames = static_cast<int>(std::min<int64_t>(frames, Block::kFrames));
        for (int i = 0; i < b->frames; i++) {
            b->mix[i * 2] = b->mix[i * 2 + 1] = level;
            b->vocal[i * 2] = b->vocal[i * 2 + 1] = vocal;
            b->marks[i] = kVocalIn | kVocalWant;
        }
        start += b->frames;
        frames -= b->frames;
        feed->Push();
    }
    if (done) feed->SetDone();
    return feed;
}

struct Player {
    Output output;
    std::vector<float> heard;
    int piece = 960;

    // Plays `frames`; answers the largest step between neighbouring frames.
    float Play(int frames) {
        float worst = 0;
        std::vector<float> out(piece * 2);
        for (int at = 0; at < frames; at += piece) {
            output.Render(out.data(), piece);
            for (int i = 0; i < piece; i++) {
                const float before = heard.empty() ? 0 : heard.back();
                worst = std::max(worst, std::abs(out[i * 2] - before));
                heard.push_back(out[i * 2]);
            }
        }
        return worst;
    }
};

// A 10 ms edge over a level of 0.5.
constexpr float kEdgeStep = 0.5f / Output::kEdgeFrames * 1.01f;

void OutputPlaysTheSongUntouched() {
    for (int piece : {960, 441, 97}) {
        FakeSong song;
        song.length = 100000;
        FakeSeparator separator;
        Pump pump(&song, &separator);
        Feed feed(0, 5);
        CHECK(pump.Begin(&feed));
        while (pump.Run() != Pump::Step::kDone) {
        }
        Player p;
        p.piece = piece;
        p.output.SetFeed(&feed);
        p.output.SetPlaying(true);
        p.Play(110000);
        for (int64_t n = 0; n < song.length; n++) CHECK(p.heard[n] == FakeSong::Left(n), "frame %lld", (long long)n);
        for (size_t n = song.length; n < p.heard.size(); n++) CHECK(p.heard[n] == 0);
        CHECK(p.output.finished());
        CHECK(p.output.starvations() == 0);
        CHECK(p.output.SongFrameAt(50000) == 50000);
        CHECK(p.output.SongFrameAt(105000) == song.length, "%lld", (long long)p.output.SongFrameAt(105000));
    }
}

void OutputTakesVocalsOutWithoutClicks() {
    const auto feed = Flat(kRate, kRate * 10, 0.5f, false, 0.25f);
    Player p;
    p.output.SetFeed(feed.get());
    p.output.SetPlaying(true);
    CHECK(p.Play(4800) <= kEdgeStep);
    CHECK(p.heard.back() == 0.5f, "the whole song at first");
    p.output.SetLevel(0.0f, LiveMixCore::kCutInGlideMs, RampCurve::kEaseOutCubic, true);
    CHECK(p.Play(kRate) < 0.25f * 3.1f / (0.95f * kRate), "the glide in is smooth");
    CHECK(p.heard.back() == 0.25f, "%g without the vocals", p.heard.back());
    CHECK(p.output.engaged());
    p.output.SetLevel(0.5f, LiveMixCore::kSliderRampMs, RampCurve::kLinear, false);
    CHECK(p.Play(4800) < 0.25f / (0.02f * kRate), "a slider move is smooth");
    CHECK(p.heard.back() == 0.375f, "%g at half", p.heard.back());
    // Many moves at once: the last one holds.
    for (int i = 0; i < 50; i++) p.output.SetLevel(i / 50.0f, LiveMixCore::kSliderRampMs, RampCurve::kLinear, false);
    p.output.SetLevel(1.0f, LiveMixCore::kSliderRampMs, RampCurve::kLinear, false);
    p.Play(4800);
    CHECK(p.heard.back() == 0.5f);
    // Sing comes on from the whole song, wherever the level was left.
    p.output.SetLevel(0.0f, 0, RampCurve::kLinear, false);
    p.Play(960);
    CHECK(p.heard.back() == 0.25f);
    const size_t before = p.heard.size();
    p.output.SetLevel(0.0f, LiveMixCore::kCutInGlideMs, RampCurve::kEaseOutCubic, true);
    p.Play(960);
    CHECK(p.heard[before] > 0.499f, "%g", p.heard[before]);
}

void OutputPausesAndSeeksWithoutClicks() {
    const auto one = Flat(kRate * 5, kRate * 5, 0.5f, false);
    const auto two = Flat(kRate * 90, kRate * 5, -0.4f, false);
    Player p;
    p.output.SetFeed(one.get());
    p.output.SetPlaying(true);
    float worst = p.Play(9600);
    CHECK(p.output.SongFrameAt(9600) == kRate * 5 + 9600, "%lld", (long long)p.output.SongFrameAt(9600));
    p.output.SetPlaying(false);
    worst = std::max(worst, p.Play(1920));
    CHECK(p.heard.back() == 0);
    const int64_t held = p.output.SongFrameAt(p.output.written());
    p.Play(9600);
    CHECK(p.output.SongFrameAt(p.output.written()) == held, "paused, the song stays where it is");
    CHECK(held == kRate * 5 + 9600 + Output::kEdgeFrames - 1, "%lld", (long long)held);
    p.output.SetPlaying(true);
    worst = std::max(worst, p.Play(9600));
    CHECK(p.heard.back() == 0.5f);
    const uint32_t since = p.output.epoch();
    p.output.SetFeed(two.get());
    CHECK(!p.output.Unused(one.get(), since), "still played");
    worst = std::max(worst, p.Play(9600));
    CHECK(p.output.Unused(one.get(), since));
    CHECK(p.heard.back() == -0.4f);
    CHECK(p.output.SongFrameAt(p.output.written()) == kRate * 90 + 9600 - Output::kEdgeFrames);
    CHECK(worst <= kEdgeStep, "a step of %g", worst);
}

void OutputKeepsTheOldPlaceUntilTheNewOneIsReady() {
    const auto one = Flat(kRate, kRate * 5, 0.5f, false);
    Feed two(kRate * 60, 5);
    Player p;
    p.output.SetFeed(one.get());
    p.output.SetPlaying(true);
    p.Play(9600);
    p.output.SetFeed(&two);
    p.Play(4800);
    CHECK(p.heard.back() == 0.5f, "nothing prepared yet: the old place goes on");
    p.output.CutOld();
    CHECK(p.Play(4800) <= kEdgeStep);
    CHECK(p.heard.back() == 0, "until it takes too long");
    p.Play(4800);
    CHECK(p.heard.back() == 0);
    CHECK(p.output.starvations() == 0, "waiting for a seek is not running dry");
    // Paused, sought, and played again before the new place is ready: the old one must not come back.
    const auto three = Flat(kRate * 2, kRate * 5, 0.5f, false);
    Player q;
    q.output.SetFeed(three.get());
    q.output.SetPlaying(true);
    q.Play(9600);
    q.output.SetPlaying(false);
    q.Play(1920);
    q.output.SetFeed(&two);
    q.output.SetPlaying(true);
    q.Play(1920);
    CHECK(q.heard.back() == 0);
}

void OutputRunsDryAndRecovers() {
    auto feed = Flat(kRate, kRate / 2, 0.5f, false);
    Player p;
    p.output.SetFeed(feed.get());
    p.output.SetPlaying(true);
    float worst = p.Play(kRate);
    CHECK(p.output.starving() && p.output.starvations() == 1);
    CHECK(p.heard.back() == 0);
    int64_t start = kRate + kRate / 2;
    auto more = [&feed, &start](int blocks) {
        for (int k = 0; k < blocks; k++) {
            Block *b = feed->Writable();
            b->start = start;
            b->frames = Block::kFrames;
            start += b->frames;
            for (int i = 0; i < Block::kFrames; i++) {
                b->mix[i * 2] = b->mix[i * 2 + 1] = 0.5f;
                b->marks[i] = 0;
            }
            feed->Push();
        }
    };
    more(20);
    worst = std::max(worst, p.Play(9600));
    CHECK(p.output.starving() && p.heard.back() == 0, "not before enough is there again");
    more(60);
    worst = std::max(worst, p.Play(9600));
    CHECK(!p.output.starving() && p.heard.back() == 0.5f);
    CHECK(worst <= kEdgeStep, "a step of %g", worst);
    // Nothing of the song was skipped: what was heard is as long as what was given.
    int64_t sounded = 0;
    for (float v : p.heard) sounded += v != 0;
    CHECK(p.output.SongFrameAt(p.output.written()) == kRate + sounded, "%lld", (long long)sounded);
}

void OutputStartsFromSilence() {
    // Halted in the middle of the song, sought, and what the output still held thrown away.
    const auto one = Flat(kRate, kRate * 5, 0.5f, false);
    const auto two = Flat(kRate * 60, kRate * 5, -0.4f, false);
    Player p;
    p.output.SetFeed(one.get());
    p.output.SetPlaying(true);
    p.Play(9600);
    p.output.SetFeed(two.get());
    p.output.StartFromSilence();
    const size_t before = p.heard.size();
    p.Play(960);
    for (size_t i = before; i < p.heard.size(); i++) CHECK(p.heard[i] <= 0, "the old place is heard again");
    CHECK(std::abs(p.heard[before]) <= kEdgeStep && p.heard.back() == -0.4f);
    CHECK(p.output.SongFrameAt(p.output.written()) == kRate * 60 + 960);
    // Halted and started again without a seek, nothing is missing and nothing fades.
    CHECK(p.Play(960) == 0);
}

// A song that goes on for ever, filled into `feed` as far as it takes it: a tone, not the same left and right.
double Tone(double frame) { return 0.5 * std::sin(frame * 2 * M_PI * 997 / kRate); }
void FillTone(Feed *feed, int64_t *at) {
    while (Block *b = feed->Writable()) {
        b->start = *at;
        b->frames = Block::kFrames;
        for (int i = 0; i < Block::kFrames; i++) {
            b->mix[i * 2] = static_cast<float>(Tone(static_cast<double>(*at + i)));
            b->mix[i * 2 + 1] = -b->mix[i * 2];
            b->marks[i] = 0;
        }
        *at += Block::kFrames;
        feed->Push();
    }
}

void OutputJoinsInStep() {
    constexpr int64_t kStart = kRate * 40 + 123;
    Feed feed(kStart, 1);
    int64_t at = kStart;
    FillTone(&feed, &at);
    Player p;
    p.output.Hold();
    p.output.SetFeed(&feed);
    p.output.SetPlaying(true);
    p.Play(9600);
    CHECK(p.output.held());
    for (float v : p.heard) CHECK(v == 0, "held, it is silent");
    // The other player is far beyond what is prepared: the feed catches up behind the scenes, then it is in step.
    constexpr int64_t kLine = kStart + kRate * 3 + 200;
    p.output.Join(kLine + 77, 9600);
    p.output.Join(kLine, 9600); // corrected
    int rounds = 0;
    while (p.output.held()) {
        p.Play(960);
        FillTone(&feed, &at);
        CHECK(++rounds < 50, "never joined");
    }
    CHECK(rounds > 3);
    const int64_t from = p.output.takenAt();
    CHECK(from == p.output.written() - 960, "%lld", (long long)from);
    for (int64_t n = 0; n < from; n++) CHECK(p.heard[n] == 0);
    for (int i = 0; i < 20; i++) {
        p.Play(960);
        FillTone(&feed, &at);
    }
    for (int64_t n = from; n < static_cast<int64_t>(p.heard.size()); n++) {
        const double level = std::min(1.0, static_cast<double>(n - from + 1) / 9600);
        const double want = Tone(static_cast<double>(n + kLine)) * level;
        CHECK(std::abs(p.heard[n] - want) < (level < 1 ? 1e-4 : 1e-7), "frame %lld", (long long)(n - from));
    }
    CHECK(p.output.SongFrameAt(p.output.MadeAt(20000 + from)) == 20000 + from + kLine);
    CHECK(p.output.starvations() == 0);
    // Out again, in a straight line, and the song goes on meanwhile.
    p.output.Fade(0, 4800);
    CHECK(p.Play(4800) < 0.09f);
    p.Play(960);
    CHECK(p.heard.back() == 0);
    CHECK(p.output.SongFrameAt(p.output.MadeAt(p.output.written())) == p.output.written() + kLine);
    // A place that isn't reached yet is waited for; let go, it plays from where it stands.
    const auto later = Flat(kRate, kRate * 2, 0.5f, false);
    Player q;
    q.output.Hold();
    q.output.SetFeed(later.get());
    q.output.SetPlaying(true);
    q.output.Join(kRate - 9600, 0);
    q.Play(4800);
    CHECK(q.output.held());
    q.Play(5760);
    CHECK(!q.output.held() && q.output.takenAt() == 9600);
    // Not to be joined at that line after all (the song was sought or paused): silent until there is another.
    const auto off = Flat(kRate, kRate * 2, 0.5f, false);
    Player t;
    t.output.Hold();
    t.output.SetFeed(off.get());
    t.output.SetPlaying(true);
    t.output.Join(kRate - 9600, 0);
    t.Play(4800);
    t.output.Disarm();
    t.Play(9600);
    CHECK(t.output.held() && t.heard.back() == 0);
    t.output.Join(kRate - 9600, 0);
    t.Play(960);
    CHECK(!t.output.held() && t.output.SongFrameAt(t.output.takenAt()) == kRate + 4800);
    const auto other = Flat(kRate, kRate * 2, 0.5f, false);
    Player r;
    r.output.Hold();
    r.output.SetFeed(other.get());
    r.output.SetPlaying(true);
    r.Play(960);
    r.output.LetGo();
    r.Play(960);
    CHECK(r.heard.back() == 0.5f && r.output.SongFrameAt(r.output.made()) == kRate + 960);
}

void OutputShiftsUnheard() {
    for (int by : {1, 480, -700, 1337}) {
        for (int piece : {960, 441}) {
            Feed feed(kRate, 2);
            int64_t at = kRate;
            Player p;
            p.piece = piece;
            p.output.SetFeed(&feed);
            p.output.SetPlaying(true);
            const auto play = [&](int frames) {
                for (int n = 0; n < frames; n += piece) {
                    FillTone(&feed, &at);
                    p.Play(piece);
                }
            };
            play(9600);
            p.output.Shift(by - 1);
            p.output.Shift(1);
            const int64_t from = p.output.written();
            float worst = 0;
            // Asked for in the middle too, as the player does.
            for (int k = 0; k < 110; k++) {
                FillTone(&feed, &at);
                worst = std::max(worst, p.Play(4800 / piece * piece));
                const int64_t w = p.output.written() - 5 * piece;
                if (w < from) continue;
                const int64_t song = p.output.SongFrameAt(p.output.MadeAt(w));
                const int64_t moved = song - kRate - w;
                CHECK(by > 0 ? moved >= 0 && moved <= by : moved <= 0 && moved >= by, "%lld", (long long)moved);
                // What is heard there is that place of the song.
                CHECK(std::abs(p.heard[w] - Tone(static_cast<double>(song))) < 0.04, "frame %lld", (long long)w);
            }
            CHECK(worst < 0.5 * 2 * M_PI * 997 / kRate * 1.01, "no click: %g", worst);
            const auto end = static_cast<int64_t>(p.heard.size());
            for (int64_t n = end - 9600; n < end; n++) {
                CHECK(p.heard[n] == static_cast<float>(Tone(static_cast<double>(kRate + n + by))),
                    "bit for bit again, %d further: frame %lld", by, (long long)n);
            }
            // Never faster than it says, and there in no more time than that takes.
            if (std::abs(by) == 480) {
                const int64_t w = from + kRate * 5;
                CHECK(p.heard[w] == static_cast<float>(Tone(static_cast<double>(kRate + w + by))), "takes too long");
            }
        }
    }
    // The tone stays a tone: in the middle of a long shift, it is one of a frequency 0.35 % higher and nothing else.
    Shifter shifter;
    int64_t n = 0;
    std::vector<float> out(kRate * 2);
    const auto tone = [&n](float *to, int frames) {
        for (int i = 0; i < frames; i++, n++) to[i * 2] = to[i * 2 + 1] = static_cast<float>(Tone(static_cast<double>(n)));
    };
    shifter.Render(out.data(), kRate, tone);
    shifter.Shift(4000);
    shifter.Render(out.data(), kRate, tone);
    shifter.Render(out.data(), kRate, tone);
    double c = 0, s = 0, power = 0;
    const double w = 2 * M_PI * 997 * (1 + Shifter::kSpeed) / kRate;
    for (int i = 0; i < kRate; i++) {
        c += out[i * 2] * std::cos(w * i);
        s += out[i * 2] * std::sin(w * i);
        power += static_cast<double>(out[i * 2]) * out[i * 2];
    }
    const double pure = 2 * (c * c + s * s) / kRate;
    CHECK(std::abs(power - pure) / power < 1e-5, "%g of it is something else", (power - pure) / power);
}

// Something with a beat, chords and a little noise, not the same left and right: the same at every frame however it is asked for.
float Music(int64_t frame, int side) {
    const double t = static_cast<double>(frame) / kRate;
    const double beat = std::exp(-6 * std::fmod(t, 0.5));
    double x = 0;
    for (double hz : {110.0, 220.4, 277.6, 329.9, 554.1, 1319.7}) x += std::sin(2 * M_PI * hz * t + hz * side) / 6;
    const auto hash = static_cast<uint32_t>(frame) * 2654435761u ^ static_cast<uint32_t>(side) << 13;
    x += beat * (static_cast<double>(hash >> 8) / (1 << 23) - 1) * 0.3;
    return static_cast<float>(0.4 * x);
}
void FillMusic(Feed *feed, int64_t *at) {
    while (Block *b = feed->Writable()) {
        b->start = *at;
        b->frames = Block::kFrames;
        for (int i = 0; i < Block::kFrames; i++, ++*at) {
            b->mix[i * 2] = Music(*at, 0);
            b->mix[i * 2 + 1] = Music(*at, 1);
            b->marks[i] = 0;
        }
        feed->Push();
    }
}

void OutputSlidesSoon() {
    for (int by : {1, -1, 700, -700, 721, 5760, -5760, 7201, -8160}) {
        for (int piece : {960, 441}) {
            Feed feed(kRate, 2);
            int64_t at = kRate;
            Player p;
            p.piece = piece;
            p.output.SetFeed(&feed);
            p.output.SetPlaying(true);
            const auto play = [&] {
                FillMusic(&feed, &at);
                return p.Play(piece);
            };
            float usual = 0;
            while (p.output.written() < kRate) usual = std::max(usual, play());
            // Where the song will be is known as soon as it is told, and doesn't change on the way.
            const auto line = [&p](int64_t w) {
                const int64_t made = p.output.MadeAt(w);
                return p.output.SongFrameAt(made) - w + p.output.ToMove(made, w);
            };
            CHECK(p.output.settled() && line(p.output.written() - 1) == kRate);
            p.output.Slide(by);
            const int64_t from = p.output.written();
            float worst = 0;
            int64_t there = 0;
            while (p.output.written() < from + kRate * 2) {
                CHECK(line(p.output.written() - 1) == kRate + by, "%lld", (long long)line(p.output.written() - 1));
                worst = std::max(worst, play());
                if (there == 0 && p.output.settled()) there = p.output.written();
            }
            // A tenth of a second in one; what is less than one piece, in no more than two.
            const int64_t most = std::abs(by) * 10 + kRate / 5;
            CHECK(there > 0 && there - from <= most, "%d frames took %lld", by, (long long)(there - from));
            CHECK(worst <= usual * 1.2f, "a click: %g, in the song itself %g", worst, usual);
            for (int64_t n = there + kRate / 5; n < static_cast<int64_t>(p.heard.size()); n++) {
                CHECK(p.heard[n] == Music(kRate + n + by, 0), "bit for bit again, %d further: frame %lld", by, (long long)n);
            }
            // As loud on the way as it is.
            const auto size = [](const std::vector<float> &v, int64_t a, int64_t b) {
                double sum = 0;
                for (int64_t i = a; i < b; i++) sum += static_cast<double>(v[i]) * v[i];
                return std::sqrt(sum / static_cast<double>(b - a));
            };
            std::vector<float> plain;
            for (int64_t n = 0; n < static_cast<int64_t>(p.heard.size()); n++) plain.push_back(Music(kRate + n, 0));
            for (int64_t n = from; n + kRate / 20 < there; n += kRate / 20) {
                double least = 1, loudest = 0;
                for (int64_t m = n - kRate / 5; m <= n + kRate / 5; m += kRate / 40) {
                    least = std::min(least, size(plain, m, m + kRate / 20));
                    loudest = std::max(loudest, size(plain, m, m + kRate / 20));
                }
                const double here = size(p.heard, n, n + kRate / 20);
                CHECK(here > least * 0.85 && here < loudest * 1.15, "%g, the song has %g to %g", here, least, loudest);
            }
        }
    }
    // A slow shift that is on its way still gets there soon as well.
    {
        Feed feed(kRate, 2);
        int64_t at = kRate;
        Player p;
        p.output.SetFeed(&feed);
        p.output.SetPlaying(true);
        p.output.Shift(2880);
        const auto play = [&](int64_t frames) {
            for (int64_t n = 0; n < frames; n += 960) {
                FillMusic(&feed, &at);
                p.Play(960);
            }
        };
        play(kRate);
        CHECK(!p.output.settled());
        p.output.Slide(0);
        play(kRate);
        CHECK(p.output.settled());
        for (auto n = static_cast<int64_t>(p.heard.size()) - 9600; n < static_cast<int64_t>(p.heard.size()); n++) {
            CHECK(p.heard[n] == Music(kRate + n + 2880, 0), "frame %lld", (long long)n);
        }
    }
    // A tone goes on as one: what is left out is a whole number of its waves.
    for (int by : {4800, -4800}) {
        Feed feed(kRate, 2);
        int64_t at = kRate;
        Player p;
        p.output.SetFeed(&feed);
        p.output.SetPlaying(true);
        p.Play(960);
        FillTone(&feed, &at);
        p.Play(9600);
        p.output.Slide(by);
        float worst = 0, least = 1;
        while (!p.output.settled()) {
            FillTone(&feed, &at);
            const size_t n = p.heard.size();
            worst = std::max(worst, p.Play(960));
            float top = 0;
            for (size_t i = n; i < p.heard.size(); i++) top = std::max(top, std::abs(p.heard[i]));
            least = std::min(least, top);
        }
        CHECK(worst < 0.5 * 2 * M_PI * 997 / kRate * 1.1, "no click: %g", worst);
        CHECK(least > 0.45f, "no hole: %g", least);
    }
}

void OutputSlidesAndSeeks() {
    // Halted on the way, sought, and what the output still held thrown away: nothing of the old place comes after it, and
    // the place it will be at is still the one it says.
    const auto one = Flat(kRate, kRate * 5, 0.5f, false);
    const auto two = Flat(kRate * 60, kRate * 5, -0.4f, false);
    Player p;
    p.output.SetFeed(one.get());
    p.output.SetPlaying(true);
    p.Play(9600);
    p.output.Slide(4800);
    p.Play(4800);
    CHECK(!p.output.settled());
    p.output.SetFeed(two.get());
    p.output.StartFromSilence();
    const size_t before = p.heard.size();
    const auto line = [&p] {
        const int64_t w = p.output.written() - 1;
        const int64_t made = p.output.MadeAt(w);
        return p.output.SongFrameAt(made) - w + p.output.ToMove(made, w);
    };
    p.Play(960);
    for (size_t i = before; i < p.heard.size(); i++) CHECK(p.heard[i] <= 0, "the old place is heard again");
    const int64_t said = line();
    for (int i = 0; i < 100; i++) {
        p.Play(960);
        CHECK(line() == said, "%lld, %lld", (long long)line(), (long long)said);
    }
    CHECK(p.output.settled());
    CHECK(p.output.SongFrameAt(p.output.MadeAt(p.output.written())) - p.output.written() == said);
}

void LineMeterFindsTheLine() {
    LineMeter meter;
    int64_t now = 5000000000;
    CHECK(!meter.LineMs(now).has_value());
    // Heard 100 ms after it was written; the stamps are renewed every 20 ms and up to 14 ms late.
    const double line = -4321.25;
    const auto add = [&](double truth) {
        const int64_t stamped = now / 20000000 * 20000000;
        const auto frame = static_cast<int64_t>((static_cast<double>(stamped) / 1e6 + truth) * kRate / 1000);
        const int64_t late = stamped / 20000000 % 3 * 7000000;
        meter.Add(frame, std::min(now, stamped + late), now);
        now += 4000000;
    };
    for (int i = 0; i < 20; i++) add(line);
    CHECK(!meter.LineMs(now).has_value(), "not from so little");
    for (int i = 0; i < 60; i++) {
        add(line);
        if (i > 20) CHECK(std::abs(*meter.LineMs(now) - line) < 0.05, "%g", *meter.LineMs(now));
    }
    // The output fell behind (it stopped for a moment): the old line is forgotten soon.
    for (int i = 0; i < 90; i++) add(line - 38);
    CHECK(std::abs(*meter.LineMs(now) - line + 38) < 0.05, "%g", *meter.LineMs(now));
    now += 400000000;
    CHECK(!meter.LineMs(now).has_value(), "nor one that is old");
}

// A seek is known at once: the line of the place before isn't told any more, whatever the player's thread is at.
void ToldLineForgetsAtOnce() {
    ToldLine line;
    CHECK(std::isnan(line.ms()));
    line.Set(5000);
    line.Move(-12.5);
    CHECK(line.ms() == 4987.5, "%f", line.ms());
    line.Sent();
    CHECK(line.sent() && std::isnan(line.ms()), "%f", line.ms());
    // The player's thread measures the old place once more, and somebody slides it.
    line.Set(5000);
    line.Move(3);
    CHECK(std::isnan(line.ms()), "%f", line.ms());
    line.Sent();
    line.Taken();
    line.Set(5000);
    CHECK(line.sent() && std::isnan(line.ms()), "one of two is on its way still: %f", line.ms());
    line.Taken();
    CHECK(!line.sent() && std::isnan(line.ms()), "nothing measured there yet: %f", line.ms());
    line.Set(65000);
    CHECK(line.ms() == 65000, "%f", line.ms());
}

void HeardClockCounts() {
    HeardClock clock;
    clock.Restart(0);
    CHECK(clock.At(960, 0, 5000000) == 0, "nothing has left yet");
    CHECK(clock.At(12000, 0, 0) == 0);
    CHECK(clock.At(24000, 12000, 0) == 12000);
    CHECK(clock.At(24000, 12000, 10000000) == 12480, "between two stamps");
    CHECK(clock.At(24000, 12000, 900000000) == 16800, "a stamp that isn't renewed doesn't run on for ever");
    CHECK(clock.At(16000, 12000, 900000000) == 16000, "never beyond what was written");
    CHECK(clock.At(48000, 36000, 0) == 36000);
    // The sound moves to another device: the stamps begin at zero again, the place in the song goes on.
    CHECK(clock.At(48960, 0, 0) == 36960, "as far behind as before");
    CHECK(clock.At(96960, 48000, 0) == 84960);
    // Flushed: what was written and not heard is gone.
    clock.Restart(96960);
    CHECK(clock.At(97920, 48000, 0) == 96960, "a stamp from before the flush doesn't count");
    CHECK(clock.At(98880, 0, 0) == 96960);
    CHECK(clock.At(108960, 1000, 0) == 97960);
    // An output that doesn't begin anew when flushed.
    clock.Restart(108960);
    CHECK(clock.At(109920, 49000, 0) == 108960);
    CHECK(clock.At(108960 + kRate, 49000 + 40000, 0) == 108960 + kRate - 11000);
    CHECK(clock.At(108960 + kRate * 2, 49000 + 40000 + kRate, 0) == 108960 + kRate * 2 - 11000);
}

void OutputVolume() {
    const auto feed = Flat(0, kRate * 5, 0.5f, false);
    Player p;
    p.output.SetVolume(0);
    p.output.SetFeed(feed.get());
    p.output.SetPlaying(true);
    p.Play(4800);
    for (float v : p.heard) CHECK(v == 0, "a volume set before the start holds from the first sample");
    p.output.SetVolume(0.5f);
    CHECK(p.Play(4800) <= 0.25f / Output::kVolumeRampFrames * 1.01f, "volume moves smoothly");
    CHECK(p.heard.back() == 0.25f);
}

// Under ThreadSanitizer: the worker, the callback and the player's thread at once, through seeks and pauses.
void ThreadsTogether() {
    FakeSong song;
    song.length = kRate * 120;
    FakeSeparator separator;
    Output output;
    std::atomic<bool> stop{false};
    std::thread callback([&] {
        std::vector<float> out(960 * 2);
        while (!stop) {
            output.Render(out.data(), 960);
            std::this_thread::sleep_for(std::chrono::microseconds(100));
        }
    });
    std::vector<std::pair<std::unique_ptr<Feed>, uint32_t>> old;
    std::unique_ptr<Feed> feed;
    Pump pump(&song, &separator);
    for (int k = 0; k < 60; k++) {
        auto next = std::make_unique<Feed>(static_cast<int64_t>(k) * 7919 % song.length, 2);
        CHECK(pump.Begin(next.get()));
        output.SetFeed(next.get());
        if (feed != nullptr) old.emplace_back(std::move(feed), output.epoch());
        feed = std::move(next);
        output.SetPlaying(k % 3 != 2);
        output.SetLevel(static_cast<float>(k % 5) / 4, 20, RampCurve::kLinear, k % 7 == 0);
        output.SetVolume(static_cast<float>(k % 4) / 3);
        if (k == 0) output.Hold();
        output.Join(-kRate, 960);
        if (k == 3) output.LetGo();
        if (k > 3) output.Shift(k % 2 == 0 ? 300 : -200);
        output.Fade(static_cast<float>(k % 2), 480);
        for (int i = 0; i < 400; i++) pump.Run();
        const int64_t at = output.SongFrameAt(output.MadeAt(output.written()));
        CHECK(at >= -1 && at <= song.length, "%lld", (long long)at);
        for (size_t i = old.size(); i-- > 0;) {
            if (output.Unused(old[i].first.get(), old[i].second)) old.erase(old.begin() + static_cast<long>(i));
        }
        CHECK(old.size() < 8, "%zu old feeds kept", old.size());
    }
    stop = true;
    callback.join();
}

// Two readers of one file, the second entering where the times are guessed to be 137 ms later than the first says.
void TrailTellsPlacesApart() {
    // 26 ms packets; between 200 and 300 all alike (silence).
    auto packet = [](int i, int64_t lateUs) {
        uint8_t data[64] = {};
        if (i < 200 || i >= 300) std::memcpy(data, &i, sizeof i);
        return Trail::Of(data, sizeof data, i * 26122LL + lateUs);
    };
    auto from = [&](int i, int64_t lateUs, size_t count = Trail::kRun) {
        std::vector<Trail::Packet> packets;
        for (size_t k = 0; k < count; k++) packets.push_back(packet(i + static_cast<int>(k), lateUs));
        return packets;
    };
    Trail trail;
    for (int i = 0; i < 2000; i++) trail.Add(packet(i, 0));
    int64_t us = 0;
    CHECK(trail.Skew(from(1500, 137000), &us) && us == 137000, "%lld", (long long)us);
    CHECK(trail.Skew(from(40, -90000), &us) && us == -90000, "%lld", (long long)us);
    CHECK(trail.Skew(from(1700, 0), &us) && us == 0, "%lld", (long long)us);
    // Out of silence into sound: only one place fits. In silence: the nearest.
    CHECK(trail.Skew(from(295, 137000), &us) && us == 137000, "%lld", (long long)us);
    CHECK(trail.Skew(from(250, 0), &us) && us == 0, "%lld", (long long)us);
    // Not read yet, or too few to be sure.
    CHECK(!trail.Skew(from(1996, 0), &us));
    CHECK(!trail.Skew(from(2500, 0), &us));
    CHECK(!trail.Skew(from(1500, 0, Trail::kRun - 1), &us));
    // It forgets the oldest, never the newest.
    for (int i = 2000; i < 20000; i++) trail.Add(packet(i, 0));
    CHECK(trail.Skew(from(19990, 5000), &us) && us == 5000, "%lld", (long long)us);
    CHECK(!trail.Skew(from(1500, 0), &us));
    trail.Clear();
    CHECK(!trail.Skew(from(19990, 0), &us));

    uint8_t mp3[64] = {0xFF, 0xFB, 0x90, 0x64};
    CHECK(!TimesAreGuessed(mp3, sizeof mp3));
    std::memcpy(mp3 + 36, "Info", 4);
    CHECK(!TimesAreGuessed(mp3, sizeof mp3));
    std::memcpy(mp3 + 36, "Xing", 4);
    CHECK(TimesAreGuessed(mp3, sizeof mp3));
    const uint8_t adts[8] = {0xFF, 0xF1, 0x50, 0x80};
    const uint8_t flac[8] = {'f', 'L', 'a', 'C'};
    CHECK(TimesAreGuessed(adts, sizeof adts) && !TimesAreGuessed(flac, sizeof flac));
    const uint8_t tag[10] = {'I', 'D', '3', 4, 0, 0, 0, 0, 0x02, 0x01};
    CHECK(Id3Length(tag) == 267 && Id3Length(flac) == 0, "%lld", (long long)Id3Length(tag));
}

const std::map<std::string, std::function<void()>> kCases = {
    {"replay-curves", ReplayCurves},
    {"replay-live", ReplayLive},
    {"constants", PrintConstants},
    {"sample formats", SampleFormats},
    {"fold downs", FoldDowns},
    {"resampler keeps tones", ResamplerKeepsTones},
    {"resampler drops what does not fit", ResamplerDropsWhatDoesNotFit},
    {"resampler starts anywhere", ResamplerStartsAnywhere},
    {"lineup looks ahead", LineupLooksAhead},
    {"pump gives the song exactly", PumpGivesTheSongExactly},
    {"pump plays on when separation fails", PumpPlaysOnWhenSeparationFails},
    {"pump gives up on a broken separation", PumpGivesUpOnABrokenSeparation},
    {"pump goes without when behind", PumpGoesWithoutWhenBehind},
    {"pump forgets that it was slow", PumpForgetsThatItWasSlow},
    {"pump reports what it meets", PumpReportsWhatItMeets},
    {"pump resamples", PumpResamples},
    {"http reads straight through", HttpReadsStraightThrough},
    {"http jumps around", HttpJumpsAround},
    {"http without ranges", HttpWithoutRanges},
    {"http asks again", HttpAsksAgain},
    {"http error pages", HttpErrorPages},
    {"http wrong length", HttpWrongLength},
    {"http failures", HttpFailures},
    {"http interrupted", HttpInterrupted},
    {"output plays the song untouched", OutputPlaysTheSongUntouched},
    {"output takes vocals out without clicks", OutputTakesVocalsOutWithoutClicks},
    {"output pauses and seeks without clicks", OutputPausesAndSeeksWithoutClicks},
    {"output keeps the old place until the new one is ready", OutputKeepsTheOldPlaceUntilTheNewOneIsReady},
    {"output runs dry and recovers", OutputRunsDryAndRecovers},
    {"output volume", OutputVolume},
    {"output starts from silence", OutputStartsFromSilence},
    {"output joins in step", OutputJoinsInStep},
    {"output shifts unheard", OutputShiftsUnheard},
    {"output slides soon", OutputSlidesSoon},
    {"output slides and seeks", OutputSlidesAndSeeks},
    {"line meter finds the line", LineMeterFindsTheLine},
    {"trail tells places apart", TrailTellsPlacesApart},
    {"a seek takes the line back", ToldLineForgetsAtOnce},
    {"heard clock", HeardClockCounts},
    {"threads together", ThreadsTogether},
};

} // namespace

int main(int argc, char **argv) {
    const auto found = kCases.find(argc > 1 ? argv[1] : "");
    if (found == kCases.end()) {
        for (const auto &[name, _] : kCases) printf("%s\n", name.c_str());
        return 2;
    }
    found->second();
    return 0;
}
