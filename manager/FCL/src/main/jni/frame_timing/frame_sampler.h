#ifndef HCL_FRAME_SAMPLER_H
#define HCL_FRAME_SAMPLER_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define HCL_FRAME_SOURCE_GLFW 1u
#define HCL_FRAME_SOURCE_SDL_EGL 2u
#define HCL_FRAME_UNSUPPORTED_NATIVE_VULKAN 4u
#define HCL_FRAME_SNAPSHOT_VERSION 1u
#define HCL_FRAME_SNAPSHOT_HEADER 9u
#define HCL_FRAME_SAMPLE_CAPACITY 2048u
#define HCL_FRAME_MAX_INTERVAL_NS UINT64_C(5000000000)

/* Header: version, enabled, paused, sourceMask, unsupportedMask, overwritten,
 * contentionDrops, invalidOrGapCount, sampleCount; then oldest-first ns intervals.
 * Sources are CPU game-swap return timestamps, not display/GPU completion events. */
void hcl_frame_sampler_enable(bool enabled);
void hcl_frame_sampler_pause(bool paused);
void hcl_frame_sampler_set_unsupported(uint32_t mask);
void hcl_frame_sampler_mark_unsupported(uint32_t mask);
void hcl_frame_sampler_record(uint32_t source, uintptr_t stream);
void hcl_frame_sampler_record_at(uint32_t source, uintptr_t stream, uint64_t now_ns);
size_t hcl_frame_sampler_snapshot(uint64_t *out, size_t capacity, bool clear);

#ifdef HCL_FRAME_SAMPLER_TESTING
void hcl_frame_sampler_test_lock(void);
void hcl_frame_sampler_test_unlock(void);
#endif

#endif
