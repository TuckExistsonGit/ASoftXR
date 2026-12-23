// SPDX-License-Identifier: MIT
// Android hardware buffers handed to xnuhost as dma-bufs: the screen's ring (xhscreen.c) and the Duo's fold view (foldview.c).
#ifndef ASOFT_HWBUF_H
#define ASOFT_HWBUF_H
#include <android/hardware_buffer.h>
#include <stddef.h>
#include <stdint.h>
#include <sys/types.h>

#define HWBUF_RGBA_8888 1

struct hwbuf {
  AHardwareBuffer *buffer;         // NULL: none
  int fd, owned;                   // the dma-buf; owned: hwbuf_close_fd closes it, else the buffer's handle holds it
  uint32_t width, height, stride;  // stride in bytes
  off_t size;                      // of the dma-buf
};

// One R,G,B,A buffer of width x height with a dma-buf that holds it. 0, else -1 with why set; b->buffer is then NULL.
int hwbuf_alloc(struct hwbuf *b, uint32_t width, uint32_t height, uint64_t usage, char *why, size_t why_size);
void hwbuf_close_fd(struct hwbuf *b);
// "the native handle" or "a socket pair": where the dma-bufs come from (for the log).
const char *hwbuf_source(void);
#endif
