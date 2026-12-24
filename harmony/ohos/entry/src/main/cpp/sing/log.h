#pragma once

#include <hilog/log.h>

#define SING_LOGW(...) OH_LOG_Print(LOG_APP, LOG_WARN, 0x590b, "YoinSing", __VA_ARGS__)
#define SING_LOGI(...) OH_LOG_Print(LOG_APP, LOG_INFO, 0x590b, "YoinSing", __VA_ARGS__)
