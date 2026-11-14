// libam_bridge.so, Phase 1: the FootHill (FairPlay) SPC/CKC calls, behind extern "C".
//
// Built against the NDK's libc++ headers (std::__ndk1, -nostdinc++ -isystem <NDK r27 c++/v1>) so
// std::string and std::shared_ptr have exactly the layout Apple's code (NDK r20, std::__ndk1, ABI v1)
// expects; linked against the patched libc++_ndk1.so and libappleMusicSDK.so, so personality, catch
// and the unwinder are Apple's runtime. Every Apple call is wrapped in try/catch: no Apple exception
// ever reaches the host (OHOS libc++, std::__n1).
//
// The signatures come from MusicKit for Android 1.1.1 (JavaCPP annotations in classes.jar and the
// exported symbols): see docs/applemusic.md, "Phase 1". Feasibility spike only, personal builds only.
// No token, SPC, CKC or decrypted byte is ever logged or written anywhere by this file.

#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <memory>
#include <string>

// ---- Apple's types, declared just enough to call them (mangled names must match the SDK) -------

class SVData {
public:
    SVData(const void *bytes, unsigned long length, bool copy);
    ~SVData();
    const void *bytes() const;
    unsigned long length() const;

private:
    // sizeof(SVData) = 32: JavaCPP's SVDataPtr.create make_shared block is 0x38 = 0x18 header + 0x20.
    alignas(8) unsigned char storage_[32];
};
static_assert(sizeof(SVData) == 32, "SVData layout");

class SVFootHillSessionCtrl {
public:
    static SVFootHillSessionCtrl *instance();
    std::shared_ptr<SVData> generateSessionExchange(const std::string &adamId, const std::shared_ptr<SVData> &cert,
                                                    const std::string &keyUri, const std::string &keyFormatVersion);
    unsigned long generateSessionContext(const std::string &adamId, const std::string &license);
    void resetSessionContext(const std::string &key);
    int error();
};

// Apple's SDK calls FootHillConfig.config(Settings.Secure.ANDROID_ID) once at start-up
// (playback.c.g); without it KDGenerateRequestSPCWithMovieId fails with -42651.
class FootHillConfig {
public:
    static int config(const std::string &deviceId);
};

class SVDecryptor {
public:
    enum SVDecryptorType : int {};
    enum SVDecryptorTrackType : int {};
};

// The Pastis (FairPlay sample) decryptor that create(5|7) returns. Apple's renderer calls
// decryptSample(uint8_t* buf, uint32_t size, uint32_t* outLen) on the whole encrypted sample and
// decrypts IN PLACE; outLen is the clear length (shorter than size when 0 < outLen < size).
// Single inheritance from SVDecryptor, so the shared_ptr's pointer is the object itself.
class SVPastisDecryptor {
public:
    void decryptSample(const unsigned char *data, const unsigned int &size, unsigned int *outLen);
};

class SVDecryptorFactory {
public:
    static std::shared_ptr<SVDecryptor> create(const SVDecryptor::SVDecryptorType &type, const unsigned char *key,
                                               const unsigned int &keyLen, const unsigned char *iv,
                                               const unsigned int &ivLen,
                                               const SVDecryptor::SVDecryptorTrackType &track, const bool &flag);
};

// ---- helpers -------------------------------------------------------------------------------------

namespace {
void Say(char *out, size_t outLen, const char *text) {
    if (!out || outLen == 0) return;
    std::strncpy(out, text ? text : "", outLen - 1);
    out[outLen - 1] = '\0';
}

// The last decryptor made, kept alive for a later decryptSample (stretch goal).
std::shared_ptr<SVDecryptor> g_decryptor;
} // namespace

#define AM_EXPORT extern "C" __attribute__((visibility("default")))

// Return codes for every call: 0 ok, 1 caught std::exception (what() in msg), 2 caught (...),
// 3 Apple returned nothing (msg says what), 4 bad arguments.

