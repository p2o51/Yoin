// Phase 1 NAPI surface of libmusickit_probe_napi.so: thin wrappers over libam_bridge.so's FootHill
// calls (bridge/am_bridge_fh.cpp). This file is built with the host's OHOS toolchain and talks to
// the bridge only through extern "C" functions found with dlsym, so no Apple (std::__ndk1) type or
// exception ever crosses into it. Never logs a token, an SPC, a license or any decrypted byte.
// Feasibility spike only (docs/applemusic.md); personal builds only.

#include <napi/native_api.h>

#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <pthread.h>
#include <string>
#include <vector>

namespace {

using FhExchange = int (*)(const char *, const unsigned char *, size_t, const char *, const char *, unsigned char **,
                           size_t *, char *, size_t);
using FhContext = int (*)(const char *, const char *, unsigned long long *, char *, size_t);
using FhError = int (*)();
using FhReset = int (*)(const char *, char *, size_t);
using FhDecryptor = int (*)(int, const unsigned char *, unsigned, int, char *, size_t);
using FhRelease = void (*)();
using FhFree = void (*)(void *);
using FhConfig = int (*)(const char *, int *, char *, size_t);
using FhDecrypt = int (*)(unsigned char *, unsigned, unsigned *, char *, size_t);

struct Bridge {
    bool loaded = false;
    std::string error;
    FhExchange exchange = nullptr;
    FhContext context = nullptr;
    FhError lastError = nullptr;
    FhReset reset = nullptr;
    FhDecryptor decryptor = nullptr;
    FhRelease release = nullptr;
    FhFree free = nullptr;
    FhConfig config = nullptr;
    FhDecrypt decrypt = nullptr;
};

Bridge g_bridge;
pthread_mutex_t g_bridgeLock = PTHREAD_MUTEX_INITIALIZER;

// Loads libam.so, libc++_ndk1.so, libappleMusicSDK.so, then libam_bridge.so from the app's native
// lib root (same order and flags as the Phase 0 probe). Idempotent; returns "" or the failure.
const Bridge &LoadBridge() {
    pthread_mutex_lock(&g_bridgeLock);
    if (!g_bridge.loaded && g_bridge.error.empty()) {
        const char *libs[] = {"libam.so", "libc++_ndk1.so", "libappleMusicSDK.so", "libam_bridge.so"};
        void *bridge = nullptr;
        for (const char *name : libs) {
            void *h = dlopen(name, RTLD_NOW | RTLD_LOCAL);
            if (!h) {
                const char *e = dlerror();
                g_bridge.error = std::string("dlopen ") + name + ": " + (e ? e : "?");
                break;
            }
            bridge = h;
        }
        if (g_bridge.error.empty()) {
            g_bridge.exchange = reinterpret_cast<FhExchange>(dlsym(bridge, "am_fh_exchange"));
            g_bridge.context = reinterpret_cast<FhContext>(dlsym(bridge, "am_fh_context"));
            g_bridge.lastError = reinterpret_cast<FhError>(dlsym(bridge, "am_fh_error"));
            g_bridge.reset = reinterpret_cast<FhReset>(dlsym(bridge, "am_fh_reset"));
            g_bridge.decryptor = reinterpret_cast<FhDecryptor>(dlsym(bridge, "am_fh_decryptor"));
            g_bridge.release = reinterpret_cast<FhRelease>(dlsym(bridge, "am_fh_release"));
            g_bridge.free = reinterpret_cast<FhFree>(dlsym(bridge, "am_fh_free"));
            g_bridge.config = reinterpret_cast<FhConfig>(dlsym(bridge, "am_fh_config"));
            g_bridge.decrypt = reinterpret_cast<FhDecrypt>(dlsym(bridge, "am_fh_decrypt"));
            if (!g_bridge.exchange || !g_bridge.context || !g_bridge.lastError || !g_bridge.reset ||
                !g_bridge.decryptor || !g_bridge.release || !g_bridge.free || !g_bridge.config || !g_bridge.decrypt) {
                g_bridge.error = "libam_bridge.so is missing an am_fh_* symbol";
            } else {
                g_bridge.loaded = true;
            }
        }
    }
    pthread_mutex_unlock(&g_bridgeLock);
    return g_bridge;
}

std::string StringArg(napi_env env, napi_value v) {
    size_t length = 0;
    if (napi_get_value_string_utf8(env, v, nullptr, 0, &length) != napi_ok) return {};
    std::string s(length + 1, '\0');
    napi_get_value_string_utf8(env, v, s.data(), s.size(), &length);
    s.resize(length);
    return s;
}

napi_value Str(napi_env env, const std::string &s) {
    napi_value r = nullptr;
    napi_create_string_utf8(env, s.c_str(), s.size(), &r);
    return r;
}

std::string Result(int rc, const char *msg) { return "rc=" + std::to_string(rc) + " " + (msg ? msg : ""); }

// fhLoad(): string — "ok" or why the Apple libraries / bridge did not load.
napi_value FhLoadJs(napi_env env, napi_callback_info) {
    const Bridge &b = LoadBridge();
    return Str(env, b.loaded ? "ok" : b.error);
}

// fhExchange(adamId, cert: ArrayBuffer, keyUri, keyFormatVersion): ArrayBuffer (the SPC) | string (error).
napi_value FhExchangeJs(napi_env env, napi_callback_info info) {
    size_t argc = 4;
    napi_value a[4] = {};
    napi_get_cb_info(env, info, &argc, a, nullptr, nullptr);
    const Bridge &b = LoadBridge();
    if (!b.loaded) return Str(env, b.error);
    if (argc < 4) return Str(env, "fhExchange needs 4 arguments");
    void *certData = nullptr;
    size_t certLen = 0;
    if (napi_get_arraybuffer_info(env, a[1], &certData, &certLen) != napi_ok || certLen == 0)
        return Str(env, "cert must be a non-empty ArrayBuffer");
    const std::string adamId = StringArg(env, a[0]), keyUri = StringArg(env, a[2]), kfv = StringArg(env, a[3]);
    std::vector<unsigned char> cert(static_cast<unsigned char *>(certData), static_cast<unsigned char *>(certData) + certLen);
    unsigned char *spc = nullptr;
    size_t spcLen = 0;
    char msg[256] = {};
    int rc = b.exchange(adamId.c_str(), cert.data(), cert.size(), keyUri.c_str(), kfv.c_str(), &spc, &spcLen, msg, sizeof msg);
    if (rc != 0 || !spc) {
        if (spc) b.free(spc);
        return Str(env, Result(rc, msg) + " error()=" + std::to_string(b.lastError()));
    }
    void *out = nullptr;
    napi_value buffer = nullptr;
    napi_create_arraybuffer(env, spcLen, &out, &buffer);
    std::memcpy(out, spc, spcLen);
    b.free(spc);
    return buffer;
}

// fhContext(adamId, license): string — "rc=0 ok" when Apple accepted the CKC.
napi_value FhContextJs(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value a[2] = {};
    napi_get_cb_info(env, info, &argc, a, nullptr, nullptr);
    const Bridge &b = LoadBridge();
    if (!b.loaded) return Str(env, b.error);
    if (argc < 2) return Str(env, "fhContext needs 2 arguments");
    const std::string adamId = StringArg(env, a[0]), license = StringArg(env, a[1]);
    unsigned long long ctx = 0;
    char msg[256] = {};
    int rc = b.context(adamId.c_str(), license.c_str(), &ctx, msg, sizeof msg);
    // The handle value itself is an Apple pointer: report only whether it is set.
    return Str(env, Result(rc, msg) + (ctx ? " ctx=set" : " ctx=0") + " error()=" + std::to_string(b.lastError()));
}

// fhDecryptor(type, key: string, track): string — Pastis decryptor from the license bytes.
napi_value FhDecryptorJs(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value a[3] = {};
    napi_get_cb_info(env, info, &argc, a, nullptr, nullptr);
    const Bridge &b = LoadBridge();
    if (!b.loaded) return Str(env, b.error);
    if (argc < 3) return Str(env, "fhDecryptor needs 3 arguments");
    int type = 0, track = 0;
    napi_get_value_int32(env, a[0], &type);
    napi_get_value_int32(env, a[2], &track);
    const std::string key = StringArg(env, a[1]);
    char msg[256] = {};
    int rc = b.decryptor(type, reinterpret_cast<const unsigned char *>(key.data()), static_cast<unsigned>(key.size()), track,
                         msg, sizeof msg);
    return Str(env, Result(rc, msg));
}

// fhConfig(deviceId): string — FootHillConfig::config; "rc=0 ok result=<Apple's int>".
napi_value FhConfigJs(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value a[1] = {};
    napi_get_cb_info(env, info, &argc, a, nullptr, nullptr);
    const Bridge &b = LoadBridge();
    if (!b.loaded) return Str(env, b.error);
    if (argc < 1) return Str(env, "fhConfig needs 1 argument");
    const std::string id = StringArg(env, a[0]);
    int result = 0;
    char msg[256] = {};
    int rc = b.config(id.c_str(), &result, msg, sizeof msg);
    return Str(env, Result(rc, msg) + " result=" + std::to_string(result));
}

// fhReset(adamId): string; fhRelease(): void.
napi_value FhResetJs(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value a[1] = {};
    napi_get_cb_info(env, info, &argc, a, nullptr, nullptr);
    const Bridge &b = LoadBridge();
    if (!b.loaded) return Str(env, b.error);
    const std::string key = argc >= 1 ? StringArg(env, a[0]) : std::string();
    char msg[256] = {};
    int rc = b.reset(key.c_str(), msg, sizeof msg);
    return Str(env, Result(rc, msg));
}

napi_value FhReleaseJs(napi_env env, napi_callback_info) {
    const Bridge &b = LoadBridge();
    if (b.loaded) b.release();
    return nullptr;
}

} // namespace

