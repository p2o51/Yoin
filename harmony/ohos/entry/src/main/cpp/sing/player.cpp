#include "player.h"

#include <ctime>
#include <qos/qos.h>

#include <algorithm>
#include <cmath>

#include "log.h"
#include "net_transport.h"

namespace yoin::sing {

namespace {

using std::chrono::milliseconds;

// One callback: small, so that a new vocal level is heard soon.
constexpr int kCallbackFrames = kRate / 50;
// Prepared ahead of what is heard.
constexpr double kAheadSeconds = 6;
constexpr milliseconds kTick{20};
constexpr milliseconds kFullPause{100};
// A seek plays the old place on for this long at most while the new one is prepared.
constexpr milliseconds kSeekPatience{400};
constexpr milliseconds kTimeEvery{100};
constexpr int kMaxRendererFailures = 3;
// While the output's line is measured.
constexpr milliseconds kMeasureTick{4};
// What the output is ahead of the system's mixer, where the normal player's volume works.
constexpr int64_t kMixedLaterMs = 80;

int64_t MsOf(int64_t frame) { return frame * 1000 / kRate; }
int64_t FrameOf(int64_t ms) { return ms * kRate / 1000; }

int64_t MonotonicNs() {
    timespec t{};
    clock_gettime(CLOCK_MONOTONIC, &t);
    return static_cast<int64_t>(t.tv_sec) * 1000000000 + t.tv_nsec;
}

} // namespace

Player::Player(PlayerSource source, OnEvent onEvent) : onEvent_(std::move(onEvent)), source_(std::move(source)) {
    seekMs_ = std::max<int64_t>(0, source_.startMs);
    positionMs_ = seekMs_;
    lastMs_ = seekMs_;
    lineMs_ = joinLine_ = NAN;
    held_ = measuring_ = source_.held;
    if (held_) output_.Hold();
    feed_ = std::make_unique<Feed>(FrameOf(seekMs_), kAheadSeconds);
    requested_ = feed_.get();
    requestedOrigin_ = source_.originMs;
    output_.SetFeed(feed_.get());
    output_.SetLevel(source_.vocalGain, 0, RampCurve::kLinear, false);
    worker_ = std::thread([this] { Work(); });
    control_ = std::thread([this] { Control(); });
}

Player::~Player() {
    {
        const std::lock_guard<std::mutex> lock(m_);
        stop_ = true;
        wake_.notify_all();
    }
    control_.join();
    {
        const std::lock_guard<std::mutex> lock(workMutex_);
        workStop_ = true;
        if (bytes_ != nullptr) bytes_->Interrupt();
        work_.notify_all();
    }
    worker_.join();
}

// ---- the caller's thread ----

void Player::Post(Command command) {
    const std::lock_guard<std::mutex> lock(m_);
    if (command.kind == Command::Kind::kSeek) {
        positionMs_ = command.a;
        positionMoves_ = false;
        seeksAhead_++;
    }
    commands_.push_back(command);
    wake_.notify_all();
}

void Player::Play() { Post({Command::Kind::kPlay}); }
void Player::Pause() { Post({Command::Kind::kPause}); }
void Player::Seek(int64_t ms, int64_t originMs) {
    Post({Command::Kind::kSeek, std::max<int64_t>(0, ms), std::max<int64_t>(0, originMs)});
}
void Player::AskSkew(int64_t ms) {
    const std::lock_guard<std::mutex> lock(workMutex_);
    skewAsked_ = ms;
    work_.notify_all();
}

void Player::Join(double lineMs, int fadeMs) { Post({Command::Kind::kJoin, fadeMs, 0, lineMs}); }
void Player::Measure(bool on) { Post({Command::Kind::kMeasure, on}); }

void Player::SetVolume(float volume) {
    output_.SetVolume(volume);
    const bool silent = volume <= 0;
    {
        const std::lock_guard<std::mutex> lock(m_);
        if (silent == silent_) return;
        silent_ = silent;
    }
    Post({Command::Kind::kSilent});
}

void Player::Shift(double ms) {
    const int frames = std::clamp(static_cast<int>(std::lround(ms * kRate / 1000)), -Shifter::kMaxShift, Shifter::kMaxShift);
    const std::lock_guard<std::mutex> lock(m_);
    output_.Shift(frames);
    lineMs_ += frames * 1000.0 / kRate;
}

void Player::Slide(double ms) {
    const int frames = std::clamp(static_cast<int>(std::lround(ms * kRate / 1000)), -Slider::kMaxSlide, Slider::kMaxSlide);
    const std::lock_guard<std::mutex> lock(m_);
    output_.Slide(frames);
    lineMs_ += frames * 1000.0 / kRate;
}

double Player::LineMs() {
    const std::lock_guard<std::mutex> lock(m_);
    return lineMs_;
}

int64_t Player::PositionMs() {
    const std::lock_guard<std::mutex> lock(m_);
    if (!positionMoves_) return positionMs_;
    const auto since = std::chrono::duration_cast<milliseconds>(Clock::now() - positionAt_).count();
    const int64_t at = positionMs_ + std::clamp<int64_t>(since, 0, 200);
    return durationMs_ > 0 ? std::min(at, durationMs_) : at;
}

int64_t Player::DurationMs() {
    const std::lock_guard<std::mutex> lock(m_);
    return durationMs_;
}

// ---- the player's thread ----

bool Player::Busy() const {
    return state_ == State::kPlaying || state_ == State::kOpening || (seeking_ && state_ != State::kFailed) ||
        oldFeeds_.size() > (rendererRuns_ ? 0 : 1); // stopped, the output holds on to one
}

void Player::Control() {
    OH_QoS_SetThreadQoS(QOS_USER_INITIATED);
    while (true) {
        std::deque<Command> commands;
        {
            std::unique_lock<std::mutex> lock(m_);
            const auto woken = [this] { return stop_ || !commands_.empty() || poked_; };
            if (Busy()) {
                wake_.wait_for(lock, measuring_ && rendererRuns_ ? kMeasureTick : kTick, woken);
            } else {
                wake_.wait(lock, woken);
            }
            if (stop_) break;
            poked_ = false;
            commands.swap(commands_);
        }
        for (size_t i = 0; i < commands.size(); i++) {
            const Command &command = commands[i];
            if (command.kind == Command::Kind::kSeek) {
                {
                    const std::lock_guard<std::mutex> lock(m_);
                    seeksAhead_--;
                }
                // Only the last of several places asked for at once is gone to.
                const bool overtaken = std::any_of(commands.begin() + static_cast<long>(i) + 1, commands.end(),
                    [](const Command &c) { return c.kind == Command::Kind::kSeek; });
                if (overtaken) continue;
            }
            Do(command);
        }
        Tick();
    }
    CloseRenderer();
}

void Player::Do(const Command &command) {
    if (state_ == State::kFailed) return;
    switch (command.kind) {
        case Command::Kind::kPlay:
            wantPlay_ = true;
            if (state_ != State::kOpening) StartPlaying();
            break;
        case Command::Kind::kPause:
            wantPlay_ = false;
            if (state_ == State::kPlaying) StopPlaying();
            break;
        case Command::Kind::kSeek:
            GoTo(command.a, command.b);
            break;
        case Command::Kind::kInterrupt:
            Emit(PlayerEvent::kInterrupt, command.a, command.b);
            if (command.a == AUDIOSTREAM_INTERRUPT_FORCE &&
                (command.b == AUDIOSTREAM_INTERRUPT_HINT_PAUSE || command.b == AUDIOSTREAM_INTERRUPT_HINT_STOP)) {
                // The system has stopped the stream already.
                wantPlay_ = false;
                HaltRenderer();
                if (state_ == State::kPlaying) {
                    state_ = State::kPaused;
                    Emit(PlayerEvent::kPaused);
                }
            }
            break;
        case Command::Kind::kJoin:
            joinLine_ = command.line;
            joinFadeMs_ = static_cast<int>(command.a);
            if (std::isnan(joinLine_)) output_.Disarm();
            break;
        case Command::Kind::kMeasure:
            measuring_ = command.a != 0;
            meter_.Clear();
            UpdateLine();
            break;
        case Command::Kind::kSilent:
            SilenceRenderer();
            break;
        case Command::Kind::kDeviceGone:
            Emit(PlayerEvent::kDeviceGone);
            break;
        case Command::Kind::kRendererError: {
            SING_LOGW("output error %{public}d", static_cast<int>(command.a));
            const bool ran = rendererRuns_;
            CloseRenderer();
            if (++rendererFailures_ > kMaxRendererFailures || !OpenRenderer()) {
                Fail(command.a, "output");
            } else if (ran && state_ == State::kPlaying) {
                rendererRuns_ = OH_AudioRenderer_Start(renderer_) == AUDIOSTREAM_SUCCESS;
                if (!rendererRuns_) StopPlaying();
            }
            break;
        }
    }
}

void Player::GoTo(int64_t ms, int64_t originMs) {
    if (state_ == State::kCompleted) {
        state_ = State::kPaused;
        finishing_ = false;
    }
    // The line it was to join at led to the place before.
    joinLine_ = NAN;
    if (held_) output_.Disarm();
    auto feed = std::make_unique<Feed>(FrameOf(ms), kAheadSeconds);
    seeking_ = true;
    seekMs_ = ms;
    lastMs_ = ms;
    seekAt_ = Clock::now();
    output_.SetFeed(feed.get());
    oldFeeds_.emplace_back(std::move(feed_), output_.epoch());
    feed_ = std::move(feed);
    if (renderer_ != nullptr && !rendererRuns_ && output_.written() > 0) {
        // The last bit of the old place is still in the output: nobody wants to hear it when it goes on.
        if (OH_AudioRenderer_Flush(renderer_) == AUDIOSTREAM_SUCCESS) {
            clock_.Restart(output_.written());
            heard_ = output_.written();
        }
        output_.StartFromSilence();
    }
    const std::lock_guard<std::mutex> lock(workMutex_);
    requested_ = feed_.get();
    requestedOrigin_ = originMs;
    joined_ = false;
    // While the song is still being opened, that goes on (or has failed for good): the worker takes the new place up
    // right after.
    if (opened_) {
        failed_ = false;
        bytes_->Interrupt();
    }
    work_.notify_all();
}

void Player::StartPlaying() {
    if (state_ == State::kPlaying) return;
    if (state_ == State::kCompleted) GoTo(0, 0);
    if (renderer_ == nullptr && !OpenRenderer()) {
        Fail(-1, "output");
        return;
    }
    output_.SetPlaying(true);
    if (!rendererRuns_) {
        const OH_AudioStream_Result r = OH_AudioRenderer_Start(renderer_);
        if (r != AUDIOSTREAM_SUCCESS) {
            // Somebody else has the output (a call).
            SING_LOGW("output not started: %{public}d", r);
            output_.SetPlaying(false);
            wantPlay_ = false;
            state_ = State::kPaused;
            Emit(PlayerEvent::kPaused);
            return;
        }
        rendererRuns_ = true;
        meter_.Clear();
    }
    state_ = State::kPlaying;
    finishing_ = false;
    Emit(PlayerEvent::kPlaying);
}

void Player::StopPlaying() {
    UpdatePosition();
    HaltRenderer();
    state_ = State::kPaused;
    Emit(PlayerEvent::kPaused);
}

void Player::HaltRenderer() {
    // Halted rather than faded out in the callback: what is written is heard a quarter of a second later, far too late
    // for a pause. An interruption has halted it already: then this says so, and all is well.
    if (rendererRuns_ && renderer_ != nullptr && OH_AudioRenderer_Pause(renderer_) != AUDIOSTREAM_SUCCESS) {
        output_.SetPlaying(false);
    }
    rendererRuns_ = false;
}

void Player::Tick() {
    FreeOldFeeds();
    if (state_ == State::kFailed) return;
    bool opened, failed, lost;
    int64_t openedMs, endFrame, failure;
    std::string failedAt;
    {
        const std::lock_guard<std::mutex> lock(workMutex_);
        opened = opened_;
        failed = failed_;
        lost = vocalsLost_;
        openedMs = openedMs_;
        endFrame = endFrame_;
        failure = failure_;
        failedAt = failedAt_;
    }
    if (state_ == State::kOpening) {
        if (failed) {
            Fail(failure, failedAt);
            return;
        }
        if (!opened) return;
        {
            const std::lock_guard<std::mutex> lock(m_);
            durationMs_ = openedMs;
        }
        state_ = State::kReady;
        Emit(PlayerEvent::kPrepared, openedMs);
        if (wantPlay_) StartPlaying();
    }
    if (const int vocals = lost ? 0 : 1; vocals != vocals_) {
        vocals_ = vocals;
        Emit(PlayerEvent::kVocals, vocals);
    }
    if (endFrame >= 0 && MsOf(endFrame) != durationMs_) {
        {
            const std::lock_guard<std::mutex> lock(m_);
            durationMs_ = MsOf(endFrame);
        }
        Emit(PlayerEvent::kDuration, MsOf(endFrame));
    }

    const Clock::time_point now = Clock::now();
    const bool playing = state_ == State::kPlaying;
    if (seeking_) {
        const bool taken = output_.current() == feed_.get();
        if (taken || (!playing && Output::Primed(feed_.get(), Output::kPrimedFrames))) {
            seeking_ = false;
            Emit(PlayerEvent::kSeekDone, seekMs_);
        } else if (failed) {
            Fail(failure, failedAt);
            return;
        } else if (now - seekAt_ > kSeekPatience) {
            output_.CutOld();
        }
    }
    const bool waiting = playing &&
        (output_.current() == feed_.get() ? output_.starving() : now - seekAt_ > kSeekPatience);
    if (waiting && failed) {
        // All that was there has been heard.
        Fail(failure, failedAt);
        return;
    }
    if (waiting != buffering_) {
        buffering_ = waiting;
        Emit(PlayerEvent::kBuffering, waiting ? 1 : 0);
    }

    const bool joinedNow = held_ && !output_.held();
    if (joinedNow) {
        held_ = false;
        joined_ = playing;
    }
    UpdatePosition();
    if (measuring_) UpdateLine();
    // Once PositionMs() goes by the join.
    if (joinedNow && playing) Emit(PlayerEvent::kJoined, kMixedLaterMs);
    if (playing && output_.finished() && output_.current() == feed_.get()) {
        if (!finishing_) {
            finishing_ = true;
            finishedAt_ = now;
            finishedFrame_ = output_.made();
        }
        if (output_.MadeAt(HeardFrame()) >= finishedFrame_ || now - finishedAt_ > std::chrono::seconds(1)) {
            finishing_ = false;
            wantPlay_ = false;
            UpdatePosition();
            HaltRenderer();
            state_ = State::kCompleted;
            Emit(PlayerEvent::kCompleted);
        }
    }
    if (playing && now - lastTime_ >= kTimeEvery && !seeking_) {
        lastTime_ = now;
        Emit(PlayerEvent::kTime, lastMs_);
    }
}

// How much of what was written has left the speaker by now.
int64_t Player::HeardFrame() {
    // Only a running output says.
    if (!rendererRuns_) return heard_;
    const int64_t written = output_.written();
    int64_t frame = 0;
    int64_t at = 0;
    if (OH_AudioRenderer_GetAudioTimestampInfo(renderer_, &frame, &at) != AUDIOSTREAM_SUCCESS) return heard_;
    heard_ = clock_.At(written, frame, MonotonicNs() - at);
    return heard_;
}

void Player::UpdatePosition() {
    int64_t ms = seekMs_;
    bool moves = false;
    if (output_.current() == feed_.get()) {
        const int64_t heard = output_.MadeAt(HeardFrame());
        if (heard >= output_.takenAt()) {
            ms = MsOf(std::max(output_.SongFrameAt(heard), feed_->start()));
            moves = state_ == State::kPlaying && !output_.starving() && !finishing_;
        } else if (joined_) {
            // Not heard yet, but the normal player is, and this is where.
            ms = std::max<int64_t>(0, MsOf(output_.SongFrameAt(output_.takenAt()) - (output_.takenAt() - heard)));
            moves = state_ == State::kPlaying;
        }
    }
    lastMs_ = std::max(lastMs_, ms);
    const std::lock_guard<std::mutex> lock(m_);
    if (seeksAhead_ > 0) return;
    if (durationMs_ > 0) lastMs_ = std::min(lastMs_, durationMs_);
    positionMs_ = lastMs_;
    positionMoves_ = moves;
    positionAt_ = Clock::now();
}

// The normal player counts by the older of the output's two stamps (20 ms or so on from the one the position goes by), so
// the line does too. Compared with what the system's mixer had taken of either, the two then agree within a millisecond.
void Player::UpdateLine() {
    double line = NAN;
    int64_t heardAt = 0;
    int64_t madeAt = 0;
    if (measuring_ && rendererRuns_) {
        const int64_t asked = MonotonicNs();
        int64_t frame = 0;
        int64_t at = 0;
        if (OH_AudioRenderer_GetTimestamp(renderer_, CLOCK_MONOTONIC, &frame, &at) == AUDIOSTREAM_SUCCESS && frame > 0) {
            HeardFrame(); // brings the count's zero up to date
            meter_.Add(clock_.offset() + frame, at, asked);
        }
        if (const auto measured = meter_.LineMs(asked); measured.has_value()) {
            if (output_.held()) {
                if (!std::isnan(joinLine_)) {
                    output_.Join(std::llround((joinLine_ - *measured) * kRate / 1000), joinFadeMs_ * (kRate / 1000));
                }
            } else if (output_.current() == feed_.get()) {
                const int64_t written = output_.written();
                const int64_t heard = std::max<int64_t>(0, std::llround((*measured + asked / 1e6) * kRate / 1000));
                const int64_t made = output_.MadeAt(std::min(heard, written));
                if (made >= output_.takenAt() && !output_.starving()) {
                    heardAt = std::min(heard, written);
                    madeAt = made;
                    line = *measured + static_cast<double>(output_.SongFrameAt(made) - heardAt) * 1000 / kRate;
                }
            }
        }
    }
    const std::lock_guard<std::mutex> lock(m_);
    // Under the lock: Shift() and Slide() add to it themselves, and nothing is to be counted twice, or not at all.
    lineMs_ = seeksAhead_ > 0 ? NAN : line + output_.ToMove(madeAt, heardAt) * 1000.0 / kRate;
}

void Player::FreeOldFeeds() {
    if (oldFeeds_.empty()) return;
    Feed *filling;
    {
        const std::lock_guard<std::mutex> lock(workMutex_);
        filling = filling_;
    }
    oldFeeds_.erase(std::remove_if(oldFeeds_.begin(), oldFeeds_.end(),
                        [this, filling](const auto &old) {
                            return old.first.get() != filling && old.first.get() != requested_ &&
                                output_.Unused(old.first.get(), old.second);
                        }),
        oldFeeds_.end());
}

void Player::Emit(PlayerEvent event, int64_t a, int64_t b, const std::string &text) { onEvent_(event, a, b, text); }

void Player::Fail(int64_t code, const std::string &text) {
    state_ = State::kFailed;
    output_.SetPlaying(false);
    CloseRenderer();
    SING_LOGW("failed: %{public}s, %{public}lld", text.c_str(), static_cast<long long>(code));
    Emit(PlayerEvent::kError, code, 0, text);
}

// ---- the output ----

bool Player::OpenRenderer() {
    OH_AudioStreamBuilder *builder = nullptr;
    if (OH_AudioStreamBuilder_Create(&builder, AUDIOSTREAM_TYPE_RENDERER) != AUDIOSTREAM_SUCCESS) return false;
    OH_AudioStreamBuilder_SetSamplingRate(builder, kRate);
    OH_AudioStreamBuilder_SetChannelCount(builder, 2);
    OH_AudioStreamBuilder_SetSampleFormat(builder, AUDIOSTREAM_SAMPLE_F32LE);
    OH_AudioStreamBuilder_SetEncodingType(builder, AUDIOSTREAM_ENCODING_TYPE_RAW);
    OH_AudioStreamBuilder_SetLatencyMode(builder, AUDIOSTREAM_LATENCY_MODE_NORMAL);
    OH_AudioStreamBuilder_SetFrameSizeInCallback(builder, kCallbackFrames);
    OH_AudioStreamBuilder_SetRendererInfo(builder, AUDIOSTREAM_USAGE_MUSIC);
    OH_AudioStreamBuilder_SetRendererWriteDataCallback(builder, OnWrite, this);
    OH_AudioStreamBuilder_SetRendererInterruptCallback(builder, OnInterrupt, this);
    OH_AudioStreamBuilder_SetRendererErrorCallback(builder, OnError, this);
    OH_AudioStreamBuilder_SetRendererOutputDeviceChangeCallback(builder, OnDeviceChange, this);
    clock_.Restart(output_.written());
    heard_ = output_.written();
    const OH_AudioStream_Result r = OH_AudioStreamBuilder_GenerateRenderer(builder, &renderer_);
    OH_AudioStreamBuilder_Destroy(builder);
    if (r == AUDIOSTREAM_SUCCESS && renderer_ != nullptr) {
        SilenceRenderer();
        return true;
    }
    SING_LOGW("no output: %{public}d", r);
    renderer_ = nullptr;
    return false;
}

// At volume 0 the samples are zeros already. The output is told too: so the system knows it for silent, as it does the
// normal player.
void Player::SilenceRenderer() {
    if (renderer_ == nullptr) return;
    bool silent;
    {
        const std::lock_guard<std::mutex> lock(m_);
        silent = silent_;
    }
    const OH_AudioStream_Result r = OH_AudioRenderer_SetVolume(renderer_, silent ? 0.0f : 1.0f);
    if (r != AUDIOSTREAM_SUCCESS) SING_LOGW("output volume not set: %{public}d", r);
}

void Player::CloseRenderer() {
    if (renderer_ == nullptr) return;
    OH_AudioRenderer_Stop(renderer_);
    OH_AudioRenderer_Release(renderer_);
    renderer_ = nullptr;
    rendererRuns_ = false;
}

OH_AudioData_Callback_Result Player::OnWrite(OH_AudioRenderer *, void *user, void *data, int32_t size) {
    static_cast<Player *>(user)->output_.Render(
        static_cast<float *>(data), size / static_cast<int32_t>(2 * sizeof(float)));
    return AUDIO_DATA_CALLBACK_RESULT_VALID;
}

void Player::OnInterrupt(OH_AudioRenderer *, void *user, OH_AudioInterrupt_ForceType type,
    OH_AudioInterrupt_Hint hint) {
    static_cast<Player *>(user)->Post({Command::Kind::kInterrupt, type, hint});
}

void Player::OnError(OH_AudioRenderer *, void *user, OH_AudioStream_Result error) {
    static_cast<Player *>(user)->Post({Command::Kind::kRendererError, error});
}

void Player::OnDeviceChange(OH_AudioRenderer *, void *user, OH_AudioStream_DeviceChangeReason reason) {
    if (reason == REASON_OLD_DEVICE_UNAVAILABLE) static_cast<Player *>(user)->Post({Command::Kind::kDeviceGone});
}

// ---- the worker ----

void Player::Poke() {
    const std::lock_guard<std::mutex> lock(m_);
    poked_ = true;
    wake_.notify_all();
}

bool Player::OpenSong() {
    std::unique_ptr<ByteSource> bytes;
    if (source_.fd >= 0) {
        bytes = std::make_unique<FileSource>(source_.fd);
    } else if (TheTransport() != nullptr) {
        bytes = std::make_unique<HttpSource>(
            TheTransport(), source_.url, source_.headers, source_.cacheDir, HttpSource::Timing{});
    } else {
        WorkerFailed(-1, "no http");
        return false;
    }
    {
        const std::lock_guard<std::mutex> lock(workMutex_);
        bytes_ = std::move(bytes);
        if (workStop_) return false;
    }
    decoder_ = std::make_unique<Decoder>(bytes_.get());
    const PcmSource::Read opened = decoder_->Open();
    if (opened == PcmSource::Read::kData) return true;
    if (opened != PcmSource::Read::kInterrupted) WorkerFailed(decoder_->error(), decoder_->what());
    return false;
}

void Player::WorkerFailed(int64_t code, const std::string &where) {
    {
        const std::lock_guard<std::mutex> lock(workMutex_);
        failed_ = true;
        failure_ = code;
        failedAt_ = where;
    }
    Poke();
}

void Player::PlaceFailed() {
    {
        const std::lock_guard<std::mutex> lock(workMutex_);
        // Sought meanwhile: what went wrong at the old place says nothing about the new one.
        if (workStop_ || requested_ != filling_) return;
        failed_ = true;
        failure_ = decoder_->error();
        failedAt_ = decoder_->what();
    }
    Poke();
}

void Player::Work() {
    OH_QoS_SetThreadQoS(QOS_USER_INITIATED);
    const bool ready = OpenSong();
    SuiteSeparator separator;
    std::unique_ptr<Pump> pump;
    if (ready) {
        pump = std::make_unique<Pump>(decoder_.get(), &separator);
        {
            const std::lock_guard<std::mutex> lock(workMutex_);
            opened_ = true;
            openedMs_ = decoder_->durationMs();
        }
        Poke();
    }
    bool active = false;
    bool full = false;
    bool lost = false;
    while (true) {
        bool begin = false;
        int64_t skewAt = -1;
        {
            std::unique_lock<std::mutex> lock(workMutex_);
            const auto asked = [this, ready] { 
                return workStop_ || (ready && (requested_ != filling_ || skewAsked_ >= 0));
            };
            if (!active) {
                work_.wait(lock, asked);
            } else if (full) {
                work_.wait_for(lock, kFullPause, asked);
            }
            if (workStop_) return;
            if (requested_ != filling_) {
                filling_ = requested_;
                failed_ = false;
                begin = true;
                bytes_->Resume();
                decoder_->SetOrigin(requestedOrigin_);
            }
            std::swap(skewAt, skewAsked_);
        }
        if (skewAt >= 0) {
            int64_t us = 0;
            const bool known = decoder_->SkewAt(skewAt, &us);
            Emit(PlayerEvent::kSkew, skewAt, us, known ? "" : "unknown");
        }
        if (!begin && !active) continue;
        full = false;
        if (begin && !pump->Begin(filling_)) {
            active = false;
            PlaceFailed();
            continue;
        }
        active = true;
        switch (pump->Run()) {
            case Pump::Step::kMore:
                break;
            case Pump::Step::kFull:
                full = true;
                break;
            case Pump::Step::kDone: {
                active = false;
                {
                    const std::lock_guard<std::mutex> lock(workMutex_);
                    endFrame_ = pump->length();
                }
                Poke();
                break;
            }
            case Pump::Step::kFailed:
                active = false;
                PlaceFailed();
                break;
            case Pump::Step::kInterrupted:
                // For a new place, or the end.
                active = false;
                break;
        }
        if (lost != pump->vocalsLost()) {
            lost = !lost;
            {
                const std::lock_guard<std::mutex> lock(workMutex_);
                vocalsLost_ = lost;
            }
            Poke();
        }
    }
}

} // namespace yoin::sing