/// FootHillConfig::config(deviceId): the device identity FairPlay binds to (Android passes the
/// 16-hex-digit ANDROID_ID). *resultOut is Apple's return value.
AM_EXPORT int am_fh_config(const char *deviceId, int *resultOut, char *msg, size_t msgLen) {
    if (!deviceId || !resultOut) {
        Say(msg, msgLen, "bad arguments");
        return 4;
    }
    try {
        *resultOut = FootHillConfig::config(std::string(deviceId));
        Say(msg, msgLen, "ok");
        return 0;
    } catch (const std::exception &e) {
        Say(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Say(msg, msgLen, "(...)");
        return 2;
    }
}

/// SPC for one key: generateSessionExchange(adamId, cert, keyUri, keyFormatVersion).
/// On 0, *spcOut is malloc'd (free with am_fh_free) and *spcLen its length.
AM_EXPORT int am_fh_exchange(const char *adamId, const unsigned char *cert, size_t certLen, const char *keyUri,
                             const char *keyFormatVersion, unsigned char **spcOut, size_t *spcLen, char *msg,
                             size_t msgLen) {
    if (!adamId || !cert || certLen == 0 || !keyUri || !keyFormatVersion || !spcOut || !spcLen) {
        Say(msg, msgLen, "bad arguments");
        return 4;
    }
    *spcOut = nullptr;
    *spcLen = 0;
    try {
        SVFootHillSessionCtrl *ctrl = SVFootHillSessionCtrl::instance();
        if (!ctrl) {
            Say(msg, msgLen, "instance() returned null");
            return 3;
        }
        auto certData = std::make_shared<SVData>(cert, static_cast<unsigned long>(certLen), true);
        std::shared_ptr<SVData> spc =
            ctrl->generateSessionExchange(std::string(adamId), certData, std::string(keyUri), std::string(keyFormatVersion));
        if (!spc || spc->length() == 0 || !spc->bytes()) {
            Say(msg, msgLen, "exchange returned no SPC");
            return 3;
        }
        const unsigned long n = spc->length();
        auto *out = static_cast<unsigned char *>(std::malloc(n));
        if (!out) {
            Say(msg, msgLen, "malloc failed");
            return 3;
        }
        std::memcpy(out, spc->bytes(), n);
        *spcOut = out;
        *spcLen = n;
        Say(msg, msgLen, "ok");
        return 0;
    } catch (const std::exception &e) {
        Say(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Say(msg, msgLen, "(...)");
        return 2;
    }
}

/// generateSessionContext(adamId, license): *ctxOut is Apple's context handle (0 = refused).
AM_EXPORT int am_fh_context(const char *adamId, const char *license, unsigned long long *ctxOut, char *msg,
                            size_t msgLen) {
    if (!adamId || !license || !ctxOut) {
        Say(msg, msgLen, "bad arguments");
        return 4;
    }
    *ctxOut = 0;
    try {
        SVFootHillSessionCtrl *ctrl = SVFootHillSessionCtrl::instance();
        if (!ctrl) {
            Say(msg, msgLen, "instance() returned null");
            return 3;
        }
        *ctxOut = ctrl->generateSessionContext(std::string(adamId), std::string(license));
        Say(msg, msgLen, *ctxOut ? "ok" : "context is 0");
        return *ctxOut ? 0 : 3;
    } catch (const std::exception &e) {
        Say(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Say(msg, msgLen, "(...)");
        return 2;
    }
}

/// The controller's last error code (diagnostics).
AM_EXPORT int am_fh_error() {
    try {
        SVFootHillSessionCtrl *ctrl = SVFootHillSessionCtrl::instance();
        return ctrl ? ctrl->error() : -1;
    } catch (...) {
        return -2;
    }
}

/// Forgets the session for [key] (an adamId).
AM_EXPORT int am_fh_reset(const char *key, char *msg, size_t msgLen) {
    if (!key) {
        Say(msg, msgLen, "bad arguments");
        return 4;
    }
    try {
        SVFootHillSessionCtrl *ctrl = SVFootHillSessionCtrl::instance();
        if (ctrl) ctrl->resetSessionContext(std::string(key));
        Say(msg, msgLen, "ok");
        return 0;
    } catch (const std::exception &e) {
        Say(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Say(msg, msgLen, "(...)");
        return 2;
    }
}

/// SVDecryptorFactory::create(type, key, keyLen, nullptr, 0, track, true), as Apple's renderer
/// does for Pastis (types 5/7: key = the license string's bytes). Keeps the decryptor alive.
AM_EXPORT int am_fh_decryptor(int type, const unsigned char *key, unsigned keyLen, int track, char *msg,
                              size_t msgLen) {
    try {
        const auto t = static_cast<SVDecryptor::SVDecryptorType>(type);
        const auto tr = static_cast<SVDecryptor::SVDecryptorTrackType>(track);
        const unsigned int kl = keyLen;
        const unsigned int ivl = 0;
        const bool flag = true;
        std::shared_ptr<SVDecryptor> d = SVDecryptorFactory::create(t, key, kl, nullptr, ivl, tr, flag);
        if (!d) {
            Say(msg, msgLen, "create returned null");
            return 3;
        }
        g_decryptor = d;
        Say(msg, msgLen, "decryptor created");
        return 0;
    } catch (const std::exception &e) {
        Say(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Say(msg, msgLen, "(...)");
        return 2;
    }
}

/// Decrypts one sample in place with the kept decryptor (am_fh_decryptor). *clearLen = the clear
/// length Apple reports (0 = unchanged length). The bytes never leave the caller's buffer.
AM_EXPORT int am_fh_decrypt(unsigned char *data, unsigned size, unsigned *clearLen, char *msg, size_t msgLen) {
    if (!data || size == 0 || !clearLen) {
        Say(msg, msgLen, "bad arguments");
        return 4;
    }
    *clearLen = 0;
    if (!g_decryptor) {
        Say(msg, msgLen, "no decryptor");
        return 3;
    }
    try {
        auto *pastis = reinterpret_cast<SVPastisDecryptor *>(g_decryptor.get());
        const unsigned int n = size;
        unsigned int out = 0;
        pastis->decryptSample(data, n, &out);
        *clearLen = out;
        return 0;
    } catch (const std::exception &e) {
        Say(msg, msgLen, e.what());
        return 1;
    } catch (...) {
        Say(msg, msgLen, "(...)");
        return 2;
    }
}

/// Drops the kept decryptor.
AM_EXPORT void am_fh_release() {
    try {
        g_decryptor.reset();
    } catch (...) {
    }
}

AM_EXPORT void am_fh_free(void *p) { std::free(p); }
