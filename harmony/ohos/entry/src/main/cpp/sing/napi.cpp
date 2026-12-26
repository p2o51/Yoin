// Sing's native module: see types/libyoinsing/index.d.ts.
#include <napi/native_api.h>
#include <unistd.h>

#include <algorithm>
#include <cmath>
#include <memory>
#include <string>
#include <thread>

#include "player.h"
#include "suite_separator.h"

namespace yoin::sing {

namespace {

// What JavaScript holds.
struct Handle {
    std::unique_ptr<Player> player;
    napi_threadsafe_function events = nullptr;
};

struct Event {
    PlayerEvent event;
    int64_t a;
    int64_t b;
    std::string text;
};

napi_value Undefined(napi_env env) {
    napi_value v = nullptr;
    napi_get_undefined(env, &v);
    return v;
}

std::string StringOf(napi_env env, napi_value value) {
    size_t length = 0;
    if (napi_get_value_string_utf8(env, value, nullptr, 0, &length) != napi_ok) return "";
    std::string out(length + 1, 0);
    napi_get_value_string_utf8(env, value, out.data(), out.size(), &length);
    out.resize(length);
    return out;
}

double NumberOf(napi_env env, napi_value value, double missing) {
    double v = missing;
    napi_get_value_double(env, value, &v);
    return std::isfinite(v) ? v : missing;
}

// A gain, 0 to 1; 1 without.
float UnitOf(napi_env env, napi_value value) {
    return static_cast<float>(std::clamp(NumberOf(env, value, 1), 0.0, 1.0));
}

napi_value Field(napi_env env, napi_value object, const char *name) {
    napi_value v = nullptr;
    napi_get_named_property(env, object, name, &v);
    return v;
}

// Three arguments; what is missing is undefined.
struct Args {
    napi_value at[3] = {};
    Args(napi_env env, napi_callback_info info) {
        size_t count = 3;
        napi_get_cb_info(env, info, &count, at, nullptr, nullptr);
    }
};

Handle *HandleOf(napi_env env, napi_value value) {
    void *p = nullptr;
    napi_get_value_external(env, value, &p);
    return static_cast<Handle *>(p);
}
Player *PlayerOf(napi_env env, napi_value value) {
    Handle *handle = HandleOf(env, value);
    return handle != nullptr ? handle->player.get() : nullptr;
}

void CallEvent(napi_env env, napi_value callback, void *, void *data) {
    const std::unique_ptr<Event> event(static_cast<Event *>(data));
    if (env == nullptr || callback == nullptr) return;
    napi_handle_scope scope = nullptr;
    napi_open_handle_scope(env, &scope);
    napi_value args[4];
    napi_create_int32(env, static_cast<int>(event->event), &args[0]);
    napi_create_int64(env, event->a, &args[1]);
    napi_create_int64(env, event->b, &args[2]);
    napi_create_string_utf8(env, event->text.c_str(), event->text.size(), &args[3]);
    napi_call_function(env, Undefined(env), callback, 4, args, nullptr);
    // An error thrown by the listener is its own.
    napi_value thrown = nullptr;
    bool pending = false;
    if (napi_is_exception_pending(env, &pending) == napi_ok && pending) napi_get_and_clear_last_exception(env, &thrown);
    napi_close_handle_scope(env, scope);
}

// Work off the UI thread, answered with a promise.
struct Task {
    napi_async_work work = nullptr;
    napi_deferred deferred = nullptr;
    std::unique_ptr<Player> closing;
    napi_threadsafe_function events = nullptr;
    bool answer = false;
};

napi_value Start(napi_env env, std::unique_ptr<Task> task, napi_async_execute_callback execute,
    napi_async_complete_callback complete) {
    napi_value promise = nullptr;
    napi_value name = nullptr;
    napi_create_promise(env, &task->deferred, &promise);
    napi_create_string_utf8(env, "yoinsing", NAPI_AUTO_LENGTH, &name);
    Task *const t = task.release();
    napi_create_async_work(env, nullptr, name, execute, complete, t, &t->work);
    napi_queue_async_work(env, t->work);
    return promise;
}

napi_value IsSupported(napi_env env, napi_callback_info) {
    return Start(
        env, std::make_unique<Task>(),
        [](napi_env, void *data) { static_cast<Task *>(data)->answer = SuiteSeparator::IsSupported(); },
        [](napi_env e, napi_status, void *data) {
            const std::unique_ptr<Task> t(static_cast<Task *>(data));
            napi_value answer = nullptr;
            napi_get_boolean(e, t->answer, &answer);
            napi_resolve_deferred(e, t->deferred, answer);
            napi_delete_async_work(e, t->work);
        });
}

// Closed by nobody: the player still goes, off this thread.
void Finalize(napi_env, void *data, void *) {
    const std::unique_ptr<Handle> handle(static_cast<Handle *>(data));
    if (handle->player == nullptr) return;
    std::thread([player = std::move(handle->player), events = handle->events]() mutable {
        player.reset();
        napi_release_threadsafe_function(events, napi_tsfn_abort);
    }).detach();
}

napi_value Open(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    PlayerSource source;
    if (const int fd = static_cast<int>(NumberOf(env, Field(env, args.at[0], "fd"), -1)); fd >= 0) source.fd = dup(fd);
    source.url = StringOf(env, Field(env, args.at[0], "url"));
    source.cacheDir = StringOf(env, Field(env, args.at[0], "cacheDir"));
    source.startMs = static_cast<int64_t>(NumberOf(env, Field(env, args.at[0], "startMs"), 0));
    source.originMs = static_cast<int64_t>(NumberOf(env, Field(env, args.at[0], "originMs"), 0));
    source.vocalGain = UnitOf(env, Field(env, args.at[0], "vocalGain"));
    napi_get_value_bool(env, Field(env, args.at[0], "held"), &source.held);
    const napi_value headers = Field(env, args.at[0], "headers");
    napi_valuetype type = napi_undefined;
    napi_typeof(env, headers, &type);
    if (type == napi_object) {
        napi_value names = nullptr;
        uint32_t count = 0;
        napi_get_property_names(env, headers, &names);
        napi_get_array_length(env, names, &count);
        for (uint32_t i = 0; i < count; i++) {
            napi_value name = nullptr;
            napi_value value = nullptr;
            napi_get_element(env, names, i, &name);
            napi_get_property(env, headers, name, &value);
            source.headers.emplace_back(StringOf(env, name), StringOf(env, value));
        }
    }

    auto handle = std::make_unique<Handle>();
    napi_value name = nullptr;
    napi_create_string_utf8(env, "yoinsing", NAPI_AUTO_LENGTH, &name);
    if (napi_create_threadsafe_function(env, args.at[1], nullptr, name, 0, 1, nullptr, nullptr, nullptr, CallEvent,
            &handle->events) != napi_ok) {
        napi_throw_error(env, nullptr, "no event function");
        return nullptr;
    }
    const napi_threadsafe_function events = handle->events;
    handle->player = std::make_unique<Player>(std::move(source),
        [events](PlayerEvent event, int64_t a, int64_t b, const std::string &text) {
            auto *data = new Event{event, a, b, text};
            if (napi_call_threadsafe_function(events, data, napi_tsfn_nonblocking) != napi_ok) delete data;
        });
    napi_value out = nullptr;
    napi_create_external(env, handle.release(), Finalize, nullptr, &out);
    return out;
}

napi_value Play(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) p->Play();
    return Undefined(env);
}

napi_value Pause(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) p->Pause();
    return Undefined(env);
}

