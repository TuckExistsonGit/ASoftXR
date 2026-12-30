// SPDX-License-Identifier: MIT
// Native OpenXR host for VisionVrActivity: runs the xrWaitFrame / xrBeginFrame / xrEndFrame
// loop, copies the newest frame from xnuhost's display.sock AHardwareBuffer ring into an
// XrSwapchain on the GPU (no CPU copies), displays it as an XrCompositionLayerQuad, reads
// VIEW head pose in LOCAL space, and tracks /interaction_profiles/oculus/touch_controller.
//
// Logging rule: NEVER log head, hand, or controller positions/orientations. Log counts and
// state transitions only.
#ifndef ASOFT_XR_HOST_H
#define ASOFT_XR_HOST_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// Hand indices for controller callbacks.
#define XR_HOST_LEFT  0
#define XR_HOST_RIGHT 1

// Quad geometry defaults (in LOCAL space, metres).
#define XR_HOST_QUAD_DISTANCE_M 1.5f
#define XR_HOST_QUAD_WIDTH_M    1.6f

// Controller button bits delivered to Java.
#define XR_HOST_BTN_A     (1u << 0)
#define XR_HOST_BTN_B     (1u << 1)
#define XR_HOST_BTN_X     (1u << 2)
#define XR_HOST_BTN_Y     (1u << 3)
#define XR_HOST_BTN_MENU  (1u << 4)
#define XR_HOST_BTN_GRIP  (1u << 5)

// Trigger hysteresis thresholds.
#define XR_HOST_TRIGGER_PRESS   0.6f
#define XR_HOST_TRIGGER_RELEASE 0.4f

// Fixed-point scale for XHP1/XHP2 pose messages (16.16).
#define XR_HOST_FP_SCALE 65536.0f

#ifdef __cplusplus
}
#endif

#endif // ASOFT_XR_HOST_H
