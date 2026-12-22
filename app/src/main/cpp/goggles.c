// See goggles.h.
#define _GNU_SOURCE
#include "goggles.h"
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <GLES2/gl2ext.h>
#include <android/log.h>
#include <errno.h>
#include <jni.h>
#include <linux/sync_file.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#define TAG "hosted"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#define PARAMS 20                          // HostedLens.PARAMS
#define INPUTS 4                           // xhscreen.c's RING_BUFFERS
#define OUTPUTS 3                          // one on the screen, one on its way there, one to draw into
#define STAT_NS 5000000000ull

enum { STATE_FAILED = -1, STATE_OFF = 0, STATE_DRAWN = 1 };

struct output {
  AHardwareBuffer *buffer;
  EGLImageKHR image;
  GLuint texture, framebuffer;
  bool out;                                // with surfaceflinger; under g.lock
  int fence;                               // its release fence once it is back, -1: none; under g.lock
  uint32_t gen;                            // this buffer's life: a release of an earlier one is dropped; under g.lock
  int drawn;                               // the last draw's fence, kept for the timing line
  uint64_t came;
};

static struct {
  pthread_mutex_t lock;
  int event;
  bool wanted;                             // under lock, as params
  float params[PARAMS];
  volatile int state;
  uint32_t gen;
  struct output o[OUTPUTS];
  // the display thread's
  bool made;
  float p[PARAMS];
  EGLDisplay display;
  EGLContext context;
  GLuint program, vertices;
  GLint u_view, u_lens, u_axis, u_keep;
  struct { AHardwareBuffer *buffer; EGLImageKHR image; GLuint texture; } in[INPUTS];
  uint64_t since, frames, timed, ready_sum, ready_max, late;
} g = { .lock = PTHREAD_MUTEX_INITIALIZER, .event = -1, .display = EGL_NO_DISPLAY, .context = EGL_NO_CONTEXT };

static PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC p_client_buffer;
static PFNEGLCREATEIMAGEKHRPROC p_create_image;
static PFNEGLDESTROYIMAGEKHRPROC p_destroy_image;
static PFNGLEGLIMAGETARGETTEXTURE2DOESPROC p_image_texture;
static PFNEGLCREATESYNCKHRPROC p_create_sync;
static PFNEGLDESTROYSYNCKHRPROC p_destroy_sync;
static PFNEGLWAITSYNCKHRPROC p_wait_sync;
static PFNEGLDUPNATIVEFENCEFDANDROIDPROC p_dup_fence;

static uint64_t now_ns(void)
{
  struct timespec t;
  clock_gettime(CLOCK_MONOTONIC, &t);
  return (uint64_t)t.tv_sec * 1000000000ull + (uint64_t)t.tv_nsec;
}

int goggles_fd(void)
{
  pthread_mutex_lock(&g.lock);
  if (g.event < 0) g.event = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
  int fd = g.event;
  pthread_mutex_unlock(&g.lock);
  return fd;
}

void goggles_seen(void)
{
  uint64_t n;
  if (read(g.event, &n, sizeof n) < 0) { }
}

bool goggles_wanted(void)
{
  pthread_mutex_lock(&g.lock);
  bool wanted = g.wanted;
  pthread_mutex_unlock(&g.lock);
  return wanted;
}

// HostedLens.params, or null: off.
JNIEXPORT void JNICALL Java_com_asoft_ios_HostedGoggles_nSet(JNIEnv *env, jclass type, jfloatArray params)
{
  (void)type;
  float p[PARAMS];
  bool on = params && (*env)->GetArrayLength(env, params) == PARAMS;
  if (on) (*env)->GetFloatArrayRegion(env, params, 0, PARAMS, p);
  int fd = goggles_fd();
  pthread_mutex_lock(&g.lock);
  if (!g.wanted) g.state = STATE_OFF;
  g.wanted = on;
  if (on) memcpy(g.params, p, sizeof p);
  else g.state = STATE_OFF;
  pthread_mutex_unlock(&g.lock);
  uint64_t one = 1;
  if (fd >= 0 && write(fd, &one, sizeof one) < 0) { }
}

