// SPDX-License-Identifier: MIT
// The app's half of iOS's camera (HostedCamera.java): the frame ring that the engine reads, and the short messages to it.
// ring.c, camera.h and oneios_camera_proto.h are OneiOS's (runtime/bridges/camera, drivers/camera) as they are; the
// conversion is cam_yuv_to_nv12 of its convert.c with the planes' sizes checked first.
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include "camera.h"

#ifndef FALLOC_FL_KEEP_SIZE
#define FALLOC_FL_KEEP_SIZE 1
#endif
#ifndef FALLOC_FL_PUNCH_HOLE
#define FALLOC_FL_PUNCH_HOLE 2
#endif

#define CLS(name) Java_com_asoft_ios_HostedCameraRing_##name

JNIEXPORT jlong JNICALL CLS(create)(JNIEnv *env, jclass c)
{
  (void)env; (void)c;
  cam_ring_map *m = malloc(sizeof *m);
  if (!m) return 0;
  if (cam_ring_create(m, CAM_RING_SLOTS, OC_MAX_WIDTH * OC_MAX_HEIGHT * 3 / 2)) { free(m); return 0; }
  return (jlong)(intptr_t)m;
}

JNIEXPORT jint JNICALL CLS(fd)(JNIEnv *env, jclass c, jlong h) { (void)env; (void)c; return ((cam_ring_map *)(intptr_t)h)->fd; }

// One picture into the ring. 0, or an errno (then nothing was published).
JNIEXPORT jint JNICALL CLS(put)(JNIEnv *env, jclass c, jlong h, jobject jy, jobject jcb, jobject jcr, jint ys, jint cs, jint step,
                                jint w, jint height, jlong seq, jlong ts, jint role, jint orientation, jint fps)
{
  (void)c;
  cam_ring_map *m = (cam_ring_map *)(intptr_t)h;
  const uint8_t *y = (*env)->GetDirectBufferAddress(env, jy), *cb = (*env)->GetDirectBufferAddress(env, jcb), *cr = (*env)->GetDirectBufferAddress(env, jcr);
  if (!m || !y || !cb || !cr) return EINVAL;
  if (w < 2 || height < 2 || w > (jint)OC_MAX_WIDTH || height > (jint)OC_MAX_HEIGHT || (w | height) & 1 || ys < w || cs < 1 || (step != 1 && step != 2)) return EINVAL;
  const int cw = w / 2, ch = height / 2;
  const jlong need_y = (jlong)ys * (height - 1) + w, need_c = (jlong)cs * (ch - 1) + (jlong)(cw - 1) * step + 1;
  const jlong have_cb = (*env)->GetDirectBufferCapacity(env, jcb);
  if ((*env)->GetDirectBufferCapacity(env, jy) < need_y || have_cb < need_c || (*env)->GetDirectBufferCapacity(env, jcr) < need_c) return EMSGSIZE;
  unsigned slot;
  uint8_t *dst = cam_ring_begin(m, &slot);
  for (int row = 0; row < height; row++) memcpy(dst + (size_t)row * (size_t)w, y + (size_t)row * (size_t)ys, (size_t)w);
  uint8_t *out = dst + (size_t)w * (size_t)height;
  const bool nv12 = step == 2 && cr == cb + 1;
  for (int row = 0; row < ch; row++) {
    const uint8_t *b = cb + (size_t)row * (size_t)cs, *r = cr + (size_t)row * (size_t)cs;
    uint8_t *line = out + (size_t)row * (size_t)w;
    if (nv12 && row + 1 < ch) { memcpy(line, b, (size_t)w); continue; }
    for (int x = 0; x < cw; x++) { line[2 * x] = b[x * step]; line[2 * x + 1] = r[x * step]; }
  }
  struct oc_frame f = { .magic = OC_FRAME_MAGIC, .sequence = (uint64_t)seq, .timestamp_ns = (uint64_t)ts, .width = (uint32_t)w, .height = (uint32_t)height,
                        .stride = (uint32_t)w, .format = OC_FMT_NV12, .bytes = (uint32_t)(w * height * 3 / 2), .role = (uint32_t)role,
                        .orientation = (uint32_t)orientation, .fps = (uint32_t)fps };
  cam_ring_commit(m, slot, &f);
  return 0;
}

// The camera is closed: no picture of it stays in the shared memory. The ring is empty for its reader first, then the pictures'
// pages go back to the system (they read as zeros); the places' locks and the headers' pages stay.
JNIEXPORT void JNICALL CLS(clear)(JNIEnv *env, jclass c, jlong h)
{
  (void)env; (void)c;
  cam_ring_map *m = (cam_ring_map *)(intptr_t)h;
  __atomic_store_n(&m->ring->latest, 0, __ATOMIC_SEQ_CST);
  static const struct oc_frame none;
  for (unsigned i = 0; i < m->slots; i++) {
    unsigned slot;
    uint8_t *at = cam_ring_begin(m, &slot);
    const size_t bytes = ((size_t)m->slot_bytes + CAM_RING_PAGE - 1) & ~(size_t)(CAM_RING_PAGE - 1);
    if (fallocate(m->fd, FALLOC_FL_PUNCH_HOLE | FALLOC_FL_KEEP_SIZE, (off_t)(at - (uint8_t *)m->ring), (off_t)bytes)) memset(at, 0, m->slot_bytes);
    struct cam_slot *s = (struct cam_slot *)(void *)(at - CAM_RING_PAGE);
    s->frame = none;
    __atomic_add_fetch(&s->lock, 1, __ATOMIC_SEQ_CST);
  }
}

JNIEXPORT void JNICALL CLS(close)(JNIEnv *env, jclass c, jlong h)
{
  (void)env; (void)c;
  cam_ring_map *m = (cam_ring_map *)(intptr_t)h;
  cam_ring_close(m);
  free(m);
}

// One message, never waiting: a frame that cannot be announced is only a frame the guest does not see. 0 or an errno.
JNIEXPORT jint JNICALL CLS(send)(JNIEnv *env, jclass c, jint fd, jbyteArray message)
{
  (void)c;
  struct cam_msg m;
  if ((*env)->GetArrayLength(env, message) != (jsize)sizeof m) return EINVAL;
  (*env)->GetByteArrayRegion(env, message, 0, (jsize)sizeof m, (jbyte *)&m);
  return send(fd, &m, sizeof m, MSG_DONTWAIT | MSG_NOSIGNAL) < 0 ? errno : 0;
}
