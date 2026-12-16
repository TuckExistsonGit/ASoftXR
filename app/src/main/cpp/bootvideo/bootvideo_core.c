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

static void convert(const Dav1dPicture *p, uint8_t *rgba, size_t stride) {
    const uint8_t *Y = p->data[0];
    const ptrdiff_t ys = p->stride[0], cs = p->stride[1];
    const int mono = p->p.layout == DAV1D_PIXEL_LAYOUT_I400;
    for (int y = 0; y < p->p.h; y++) {
        const uint8_t *yr = Y + y * ys;
        const uint8_t *ur = mono ? NULL : (const uint8_t *)p->data[1] + (y >> 1) * cs;
        const uint8_t *vr = mono ? NULL : (const uint8_t *)p->data[2] + (y >> 1) * cs;
        uint8_t *o = rgba + y * stride;
        for (int x = 0; x < p->p.w; x++, o += 4) {
            int yy = 298 * (yr[x] - 16) + 128;
            int u = mono ? 0 : ur[x >> 1] - 128, v = mono ? 0 : vr[x >> 1] - 128;
            o[0] = clamp8((yy + 459 * v) >> 8);
            o[1] = clamp8((yy - 55 * u - 136 * v) >> 8);
            o[2] = clamp8((yy + 541 * u) >> 8);
            o[3] = 255;
        }
    }
}

int bv_decode(bv_ctx *c, const uint8_t *unit, size_t size, uint8_t *rgba, size_t stride, int cap_w, int cap_h, int *w, int *h) {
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
    if (pic.p.bpc != 8 || (pic.p.layout != DAV1D_PIXEL_LAYOUT_I420 && pic.p.layout != DAV1D_PIXEL_LAYOUT_I400)
            || pic.p.w > cap_w || pic.p.h > cap_h || stride < (size_t)pic.p.w * 4) {
        ret = -1;
    } else {
        convert(&pic, rgba, stride);
        *w = pic.p.w; *h = pic.p.h;
    }
    dav1d_picture_unref(&pic);
    return ret;
}

void bv_flush(bv_ctx *c) { if (c) dav1d_flush(c->d); }
void bv_free(bv_ctx *c) { if (c) { dav1d_close(&c->d); free(c); } }
