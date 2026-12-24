// Sing's player: one song, played with its vocals at the level the listener sets. It reads and separates a few seconds
// ahead on one thread, plays through OHAudio's own, and is driven by a third, which also reports what happens; the
// calls here only leave word for that one and return at once.
#pragma once

#include <ohaudio/native_audiorenderer.h>
#include <ohaudio/native_audiostreambuilder.h>

#include <condition_variable>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "decoder.h"
#include "http_source.h"
#include "handover.h"
#include "heard.h"
#include "output.h"
#include "pump.h"
#include "suite_separator.h"

namespace yoin::sing {

// In step with index.d.ts and SingPlayer.ets.
enum class PlayerEvent : int {
    kPrepared = 0,  // a: the length in ms, 0 when not known
    kPlaying = 1,
    kPaused = 2,
    kCompleted = 3, // the last of it was heard
    kTime = 4,      // a: the position in ms
    kSeekDone = 5,  // a: the position in ms
    kDuration = 6,  // a: the length in ms
    kBuffering = 7, // a: 1 it ran dry and waits, 0 it goes on
    kInterrupt = 8, // a: OH_AudioInterrupt_ForceType, b: OH_AudioInterrupt_Hint
    kDeviceGone = 9, // the output it played on went away (headphones unplugged)
    kVocals = 10,   // a: 1 they can be turned down, 0 not (any more)
    kError = 11,    // a: the code, text: where; nothing follows
    kSkew = 13,     // the answer to AskSkew(): a: the place asked about, b: in microseconds; text: "unknown" when it is
    kJoined = 12,   // held till now, it fades in; a: in how many ms the system mixes the first of it
};

struct PlayerSource {
    // Either a file (the descriptor becomes the player's) or an address with its headers.
    int fd = -1;
    std::string url;
    HttpHeaders headers;
    // Where a stream is kept while it plays.
    std::string cacheDir;
    int64_t startMs = 0;
    // Where the player whose place it takes last sought to (Decoder::SetOrigin).
    int64_t originMs = 0;
    float vocalGain = 1;
    // Played, it stays silent until Join() says where the normal player is.
    bool held = false;
};

class Player {
public:
    // Called on the player's thread.
    using OnEvent = std::function<void(PlayerEvent event, int64_t a, int64_t b, const std::string &text)>;

    Player(PlayerSource source, OnEvent onEvent);
    // Waits for its threads: not on the UI's.
    ~Player();
    Player(const Player &) = delete;
    Player &operator=(const Player &) = delete;

    // One caller's thread for all of these.
    void Play();
    void Pause();
    // `originMs`: as in PlayerSource; a seek of the listener's is its own.
    void Seek(int64_t ms, int64_t originMs);
    // 0 silences the output itself too.
    void SetVolume(float volume);
    void SetLevel(float gain, int ms, RampCurve curve, bool cutIn) { output_.SetLevel(gain, ms, curve, cutIn); }
    // ---- changing over with the normal player ----
    // `lineMs`: the place in the song (ms) that is heard from there, less the monotonic clock's ms. Starts there once
    // it can, fading in over `fadeMs`; may be corrected until kJoined. NAN: not after all; so does a seek.
    void Join(double lineMs, int fadeMs);
    // Held no more, without joining: the next Play() or Seek() plays as usual.
    void LetGo() { output_.LetGo(); }
    // Heads for silence (0) or full (1) in a straight line.
    void Fade(float level, int ms) { output_.Fade(level, ms * (kRate / 1000)); }
    // Moves the song by some ms, unheard, over some seconds.
    void Shift(double ms);
    // Moves it by up to half a second in some seven times that, as good as unheard; what is left of a Shift() too.
    void Slide(double ms);
    // It is where Shift() and Slide() sent it.
    bool Settled() const { return output_.settled(); }
    // By how much the normal player, sent to `ms`, will name its place later than this one: kSkew answers.
    void AskSkew(int64_t ms);
    // Keeps LineMs() up to date.
    void Measure(bool on);
    // This player's own line, in the terms of Join(), as it will be once the song is where Shift() and Slide() sent it;
    // NAN while it isn't known.
    double LineMs();
    int64_t PositionMs();
    int64_t DurationMs();

private:
    using Clock = std::chrono::steady_clock;
    enum class State { kOpening, kReady, kPlaying, kPaused, kCompleted, kFailed };
    struct Command {
        enum class Kind { kPlay, kPause, kSeek, kInterrupt, kDeviceGone, kRendererError, kJoin, kMeasure, kSilent } kind;
        int64_t a = 0;
        int64_t b = 0;
        double line = 0;
    };

