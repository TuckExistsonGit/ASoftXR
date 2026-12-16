// Native test for the boot video decoder, a plain executable (host Linux and arm64 Android): decodes every unit of an .abv file
// (tools/boot-anim/boot_video.py) through bv_decode, times it, writes the chosen frames as PPM and checks a seek (flush + decode from
// the last keyframe at or before a frame gives the same bytes as the straight run).
//   bootvideo_test file.abv [outprefix [frame ...]]      threads: env BV_THREADS (default 1)
#include "bootvideo_core.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

static uint32_t be32(const uint8_t *p) { return (uint32_t)p[0] << 24 | p[1] << 16 | p[2] << 8 | p[3]; }
static double now_ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e3 + t.tv_nsec / 1e6; }
static uint64_t fnv(const uint8_t *p, size_t n) { uint64_t h = 1469598103934665603ull; while (n--) h = (h ^ *p++) * 1099511628211ull; return h; }

static void ppm(const char *prefix, int i, const uint8_t *rgba, int w, int h) {
    char name[512];
    snprintf(name, sizeof name, "%s%04d.ppm", prefix, i);
    FILE *f = fopen(name, "wb");
    if (!f) return;
    fprintf(f, "P6\n%d %d\n255\n", w, h);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) fwrite(rgba + ((size_t)y * w + x) * 4, 1, 3, f);
    fclose(f);
    snprintf(name, sizeof name, "%s%04d.pgm", prefix, i);      // the alpha, for a side-by-side video
    f = fopen(name, "wb");
    if (!f) return;
    fprintf(f, "P5\n%d %d\n255\n", w, h);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) fwrite(rgba + ((size_t)y * w + x) * 4 + 3, 1, 1, f);
    fclose(f);
}

int main(int argc, char **argv) {
    if (argc < 2) { fprintf(stderr, "usage: %s file.abv [outprefix [frame ...]]\n", argv[0]); return 2; }
    FILE *f = fopen(argv[1], "rb");
    if (!f) { perror(argv[1]); return 2; }
    fseek(f, 0, SEEK_END); long sz = ftell(f); fseek(f, 0, SEEK_SET);
    uint8_t *d = malloc(sz);
    if (fread(d, 1, sz, f) != (size_t)sz) return 2;
    fclose(f);
    if (sz < 20 || memcmp(d, "ASBV", 4) || be32(d + 4) != 1) { fprintf(stderr, "not an ASBV v1 file\n"); return 2; }
    int W = be32(d + 8), H = be32(d + 12), n = be32(d + 16);
    const int ALPHA = getenv("BV_ALPHA") != NULL;     // side by side: W is then the picture's width, half the video's
    if (ALPHA) W /= 2;
    const uint8_t *tab = d + 20, *key = tab + 8 * n;
    const char *threads = getenv("BV_THREADS");
    bv_ctx *c = bv_new(threads ? atoi(threads) : 1);
    if (!c) { fprintf(stderr, "dav1d open failed\n"); return 1; }
    size_t stride = (size_t)W * 4;
    uint8_t *img = malloc(stride * H), *prev = malloc(stride * H);
    uint64_t *hash = calloc(n, sizeof *hash);
    int out = 0, none = 0, bad = 0;
    double t0 = now_ms(), worst = 0, tk = 0;
    int nk = 0;
    for (int i = 0; i < n; i++) {
        double a = now_ms();
        int w, h, r = bv_decode(c, d + be32(tab + 8 * i), be32(tab + 8 * i + 4), img, stride, W, H, ALPHA, &w, &h);
        double ms = now_ms() - a;
        if (ms > worst) worst = ms;
        if (key[i] & 1) { tk += ms; nk++; }
        if (r == 1) { none++; continue; }
        if (r < 0 || w != W || h != H) { bad++; fprintf(stderr, "frame %d: error %d\n", i, r); continue; }
        out++;
        hash[i] = fnv(img, stride * H);
        for (int k = 3; k < argc; k++) if (atoi(argv[k]) == i && argc > 2) ppm(argv[2], i, img, W, H);
    }
    double total = now_ms() - t0;
    printf("frames in %d, pictures out %d, no picture %d, errors %d\n", n, out, none, bad);
    printf("%dx%d threads %s: %.2f ms/frame avg (%.1f ms total), worst %.2f ms, keyframes %d avg %.2f ms\n", W, H, threads ? threads : "1",
           total / n, total, worst, nk, nk ? tk / nk : 0);
    // seek: from the last keyframe at or before each probe frame, flush first
    int seek_bad = 0;
    int probes[3] = {n / 3, n / 2, n - 1};
    for (int p = 0; p < 3; p++) {
        int t = probes[p], k = t;
        while (k > 0 && !(key[k] & 1)) k--;
        bv_flush(c);
        int w, h, r = 0;
        for (int i = k; i <= t; i++) r = bv_decode(c, d + be32(tab + 8 * i), be32(tab + 8 * i + 4), prev, stride, W, H, ALPHA, &w, &h);
        if (r != 0 || fnv(prev, stride * H) != hash[t]) { seek_bad++; fprintf(stderr, "seek to %d (key %d) differs, r=%d\n", t, k, r); }
    }
    printf("seek check: %s\n", seek_bad ? "FAILED" : "ok (flush + keyframe run equals the straight run)");
    bv_free(c);
    return bad || none || seek_bad || out != n;
}