napi_value Seek(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) {
        const auto ms = static_cast<int64_t>(NumberOf(env, args.at[1], 0));
        p->Seek(ms, static_cast<int64_t>(NumberOf(env, args.at[2], static_cast<double>(ms))));
    }
    return Undefined(env);
}

napi_value SetVolume(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) p->SetVolume(UnitOf(env, args.at[1]));
    return Undefined(env);
}

napi_value CutIn(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) {
        p->SetLevel(UnitOf(env, args.at[1]), LiveMixCore::kCutInGlideMs, RampCurve::kEaseOutCubic, true);
    }
    return Undefined(env);
}

napi_value CutOut(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) {
        p->SetLevel(1.0f, LiveMixCore::kCutOutGlideMs, RampCurve::kEaseInOut, false);
    }
    return Undefined(env);
}

napi_value SetVocalGain(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) {
        p->SetLevel(UnitOf(env, args.at[1]), LiveMixCore::kSliderRampMs, RampCurve::kLinear, false);
    }
    return Undefined(env);
}

napi_value Join(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) {
        p->Join(NumberOf(env, args.at[1], NAN), static_cast<int>(NumberOf(env, args.at[2], 0)));
    }
    return Undefined(env);
}

napi_value LetGo(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) p->LetGo();
    return Undefined(env);
}

