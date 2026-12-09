#define _POSIX_C_SOURCE 200809L
#include "frame_sampler.h"

#include <limits.h>
#include <stdatomic.h>
#include <time.h>
#ifdef _WIN32
#include <windows.h>
static SRWLOCK sampler_mutex = SRWLOCK_INIT;
static void sampler_lock(void) { AcquireSRWLockExclusive(&sampler_mutex); }
static void sampler_unlock(void) { ReleaseSRWLockExclusive(&sampler_mutex); }
static int sampler_try_lock(void) { return TryAcquireSRWLockExclusive(&sampler_mutex) ? 0 : 1; }
#else
#include <pthread.h>
static pthread_mutex_t sampler_mutex = PTHREAD_MUTEX_INITIALIZER;
static void sampler_lock(void) { pthread_mutex_lock(&sampler_mutex); }
static void sampler_unlock(void) { pthread_mutex_unlock(&sampler_mutex); }
static int sampler_try_lock(void) { return pthread_mutex_trylock(&sampler_mutex); }
#endif

/* Only the sampling thread uses trylock: diagnostics must never wait in a game swap. */
static atomic_bool enabled = false;
static atomic_bool paused = false;
static atomic_uint unsupported = 0;
static atomic_uint contention_drops = 0;
static uint64_t intervals[HCL_FRAME_SAMPLE_CAPACITY];
static size_t head = 0, count = 0;
static uint64_t previous_ns = 0, overwritten = 0, invalid_or_gap = 0;
static uintptr_t previous_stream = 0;
static uint32_t previous_source = 0, sources = 0;

static void clear_locked(void) {
    head = count = 0;
    previous_ns = 0;
    previous_stream = 0;
    previous_source = sources = 0;
    overwritten = invalid_or_gap = 0;
}

static bool active(void) {
    return atomic_load_explicit(&enabled, memory_order_relaxed) &&
        !atomic_load_explicit(&paused, memory_order_relaxed) &&
        atomic_load_explicit(&unsupported, memory_order_relaxed) == 0;
}

void hcl_frame_sampler_enable(bool value) {
    /* Disabling takes effect even while a snapshot is copying the buffer. */
    if (!value) atomic_store_explicit(&enabled, false, memory_order_relaxed);
    sampler_lock();
    if (value && !atomic_load_explicit(&enabled, memory_order_relaxed)) {
        clear_locked();
        atomic_store_explicit(&contention_drops, 0, memory_order_relaxed);
    }
    previous_ns = 0;
    atomic_store_explicit(&enabled, value, memory_order_relaxed);
    sampler_unlock();
}

void hcl_frame_sampler_pause(bool value) {
    sampler_lock();
    if (atomic_load_explicit(&paused, memory_order_relaxed) != value) {
        clear_locked();
        atomic_store_explicit(&contention_drops, 0, memory_order_relaxed);
    }
    atomic_store_explicit(&paused, value, memory_order_relaxed);
    sampler_unlock();
}

void hcl_frame_sampler_set_unsupported(uint32_t mask) {
    sampler_lock();
    atomic_store_explicit(&unsupported, mask, memory_order_relaxed);
    clear_locked();
    atomic_store_explicit(&contention_drops, 0, memory_order_relaxed);
    sampler_unlock();
}

void hcl_frame_sampler_mark_unsupported(uint32_t mask) {
    if ((atomic_load_explicit(&unsupported, memory_order_relaxed) & mask) == mask) return;
    sampler_lock();
    atomic_fetch_or_explicit(&unsupported, mask, memory_order_relaxed);
    clear_locked();
    atomic_store_explicit(&contention_drops, 0, memory_order_relaxed);
    sampler_unlock();
}