// For napi_p2.cpp: decrypts one sample in place through the bridge (Apple's Pastis decryptor made
// by fhDecryptor). Returns the bridge's rc; *clearLen as Apple reports it; *error on failure.
int FhDecryptSample(unsigned char *data, unsigned size, unsigned *clearLen, std::string *error) {
    const Bridge &b = LoadBridge();
    if (!b.loaded) {
        if (error) *error = b.error;
        return -1;
    }
    char msg[256] = {};
    int rc = b.decrypt(data, size, clearLen, msg, sizeof msg);
    if (rc != 0 && error) *error = Result(rc, msg);
    return rc;
}

// Called from napi_probe.cpp's Init.
void RegisterFootHill(napi_env env, napi_value exports) {
    napi_property_descriptor desc[] = {
        {"fhLoad", nullptr, FhLoadJs, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"fhConfig", nullptr, FhConfigJs, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"fhExchange", nullptr, FhExchangeJs, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"fhContext", nullptr, FhContextJs, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"fhDecryptor", nullptr, FhDecryptorJs, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"fhReset", nullptr, FhResetJs, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"fhRelease", nullptr, FhReleaseJs, nullptr, nullptr, nullptr, napi_default, nullptr},
    };
    napi_define_properties(env, exports, sizeof desc / sizeof desc[0], desc);
}