// 1: the goggles' picture is on the screen, 0: not yet, -1: this phone cannot draw it.
JNIEXPORT jint JNICALL Java_com_asoft_ios_HostedGoggles_nState(JNIEnv *env, jclass type)
{
  (void)env; (void)type;
  return g.state;
}

// ---- drawing ---------------------------------------------------------------------------------------------------------

// One triangle over the view. The buffer's first row is the top of the screen and gl_FragCoord.y counts from the first row, so y
// goes down as in HostedLens, and the guest's texture has its top at 0 as well.
static const char *const VERTEX =
  "#version 300 es\n"
  "void main() {\n"
  "  vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);\n"
  "  gl_Position = vec4(p, 0.0, 1.0);\n"
  "}\n";
// HostedLens.pictureAt; then the pointer, a white dot of half a degree with a dark rim, straight ahead of each eye.
static const char *const FRAGMENT =
  "#version 300 es\n"
  "precision highp float;\n"
  "uniform highp sampler2D frame;\n"
  "uniform vec2 view;\n"                    // the tangents of the picture's right and bottom edge
  "uniform vec4 lens;\n"                    // k1, k2, lens distances a pixel across and down
  "uniform vec2 axis;\n"
  "uniform float keep;\n"                   // 1: the frame's alpha goes on (premultiplied), clear outside the frame; 0: opaque
  "out vec4 color;\n"
  "void main() {\n"
  "  vec2 d = (gl_FragCoord.xy - axis) * lens.zw;\n"
  "  float q = dot(d, d);\n"
  "  vec2 t = d * (1.0 + q * (lens.x + q * lens.y));\n"
  "  vec2 at = 0.5 + 0.5 * t / view;\n"
  "  vec2 inside = step(vec2(0.0), at) * step(at, vec2(1.0));\n"
  "  vec4 s = textureLod(frame, at, 0.0) * (inside.x * inside.y);\n"
  "  vec3 c = s.rgb;\n"
  "  float a = mix(1.0, s.a, keep);\n"
  "  float r = length(t);\n"
  "  float rim = 0.6 * (1.0 - smoothstep(0.0065, 0.0085, r));\n"
  "  float dot_ = 1.0 - smoothstep(0.0035, 0.0055, r);\n"
  "  c = mix(c, vec3(0.0), rim);\n"
  "  c = mix(c, vec3(1.0), dot_);\n"
  "  a = mix(mix(a, 1.0, rim), 1.0, dot_);\n"
  "  color = vec4(c, a);\n"
  "}\n";

static GLuint shader(GLenum kind, const char *text)
{
  GLuint s = glCreateShader(kind);
  glShaderSource(s, 1, &text, NULL);
  glCompileShader(s);
  GLint ok = 0;
  glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
  if (!ok) {
    char log[512] = "";
    glGetShaderInfoLog(s, sizeof log, NULL, log);
    LOGE("goggles: shader: %s", log);
    glDeleteShader(s);
    return 0;
  }
  return s;
}

static bool make_program(void)
{
  GLuint v = shader(GL_VERTEX_SHADER, VERTEX), f = shader(GL_FRAGMENT_SHADER, FRAGMENT);
  GLint ok = 0;
  if (v && f) {
    g.program = glCreateProgram();
    glAttachShader(g.program, v);
    glAttachShader(g.program, f);
    glLinkProgram(g.program);
    glGetProgramiv(g.program, GL_LINK_STATUS, &ok);
    if (!ok) LOGE("goggles: the program does not link");
  }
  if (v) glDeleteShader(v);
  if (f) glDeleteShader(f);
  if (!ok) return false;
  g.u_view = glGetUniformLocation(g.program, "view");
  g.u_lens = glGetUniformLocation(g.program, "lens");
  g.u_axis = glGetUniformLocation(g.program, "axis");
  g.u_keep = glGetUniformLocation(g.program, "keep");
  glGenVertexArrays(1, &g.vertices);
  return true;
}

