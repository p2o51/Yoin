#include "CYoinSing.h"
#include <stdatomic.h>

void yoin_flags_store_release(uint8_t *flags, int64_t index, uint8_t value) {
    atomic_store_explicit((_Atomic uint8_t *)&flags[index], value, memory_order_release);
}

uint8_t yoin_flags_load_acquire(const uint8_t *flags, int64_t index) {
    return atomic_load_explicit((_Atomic uint8_t *)&flags[index], memory_order_acquire);
}

void yoin_i32_store_release(int32_t *p, int32_t value) {
    atomic_store_explicit((_Atomic int32_t *)p, value, memory_order_release);
}

int32_t yoin_i32_load_acquire(const int32_t *p) {
    return atomic_load_explicit((_Atomic int32_t *)p, memory_order_acquire);
}

int32_t yoin_i32_fetch_add(int32_t *p, int32_t delta) {
    return atomic_fetch_add_explicit((_Atomic int32_t *)p, delta, memory_order_acq_rel);
}

void yoin_i64_store_release(int64_t *p, int64_t value) {
    atomic_store_explicit((_Atomic int64_t *)p, value, memory_order_release);
}

int64_t yoin_i64_load_acquire(const int64_t *p) {
    return atomic_load_explicit((_Atomic int64_t *)p, memory_order_acquire);
}

int32_t yoin_i32_exchange(int32_t *p, int32_t value) {
    return atomic_exchange_explicit((_Atomic int32_t *)p, value, memory_order_acq_rel);
}
