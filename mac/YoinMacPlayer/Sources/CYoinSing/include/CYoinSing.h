// Atomics for Sing's audio thread (SingVocalStore, SingLiveTap): C11 <stdatomic.h> behind plain functions, since
// the package targets macOS 14 and Swift's Synchronization module needs macOS 15. Release stores pair with acquire
// loads, as Android's AtomicIntegerArray does for SingVocalTrack's ready flags.
#ifndef CYOINSING_H
#define CYOINSING_H

#include <stdint.h>

/// A byte array of flags, stored with release and read with acquire.
void yoin_flags_store_release(uint8_t *flags, int64_t index, uint8_t value);
uint8_t yoin_flags_load_acquire(const uint8_t *flags, int64_t index);

/// A 32-bit counter / value shared between threads.
void yoin_i32_store_release(int32_t *p, int32_t value);
int32_t yoin_i32_load_acquire(const int32_t *p);
int32_t yoin_i32_fetch_add(int32_t *p, int32_t delta);
int32_t yoin_i32_exchange(int32_t *p, int32_t value);

/// A 64-bit value shared between threads.
void yoin_i64_store_release(int64_t *p, int64_t value);
int64_t yoin_i64_load_acquire(const int64_t *p);

#endif
