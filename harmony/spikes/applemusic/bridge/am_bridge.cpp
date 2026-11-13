// libam_bridge.so: the C++ runtime boundary between the host (OHOS libc++, std::__n1) and Apple's code
// (NDK libc++, std::__ndk1). Phase 0 showed that an exception thrown by Apple's code and caught in a frame
// whose personality is OHOS libc++'s crashes in the unwinder (the raiser is libc++_ndk1's private unwinder,
// the personality then calls a different _Unwind_GetLanguageSpecificData with that unwinder's context).
//
// This file is built WITHOUT a C++ runtime of its own and linked against libc++_ndk1.so, so its frames'
// personality, __cxa_begin_catch and the typeinfo of std::exception all bind to the NDK runtime: every
// exception from Apple's code stops here, and the host only ever sees a C return code.
// Feasibility spike only (docs/applemusic.md); not part of the app or its build.

#include <cstddef>
#include <cstring>
#include <exception>

namespace {
void Copy(char *out, size_t outLen, const char *text) {
    if (!out || outLen == 0) return;
    std::strncpy(out, text ? text : "", outLen - 1);
    out[outLen - 1] = '\0';
}

// shared_ptr<T> is non-trivial, so it comes back through x8 like the SDK expects.
struct SharedPtrRet {
    void *ptr = nullptr;
    void *ctrl = nullptr;
    ~SharedPtrRet() {}
};
} // namespace

// Return codes: 0 = returned normally, 1 = caught std::exception (what() in msg), 2 = caught (...).
extern "C" __attribute__((visibility("default"))) int am_bridge_stoi(void *stoiFn, char *msg, size_t msgLen) {
    using Stoi = int (*)(const void *, size_t *, int);
    alignas(8) unsigned char str[24] = {};
    str[0] = 3 << 1; // libc++ short string "abc"
    std::memcpy(str + 1, "abc", 4);
    try {
        int v = reinterpret_cast<Stoi>(stoiFn)(str, nullptr, 10);
        (void)v;
        Copy(msg, msgLen, "returned");
        return 0;
    } catch (const std::exception &e) {
        Copy(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Copy(msg, msgLen, "(...)");
        return 2;
    }
}

extern "C" __attribute__((visibility("default"))) int am_bridge_create(void *createFn, int type,
                                                                      const unsigned char *key, unsigned keyLen,
                                                                      const unsigned char *iv, unsigned ivLen,
                                                                      void **outPtr, char *msg, size_t msgLen) {
    using Create = SharedPtrRet (*)(const int &, const unsigned char *, const unsigned &, const unsigned char *,
                                    const unsigned &, const int &, const bool &);
    const int track = 0;
    const bool flag = false;
    try {
        SharedPtrRet r = reinterpret_cast<Create>(createFn)(type, key, keyLen, iv, ivLen, track, flag);
        if (outPtr) *outPtr = r.ptr;
        Copy(msg, msgLen, "returned");
        return 0;
    } catch (const std::exception &e) {
        Copy(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Copy(msg, msgLen, "(...)");
        return 2;
    }
}
