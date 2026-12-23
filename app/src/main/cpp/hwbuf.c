// SPDX-License-Identifier: MIT
#define _GNU_SOURCE
#include "hwbuf.h"
#include <dlfcn.h>
#include <stdio.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

typedef struct { int version, numFds, numInts, data[]; } native_handle;
typedef const native_handle *(*get_handle_fn)(const AHardwareBuffer *);

// AHardwareBuffer_getNativeHandle is looked up at run time.
static get_handle_fn get_handle(void)
{
  void *nw = dlopen("libnativewindow.so", RTLD_NOW);
  return nw ? (get_handle_fn)dlsym(nw, "AHardwareBuffer_getNativeHandle") : NULL;
}

const char *hwbuf_source(void) { return get_handle() ? "the native handle" : "a socket pair"; }

// The dma-buf of an AHardwareBuffer: from its native handle, else out of the message AHardwareBuffer_sendHandleToUnixSocket
// writes (the descriptors travel as SCM_RIGHTS). *owned: the caller closes the returned descriptor.
static int dmabuf_of(AHardwareBuffer *buffer, int *owned)
{
  *owned = 0;
  get_handle_fn handle = get_handle();
  if (handle) {
    const native_handle *h = handle(buffer);
    return h && h->numFds > 0 ? h->data[0] : -1;
  }
  int sv[2];
  if (socketpair(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0, sv)) return -1;
  int found = -1;
  if (!AHardwareBuffer_sendHandleToUnixSocket(buffer, sv[0])) {
    uint8_t data[4096];
    char control[CMSG_SPACE(sizeof(int) * 16)];
    struct iovec iov = { data, sizeof data };
    struct msghdr msg = { .msg_iov = &iov, .msg_iovlen = 1, .msg_control = control, .msg_controllen = sizeof control };
    if (recvmsg(sv[1], &msg, MSG_DONTWAIT | MSG_CMSG_CLOEXEC) >= 0) {
      for (struct cmsghdr *cm = CMSG_FIRSTHDR(&msg); cm; cm = CMSG_NXTHDR(&msg, cm)) {
        if (cm->cmsg_level != SOL_SOCKET || cm->cmsg_type != SCM_RIGHTS) continue;
        for (size_t i = 0; i < (cm->cmsg_len - CMSG_LEN(0)) / sizeof(int); i++) {
          int got;
          memcpy(&got, CMSG_DATA(cm) + i * sizeof(int), sizeof got);
          if (found < 0) found = got; else close(got);
        }
      }
    }
  }
  close(sv[0]);
  close(sv[1]);
  *owned = found >= 0;
  return found;
}

void hwbuf_close_fd(struct hwbuf *b)
{
  if (b->owned && b->fd >= 0) close(b->fd);
  b->fd = -1;
  b->owned = 0;
}

int hwbuf_alloc(struct hwbuf *b, uint32_t width, uint32_t height, uint64_t usage, char *why, size_t why_size)
{
  memset(b, 0, sizeof *b);
  b->fd = -1;
  AHardwareBuffer_Desc d = { .width = width, .height = height, .layers = 1, .format = HWBUF_RGBA_8888, .usage = usage };
  int error = AHardwareBuffer_allocate(&d, &b->buffer);
  if (error) {
    b->buffer = NULL;
    snprintf(why, why_size, "%ux%u not allocated (%d)", width, height, error);
    return -1;
  }
  AHardwareBuffer_describe(b->buffer, &d);
  b->fd = dmabuf_of(b->buffer, &b->owned);
  b->size = b->fd >= 0 ? lseek(b->fd, 0, SEEK_END) : -1;
  b->width = d.width;
  b->height = d.height;
  b->stride = d.stride * 4;
  if (b->fd < 0 || b->size < (off_t)((size_t)b->stride * d.height) || d.width != width || d.height != height ||
      b->stride < width * 4 || b->stride > width * 4 + 65536) {
    snprintf(why, why_size, "no usable dma-buf (fd %d, %lld bytes, stride %u)", b->fd, (long long)b->size, b->stride);
    hwbuf_close_fd(b);
    AHardwareBuffer_release(b->buffer);
    b->buffer = NULL;
    return -1;
  }
  return 0;
}
