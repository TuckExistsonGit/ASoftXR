#include "bootvideo_core.h"
#include <dav1d/dav1d.h>
#include <errno.h>
#include <stdlib.h>

struct bv_ctx { Dav1dContext *d; };

static void no_free(const uint8_t *buf, void *cookie) { (void)buf; (void)cookie; }

bv_ctx *bv_new(int threads) {
    Dav1dSettings s;
    dav1d_default_settings(&s);
    s.n_threads = threads < 1 ? 1 : threads > 2 ? 2 : threads;
    s.max_frame_delay = 1;            // one unit in, its picture out: no frames held back
    s.logger.callback = NULL;
    s.all_layers = 0;
    s.frame_size_limit = 4096 * 4096;
    bv_ctx *c = calloc(1, sizeof *c);
    if (!c) return NULL;
    if (dav1d_open(&c->d, &s) < 0) { free(c); return NULL; }
    return c;
}

static inline uint8_t clamp8(int v) { return v < 0 ? 0 : v > 255 ? 255 : (uint8_t)v; }

// One row pair of chroma per two rows of luma; w, h: the picture written (the left half of a side-by-side picture when alpha).
static void convert(const Dav1dPicture *p, uint8_t *rgba, size_t stride, int w, int h, int alpha) {
    const uint8_t *Y = p->data[0];
    const ptrdiff_t ys = p->stride[0], cs = p->stride[1];
    const int mono = p->p.layout == DAV1D_PIXEL_LAYOUT_I400, half = p->p.w / 2;
    for (int y = 0; y < h; y++) {
        const uint8_t *yr = Y + y * ys;
        const uint8_t *ur = mono ? NULL : (const uint8_t *)p->data[1] + (y >> 1) * cs;
        const uint8_t *vr = mono ? NULL : (const uint8_t *)p->data[2] + (y >> 1) * cs;
        uint8_t *o = rgba + y * stride;
        for (int x = 0; x < w; x++, o += 4) {
            int yy = 298 * (yr[x] - 16) + 128;
            int u = mono ? 0 : ur[x >> 1] - 128, v = mono ? 0 : vr[x >> 1] - 128;
            int r = clamp8((yy + 459 * v) >> 8), g = clamp8((yy - 55 * u - 136 * v) >> 8), b = clamp8((yy + 541 * u) >> 8);
            if (alpha) {
                // the right half's luma is the alpha; the colours were stored multiplied by it, so they may not pass it
                int a = clamp8((298 * (yr[half + x] - 16) + 128) >> 8);
                if (a < 3) a = 0; else if (a > 252) a = 255;
                o[0] = r > a ? a : r; o[1] = g > a ? a : g; o[2] = b > a ? a : b; o[3] = a;
            } else {
                o[0] = r; o[1] = g; o[2] = b; o[3] = 255;
            }
        }
    }
}

int bv_decode(bv_ctx *c, const uint8_t *unit, size_t size, uint8_t *rgba, size_t stride, int cap_w, int cap_h, int alpha, int *w, int *h) {
    Dav1dData data = {0};
    Dav1dPicture pic = {0};
    if (dav1d_data_wrap(&data, unit, size, no_free, NULL) < 0) return -1;
    int res, got = 0;
    for (;;) {
        if (data.sz > 0) {
            res = dav1d_send_data(c->d, &data);
            if (res < 0 && res != DAV1D_ERR(EAGAIN)) { dav1d_data_unref(&data); return res; }
        }
        res = dav1d_get_picture(c->d, &pic);
        if (res == 0) { got = 1; break; }
        if (res != DAV1D_ERR(EAGAIN)) { dav1d_data_unref(&data); return res; }
        if (data.sz == 0) break;
    }
    dav1d_data_unref(&data);
    if (!got) return 1;
    int ret = 0;
    if (rgba) {
        // the video's sides are even: a picture of an odd side has one row or column more, which is left out
        int pw = alpha ? pic.p.w / 2 : pic.p.w, ow = pw < cap_w ? pw : cap_w, oh = pic.p.h < cap_h ? pic.p.h : cap_h;
        if (pic.p.bpc != 8 || (pic.p.layout != DAV1D_PIXEL_LAYOUT_I420 && pic.p.layout != DAV1D_PIXEL_LAYOUT_I400)
                || pw > cap_w + 1 || pic.p.h > cap_h + 1 || ow < 1 || oh < 1 || stride < (size_t)ow * 4) {
            ret = -1;
        } else {
            convert(&pic, rgba, stride, ow, oh, alpha);
            if (w) *w = ow;
            if (h) *h = oh;
        }
    }
    dav1d_picture_unref(&pic);
    return ret;
}

void bv_flush(bv_ctx *c) { if (c) dav1d_flush(c->d); }
void bv_free(bv_ctx *c) { if (c) { dav1d_close(&c->d); free(c); } }
