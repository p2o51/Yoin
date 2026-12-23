// A song's bytes over HTTP. What arrives is kept in a nameless file in the app's cache, so going back costs nothing and
// memory doesn't grow with the song. One request runs at a time, from the first missing byte on to the end; a read
// further ahead than it will soon reach (a seek, an index at the end of the file) starts another one there. A server
// that doesn't do ranges (a transcode) is read from its start, and reads wait until it gets there.
//
// Requests are made by the reading thread only; their answers come on the transport's threads.
#pragma once

#include <algorithm>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <iterator>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <utility>
#include <vector>

#include "byte_source.h"

namespace yoin::sing {

using HttpHeaders = std::vector<std::pair<std::string, std::string>>;

// The answers to one request. Calls may come late, after Cancel(): they are ignored by whoever made it.
class HttpAnswer {
public:
    virtual ~HttpAnswer() = default;
    // `contentRange` as the server sent it, "" without; `contentLength` -1 without.
    virtual void OnHead(const std::string &contentRange, int64_t contentLength) = 0;
    virtual void OnData(const char *data, size_t length) = 0;
    // The last call: the HTTP status (0: none), and the transport's error (0: none).
    virtual void OnEnd(int status, int error) = 0;
};

class HttpTransport {
public:
    virtual ~HttpTransport() = default;
    // GET from byte `from` to the end; the request's number, -1 when it can't be made.
    virtual int Get(const std::string &url, const HttpHeaders &headers, int64_t from,
        std::shared_ptr<HttpAnswer> answer) = 0;
    virtual void Cancel(int request) = 0;
};

class HttpSource : public ByteSource {
public:
    struct Timing {
        int stallMs = 12000;  // no bytes for this long: ask again
        int retryMs = 250;    // the first pause before asking again; doubles
        int giveUpMs = 30000; // a read has waited this long for nothing
    };

    HttpSource(HttpTransport *transport, std::string url, HttpHeaders headers, const std::string &cacheDir,
        Timing timing)
        : transport_(transport), url_(std::move(url)), headers_(std::move(headers)), timing_(timing),
          s_(std::make_shared<State>()) {
        std::string path = cacheDir + "/singXXXXXX";
        s_->fd = mkstemp(path.data());
        if (s_->fd >= 0) unlink(path.c_str());
    }
    ~HttpSource() override {
        std::unique_lock<std::mutex> lock(s_->m);
        s_->serial = 0;
        const int request = std::exchange(request_, -1);
        lock.unlock();
        if (request >= 0) transport_->Cancel(request);
    }
    HttpSource(const HttpSource &) = delete;
    HttpSource &operator=(const HttpSource &) = delete;

    // Waits for the head of the answer; where that names no length, for the whole of it.
    int64_t Open() override {
        std::unique_lock<std::mutex> lock(s_->m);
        return WaitFor(&lock, 0, [this] { return s_->total >= 0; }) == 1 ? s_->total : -1;
    }

    int Read(int64_t at, char *into, int length) override {
        int got = 0;
        std::unique_lock<std::mutex> lock(s_->m);
        while (got < length) {
            const int64_t from = at + got;
            const int result = WaitFor(&lock, from, [this, from] { return Have(from) > 0 || AtEnd(from); });
            if (result < 0) return result;
            const int64_t have = Have(from);
            if (have == 0) break;
            const size_t n = static_cast<size_t>(std::min<int64_t>(have, length - got));
            lock.unlock();
            const ssize_t read = pread(s_->fd, into + got, n, from);
            lock.lock();
            if (read <= 0) return kFailed;
            got += static_cast<int>(read);
        }
        return got;
    }

    void Interrupt() override {
        const std::lock_guard<std::mutex> lock(s_->m);
        s_->interrupted = true;
        s_->changed.notify_all();
    }
    void Resume() override {
        const std::lock_guard<std::mutex> lock(s_->m);
        s_->interrupted = false;
        // A place that couldn't be reached may be by now.
        if (s_->error < 400) s_->error = 0;
        attempts_ = 0;
        nextTry_ = {};
    }
    int error() const override {
        const std::lock_guard<std::mutex> lock(s_->m);
        return s_->error;
    }

private:
    using Clock = std::chrono::steady_clock;
    // A request this close behind a missing byte is waited for.
    static constexpr int64_t kNear = 512 * 1024;
    // The request goes where the reader is when there is less than this ahead of it.
    static constexpr int64_t kLow = 256 * 1024;
    // An answer without Content-Range is a song only once this much of it came, or it ended well (it could be the
    // server's error page: the status is known at the end only). Until then it is kept apart from what is there.
    static constexpr int64_t kSure = 64 * 1024;
    static constexpr int kMaxAttempts = 8;

