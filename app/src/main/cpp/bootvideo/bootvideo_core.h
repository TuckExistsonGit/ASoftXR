// The boot video's decoder, without JNI: one AV1 temporal unit in, one RGBA picture out. Shared by bootvideo_jni.c (the app and the
// rooted boot screen's process) and bootvideo_test.c (the proofs on the PC and the phone's native test).
// Colour: BT.709, limited (TV) range, 4:2:0 chroma taken as it is (nearest); the encoder side is tools/boot-anim/boot_video.py.
#ifndef BOOTVIDEO_CORE_H
#define BOOTVIDEO_CORE_H
#include <stddef.h>
#include <stdint.h>

typedef struct bv_ctx bv_ctx;

/** threads 1 or 2. NULL when dav1d cannot be opened. */
bv_ctx *bv_new(int threads);
/**
 * Decodes one temporal unit (Section 5 OBUs, as the pack stores them) and writes the picture as R,G,B,A bytes (the memory order of an
 * ARGB_8888 Bitmap) into rgba, stride bytes per row, room for cap_w x cap_h. rgba NULL: the unit is decoded and its picture dropped
 * (the frames between a keyframe and the one wanted). alpha: the video is two pictures side by side, the colours (multiplied by the
 * alpha) on the left and the alpha as grey on the right; the picture written is the left half with that alpha. A video one row or
 * column bigger than the room (its sides are even, the picture's may be odd) is cut to the room.
 * Returns 0 (picture written or dropped, *w and *h set when written), 1 (the unit gave no picture), or a negative value (dav1d's
 * error, or -1 for a picture that does not fit or is not 4:2:0 / 4:0:0 8-bit).
 */
int bv_decode(bv_ctx *c, const uint8_t *unit, size_t size, uint8_t *rgba, size_t stride, int cap_w, int cap_h, int alpha, int *w, int *h);
/** Drops what the decoder holds: the next unit must be a keyframe. */
void bv_flush(bv_ctx *c);
void bv_free(bv_ctx *c);
#endif