napi_value Fade(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) {
        p->Fade(UnitOf(env, args.at[1]), static_cast<int>(NumberOf(env, args.at[2], 0)));
    }
    return Undefined(env);
}

napi_value Shift(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) p->Shift(NumberOf(env, args.at[1], 0));
    return Undefined(env);
}

napi_value Slide(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) p->Slide(NumberOf(env, args.at[1], 0));
    return Undefined(env);
}

napi_value Settled(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    Player *const p = PlayerOf(env, args.at[0]);
    napi_value out = nullptr;
    napi_get_boolean(env, p == nullptr || p->Settled(), &out);
    return out;
}

napi_value AskSkew(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    if (Player *p = PlayerOf(env, args.at[0])) p->AskSkew(static_cast<int64_t>(NumberOf(env, args.at[1], 0)));
    return Undefined(env);
}

napi_value Measure(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    bool on = false;
    napi_get_value_bool(env, args.at[1], &on);
    if (Player *p = PlayerOf(env, args.at[0])) p->Measure(on);
    return Undefined(env);
}

napi_value Line(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    Player *const p = PlayerOf(env, args.at[0]);
    napi_value out = nullptr;
    napi_create_double(env, p != nullptr ? p->LineMs() : NAN, &out);
    return out;
}

napi_value Position(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    Player *const p = PlayerOf(env, args.at[0]);
    napi_value out = nullptr;
    napi_create_int64(env, p != nullptr ? p->PositionMs() : 0, &out);
    return out;
}

napi_value Duration(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    Player *const p = PlayerOf(env, args.at[0]);
    napi_value out = nullptr;
    napi_create_int64(env, p != nullptr ? p->DurationMs() : 0, &out);
    return out;
}

napi_value Close(napi_env env, napi_callback_info info) {
    const Args args(env, info);
    auto task = std::make_unique<Task>();
    if (Handle *handle = HandleOf(env, args.at[0]); handle != nullptr && handle->player != nullptr) {
        task->closing = std::move(handle->player);
        task->events = handle->events;
    }
    return Start(
        env, std::move(task), [](napi_env, void *data) { static_cast<Task *>(data)->closing.reset(); },
        [](napi_env e, napi_status, void *data) {
            const std::unique_ptr<Task> t(static_cast<Task *>(data));
            if (t->events != nullptr) napi_release_threadsafe_function(t->events, napi_tsfn_abort);
            napi_resolve_deferred(e, t->deferred, Undefined(e));
            napi_delete_async_work(e, t->work);
        });
}

napi_value Init(napi_env env, napi_value exports) {
    const napi_property_descriptor functions[] = {
#define FN(name, function) {name, nullptr, function, nullptr, nullptr, nullptr, napi_default, nullptr}
        FN("isSupported", IsSupported),
        FN("open", Open),
        FN("play", Play),
        FN("pause", Pause),
        FN("seek", Seek),
        FN("setVolume", SetVolume),
        FN("cutIn", CutIn),
        FN("cutOut", CutOut),
        FN("setVocalGain", SetVocalGain),
        FN("join", Join),
        FN("letGo", LetGo),
        FN("fade", Fade),
        FN("shift", Shift),
        FN("slide", Slide),
        FN("settled", Settled),
        FN("askSkew", AskSkew),
        FN("measure", Measure),
        FN("line", Line),
        FN("position", Position),
        FN("duration", Duration),
        FN("close", Close),
#undef FN
    };
    napi_define_properties(env, exports, sizeof(functions) / sizeof(functions[0]), functions);
    return exports;
}

napi_module g_module = {
    .nm_version = 1,
    .nm_flags = 0,
    .nm_filename = nullptr,
    .nm_register_func = Init,
    .nm_modname = "yoinsing",
    .nm_priv = nullptr,
    .reserved = {nullptr},
};

} // namespace

} // namespace yoin::sing

extern "C" __attribute__((constructor)) void RegisterYoinSing() { napi_module_register(&yoin::sing::g_module); }