static bool has(const char *list, const char *name)
{
  const size_t n = strlen(name);
  for (const char *at = list; at && (at = strstr(at, name)); at += n)
    if ((at == list || at[-1] == ' ') && (at[n] == ' ' || !at[n])) return true;
  return false;
}

static bool make_context(void)
{
  g.display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
  if (g.display == EGL_NO_DISPLAY || !eglInitialize(g.display, NULL, NULL)) { LOGE("goggles: no EGL display"); return false; }
  const char *list = eglQueryString(g.display, EGL_EXTENSIONS);
  p_client_buffer = (PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC)eglGetProcAddress("eglGetNativeClientBufferANDROID");
  p_create_image = (PFNEGLCREATEIMAGEKHRPROC)eglGetProcAddress("eglCreateImageKHR");
  p_destroy_image = (PFNEGLDESTROYIMAGEKHRPROC)eglGetProcAddress("eglDestroyImageKHR");
  p_image_texture = (PFNGLEGLIMAGETARGETTEXTURE2DOESPROC)eglGetProcAddress("glEGLImageTargetTexture2DOES");
  if (!has(list, "EGL_ANDROID_image_native_buffer") || !has(list, "EGL_KHR_surfaceless_context") || !p_client_buffer || !p_create_image ||
      !p_destroy_image || !p_image_texture) {
    LOGE("goggles: this phone's EGL cannot draw into a hardware buffer");
    return false;
  }
  if (has(list, "EGL_ANDROID_native_fence_sync") && has(list, "EGL_KHR_wait_sync")) {
    p_create_sync = (PFNEGLCREATESYNCKHRPROC)eglGetProcAddress("eglCreateSyncKHR");
    p_destroy_sync = (PFNEGLDESTROYSYNCKHRPROC)eglGetProcAddress("eglDestroySyncKHR");
    p_wait_sync = (PFNEGLWAITSYNCKHRPROC)eglGetProcAddress("eglWaitSyncKHR");
    p_dup_fence = (PFNEGLDUPNATIVEFENCEFDANDROIDPROC)eglGetProcAddress("eglDupNativeFenceFDANDROID");
  }
  if (!p_create_sync || !p_destroy_sync || !p_wait_sync || !p_dup_fence) p_create_sync = NULL;
  const EGLint wanted[] = { EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE };
  EGLConfig config;
  EGLint n = 0;
  if (!eglChooseConfig(g.display, wanted, &config, 1, &n) || n < 1) { LOGE("goggles: no EGL config"); return false; }
  // before the guest's own GPU work, which can fill several milliseconds: this small draw is what the panel waits for
  const EGLint high[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_CONTEXT_PRIORITY_LEVEL_IMG, EGL_CONTEXT_PRIORITY_HIGH_IMG, EGL_NONE };
  const EGLint plain[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
  bool priority = has(list, "EGL_IMG_context_priority");
  g.context = eglCreateContext(g.display, config, EGL_NO_CONTEXT, priority ? high : plain);
  if (g.context == EGL_NO_CONTEXT || !eglMakeCurrent(g.display, EGL_NO_SURFACE, EGL_NO_SURFACE, g.context)) {
    LOGE("goggles: no EGL context (%#x)", eglGetError());
    return false;
  }
  EGLint level = 0;
  if (priority) eglQueryContext(g.display, g.context, EGL_CONTEXT_PRIORITY_LEVEL_IMG, &level);
  LOGI("goggles: %s; priority %s; fences %s", (const char *)glGetString(GL_RENDERER), level == EGL_CONTEXT_PRIORITY_HIGH_IMG ? "high" : "normal",
       p_create_sync ? "yes" : "no (each draw is waited for)");
  return make_program();
}

// A texture on a hardware buffer.
static bool wrap(AHardwareBuffer *buffer, EGLImageKHR *image, GLuint *texture)
{
  const EGLint keep[] = { EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE };
  *image = p_create_image(g.display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, p_client_buffer(buffer), keep);
  if (*image == EGL_NO_IMAGE_KHR) { LOGE("goggles: no image on the buffer (%#x)", eglGetError()); return false; }
  glGenTextures(1, texture);
  glBindTexture(GL_TEXTURE_2D, *texture);
  p_image_texture(GL_TEXTURE_2D, (GLeglImageOES)*image);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
  GLenum error = glGetError();
  if (error) { LOGE("goggles: no texture on the buffer (%#x)", error); return false; }
  return true;
}

static void drop_outputs(void)
{
  for (unsigned i = 0; i < OUTPUTS; i++) {
    struct output *o = &g.o[i];
    if (o->framebuffer) glDeleteFramebuffers(1, &o->framebuffer);
    if (o->texture) glDeleteTextures(1, &o->texture);
    if (o->image) p_destroy_image(g.display, o->image);
    if (o->buffer) AHardwareBuffer_release(o->buffer);       // surfaceflinger has its own reference to the one on the screen
    if (o->buffer && o->drawn >= 0) close(o->drawn);
    pthread_mutex_lock(&g.lock);
    if (o->buffer && o->fence >= 0) close(o->fence);
    memset(o, 0, sizeof *o);
    o->fence = o->drawn = -1;
    pthread_mutex_unlock(&g.lock);
  }
}

static bool make_outputs(uint32_t width, uint32_t height)
{
  for (unsigned i = 0; i < OUTPUTS; i++) {
    struct output *o = &g.o[i];
    AHardwareBuffer_Desc d = { .width = width, .height = height, .layers = 1, .format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,
                               .usage = AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
                                        AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY };
    int error = AHardwareBuffer_allocate(&d, &o->buffer);
    if (error) { LOGE("goggles: no buffer of %ux%u (%d)", width, height, error); return false; }
    if (!wrap(o->buffer, &o->image, &o->texture)) return false;
    glGenFramebuffers(1, &o->framebuffer);
    glBindFramebuffer(GL_FRAMEBUFFER, o->framebuffer);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, o->texture, 0);
    GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    if (status != GL_FRAMEBUFFER_COMPLETE) { LOGE("goggles: the buffer takes no drawing (%#x)", status); return false; }
    pthread_mutex_lock(&g.lock);
    o->gen = ++g.gen;
    pthread_mutex_unlock(&g.lock);
  }
  return true;
}