    void Post(Command command);

    // The player's thread.
    void Control();
    void Do(const Command &command);
    void Tick();
    void GoTo(int64_t ms, int64_t originMs);
    void StartPlaying();
    void StopPlaying();
    bool OpenRenderer();
    void CloseRenderer();
    // Stops the output where it is; what it still holds waits for the next start.
    void HaltRenderer();
    void SilenceRenderer();
    int64_t HeardFrame();
    void UpdatePosition();
    void UpdateLine();
    void FreeOldFeeds();
    bool Busy() const;
    void Emit(PlayerEvent event, int64_t a = 0, int64_t b = 0, const std::string &text = "");
    void Fail(int64_t code, const std::string &text);

    // The worker's.
    void Work();
    bool OpenSong();
    void WorkerFailed(int64_t code, const std::string &where);
    // The place in hand can't be read.
    void PlaceFailed();
    // Something for the player's thread to look at.
    void Poke();

    // OHAudio's.
    static OH_AudioData_Callback_Result OnWrite(OH_AudioRenderer *, void *user, void *data, int32_t size);
    static void OnInterrupt(OH_AudioRenderer *, void *user, OH_AudioInterrupt_ForceType type,
        OH_AudioInterrupt_Hint hint);
    static void OnError(OH_AudioRenderer *, void *user, OH_AudioStream_Result error);
    static void OnDeviceChange(OH_AudioRenderer *, void *user, OH_AudioStream_DeviceChangeReason reason);

    const OnEvent onEvent_;
    const PlayerSource source_;
    Output output_;

    // The caller to the player's thread.
    std::mutex m_;
    std::condition_variable wake_;
    std::deque<Command> commands_;
    bool stop_ = false;
    // What PositionMs() and DurationMs() answer from.
    int64_t positionMs_ = 0;
    Clock::time_point positionAt_;
    bool positionMoves_ = false;
    int seeksAhead_ = 0;
    bool poked_ = false;
    int64_t durationMs_ = 0;
    double lineMs_;
    bool silent_ = false;

    // The player's thread's own.
    State state_ = State::kOpening;
    bool wantPlay_ = false;
    OH_AudioRenderer *renderer_ = nullptr;
    bool rendererRuns_ = false;
    HeardClock clock_;
    int64_t heard_ = 0; // as last known
    int rendererFailures_ = 0;
    LineMeter meter_;
    bool measuring_ = false;
    double joinLine_;
    int joinFadeMs_ = 0;
    bool held_ = false;
    bool joined_ = false; // the feed in hand came in by Join()
    std::unique_ptr<Feed> feed_;
    std::vector<std::pair<std::unique_ptr<Feed>, uint32_t>> oldFeeds_;
    bool seeking_ = false;
    int64_t seekMs_ = 0;
    Clock::time_point seekAt_;
    int64_t lastMs_ = 0;
    bool buffering_ = false;
    int vocals_ = -1;
    Clock::time_point finishedAt_;
    bool finishing_ = false;
    int64_t finishedFrame_ = 0;
    Clock::time_point lastTime_;

    // The player's thread and the worker.
    std::mutex workMutex_;
    std::condition_variable work_;
    Feed *requested_ = nullptr;
    int64_t requestedOrigin_ = 0;
    int64_t skewAsked_ = -1;
    Feed *filling_ = nullptr;
    bool workStop_ = false;
    bool opened_ = false;
    bool vocalsLost_ = false;
    int64_t openedMs_ = 0;
    int64_t endFrame_ = -1;
    bool failed_ = false;
    int64_t failure_ = 0;
    std::string failedAt_;

    std::unique_ptr<ByteSource> bytes_;
    std::unique_ptr<Decoder> decoder_;

    std::thread control_;
    std::thread worker_;
};

} // namespace yoin::sing
