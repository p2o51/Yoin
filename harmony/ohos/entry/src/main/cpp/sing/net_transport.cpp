#include "net_transport.h"

#include <dlfcn.h>
#include <network/netstack/net_http.h>
#include <strings.h>

#include <array>
#include <cstring>
#include <utility>

#include "log.h"

namespace yoin::sing {

namespace {

constexpr int kSlots = 32;
constexpr uint32_t kConnectTimeoutMs = 15000;
// For a whole song on a slow line; a request that goes quiet is given up by HttpSource.
constexpr uint32_t kReadTimeoutMs = 60 * 60 * 1000;

struct Http {
#define FN(name) decltype(&OH_Http_##name) name = nullptr
    FN(CreateHeaders);
    FN(DestroyHeaders);
    FN(SetHeaderValue);
    FN(GetHeaderEntries);
    FN(DestroyHeaderEntries);
    FN(CreateRequest);
    FN(Request);
    FN(Destroy);
#undef FN
    bool loaded = false;

    Http() {
        void *const library = dlopen("libnet_http.so", RTLD_NOW);
        if (library == nullptr) return;
        loaded = true;
#define FN(name)                                                             \
    name = reinterpret_cast<decltype(name)>(dlsym(library, "OH_Http_" #name)); \
    loaded = loaded && name != nullptr
        FN(CreateHeaders);
        FN(DestroyHeaders);
        FN(SetHeaderValue);
        FN(GetHeaderEntries);
        FN(DestroyHeaderEntries);
        FN(CreateRequest);
        FN(Request);
        FN(Destroy);
#undef FN
    }
};

const Http &TheHttp() {
    static const Http http;
    return http;
}

// The library's callbacks carry nothing to tell the requests apart, so each request gets callbacks of its own from a
// fixed set, given back with its last one.
struct Slot {
    std::mutex m;
    std::shared_ptr<HttpAnswer> answer;
    Http_Request *request = nullptr;
    // Which use of the slot this is, so a late Cancel can't hit the next one.
    int turn = 0;
    bool used = false;
    bool headed = false;
};
std::array<Slot, kSlots> g_slots;

std::shared_ptr<HttpAnswer> AnswerOf(int slot) {
    const std::lock_guard<std::mutex> lock(g_slots[slot].m);
    return g_slots[slot].answer;
}

void Head(int slot, Http_Headers *headers) {
    const std::shared_ptr<HttpAnswer> answer = AnswerOf(slot);
    if (answer == nullptr || headers == nullptr) return;
    {
        const std::lock_guard<std::mutex> lock(g_slots[slot].m);
        if (std::exchange(g_slots[slot].headed, true)) return;
    }
    std::string range;
    int64_t length = -1;
    Http_HeaderEntry *entries = TheHttp().GetHeaderEntries(headers);
    for (const Http_HeaderEntry *e = entries; e != nullptr; e = e->next) {
        if (e->key == nullptr || e->value == nullptr || e->value->value == nullptr) continue;
        if (strcasecmp(e->key, "content-range") == 0) range = e->value->value;
        if (strcasecmp(e->key, "content-length") == 0) length = strtoll(e->value->value, nullptr, 10);
    }
    if (entries != nullptr) TheHttp().DestroyHeaderEntries(&entries);
    answer->OnHead(range, length);
}

void End(int slot, int status, int error) {
    Slot &s = g_slots[slot];
    std::unique_lock<std::mutex> lock(s.m);
    const std::shared_ptr<HttpAnswer> answer = std::exchange(s.answer, nullptr);
    Http_Request *request = std::exchange(s.request, nullptr);
    s.used = false;
    lock.unlock();
    if (answer != nullptr) answer->OnEnd(status, error);
    if (request != nullptr) TheHttp().Destroy(&request);
}

template <int N>
struct Callbacks {
    static void OnHeaders(Http_Headers *headers) { Head(N, headers); }
    static void OnData(const char *data, size_t length) {
        const std::shared_ptr<HttpAnswer> answer = AnswerOf(N);
        if (answer != nullptr) answer->OnData(data, length);
    }
    static void OnVoid() {}
    static void OnProgress(uint64_t, uint64_t) {}
    static void OnCanceled() { SING_LOGW("slot %{public}d cancelled", N); }
    static void OnResponse(Http_Response *response, uint32_t error) {
        const int status = response != nullptr ? static_cast<int>(response->responseCode) : 0;
        if (response != nullptr && response->destroyResponse != nullptr) response->destroyResponse(&response);
        End(N, status, static_cast<int>(error));
    }
};

struct SlotCallbacks {
    Http_ResponseCallback response;
    Http_EventsHandler events;
};
template <int... N>
constexpr std::array<SlotCallbacks, sizeof...(N)> MakeCallbacks(std::integer_sequence<int, N...>) {
    return {{{&Callbacks<N>::OnResponse,
        {&Callbacks<N>::OnData, &Callbacks<N>::OnProgress, &Callbacks<N>::OnProgress, &Callbacks<N>::OnHeaders,
            &Callbacks<N>::OnVoid, &Callbacks<N>::OnCanceled}}...}};
}
constexpr std::array<SlotCallbacks, kSlots> kCallbacks = MakeCallbacks(std::make_integer_sequence<int, kSlots>());

class NetTransport : public HttpTransport {
public:
    int Get(const std::string &url, const HttpHeaders &headers, int64_t from,
        std::shared_ptr<HttpAnswer> answer) override {
        const Http &http = TheHttp();
        for (int i = 0; i < kSlots; i++) {
            Slot &s = g_slots[i];
            int turn = 0;
            {
                const std::lock_guard<std::mutex> lock(s.m);
                if (s.used) continue;
                s.used = true;
                turn = ++s.turn & 0xFFFFFF;
                s.headed = false;
                s.answer = answer;
            }
            Http_Request *request = http.CreateRequest(url.c_str());
            Http_Headers *sent = http.CreateHeaders();
            Http_RequestOptions options{};
            options.method = NET_HTTP_METHOD_GET;
            options.headers = sent;
            options.readTimeout = kReadTimeoutMs;
            options.connectTimeout = kConnectTimeoutMs;
            if (request != nullptr && sent != nullptr) {
                for (const auto &[name, value] : headers) http.SetHeaderValue(sent, name.c_str(), value.c_str());
                http.SetHeaderValue(sent, "Range", ("bytes=" + std::to_string(from) + "-").c_str());
                http.SetHeaderValue(sent, "Accept-Encoding", "identity");
                request->options = &options;
                const int r = http.Request(request, kCallbacks[i].response, kCallbacks[i].events);
                // The library took what it needs of the options.
                request->options = nullptr;
                if (r == 0) {
                    const std::lock_guard<std::mutex> lock(s.m);
                    // Unless it is over already.
                    if (s.answer == answer) {
                        s.request = request;
                        request = nullptr;
                    }
                    if (request != nullptr) http.Destroy(&request);
                    http.DestroyHeaders(&sent);
                    return turn * kSlots + i;
                }
                SING_LOGW("request refused: %{public}d", r);
            }
            if (request != nullptr) http.Destroy(&request);
            if (sent != nullptr) http.DestroyHeaders(&sent);
            const std::lock_guard<std::mutex> lock(s.m);
            s.answer = nullptr;
            s.used = false;
            return -1;
        }
        SING_LOGW("too many requests at once");
        return -1;
    }

    void Cancel(int request) override {
        Slot &s = g_slots[static_cast<size_t>(request % kSlots)];
        std::unique_lock<std::mutex> lock(s.m);
        if ((s.turn & 0xFFFFFF) != request / kSlots) return;
        s.answer = nullptr;
        Http_Request *made = std::exchange(s.request, nullptr);
        lock.unlock();
        if (made != nullptr) TheHttp().Destroy(&made);
    }
};

} // namespace

HttpTransport *TheTransport() {
    static NetTransport transport;
    return TheHttp().loaded ? &transport : nullptr;
}

} // namespace yoin::sing