void goggles_end(void)
{
  if (!g.made) return;
  if (g.context != EGL_NO_CONTEXT) {
    drop_outputs();
    for (unsigned i = 0; i < INPUTS; i++) {
      if (g.in[i].texture) glDeleteTextures(1, &g.in[i].texture);
      if (g.in[i].image) p_destroy_image(g.display, g.in[i].image);
    }
    if (g.vertices) glDeleteVertexArrays(1, &g.vertices);
    if (g.program) glDeleteProgram(g.program);
    eglMakeCurrent(g.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(g.display, g.context);
  }
  // the display is the process's own (render.c, the app's views): not terminated
  memset(g.in, 0, sizeof g.in);
  g.context = EGL_NO_CONTEXT;
  g.vertices = g.program = 0;
  memset(g.p, 0, sizeof g.p);
  g.made = false;
  eglReleaseThread();
  LOGI("goggles: ended after %llu frames", (unsigned long long)g.frames);
  g.frames = 0;
}

static int failed(void)
{
  pthread_mutex_lock(&g.lock);
  g.wanted = false;
  g.state = STATE_FAILED;
  pthread_mutex_unlock(&g.lock);
  goggles_end();
  return -1;
}

// When the fence signalled (CLOCK_MONOTONIC ns), 0: not yet, or it cannot be read.
static uint64_t signalled(int fd)
{
  struct sync_file_info info;
  struct sync_fence_info fence[4];
  memset(&info, 0, sizeof info);
  memset(fence, 0, sizeof fence);
  info.num_fences = 4;
  info.sync_fence_info = (uint64_t)(uintptr_t)fence;
  if (ioctl(fd, SYNC_IOC_FILE_INFO, &info) < 0 || info.status != 1) return 0;
  uint64_t at = 0;
  for (uint32_t i = 0; i < info.num_fences && i < 4; i++) if (fence[i].timestamp_ns > at) at = fence[i].timestamp_ns;
  return at;
}

// How long after xnuhost's word the picture was drawn: what the goggles can cost at most before surfaceflinger may take it.
static void time_last(struct output *o)
{
  if (o->drawn < 0) return;
  uint64_t at = signalled(o->drawn);
  close(o->drawn);
  o->drawn = -1;
  if (!at || at < o->came) return;
  uint64_t took = at - o->came;
  g.timed++;
  g.ready_sum += took;
  if (took > g.ready_max) g.ready_max = took;
  if (took > 8333333ull) g.late++;
}

static void statistics(void)
{
  uint64_t now = now_ns();
  if (!g.since) g.since = now;
  if (now - g.since < STAT_NS) return;
  if (g.timed)
    LOGI("goggles: %llu frames timed in %.1f s: drawn %llu us after the frame came (mean), %llu us at most, %llu later than 8.3 ms",
         (unsigned long long)g.timed, (double)(now - g.since) / 1e9, (unsigned long long)(g.ready_sum / g.timed / 1000),
         (unsigned long long)(g.ready_max / 1000), (unsigned long long)g.late);
  g.since = now;
  g.timed = g.ready_sum = g.ready_max = g.late = 0;
}

int goggles_draw(AHardwareBuffer *in, unsigned index, uint64_t came_ns, bool keep_alpha, struct goggles_picture *out)
{
  float p[PARAMS];
  if (index >= INPUTS) return -EINVAL;
  if (!g.made) {
    for (unsigned i = 0; i < OUTPUTS; i++) g.o[i].fence = g.o[i].drawn = -1;
    g.made = true;
    g.since = g.frames = g.timed = g.ready_sum = g.ready_max = g.late = 0;
    if (!make_context()) return failed();
  }
  pthread_mutex_lock(&g.lock);
  memcpy(p, g.params, sizeof p);
  pthread_mutex_unlock(&g.lock);
  const uint32_t width = (uint32_t)p[0], height = (uint32_t)p[1];
  if (p[0] != g.p[0] || p[1] != g.p[1]) {
    drop_outputs();
    if (!make_outputs(width, height)) return failed();
    LOGI("goggles: %ux%u, lens axes at %.0f and %.0f, the picture %.0f..%.0f and %.0f..%.0f across, %.0f..%.0f down", width, height,
         p[8], p[14], p[10], p[12], p[16], p[18], p[11], p[13]);
  }
  memcpy(g.p, p, sizeof p);

  struct output *o = NULL;
  int fence = -1;
  uint32_t gen = 0;
  pthread_mutex_lock(&g.lock);
  for (unsigned i = 0; i < OUTPUTS && !o; i++) if (!g.o[i].out) o = &g.o[i];
  if (o) {
    fence = o->fence;
    o->fence = -1;
    gen = o->gen;
  }
  pthread_mutex_unlock(&g.lock);
  if (!o) return GOGGLES_NONE_FREE;
  time_last(o);

  if (fence >= 0) {                                  // the GPU waits for surfaceflinger's last read of it, this thread does not
    const EGLint attributes[] = { EGL_SYNC_NATIVE_FENCE_FD_ANDROID, fence, EGL_NONE };
    EGLSyncKHR sync = p_create_sync ? p_create_sync(g.display, EGL_SYNC_NATIVE_FENCE_ANDROID, attributes) : EGL_NO_SYNC_KHR;
    if (sync != EGL_NO_SYNC_KHR) {                   // the descriptor is EGL's now
      p_wait_sync(g.display, sync, 0);
      p_destroy_sync(g.display, sync);
    } else close(fence);
  }
  if (g.in[index].buffer != in) {
    if (g.in[index].texture) glDeleteTextures(1, &g.in[index].texture);
    if (g.in[index].image) p_destroy_image(g.display, g.in[index].image);
    memset(&g.in[index], 0, sizeof g.in[index]);
    if (!wrap(in, &g.in[index].image, &g.in[index].texture)) return failed();
    g.in[index].buffer = in;
  }

  glBindFramebuffer(GL_FRAMEBUFFER, o->framebuffer);
  glViewport(0, 0, (GLsizei)width, (GLsizei)height);
  glDisable(GL_SCISSOR_TEST);
  glClearColor(0, 0, 0, keep_alpha ? 0.0f : 1.0f);
  glClear(GL_COLOR_BUFFER_BIT);
  glEnable(GL_SCISSOR_TEST);
  glUseProgram(g.program);
  glBindVertexArray(g.vertices);
  glActiveTexture(GL_TEXTURE0);
  glBindTexture(GL_TEXTURE_2D, g.in[index].texture);
  glUniform1f(g.u_keep, keep_alpha ? 1.0f : 0.0f);
  glUniform2f(g.u_view, p[2], p[3]);
  glUniform4f(g.u_lens, p[4], p[5], p[6], p[7]);
  for (unsigned eye = 0; eye < 2; eye++) {
    const float *e = p + 8 + 6 * eye;
    if (e[4] <= e[2] || e[5] <= e[3]) continue;
    glScissor((GLint)e[2], (GLint)e[3], (GLsizei)(e[4] - e[2]), (GLsizei)(e[5] - e[3]));
    glUniform2f(g.u_axis, e[0], e[1]);
    glDrawArrays(GL_TRIANGLES, 0, 3);
  }

  int drawn = -1;
  if (p_create_sync) {
    EGLSyncKHR sync = p_create_sync(g.display, EGL_SYNC_NATIVE_FENCE_ANDROID, NULL);
    glFlush();
    if (sync != EGL_NO_SYNC_KHR) {
      drawn = p_dup_fence(g.display, sync);
      p_destroy_sync(g.display, sync);
    }
  }
  if (drawn < 0) glFinish();                         // no fence to hand on: the picture is drawn when this returns
  GLenum error = glGetError();
  if (error) {
    LOGE("goggles: the draw failed (%#x)", error);
    if (drawn >= 0) close(drawn);
    return failed();
  }
  out->buffer = o->buffer;
  out->width = width;
  out->height = height;
  out->ready = drawn;
  out->read = drawn >= 0 ? dup(drawn) : -1;
  if (drawn >= 0 && out->read < 0) glFinish();
  o->drawn = came_ns && drawn >= 0 ? dup(drawn) : -1;
  o->came = came_ns;
  pthread_mutex_lock(&g.lock);
  o->out = true;
  if (g.wanted) g.state = STATE_DRAWN;
  pthread_mutex_unlock(&g.lock);
  out->context = (void *)(uintptr_t)((uintptr_t)(o - g.o) | (uintptr_t)gen << 8);
  g.frames++;
  statistics();
  return 0;
}

void goggles_release(void *context, int fence)
{
  const uintptr_t v = (uintptr_t)context;
  const unsigned i = (unsigned)(v & 0xff);
  pthread_mutex_lock(&g.lock);
  if (i < OUTPUTS && g.o[i].out && g.o[i].gen == (uint32_t)(v >> 8)) {
    g.o[i].out = false;
    g.o[i].fence = fence;
    fence = -1;
  }
  pthread_mutex_unlock(&g.lock);
  if (fence >= 0) close(fence);
}
