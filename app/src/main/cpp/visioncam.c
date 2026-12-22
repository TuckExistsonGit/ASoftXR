// SPDX-License-Identifier: MIT
// libvisioncam.so: draws the camera's picture (a HardwareBuffer in the camera's own YUV format) on a Surface through a 3 x 3 matrix, for
// com.asoft.ios.VisionCameraView. In phone goggles each eye's half is drawn through the lens (HostedLens.viewAt). All calls come from that view's one thread, with the context current from nOpen to nClose.
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <GLES2/gl2ext.h>      // after gl3.h: it has no types of its own
#include <android/hardware_buffer_jni.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>

#define PARAMS 20                          // HostedLens.PARAMS
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "hosted", __VA_ARGS__)

struct camera_view {
  EGLDisplay display;
  EGLContext context;
  EGLSurface surface;
  GLuint program, texture;
  GLint matrix, lensed, lens, view, axis, scale, height;
  EGLImageKHR image;                       // of the picture drawn now
  GLsync drawn;                            // after the last draw: the GPU no longer reads the picture once it is signalled
  PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC client_buffer;
  PFNEGLCREATEIMAGEKHRPROC create_image;
  PFNEGLDESTROYIMAGEKHRPROC destroy_image;
  PFNGLEGLIMAGETARGETTEXTURE2DOESPROC image_texture;
};

// The whole view is one triangle. flat_at is the pixel's place in the view (-1 to 1, y up); in goggles the pixel's place in the guest's
// picture is worked out per pixel instead, as cpp/goggles.c does for the guest's picture (HostedLens.viewAt: the panel's pixels, y down).
static const char *VERTEX =
  "#version 300 es\n"
  "out highp vec2 flat_at;\n"
  "void main() {\n"
  "  vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);\n"
  "  flat_at = p;\n"
  "  gl_Position = vec4(p, 0.0, 1.0);\n"
  "}\n";
// t = matrix * (n, 1); the division by its third part is the perspective.
static const char *FRAGMENT =
  "#version 300 es\n"
  "#extension GL_OES_EGL_image_external_essl3 : require\n"
  "precision highp float;\n"
  "uniform samplerExternalOES picture;\n"
  "uniform mat3 matrix;\n"
  "uniform bool lensed;\n"
  "uniform vec4 lens;\n"                    // k1, k2, lens distances a panel pixel across and down
  "uniform vec2 view;\n"                    // the tangents of the guest picture's right and bottom edge in the goggles
  "uniform vec2 axis;\n"
  "uniform vec2 scale;\n"                   // panel pixels a pixel of this surface
  "uniform float height;\n"                 // of this surface: gl_FragCoord counts from the bottom here
  "in highp vec2 flat_at;\n"
  "out vec4 color;\n"
  "void main() {\n"
  "  vec2 n = flat_at;\n"
  "  if (lensed) {\n"
  "    vec2 d = (vec2(gl_FragCoord.x, height - gl_FragCoord.y) * scale - axis) * lens.zw;\n"
  "    float q = dot(d, d);\n"
  "    vec2 a = d * (1.0 + q * (lens.x + q * lens.y)) / view;\n"
  "    n = vec2(a.x, -a.y);\n"
  "  }\n"
  "  vec3 t = matrix * vec3(n, 1.0);\n"
  "  vec2 at = t.xy / max(t.z, 1e-6);\n"
  "  bool seen = t.z > 0.0 && all(greaterThanEqual(at, vec2(0.0))) && all(lessThanEqual(at, vec2(1.0)));\n"
  "  color = seen ? vec4(texture(picture, at).rgb, 1.0) : vec4(0.0, 0.0, 0.0, 1.0);\n"
  "}\n";

static GLuint shader(GLenum kind, const char *text)
{
  GLuint s = glCreateShader(kind);
  glShaderSource(s, 1, &text, NULL);
  glCompileShader(s);
  GLint ok = 0;
  glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
  if (ok) return s;
  char log[512] = "";
  glGetShaderInfoLog(s, sizeof log, NULL, log);
  LOGE("camera: shader: %s", log);
  glDeleteShader(s);
  return 0;
}