    struct State {
        ~State() {
            if (fd >= 0) close(fd);
        }
        std::mutex m;
        std::condition_variable changed;
        int fd = -1;
        // What is in the file: start to end, apart from each other.
        std::map<int64_t, int64_t> parts;
        int64_t total = -1;
        bool ranged = true;
        bool interrupted = false;
        int error = 0;
        // The request in hand (0: none), where it writes, and how it went.
        int64_t serial = 0;
        int64_t at = 0;
        int64_t from = 0;
        bool unsure = false;
        // Not the song: its length is another one.
        bool other = false;
        bool ended = false;
        int status = 0;
        int failure = 0;
        bool progress = false;
        // When the request in hand was made or last heard of, and when something last came at all.
        Clock::time_point lastData;
        Clock::time_point lastByte{};
    };

    class Answer : public HttpAnswer {
    public:
        Answer(std::shared_ptr<State> state, int64_t serial) : s_(std::move(state)), serial_(serial) {}

        void OnHead(const std::string &contentRange, int64_t contentLength) override {
            const std::lock_guard<std::mutex> lock(s_->m);
            if (s_->serial != serial_) return;
            s_->lastData = Clock::now();
            long long first = 0, last = 0, total = 0;
            if (sscanf(contentRange.c_str(), "bytes %lld-%lld/%lld", &first, &last, &total) == 3 && total > 0) {
                s_->ranged = true;
                s_->total = total;
                s_->at = first;
            } else {
                // From the start, whatever was asked for.
                s_->at = 0;
                s_->unsure = true;
                length_ = contentLength;
                s_->other = s_->total >= 0 && length_ >= 0 && length_ != s_->total;
            }
            s_->changed.notify_all();
        }

        void OnData(const char *data, size_t length) override {
            std::unique_lock<std::mutex> lock(s_->m);
            if (s_->serial != serial_ || length == 0) return;
            s_->lastData = s_->lastByte = Clock::now();
            if (s_->unsure) {
                s_->at += static_cast<int64_t>(length);
                if (!s_->other) early_.append(data, length);
                if (s_->other || s_->at < kSure) return;
                TakeEarly();
                s_->changed.notify_all();
                return;
            }
            const int64_t at = s_->at;
            const int fd = s_->fd;
            lock.unlock();
            const bool written = Write(fd, data, length, at);
            lock.lock();
            if (s_->serial != serial_) return;
            if (!written) {
                Full();
                return;
            }
            s_->at = at + static_cast<int64_t>(length);
            s_->progress = true;
            Add(at, s_->at);
            s_->changed.notify_all();
        }

        void OnEnd(int status, int error) override {
            const std::lock_guard<std::mutex> lock(s_->m);
            if (s_->serial != serial_) return;
            s_->status = status;
            s_->failure = error;
            s_->ended = true;
            const bool good = status >= 200 && status < 300;
            if (good && s_->unsure) {
                if (error == 0 && length_ < 0) length_ = s_->at;
                s_->other = s_->other || (s_->total >= 0 && length_ >= 0 && length_ != s_->total);
                if (!s_->other) TakeEarly();
            }
            if (error == 0 && good && !s_->unsure && !s_->ranged && s_->total < 0) s_->total = s_->at;
            s_->changed.notify_all();
        }

    private:
        // It is the song, from its start: what was kept apart goes where it belongs.
        void TakeEarly() {
            s_->unsure = false;
            s_->ranged = false;
            if (!Write(s_->fd, early_.data(), early_.size(), 0)) {
                Full();
                return;
            }
            early_ = std::string();
            s_->progress = s_->at > 0;
            if (length_ > 0) s_->total = length_;
            Add(0, s_->at);
        }

        static bool Write(int fd, const char *data, size_t length, int64_t at) {
            size_t written = 0;
            while (written < length) {
                const ssize_t n = pwrite(fd, data + written, length - written, at + static_cast<int64_t>(written));
                if (n <= 0) return false;
                written += static_cast<size_t>(n);
            }
            return true;
        }

        // The device has no room left.
        void Full() {
            s_->error = -2;
            s_->serial = 0;
            s_->changed.notify_all();
        }

        void Add(int64_t from, int64_t to) {
            if (from >= to) return;
            auto &parts = s_->parts;
            auto next = parts.upper_bound(from);
            if (next != parts.begin()) {
                const auto before = std::prev(next);
                if (before->second >= from) {
                    from = before->first;
                    to = std::max(to, before->second);
                    parts.erase(before);
                }
            }
            while (next != parts.end() && next->first <= to) {
                to = std::max(to, next->second);
                next = parts.erase(next);
            }
            parts[from] = to;
        }

        const std::shared_ptr<State> s_;
        const int64_t serial_;
        int64_t length_ = -1;
        std::string early_;
    };