void hcl_frame_sampler_record_at(uint32_t source, uintptr_t stream, uint64_t now_ns) {
    if (!active()) return;
    if (sampler_try_lock() != 0) {
        atomic_fetch_add_explicit(&contention_drops, 1, memory_order_relaxed);
        return;
    }
    if (!active()) {
        sampler_unlock();
        return;
    }
    if ((source != HCL_FRAME_SOURCE_GLFW && source != HCL_FRAME_SOURCE_SDL_EGL) || now_ns == 0) {
        invalid_or_gap++;
        previous_ns = 0;
        sampler_unlock();
        return;
    }
    sources |= source;
    if (previous_ns != 0 && (previous_source != source || previous_stream != stream)) {
        /* Never turn two windows/offscreen surfaces or two hooks into double FPS. */
        invalid_or_gap++;
        head = count = 0;
        previous_ns = 0;
    }
    if (previous_ns != 0) {
        if (now_ns <= previous_ns || now_ns - previous_ns > HCL_FRAME_MAX_INTERVAL_NS) {
            invalid_or_gap++;
        } else {
            if (count == HCL_FRAME_SAMPLE_CAPACITY) {
                head = (head + 1) % HCL_FRAME_SAMPLE_CAPACITY;
                overwritten++;
            } else count++;
            intervals[(head + count - 1) % HCL_FRAME_SAMPLE_CAPACITY] = now_ns - previous_ns;
        }
    }
    previous_ns = now_ns;
    previous_source = source;
    previous_stream = stream;
    sampler_unlock();
}

void hcl_frame_sampler_record(uint32_t source, uintptr_t stream) {
    if (!active()) return; /* Default-off path does not even read a clock. */
#ifdef _WIN32
    /* Host regression harness; Android builds use CLOCK_MONOTONIC below. */
    LARGE_INTEGER ticks, frequency;
    if (!QueryPerformanceFrequency(&frequency) || frequency.QuadPart <= 0 ||
        !QueryPerformanceCounter(&ticks) || ticks.QuadPart < 0) {
        hcl_frame_sampler_record_at(source, stream, 0);
        return;
    }
    uint64_t seconds = (uint64_t) ticks.QuadPart / (uint64_t) frequency.QuadPart;
    uint64_t remainder = (uint64_t) ticks.QuadPart % (uint64_t) frequency.QuadPart;
    hcl_frame_sampler_record_at(source, stream, seconds * UINT64_C(1000000000) +
        remainder * UINT64_C(1000000000) / (uint64_t) frequency.QuadPart);
#else
    struct timespec now;
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0 || now.tv_sec < 0 ||
        (uint64_t) now.tv_sec > UINT64_MAX / UINT64_C(1000000000)) {
        hcl_frame_sampler_record_at(source, stream, 0);
        return;
    }
    hcl_frame_sampler_record_at(source, stream,
        (uint64_t) now.tv_sec * UINT64_C(1000000000) + (uint64_t) now.tv_nsec);
#endif
}

size_t hcl_frame_sampler_snapshot(uint64_t *out, size_t capacity, bool clear) {
    if (out == NULL || capacity < HCL_FRAME_SNAPSHOT_HEADER) return 0;
    sampler_lock();
    size_t copied = count < capacity - HCL_FRAME_SNAPSHOT_HEADER ? count : capacity - HCL_FRAME_SNAPSHOT_HEADER;
    out[0] = HCL_FRAME_SNAPSHOT_VERSION;
    out[1] = atomic_load_explicit(&enabled, memory_order_relaxed);
    out[2] = atomic_load_explicit(&paused, memory_order_relaxed);
    out[3] = sources;
    out[4] = atomic_load_explicit(&unsupported, memory_order_relaxed);
    out[5] = overwritten + count - copied;
    /* A producer can fail trylock while this copy is in progress. Exchange once so
     * those later drops remain visible in the next drain instead of being erased. */
    out[6] = clear ? atomic_exchange_explicit(&contention_drops, 0, memory_order_relaxed)
        : atomic_load_explicit(&contention_drops, memory_order_relaxed);
    out[7] = invalid_or_gap;
    out[8] = copied;
    /* Keep the latest samples if a diagnostic caller uses a smaller output buffer. */
    for (size_t i = 0; i < copied; i++)
        out[HCL_FRAME_SNAPSHOT_HEADER + i] = intervals[(head + count - copied + i) % HCL_FRAME_SAMPLE_CAPACITY];
    if (clear) clear_locked();
    sampler_unlock();
    return HCL_FRAME_SNAPSHOT_HEADER + copied;
}

#ifdef HCL_FRAME_SAMPLER_TESTING
void hcl_frame_sampler_test_lock(void) { sampler_lock(); }
void hcl_frame_sampler_test_unlock(void) { sampler_unlock(); }
#endif
