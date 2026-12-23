#include "suite_separator.h"

#include <dlfcn.h>
#include <ohaudiosuite/native_audio_suite_engine.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <mutex>

#include "log.h"

namespace yoin::sing {

namespace {

struct Suite {
#define FN(name) decltype(&OH_AudioSuite##name) name = nullptr
    FN(Engine_Create);
    FN(Engine_Destroy);
    FN(Engine_CreatePipeline);
    FN(Engine_DestroyPipeline);
    FN(Engine_StartPipeline);
    FN(Engine_StopPipeline);
    FN(Engine_MultiRenderFrame);
    FN(Engine_CreateNode);
    FN(Engine_DestroyNode);
    FN(Engine_ConnectNodes);
    FN(Engine_IsNodeTypeSupported);
    FN(NodeBuilder_Create);
    FN(NodeBuilder_Destroy);
    FN(NodeBuilder_SetNodeType);
    FN(NodeBuilder_SetFormat);
    FN(NodeBuilder_SetRequestDataCallback);
#undef FN
    bool loaded = false;

    Suite() {
        void *const library = dlopen("libohaudiosuite.so", RTLD_NOW);
        if (library == nullptr) return;
        loaded = true;
#define FN(name)                                                                \
    name = reinterpret_cast<decltype(name)>(dlsym(library, "OH_AudioSuite" #name)); \
    loaded = loaded && name != nullptr
        FN(Engine_Create);
        FN(Engine_Destroy);
        FN(Engine_CreatePipeline);
        FN(Engine_DestroyPipeline);
        FN(Engine_StartPipeline);
        FN(Engine_StopPipeline);
        FN(Engine_MultiRenderFrame);
        FN(Engine_CreateNode);
        FN(Engine_DestroyNode);
        FN(Engine_ConnectNodes);
        FN(Engine_IsNodeTypeSupported);
        FN(NodeBuilder_Create);
        FN(NodeBuilder_Destroy);
        FN(NodeBuilder_SetNodeType);
        FN(NodeBuilder_SetFormat);
        FN(NodeBuilder_SetRequestDataCallback);
#undef FN
    }
};

const Suite &TheSuite() {
    static const Suite suite;
    return suite;
}

// The loudest sample the separation gets to see.
constexpr float kLoudest = 8.0f;

// One engine for the process, while somebody has a pipeline in it.
std::mutex g_engineMutex;
OH_AudioSuiteEngine *g_engine = nullptr;
int g_engineUsers = 0;

OH_AudioSuiteEngine *AcquireEngine() {
    const std::lock_guard<std::mutex> lock(g_engineMutex);
    if (g_engine == nullptr) {
        const OH_AudioSuite_Result r = TheSuite().Engine_Create(&g_engine);
        if (r != AUDIOSUITE_SUCCESS || g_engine == nullptr) {
            SING_LOGW("no separation engine: %{public}d", r);
            g_engine = nullptr;
            return nullptr;
        }
    }
    g_engineUsers++;
    return g_engine;
}

void ReleaseEngine() {
    const std::lock_guard<std::mutex> lock(g_engineMutex);
    if (--g_engineUsers > 0) return;
    TheSuite().Engine_Destroy(g_engine);
    g_engine = nullptr;
}

} // namespace

bool SuiteSeparator::IsSupported() {
    if (!TheSuite().loaded) return false;
    bool supported = false;
    const OH_AudioSuite_Result r = TheSuite().Engine_IsNodeTypeSupported(
        EFFECT_MULTII_OUTPUT_NODE_TYPE_AUDIO_SEPARATION, &supported);
    return r == AUDIOSUITE_SUCCESS && supported;
}

int32_t SuiteSeparator::Request(OH_AudioNode *, void *user, void *into, int32_t size, bool *finished) {
    auto *self = static_cast<SuiteSeparator *>(user);
    const int32_t n = std::min(size, self->inputBytes_);
    if (n < size) self->odd_ = true;
    const int samples = n / static_cast<int32_t>(sizeof(float));
    // One absurd value and the separation gives nothing but NaN from then on, whatever comes after it.
    for (int i = 0; i < samples; i++) {
        const float x = self->input_[i];
        static_cast<float *>(into)[i] = x >= -kLoudest && x <= kLoudest ? x : 0.0f;
    }
    if (n > 0) {
        self->input_ += samples;
        self->inputBytes_ -= n;
    }
    *finished = false;
    return n;
}

bool SuiteSeparator::Open() {
    const Suite &s = TheSuite();
    if (!s.loaded) return false;
    engine_ = AcquireEngine();
    if (engine_ == nullptr) return false;
    const char *what = "pipeline";
    OH_AudioSuite_Result r = s.Engine_CreatePipeline(engine_, &pipeline_, AUDIOSUITE_PIPELINE_EDIT_MODE);
    if (r != AUDIOSUITE_SUCCESS) pipeline_ = nullptr;

    OH_AudioFormat stereo{};
    stereo.samplingRate = static_cast<OH_Audio_SampleRate>(kRate);
    stereo.channelLayout = CH_LAYOUT_STEREO;
    stereo.channelCount = 2;
    stereo.encodingType = AUDIO_ENCODING_TYPE_RAW;
    stereo.sampleFormat = AUDIO_SAMPLE_F32LE;
    constexpr OH_AudioNode_Type kTypes[3] = {
        INPUT_NODE_TYPE_DEFAULT, EFFECT_MULTII_OUTPUT_NODE_TYPE_AUDIO_SEPARATION, OUTPUT_NODE_TYPE_DEFAULT};
    for (int i = 0; i < 3 && r == AUDIOSUITE_SUCCESS; i++) {
        what = "node";
        OH_AudioNodeBuilder *builder = nullptr;
        r = s.NodeBuilder_Create(&builder);
        if (r != AUDIOSUITE_SUCCESS) break;
        r = s.NodeBuilder_SetNodeType(builder, kTypes[i]);
        if (r == AUDIOSUITE_SUCCESS && i != 1) r = s.NodeBuilder_SetFormat(builder, stereo);
        if (r == AUDIOSUITE_SUCCESS && i == 0) r = s.NodeBuilder_SetRequestDataCallback(builder, Request, this);
        if (r == AUDIOSUITE_SUCCESS) r = s.Engine_CreateNode(pipeline_, builder, &nodes_[i]);
        s.NodeBuilder_Destroy(builder);
    }
    for (int i = 0; i < 2 && r == AUDIOSUITE_SUCCESS; i++) {
        what = "connection";
        r = s.Engine_ConnectNodes(nodes_[i], nodes_[i + 1]);
    }
    if (r == AUDIOSUITE_SUCCESS) {
        what = "start";
        r = s.Engine_StartPipeline(pipeline_);
    }
    if (r == AUDIOSUITE_SUCCESS) return true;
    SING_LOGW("no vocal separation: %{public}s, %{public}d", what, r);
    Close();
    return false;
}

void SuiteSeparator::Close() {
    const Suite &s = TheSuite();
    if (pipeline_ != nullptr) {
        s.Engine_StopPipeline(pipeline_);
        for (int i = 2; i >= 0; i--) {
            if (nodes_[i] != nullptr) s.Engine_DestroyNode(nodes_[i]);
            nodes_[i] = nullptr;
        }
        s.Engine_DestroyPipeline(pipeline_);
        pipeline_ = nullptr;
    }
    if (engine_ != nullptr) ReleaseEngine();
    engine_ = nullptr;
}

// A pipeline that runs keeps running: what is left in it of the run before comes out ahead of the new one's first
// vocals, in the time nobody listens to it (kWarmUp).
bool SuiteSeparator::Start() { return pipeline_ != nullptr || Open(); }

bool SuiteSeparator::Process(const float *song, float *vocals) {
    if (pipeline_ == nullptr) return false;
    constexpr int32_t kBytes = kStep * 2 * static_cast<int32_t>(sizeof(float));
    input_ = song;
    inputBytes_ = kBytes;
    odd_ = false;
    void *arrays[2] = {vocals, rest_};
    OH_AudioDataArray data{arrays, 2, kBytes};
    int32_t got = 0;
    bool finished = false;
    const OH_AudioSuite_Result r = TheSuite().Engine_MultiRenderFrame(pipeline_, &data, &got, &finished);
    // One step in, one step out: anything else and the vocals no longer line up with the song.
    bool sound = true;
    for (int i = 0; i < kStep * 2; i++) sound = sound && std::isfinite(vocals[i]);
    if (r == AUDIOSUITE_SUCCESS && got == kBytes && inputBytes_ == 0 && !odd_ && !finished && sound) return true;
    SING_LOGW("separation failed: %{public}d, %{public}d of %{public}d bytes, %{public}d left", r, got, kBytes,
        inputBytes_);
    Close();
    return false;
}

} // namespace yoin::sing