static bool program(struct camera_view *v)
{
  GLuint a = shader(GL_VERTEX_SHADER, VERTEX), b = shader(GL_FRAGMENT_SHADER, FRAGMENT);
  if (a && b) {
    v->program = glCreateProgram();
    glAttachShader(v->program, a);
    glAttachShader(v->program, b);
    glLinkProgram(v->program);
  }
  if (a) glDeleteShader(a);
  if (b) glDeleteShader(b);
  GLint ok = 0;
  if (v->program) glGetProgramiv(v->program, GL_LINK_STATUS, &ok);
  if (!ok) { LOGE("camera: the shaders were not linked"); return false; }
  v->matrix = glGetUniformLocation(v->program, "matrix");
  v->lensed = glGetUniformLocation(v->program, "lensed");
  v->lens = glGetUniformLocation(v->program, "lens");
  v->view = glGetUniformLocation(v->program, "view");
  v->axis = glGetUniformLocation(v->program, "axis");
  v->scale = glGetUniformLocation(v->program, "scale");
  v->height = glGetUniformLocation(v->program, "height");
  glGenTextures(1, &v->texture);
  glBindTexture(GL_TEXTURE_EXTERNAL_OES, v->texture);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
  return true;
}

// Waits until the GPU has done the last draw (long done: a picture lasts two draws and more), then lets the picture go.
static void drop_picture(struct camera_view *v)
{
  if (v->drawn) {
    if (glClientWaitSync(v->drawn, GL_SYNC_FLUSH_COMMANDS_BIT, 100000000) == GL_TIMEOUT_EXPIRED) glFinish();
    glDeleteSync(v->drawn);
    v->drawn = NULL;
  }
  if (v->image != EGL_NO_IMAGE_KHR) {
    v->destroy_image(v->display, v->image);
    v->image = EGL_NO_IMAGE_KHR;
  }
}

