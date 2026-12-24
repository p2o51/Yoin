// The system's vocal separation (AudioSuite, HarmonyOS 6 with an NPU), a step at a time. The library is looked up at run
// time: where it isn't, or says it can't, there is no Sing.
#pragma once

#include "pump.h"

struct OH_AudioSuiteEngineStruct;
struct OH_AudioSuitePipelineStruct;
struct OH_AudioNodeStruct;

namespace yoin::sing {

class SuiteSeparator : public Separator {
public:
    // Asks the system; takes a moment the first time.
    static bool IsSupported();

    SuiteSeparator() = default;
    ~SuiteSeparator() override { Close(); }
    SuiteSeparator(const SuiteSeparator &) = delete;
    SuiteSeparator &operator=(const SuiteSeparator &) = delete;

    bool Start() override;
    bool Process(const float *song, float *vocals) override;

private:
    static int32_t Request(OH_AudioNodeStruct *node, void *user, void *into, int32_t size, bool *finished);

    bool Open();
    void Close();

    OH_AudioSuiteEngineStruct *engine_ = nullptr;
    OH_AudioSuitePipelineStruct *pipeline_ = nullptr;
    OH_AudioNodeStruct *nodes_[3] = {};
    // What the pipeline may take in the step under way.
    const float *input_ = nullptr;
    int inputBytes_ = 0;
    bool odd_ = false;
    float rest_[kStep * 2];
};

} // namespace yoin::sing