    int64_t Have(int64_t at) const {
        auto next = s_->parts.upper_bound(at);
        if (next == s_->parts.begin()) return 0;
        return std::max<int64_t>(0, std::prev(next)->second - at);
    }
    bool AtEnd(int64_t at) const { return s_->total >= 0 && at >= s_->total; }

    // Waits until `ready`, keeping requests going for the byte at `at`: 1, kFailed or kInterrupted.
    template <typename Ready>
    int WaitFor(std::unique_lock<std::mutex> *lock, int64_t at, Ready ready) {
        const Clock::time_point since = Clock::now();
        if (s_->fd < 0) {
            s_->error = -2;
            return kFailed;
        }
        while (true) {
            const bool is = ready();
            if (s_->error != 0) return is ? 1 : kFailed;
            if (!is && s_->interrupted) return kInterrupted;
            Keep(lock, at);
            if (is) return 1;
            if (ready() || s_->error != 0) continue;
            if (Clock::now() - std::max(since, s_->lastByte) > std::chrono::milliseconds(timing_.giveUpMs)) {
                s_->error = -1;
                return kFailed;
            }
            s_->changed.wait_for(*lock, std::chrono::milliseconds(50));
        }
    }

    // Sees to it that what is missing from `at` on is on its way.
    void Keep(std::unique_lock<std::mutex> *lock, int64_t at) {
        const Clock::time_point now = Clock::now();
        if (s_->serial != 0 && s_->ended) Settle(now);
        if (s_->error != 0) return;
        // Silent, or a lot of something else.
        if (s_->serial != 0 && (now - s_->lastData > std::chrono::milliseconds(timing_.stallMs) ||
                (s_->other && s_->at >= kSure))) {
            Failed(now);
            s_->serial = 0;
        }
        const int64_t have = Have(at);
        const int64_t missing = at + have;
        const bool wanted = s_->total < 0 || missing < s_->total;
        if (s_->serial != 0 && s_->ranged && !s_->unsure) {
            // Running into what is there already, or far from where the reader is.
            const bool useful = s_->at <= missing && missing - s_->at <= kNear;
            const bool done = Have(s_->at) > 0;
            if (wanted && (done || (!useful && have < kLow && s_->total >= 0))) s_->serial = 0;
        }
        const int old = s_->serial == 0 ? std::exchange(request_, -1) : -1;
        const bool start = s_->serial == 0 && wanted && now >= nextTry_;
        int64_t serial = 0;
        const int64_t from = s_->ranged ? missing : 0;
        if (start) {
            serial = ++lastSerial_;
            s_->serial = serial;
            s_->at = s_->from = from;
            s_->unsure = s_->other = s_->ended = s_->progress = false;
            s_->status = s_->failure = 0;
            s_->lastData = now;
        }
        if (old < 0 && !start) return;
        lock->unlock();
        if (old >= 0) transport_->Cancel(old);
        const int request =
            start ? transport_->Get(url_, headers_, from, std::make_shared<Answer>(s_, serial)) : -1;
        lock->lock();
        if (!start) return;
        request_ = request;
        if (request < 0) {
            Failed(Clock::now());
            s_->serial = 0;
        }
    }

    // The request ended.
    void Settle(Clock::time_point now) {
        request_ = -1;
        s_->serial = 0;
        const bool good = s_->status >= 200 && s_->status < 300;
        if (s_->status >= 400 && s_->status < 500 && s_->status != 408 && s_->status != 429 &&
            !(s_->status == 416 && s_->total >= 0)) {
            s_->error = s_->status;
            return;
        }
        if (good && s_->failure == 0 && !s_->unsure && (s_->total < 0 || s_->at >= s_->total)) {
            attempts_ = 0;
            return;
        }
        // It stopped short. A server that doesn't do ranges and stops at the same byte twice named a wrong length.
        const bool whole = !s_->ranged && good && !s_->unsure;
        if (whole && s_->at > 0 && s_->at == shortAt_) {
            s_->total = s_->at;
            return;
        }
        if (whole) shortAt_ = s_->at;
        Failed(now);
    }

    void Failed(Clock::time_point now) {
        if (s_->progress) attempts_ = 0;
        s_->progress = false;
        if (++attempts_ > kMaxAttempts) {
            s_->error = s_->status >= 400 ? s_->status : -1;
            return;
        }
        nextTry_ = now + std::chrono::milliseconds(std::min(timing_.retryMs << (attempts_ - 1), 4000));
    }

    HttpTransport *const transport_;
    const std::string url_;
    const HttpHeaders headers_;
    const Timing timing_;
    const std::shared_ptr<State> s_;
    // The reading thread's own.
    int request_ = -1;
    int64_t lastSerial_ = 0;
    int attempts_ = 0;
    int64_t shortAt_ = -1;
    Clock::time_point nextTry_{};
};

} // namespace yoin::sing