static void close_view(struct camera_view *v)
{
  if (v->context != EGL_NO_CONTEXT) {
    if (eglGetCurrentContext() == v->context) {
      drop_picture(v);
      if (v->texture) glDeleteTextures(1, &v->texture);
      if (v->program) glDeleteProgram(v->program);
      glFinish();
      eglMakeCurrent(v->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    }
    eglDestroyContext(v->display, v->context);
  }
  if (v->surface != EGL_NO_SURFACE) eglDestroySurface(v->display, v->surface);
  free(v);                                 // the display is the process's: other views draw with it
}

JNIEXPORT jlong JNICALL Java_com_asoft_ios_VisionCameraView_nOpen(JNIEnv *env, jclass type, jobject surface)
{
  (void)type;
  struct camera_view *v = calloc(1, sizeof *v);
  if (!v) return 0;
  v->context = EGL_NO_CONTEXT;
  v->surface = EGL_NO_SURFACE;
  v->image = EGL_NO_IMAGE_KHR;
  v->display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
  v->client_buffer = (PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC)eglGetProcAddress("eglGetNativeClientBufferANDROID");
  v->create_image = (PFNEGLCREATEIMAGEKHRPROC)eglGetProcAddress("eglCreateImageKHR");
  v->destroy_image = (PFNEGLDESTROYIMAGEKHRPROC)eglGetProcAddress("eglDestroyImageKHR");
  v->image_texture = (PFNGLEGLIMAGETARGETTEXTURE2DOESPROC)eglGetProcAddress("glEGLImageTargetTexture2DOES");
  const EGLint want[] = { EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_WINDOW_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8,
                          EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 0, EGL_DEPTH_SIZE, 0, EGL_NONE };
  const EGLint version[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
  EGLConfig config;
  EGLint count = 0, format = 0;
  ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
  const char *failed = NULL;
  if (!window) failed = "no window";
  else if (!v->client_buffer || !v->create_image || !v->destroy_image || !v->image_texture) failed = "no hardware buffer images";
  else if (!eglInitialize(v->display, NULL, NULL) || !eglChooseConfig(v->display, want, &config, 1, &count) || count < 1) failed = "no configuration";
  else {
    eglGetConfigAttrib(v->display, config, EGL_NATIVE_VISUAL_ID, &format);
    ANativeWindow_setBuffersGeometry(window, 0, 0, format);
    v->surface = eglCreateWindowSurface(v->display, config, window, NULL);
    v->context = eglCreateContext(v->display, config, EGL_NO_CONTEXT, version);
    if (v->surface == EGL_NO_SURFACE || v->context == EGL_NO_CONTEXT || !eglMakeCurrent(v->display, v->surface, v->surface, v->context)) failed = "no context";
    else if (!program(v)) failed = "no program";
  }
  if (window) ANativeWindow_release(window);
  if (failed) {
    LOGE("camera: GL: %s (0x%x)", failed, eglGetError());
    close_view(v);
    return 0;
  }
  return (jlong)(intptr_t)v;
}

JNIEXPORT jboolean JNICALL Java_com_asoft_ios_VisionCameraView_nPicture(JNIEnv *env, jclass type, jlong handle, jobject buffer)
{
  (void)type;
  struct camera_view *v = (struct camera_view *)(intptr_t)handle;
  if (!v) return JNI_FALSE;
  drop_picture(v);
  if (!buffer) return JNI_TRUE;
  AHardwareBuffer *b = AHardwareBuffer_fromHardwareBuffer(env, buffer);
  EGLClientBuffer client = b ? v->client_buffer(b) : NULL;
  const EGLint keep[] = { EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE };
  if (client) v->image = v->create_image(v->display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, client, keep);
  if (v->image == EGL_NO_IMAGE_KHR) return JNI_FALSE;
  glBindTexture(GL_TEXTURE_EXTERNAL_OES, v->texture);
  v->image_texture(GL_TEXTURE_EXTERNAL_OES, v->image);
  return glGetError() == GL_NO_ERROR;
}

JNIEXPORT jboolean JNICALL Java_com_asoft_ios_VisionCameraView_nDraw(JNIEnv *env, jclass type, jlong handle, jfloatArray matrix, jint width, jint height, jfloatArray lens)
{
  (void)type;
  struct camera_view *v = (struct camera_view *)(intptr_t)handle;
  if (!v) return JNI_FALSE;
  glViewport(0, 0, width, height);
  glClearColor(0, 0, 0, 1);
  glClear(GL_COLOR_BUFFER_BIT);
  if (matrix && v->image != EGL_NO_IMAGE_KHR && (*env)->GetArrayLength(env, matrix) == 9) {
    float m[9];
    (*env)->GetFloatArrayRegion(env, matrix, 0, 9, m);
    glUseProgram(v->program);
    glUniformMatrix3fv(v->matrix, 1, GL_TRUE, m);        // rows first
    glBindTexture(GL_TEXTURE_EXTERNAL_OES, v->texture);
    float p[PARAMS];
    const bool lensed = lens && (*env)->GetArrayLength(env, lens) == PARAMS;
    glUniform1i(v->lensed, lensed);
    if (!lensed) glDrawArrays(GL_TRIANGLES, 0, 3);
    else {
      (*env)->GetFloatArrayRegion(env, lens, 0, PARAMS, p);
      glUniform4f(v->lens, p[4], p[5], p[6], p[7]);
      glUniform2f(v->view, p[2], p[3]);
      glUniform2f(v->scale, p[0] / (float)width, p[1] / (float)height);
      glUniform1f(v->height, (float)height);
      glEnable(GL_SCISSOR_TEST);
      for (int eye = 0; eye < 2; eye++) {          // each eye's half of the panel, round its own lens axis
        glScissor(eye * (width / 2), 0, eye ? width - width / 2 : width / 2, height);
        glUniform2f(v->axis, p[8 + 6 * eye], p[9 + 6 * eye]);
        glDrawArrays(GL_TRIANGLES, 0, 3);
      }
      glDisable(GL_SCISSOR_TEST);
    }
    if (v->drawn) glDeleteSync(v->drawn);
    v->drawn = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
  }
  return eglSwapBuffers(v->display, v->surface) == EGL_TRUE;
}

JNIEXPORT void JNICALL Java_com_asoft_ios_VisionCameraView_nClose(JNIEnv *env, jclass type, jlong handle)
{
  (void)env; (void)type;
  if (handle) close_view((struct camera_view *)(intptr_t)handle);
}
