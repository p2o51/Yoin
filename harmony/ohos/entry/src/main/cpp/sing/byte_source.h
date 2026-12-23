// A song's bytes, wherever they are: the demuxer reads them through this, so a downloaded file and a stream are the
// same to it, and a read that failed can be told from the end of the file.
#pragma once

#include <unistd.h>

#include <cstdint>

namespace yoin::sing {

class ByteSource {
public:
    static constexpr int kEnd = 0;
    static constexpr int kFailed = -1;
    static constexpr int kInterrupted = -2;

    virtual ~ByteSource() = default;
    // Its length; -1 when that can't be had (then it can't be played).
    virtual int64_t Open() = 0;
    // Bytes read from `at` on: all of `length` unless the end comes first; kEnd, kFailed or kInterrupted.
    virtual int Read(int64_t at, char *into, int length) = 0;
    // Breaks off a read that waits (kInterrupted), and every later one that would, until the reading thread calls
    // Resume(). Any thread.
    virtual void Interrupt() = 0;
    virtual void Resume() = 0;
    // The last thing that went wrong, for the error event; 0 none, otherwise an HTTP status or a negative code.
    virtual int error() const = 0;
};

class FileSource : public ByteSource {
public:
    // Takes the descriptor over.
    explicit FileSource(int fd) : fd_(fd) {}
    ~FileSource() override { close(fd_); }
    FileSource(const FileSource &) = delete;
    FileSource &operator=(const FileSource &) = delete;

    int64_t Open() override { return lseek(fd_, 0, SEEK_END); }
    int Read(int64_t at, char *into, int length) override {
        int got = 0;
        while (got < length) {
            const ssize_t n = pread(fd_, into + got, static_cast<size_t>(length - got), at + got);
            if (n < 0) return kFailed;
            if (n == 0) break;
            got += static_cast<int>(n);
        }
        return got;
    }
    void Interrupt() override {}
    void Resume() override {}
    int error() const override { return 0; }

private:
    const int fd_;
};

} // namespace yoin::sing
