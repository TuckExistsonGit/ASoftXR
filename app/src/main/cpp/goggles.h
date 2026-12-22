// visionOS in phone goggles: the guest's frame drawn once for each eye with the lens's distortion (HostedLens.java has the math).
// Used by the own-buffers path of xhscreen.c only: goggles_draw samples the buffer xnuhost wrote and draws into a buffer of the
// view's size, which goes on the layer in the place of the frame's own buffer. Nothing is copied but by that one draw.
// The parameters come from the UI thread (HostedGoggles.nSet); everything else here is the display thread's, but goggles_release.
#ifndef ASOFT_GOGGLES_H
#define ASOFT_GOGGLES_H
#include <android/hardware_buffer.h>
#include <stdbool.h>
#include <stdint.h>

#define GOGGLES_NONE_FREE 1                // goggles_draw: every output buffer is still with surfaceflinger; try again soon

struct goggles_picture {
  AHardwareBuffer *buffer;                 // to show, of width x height; not ours to release
  uint32_t width, height;
  int ready;                               // a fence that signals when it is drawn (the caller's to close), -1: it is drawn already
  int read;                                // the same for the end of the reading of the guest's buffer
  void *context;                           // for goggles_release, once surfaceflinger lets go of the buffer
};

// Readable when goggles_wanted or the parameters changed (goggles_seen reads it empty); -1: no descriptor.
int goggles_fd(void);
void goggles_seen(void);
bool goggles_wanted(void);
// Draws in's picture; index: which of the ring's buffers it is; came_ns: when xnuhost said it is there (CLOCK_MONOTONIC), for the
// timing line. keep_alpha: the frame's fourth byte is its opacity (colour premultiplied), and the picture keeps it, clear outside the
// frame, so that the camera's view behind shows (VisionCameraView). 0, GOGGLES_NONE_FREE, or negative: this phone cannot (goggles_wanted is false from then on).
int goggles_draw(AHardwareBuffer *in, unsigned index, uint64_t came_ns, bool keep_alpha, struct goggles_picture *out);
// Any thread. fence: surfaceflinger's release fence, taken over (-1: none).
void goggles_release(void *context, int fence);
// The goggles are off, or the ring ends: the GL context and the buffers go.
void goggles_end(void);
#endif
