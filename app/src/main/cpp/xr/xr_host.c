// SPDX-License-Identifier: MIT
// Native OpenXR host for VisionVrActivity (Meta Quest 3 / 3S).
// Reuses xhd.c (display.sock SOCK_SEQPACKET protocol) and hwbuf.c (AHardwareBuffer ring).
// Zero CPU copies: samples the guest AHardwareBuffer via EGLImageKHR + GL_TEXTURE_2D and
// renders directly into the OpenXR swapchain FBO, presented as an XrCompositionLayerQuad.
//
// Logging rule: NEVER log head, hand, or controller positions/orientations. Counts & states only.
#define _GNU_SOURCE
#include "xr_host.h"
#include "xhd.h"
#include "hwbuf.h"

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <GLES2/gl2ext.h>
#include <android/hardware_buffer.h>
#include <android/log.h>
#include <errno.h>
#include <jni.h>
#include <math.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#define XR_USE_PLATFORM_ANDROID
#define XR_USE_GRAPHICS_API_OPENGL_ES
#include <openxr/openxr.h>
#include <openxr/openxr_platform.h>

#define TAG "asoftxr"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#define RING_BUFFERS 4
#define DEFAULT_GUEST_W 1920
#define DEFAULT_GUEST_H 1080
#define DEFAULT_GUEST_HZ 60
#define STAT_INTERVAL_FRAMES 300

static PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC p_get_native_client_buffer;
static PFNEGLCREATEIMAGEKHRPROC p_create_image;
static PFNEGLDESTROYIMAGEKHRPROC p_destroy_image;
static PFNGLEGLIMAGETARGETTEXTURE2DOESPROC p_image_texture;

struct ring_slot {
    struct hwbuf buf;
    EGLImageKHR image;
    GLuint tex;
    bool in_flight;
    uint32_t seq;
};

struct xr_state {
    JavaVM *vm;
    jobject callback_obj;
    jmethodID mid_pose;
    jmethodID mid_recentre;
    jmethodID mid_pointer;
    jmethodID mid_trigger;
    jmethodID mid_buttons;
    jmethodID mid_axes;
    jmethodID mid_state;

    pthread_t thread;
    volatile int stop;
    char sock_path[512];

    // OpenXR objects
    XrInstance instance;
    XrSystemId system_id;
    XrSession session;
    XrSessionState session_state;
    XrSpace local_space;
    XrSpace view_space;
    XrActionSet action_set;
    XrAction act_aim_pose;
    XrAction act_trigger;
    XrAction act_squeeze;
    XrAction act_stick;
    XrAction act_a;
    XrAction act_b;
    XrAction act_x;
    XrAction act_y;
    XrAction act_menu;
    XrAction act_haptic;
    XrPath hand_path[2];
    XrSpace hand_space[2];

    // Swapchain
    XrSwapchain swapchain;
    uint32_t sc_width;
    uint32_t sc_height;
    uint32_t sc_count;
    XrSwapchainImageOpenGLESKHR *sc_images;
    GLuint sc_fbo;

    // EGL / GLES3
    EGLDisplay egl_display;
    EGLConfig egl_config;
    EGLContext egl_context;
    EGLSurface egl_pbuffer;
    GLuint program;
    GLuint vao;
    GLint u_flip;

    // Display ring (from display.sock)
    int sock_fd;
    struct xhd_frame hello;
    bool ring_on;
    struct ring_slot ring[RING_BUFFERS];
    int newest_slot;
    uint32_t newest_seq;
    bool have_frame;

    // Controller state
    int active_hand;
    bool trigger_down[2];
    uint32_t prev_buttons;

    // Stats (safe to log: counts only)
    uint64_t frames_submitted;
    uint64_t frames_dropped;
    uint64_t guest_frames_rx;
};

static struct xr_state g_xr;

static const char *VERT_SRC =
    "#version 300 es\n"
    "out vec2 v_uv;\n"
    "uniform int u_flip;\n"
    "void main() {\n"
    "  vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);\n"
    "  vec2 uv = pos * 0.5 + 0.5;\n"
    "  v_uv = (u_flip != 0) ? vec2(uv.x, 1.0 - uv.y) : uv;\n"
    "  gl_Position = vec4(pos, 0.0, 1.0);\n"
    "}\n";

static const char *FRAG_SRC =
    "#version 300 es\n"
    "precision mediump float;\n"
    "in vec2 v_uv;\n"
    "uniform sampler2D u_tex;\n"
    "out vec4 o_color;\n"
    "void main() {\n"
    "  o_color = vec4(texture(u_tex, v_uv).rgb, 1.0);\n"
    "}\n";

static GLuint compile_shader(GLenum type, const char *src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, NULL);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[256];
        glGetShaderInfoLog(s, sizeof log, NULL, log);
        LOGE("shader compile failed: %s", log);
        glDeleteShader(s);
        return 0;
    }
    return s;
}

static bool init_gl_program(struct xr_state *x) {
    GLuint vs = compile_shader(GL_VERTEX_SHADER, VERT_SRC);
    GLuint fs = compile_shader(GL_FRAGMENT_SHADER, FRAG_SRC);
    if (!vs || !fs) {
        if (vs) glDeleteShader(vs);
        if (fs) glDeleteShader(fs);
        return false;
    }
    x->program = glCreateProgram();
    glAttachShader(x->program, vs);
    glAttachShader(x->program, fs);
    glLinkProgram(x->program);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(x->program, GL_LINK_STATUS, &ok);
    if (!ok) {
        LOGE("program link failed");
        glDeleteProgram(x->program);
        x->program = 0;
        return false;
    }
    x->u_flip = glGetUniformLocation(x->program, "u_flip");
    glGenVertexArrays(1, &x->vao);
    glGenFramebuffers(1, &x->sc_fbo);
    return true;
}

static bool init_egl(struct xr_state *x) {
    p_get_native_client_buffer = (PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC)
        eglGetProcAddress("eglGetNativeClientBufferANDROID");
    p_create_image = (PFNEGLCREATEIMAGEKHRPROC)eglGetProcAddress("eglCreateImageKHR");
    p_destroy_image = (PFNEGLDESTROYIMAGEKHRPROC)eglGetProcAddress("eglDestroyImageKHR");
    p_image_texture = (PFNGLEGLIMAGETARGETTEXTURE2DOESPROC)
        eglGetProcAddress("glEGLImageTargetTexture2DOES");

    x->egl_display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (x->egl_display == EGL_NO_DISPLAY || !eglInitialize(x->egl_display, NULL, NULL)) {
        LOGE("EGL init failed");
        return false;
    }
    const EGLint cfg_attr[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_NONE
    };
    EGLint num = 0;
    if (!eglChooseConfig(x->egl_display, cfg_attr, &x->egl_config, 1, &num) || num < 1) {
        LOGE("EGL chooseConfig failed");
        return false;
    }
    const EGLint ctx_attr[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
    x->egl_context = eglCreateContext(x->egl_display, x->egl_config, EGL_NO_CONTEXT, ctx_attr);
    if (x->egl_context == EGL_NO_CONTEXT) {
        LOGE("EGL createContext failed");
        return false;
    }
    const EGLint pb_attr[] = { EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE };
    x->egl_pbuffer = eglCreatePbufferSurface(x->egl_display, x->egl_config, pb_attr);
    if (!eglMakeCurrent(x->egl_display, x->egl_pbuffer, x->egl_pbuffer, x->egl_context)) {
        LOGE("EGL makeCurrent failed");
        return false;
    }
    return true;
}

static void destroy_ring(struct xr_state *x) {
    for (int i = 0; i < RING_BUFFERS; i++) {
        if (x->ring[i].tex) {
            glDeleteTextures(1, &x->ring[i].tex);
            x->ring[i].tex = 0;
        }
        if (x->ring[i].image != EGL_NO_IMAGE_KHR && x->egl_display != EGL_NO_DISPLAY && p_destroy_image) {
            p_destroy_image(x->egl_display, x->ring[i].image);
            x->ring[i].image = EGL_NO_IMAGE_KHR;
        }
        hwbuf_close_fd(&x->ring[i].buf);
        if (x->ring[i].buf.buffer) {
            AHardwareBuffer_release(x->ring[i].buf.buffer);
            x->ring[i].buf.buffer = NULL;
        }
        x->ring[i].in_flight = false;
    }
    x->ring_on = false;
    x->newest_slot = -1;
    if (x->sock_fd >= 0) {
        close(x->sock_fd);
        x->sock_fd = -1;
    }
    xhd_frame_close(&x->hello);
}

static void ring_send_release(struct xr_state *x, unsigned idx, uint32_t seq) {
    if (x->sock_fd < 0) return;
    struct xhd_message rel = { { 'X', 'H', 'D', 'R' }, idx, seq, 0, 0 };
    (void)xhd_send_fd(x->sock_fd, &rel, -1);
}

static bool try_connect_display(struct xr_state *x) {
    if (x->sock_fd >= 0 || x->sock_path[0] == '\0') return x->sock_fd >= 0;
    if (!p_get_native_client_buffer || !p_create_image || !p_image_texture) {
        LOGW("EGLImageKHR extensions unavailable");
        return false;
    }
    int fd = xhd_connect(x->sock_path, 0, &x->stop);
    if (fd < 0) return false;
    (void)xhd_send_panel(fd, DEFAULT_GUEST_W, DEFAULT_GUEST_H, DEFAULT_GUEST_HZ);
    if (xhd_recv_hello(fd, &x->hello, 1000) != 0) {
        close(fd);
        return false;
    }
    x->sock_fd = fd;
    uint32_t w = x->hello.width;
    uint32_t h = x->hello.height;
    uint64_t usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN;
    uint32_t made = 0;
    char why[128];
    for (uint32_t i = 0; i < RING_BUFFERS; i++) {
        struct ring_slot *s = &x->ring[i];
        s->image = EGL_NO_IMAGE_KHR;
        if (hwbuf_alloc(&s->buf, w, h, usage, why, sizeof why) != 0) {
            LOGW("hwbuf_alloc failed for slot %u: %s", i, why);
            break;
        }
        struct xhd_message b = { { 'X', 'H', 'D', 'B' }, i | XHD_BUFFER_RGBX, w, h, s->buf.stride };
        if (xhd_send_fd(fd, &b, s->buf.fd) != 0) {
            hwbuf_close_fd(&s->buf);
            AHardwareBuffer_release(s->buf.buffer);
            s->buf.buffer = NULL;
            break;
        }
        hwbuf_close_fd(&s->buf);
        EGLClientBuffer cb = p_get_native_client_buffer(s->buf.buffer);
        const EGLint iattr[] = { EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE };
        s->image = p_create_image(x->egl_display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, cb, iattr);
        if (s->image == EGL_NO_IMAGE_KHR) {
            AHardwareBuffer_release(s->buf.buffer);
            s->buf.buffer = NULL;
            break;
        }
        glGenTextures(1, &s->tex);
        glBindTexture(GL_TEXTURE_2D, s->tex);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        p_image_texture(GL_TEXTURE_2D, s->image);
        made++;
    }
    if (made == 0) {
        destroy_ring(x);
        return false;
    }
    struct xhd_message ready = { { 'X', 'H', 'D', 'G' }, made, 0, 0, 0 };
    struct xhd_message ans;
    if (xhd_send_fd(fd, &ready, -1) != 0 || xhd_wait_kind(fd, "XHDA", &ans, 2000) != 0 || ans.a == 0) {
        LOGW("display ring refused by engine");
        destroy_ring(x);
        return false;
    }
    x->ring_on = true;
    x->newest_slot = -1;
    LOGI("display ring connected: %ux%u, %u buffers (%s)", w, h, made, hwbuf_source());
    return true;
}

static void poll_display_ring(struct xr_state *x) {
    if (x->sock_fd < 0) {
        try_connect_display(x);
        return;
    }
    if (!x->ring_on) return;
    struct xhd_message m;
    for (;;) {
        ssize_t n = recv(x->sock_fd, &m, sizeof m, MSG_DONTWAIT);
        if (n < 0) {
            if (errno == EAGAIN || errno == EWOULDBLOCK) break;
            LOGI("display socket closed");
            destroy_ring(x);
            break;
        }
        if (n == 0) {
            LOGI("display socket EOF");
            destroy_ring(x);
            break;
        }
        if ((size_t)n < sizeof m) continue;
        if (!memcmp(m.magic, "XHDS", 4) && m.a < RING_BUFFERS) {
            int prev = x->newest_slot;
            uint32_t prev_seq = x->newest_seq;
            if (prev >= 0 && prev != (int)m.a) {
                ring_send_release(x, (unsigned)prev, prev_seq);
                x->frames_dropped++;
            }
            x->newest_slot = (int)m.a;
            x->newest_seq = m.b;
            x->have_frame = true;
            x->guest_frames_rx++;
        } else if (!memcmp(m.magic, "XHDX", 4)) {
            LOGI("display superseded by newer helper");
            destroy_ring(x);
            break;
        }
    }
}

static bool create_swapchain(struct xr_state *x, uint32_t w, uint32_t h) {
    if (x->swapchain != XR_NULL_HANDLE) {
        xrDestroySwapchain(x->swapchain);
        x->swapchain = XR_NULL_HANDLE;
    }
    free(x->sc_images);
    x->sc_images = NULL;
    x->sc_count = 0;

    XrSwapchainCreateInfo ci = { XR_TYPE_SWAPCHAIN_CREATE_INFO };
    ci.usageFlags = XR_SWAPCHAIN_USAGE_COLOR_ATTACHMENT_BIT | XR_SWAPCHAIN_USAGE_SAMPLED_BIT;
    ci.format = GL_RGBA8;
    ci.sampleCount = 1;
    ci.width = w;
    ci.height = h;
    ci.faceCount = 1;
    ci.arraySize = 1;
    ci.mipCount = 1;
    XrResult r = xrCreateSwapchain(x->session, &ci, &x->swapchain);
    if (XR_FAILED(r)) {
        LOGE("xrCreateSwapchain(%ux%u) failed: %d", w, h, (int)r);
        return false;
    }
    x->sc_width = w;
    x->sc_height = h;
    xrEnumerateSwapchainImages(x->swapchain, 0, &x->sc_count, NULL);
    x->sc_images = calloc(x->sc_count, sizeof(*x->sc_images));
    for (uint32_t i = 0; i < x->sc_count; i++) {
        x->sc_images[i].type = XR_TYPE_SWAPCHAIN_IMAGE_OPENGL_ES_KHR;
    }
    xrEnumerateSwapchainImages(x->swapchain, x->sc_count, &x->sc_count,
                               (XrSwapchainImageBaseHeader *)x->sc_images);
    LOGI("swapchain created: %ux%u (%u images)", w, h, x->sc_count);
    return true;
}

static XrResult make_action(XrActionSet set, XrActionType type, const char *name,
                            const char *loc_name, uint32_t n_sub, const XrPath *subs, XrAction *out) {
    XrActionCreateInfo ci = { XR_TYPE_ACTION_CREATE_INFO };
    ci.actionType = type;
    strncpy(ci.actionName, name, XR_MAX_ACTION_NAME_SIZE - 1);
    strncpy(ci.localizedActionName, loc_name, XR_MAX_LOCALIZED_ACTION_NAME_SIZE - 1);
    ci.countSubactionPaths = n_sub;
    ci.subactionPaths = subs;
    return xrCreateAction(set, &ci, out);
}

static bool init_actions(struct xr_state *x) {
    XrActionSetCreateInfo asci = { XR_TYPE_ACTION_SET_CREATE_INFO };
    strcpy(asci.actionSetName, "asoftxr_input");
    strcpy(asci.localizedActionSetName, "ASoftXR Input");
    if (XR_FAILED(xrCreateActionSet(x->instance, &asci, &x->action_set))) return false;

    xrStringToPath(x->instance, "/user/hand/left", &x->hand_path[0]);
    xrStringToPath(x->instance, "/user/hand/right", &x->hand_path[1]);

    make_action(x->action_set, XR_ACTION_TYPE_POSE_INPUT, "aim_pose", "Aim Pose", 2, x->hand_path, &x->act_aim_pose);
    make_action(x->action_set, XR_ACTION_TYPE_FLOAT_INPUT, "trigger", "Trigger", 2, x->hand_path, &x->act_trigger);
    make_action(x->action_set, XR_ACTION_TYPE_FLOAT_INPUT, "squeeze", "Squeeze", 2, x->hand_path, &x->act_squeeze);
    make_action(x->action_set, XR_ACTION_TYPE_VECTOR2F_INPUT, "thumbstick", "Thumbstick", 2, x->hand_path, &x->act_stick);
    make_action(x->action_set, XR_ACTION_TYPE_BOOLEAN_INPUT, "a_click", "A Click", 0, NULL, &x->act_a);
    make_action(x->action_set, XR_ACTION_TYPE_BOOLEAN_INPUT, "b_click", "B Click", 0, NULL, &x->act_b);
    make_action(x->action_set, XR_ACTION_TYPE_BOOLEAN_INPUT, "x_click", "X Click", 0, NULL, &x->act_x);
    make_action(x->action_set, XR_ACTION_TYPE_BOOLEAN_INPUT, "y_click", "Y Click", 0, NULL, &x->act_y);
    make_action(x->action_set, XR_ACTION_TYPE_BOOLEAN_INPUT, "menu_click", "Menu Click", 0, NULL, &x->act_menu);
    make_action(x->action_set, XR_ACTION_TYPE_VIBRATION_OUTPUT, "haptic", "Haptic", 2, x->hand_path, &x->act_haptic);

    const char *paths[] = {
        "/user/hand/left/input/aim/pose",
        "/user/hand/right/input/aim/pose",
        "/user/hand/left/input/trigger/value",
        "/user/hand/right/input/trigger/value",
        "/user/hand/left/input/squeeze/value",
        "/user/hand/right/input/squeeze/value",
        "/user/hand/left/input/thumbstick",
        "/user/hand/right/input/thumbstick",
        "/user/hand/right/input/a/click",
        "/user/hand/right/input/b/click",
        "/user/hand/left/input/x/click",
        "/user/hand/left/input/y/click",
        "/user/hand/left/input/menu/click",
        "/user/hand/left/output/haptic",
        "/user/hand/right/output/haptic",
    };
    XrAction actions[] = {
        x->act_aim_pose, x->act_aim_pose,
        x->act_trigger, x->act_trigger,
        x->act_squeeze, x->act_squeeze,
        x->act_stick, x->act_stick,
        x->act_a, x->act_b, x->act_x, x->act_y, x->act_menu,
        x->act_haptic, x->act_haptic,
    };
    XrActionSuggestedBinding bindings[15];
    for (int i = 0; i < 15; i++) {
        bindings[i].action = actions[i];
        xrStringToPath(x->instance, paths[i], &bindings[i].binding);
    }
    XrPath profile;
    xrStringToPath(x->instance, "/interaction_profiles/oculus/touch_controller", &profile);
    XrInteractionProfileSuggestedBinding sb = { XR_TYPE_INTERACTION_PROFILE_SUGGESTED_BINDING };
    sb.interactionProfile = profile;
    sb.suggestedBindings = bindings;
    sb.countSuggestedBindings = 15;
    if (XR_FAILED(xrSuggestInteractionProfileBindings(x->instance, &sb))) {
        LOGW("suggestInteractionProfileBindings failed for oculus/touch_controller");
        return false;
    }
    XrSessionActionSetsAttachInfo attach = { XR_TYPE_SESSION_ACTION_SETS_ATTACH_INFO };
    attach.countActionSets = 1;
    attach.actionSets = &x->action_set;
    if (XR_FAILED(xrAttachSessionActionSets(x->session, &attach))) return false;

    for (int h = 0; h < 2; h++) {
        XrActionSpaceCreateInfo sp = { XR_TYPE_ACTION_SPACE_CREATE_INFO };
        sp.action = x->act_aim_pose;
        sp.subactionPath = x->hand_path[h];
        sp.poseInActionSpace.orientation.w = 1.0f;
        xrCreateActionSpace(x->session, &sp, &x->hand_space[h]);
    }
    return true;
}

static void haptic_tick(struct xr_state *x, int hand) {
    XrHapticVibration vib = { XR_TYPE_HAPTIC_VIBRATION };
    vib.duration = 20000000LL; // 20 ms
    vib.frequency = XR_FREQUENCY_UNSPECIFIED;
    vib.amplitude = 0.5f;
    XrHapticActionInfo hi = { XR_TYPE_HAPTIC_ACTION_INFO };
    hi.action = x->act_haptic;
    hi.subactionPath = x->hand_path[hand];
    xrApplyHapticFeedback(x->session, &hi, (XrHapticBaseHeader *)&vib);
}

// Ray-quad intersection against quad at (0, 0, -QUAD_DISTANCE_M) of size (quad_w, quad_h) facing +Z.
static bool intersect_quad(const XrPosef *pose, float quad_w, float quad_h, float *out_u, float *out_v) {
    // Rotate (0, 0, -1) by quaternion pose->orientation to get forward ray direction.
    float qx = pose->orientation.x, qy = pose->orientation.y;
    float qz = pose->orientation.z, qw = pose->orientation.w;
    // q * (0,0,-1) * q^-1
    float dx = -2.0f * (qx * qz + qw * qy);
    float dy = -2.0f * (qy * qz - qw * qx);
    float dz = -(1.0f - 2.0f * (qx * qx + qy * qy));
    if (dz >= -1e-4f) return false;
    float t = (-XR_HOST_QUAD_DISTANCE_M - pose->position.z) / dz;
    if (t <= 0.0f) return false;
    float hx = pose->position.x + dx * t;
    float hy = pose->position.y + dy * t;
    float u = hx / quad_w + 0.5f;
    float v = 0.5f - hy / quad_h;
    if (u < 0.0f || u > 1.0f || v < 0.0f || v > 1.0f) return false;
    *out_u = u;
    *out_v = v;
    return true;
}

static int32_t to_fp16(float v) {
    double d = (double)v * (double)XR_HOST_FP_SCALE;
    if (d > 2147483000.0) d = 2147483000.0;
    if (d < -2147483000.0) d = -2147483000.0;
    return (int32_t)llround(d);
}

static void poll_controllers(struct xr_state *x, JNIEnv *env, XrTime time, float quad_w, float quad_h) {
    XrActiveActionSet active = { x->action_set, XR_NULL_PATH };
    XrActionsSyncInfo sync = { XR_TYPE_ACTIONS_SYNC_INFO };
    sync.countActiveActionSets = 1;
    sync.activeActionSets = &active;
    if (XR_FAILED(xrSyncActions(x->session, &sync))) return;

    // Trigger values determine active hand (whichever hand last pulled trigger > 0.6).
    for (int h = 0; h < 2; h++) {
        XrActionStateGetInfo gi = { XR_TYPE_ACTION_STATE_GET_INFO };
        gi.action = x->act_trigger;
        gi.subactionPath = x->hand_path[h];
        XrActionStateFloat tf = { XR_TYPE_ACTION_STATE_FLOAT };
        if (XR_SUCCEEDED(xrGetActionStateFloat(x->session, &gi, &tf)) && tf.isActive) {
            if (!x->trigger_down[h] && tf.currentState > XR_HOST_TRIGGER_PRESS) {
                x->trigger_down[h] = true;
                x->active_hand = h;
                haptic_tick(x, h);
                (*env)->CallVoidMethod(env, x->callback_obj, x->mid_trigger, (jboolean)JNI_TRUE);
            } else if (x->trigger_down[h] && tf.currentState < XR_HOST_TRIGGER_RELEASE) {
                x->trigger_down[h] = false;
                if (x->active_hand == h) {
                    (*env)->CallVoidMethod(env, x->callback_obj, x->mid_trigger, (jboolean)JNI_FALSE);
                }
            }
        }
    }

    // Active hand aim ray -> quad UV.
    XrSpaceLocation aim = { XR_TYPE_SPACE_LOCATION };
    if (XR_SUCCEEDED(xrLocateSpace(x->hand_space[x->active_hand], x->local_space, time, &aim)) &&
        (aim.locationFlags & XR_SPACE_LOCATION_POSITION_VALID_BIT) &&
        (aim.locationFlags & XR_SPACE_LOCATION_ORIENTATION_VALID_BIT)) {
        float u = 0.5f, v = 0.5f;
        bool on_quad = intersect_quad(&aim.pose, quad_w, quad_h, &u, &v);
        (*env)->CallVoidMethod(env, x->callback_obj, x->mid_pointer, (jfloat)u, (jfloat)v, (jboolean)on_quad);
    }

    // Grip & thumbsticks.
    float lx = 0, ly = 0, rx = 0, ry = 0;
    bool grip_any = false;
    for (int h = 0; h < 2; h++) {
        XrActionStateGetInfo gi = { XR_TYPE_ACTION_STATE_GET_INFO };
        gi.subactionPath = x->hand_path[h];
        gi.action = x->act_squeeze;
        XrActionStateFloat sf = { XR_TYPE_ACTION_STATE_FLOAT };
        if (XR_SUCCEEDED(xrGetActionStateFloat(x->session, &gi, &sf)) && sf.isActive && sf.currentState > 0.5f) {
            grip_any = true;
        }
        gi.action = x->act_stick;
        XrActionStateVector2f sv = { XR_TYPE_ACTION_STATE_VECTOR2F };
        if (XR_SUCCEEDED(xrGetActionStateVector2f(x->session, &gi, &sv)) && sv.isActive) {
            if (h == 0) { lx = sv.currentState.x; ly = sv.currentState.y; }
            else { rx = sv.currentState.x; ry = sv.currentState.y; }
        }
    }
    (*env)->CallVoidMethod(env, x->callback_obj, x->mid_axes, lx, ly, rx, ry, (jboolean)grip_any);

    // Digital buttons (edge-triggered in Java via mask).
    uint32_t mask = grip_any ? XR_HOST_BTN_GRIP : 0;
    struct { XrAction a; uint32_t bit; } btns[] = {
        { x->act_a, XR_HOST_BTN_A },
        { x->act_b, XR_HOST_BTN_B },
        { x->act_x, XR_HOST_BTN_X },
        { x->act_y, XR_HOST_BTN_Y },
        { x->act_menu, XR_HOST_BTN_MENU },
    };
    for (int i = 0; i < 5; i++) {
        XrActionStateGetInfo gi = { XR_TYPE_ACTION_STATE_GET_INFO };
        gi.action = btns[i].a;
        XrActionStateBoolean sb = { XR_TYPE_ACTION_STATE_BOOLEAN };
        if (XR_SUCCEEDED(xrGetActionStateBoolean(x->session, &gi, &sb)) && sb.isActive && sb.currentState) {
            mask |= btns[i].bit;
        }
    }
    if (mask != x->prev_buttons) {
        x->prev_buttons = mask;
        (*env)->CallVoidMethod(env, x->callback_obj, x->mid_buttons, (jint)mask);
    }
}

static void poll_events(struct xr_state *x, JNIEnv *env) {
    XrEventDataBuffer ev;
    for (;;) {
        ev.type = XR_TYPE_EVENT_DATA_BUFFER;
        ev.next = NULL;
        XrResult r = xrPollEvent(x->instance, &ev);
        if (r != XR_SUCCESS) break;
        if (ev.type == XR_TYPE_EVENT_DATA_SESSION_STATE_CHANGED) {
            XrEventDataSessionStateChanged *sc = (XrEventDataSessionStateChanged *)&ev;
            x->session_state = sc->state;
            LOGI("session state -> %d", (int)sc->state);
            if (sc->state == XR_SESSION_STATE_READY) {
                XrSessionBeginInfo bi = { XR_TYPE_SESSION_BEGIN_INFO };
                bi.primaryViewConfigurationType = XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
                if (XR_SUCCEEDED(xrBeginSession(x->session, &bi))) {
                    LOGI("xrBeginSession OK");
                }
            } else if (sc->state == XR_SESSION_STATE_STOPPING) {
                xrEndSession(x->session);
            } else if (sc->state == XR_SESSION_STATE_EXITING || sc->state == XR_SESSION_STATE_LOSS_PENDING) {
                x->stop = 1;
            }
            (*env)->CallVoidMethod(env, x->callback_obj, x->mid_state, (jint)sc->state);
        } else if (ev.type == XR_TYPE_EVENT_DATA_REFERENCE_SPACE_CHANGE_PENDING) {
            LOGI("reference space change pending -> recentre");
            (*env)->CallVoidMethod(env, x->callback_obj, x->mid_recentre);
        }
    }
}

static void render_frame_to_swapchain(struct xr_state *x, uint32_t img_idx) {
    glBindFramebuffer(GL_FRAMEBUFFER, x->sc_fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D,
                           x->sc_images[img_idx].image, 0);
    glViewport(0, 0, (GLsizei)x->sc_width, (GLsizei)x->sc_height);
    if (x->have_frame && x->newest_slot >= 0 && x->ring[x->newest_slot].tex) {
        glUseProgram(x->program);
        glUniform1i(x->u_flip, 1);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, x->ring[x->newest_slot].tex);
        glBindVertexArray(x->vao);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    } else {
        // No guest frame yet: submit black so the Quest compositor never stalls.
        glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
}

static void *xr_main(void *arg) {
    struct xr_state *x = arg;
    JNIEnv *env = NULL;
    if ((*x->vm)->AttachCurrentThread(x->vm, &env, NULL) != JNI_OK) {
        LOGE("AttachCurrentThread failed");
        return NULL;
    }

    if (!eglMakeCurrent(x->egl_display, x->egl_pbuffer, x->egl_pbuffer, x->egl_context)) {
        LOGE("EGL makeCurrent on XR thread failed");
        goto done;
    }
    if (!init_gl_program(x)) goto done;

    uint32_t gw = DEFAULT_GUEST_W, gh = DEFAULT_GUEST_H;
    if (!create_swapchain(x, gw, gh)) goto done;
    init_actions(x);

    LOGI("OpenXR frame loop started");
    while (!x->stop) {
        poll_events(x, env);
        if (x->session_state < XR_SESSION_STATE_READY ||
            x->session_state == XR_SESSION_STATE_STOPPING ||
            x->session_state == XR_SESSION_STATE_EXITING ||
            x->session_state == XR_SESSION_STATE_LOSS_PENDING) {
            usleep(10000);
            continue;
        }

        poll_display_ring(x);
        if (x->have_frame && x->hello.width > 0 && x->hello.height > 0 &&
            (x->hello.width != x->sc_width || x->hello.height != x->sc_height)) {
            create_swapchain(x, x->hello.width, x->hello.height);
        }

        XrFrameWaitInfo wi = { XR_TYPE_FRAME_WAIT_INFO };
        XrFrameState fs = { XR_TYPE_FRAME_STATE };
        if (XR_FAILED(xrWaitFrame(x->session, &wi, &fs))) {
            usleep(5000);
            continue;
        }
        XrFrameBeginInfo bi = { XR_TYPE_FRAME_BEGIN_INFO };
        if (XR_FAILED(xrBeginFrame(x->session, &bi))) continue;

        float aspect = (x->sc_width > 0 && x->sc_height > 0)
            ? (float)x->sc_height / (float)x->sc_width
            : (9.0f / 16.0f);
        float quad_w = XR_HOST_QUAD_WIDTH_M;
        float quad_h = quad_w * aspect;

        // Head pose: VIEW in LOCAL (already right-handed, x right, y up, -z ahead).
        XrSpaceLocation view_loc = { XR_TYPE_SPACE_LOCATION };
        if (XR_SUCCEEDED(xrLocateSpace(x->view_space, x->local_space, fs.predictedDisplayTime, &view_loc)) &&
            (view_loc.locationFlags & XR_SPACE_LOCATION_ORIENTATION_VALID_BIT)) {
            const XrQuaternionf *q = &view_loc.pose.orientation;
            const XrVector3f *p = &view_loc.pose.position;
            (*env)->CallVoidMethod(env, x->callback_obj, x->mid_pose,
                                   to_fp16(q->w), to_fp16(q->x), to_fp16(q->y), to_fp16(q->z),
                                   to_fp16(p->x), to_fp16(p->y), to_fp16(p->z));
        }

        if (x->session_state == XR_SESSION_STATE_FOCUSED) {
            poll_controllers(x, env, fs.predictedDisplayTime, quad_w, quad_h);
        }

        XrCompositionLayerQuad quad = { XR_TYPE_COMPOSITION_LAYER_QUAD };
        quad.layerFlags = 0;
        quad.space = x->local_space;
        quad.eyeVisibility = XR_EYE_VISIBILITY_BOTH;
        quad.pose.orientation.w = 1.0f;
        quad.pose.position.x = 0.0f;
        quad.pose.position.y = 0.0f;
        quad.pose.position.z = -XR_HOST_QUAD_DISTANCE_M;
        quad.size.width = quad_w;
        quad.size.height = quad_h;

        uint32_t img_idx = 0;
        XrSwapchainImageAcquireInfo ai = { XR_TYPE_SWAPCHAIN_IMAGE_ACQUIRE_INFO };
        if (fs.shouldRender && XR_SUCCEEDED(xrAcquireSwapchainImage(x->swapchain, &ai, &img_idx))) {
            XrSwapchainImageWaitInfo wii = { XR_TYPE_SWAPCHAIN_IMAGE_WAIT_INFO };
            wii.timeout = XR_INFINITE_DURATION;
            xrWaitSwapchainImage(x->swapchain, &wii);
            render_frame_to_swapchain(x, img_idx);
            XrSwapchainImageReleaseInfo ri = { XR_TYPE_SWAPCHAIN_IMAGE_RELEASE_INFO };
            xrReleaseSwapchainImage(x->swapchain, &ri);
            quad.subImage.swapchain = x->swapchain;
            quad.subImage.imageRect.offset.x = 0;
            quad.subImage.imageRect.offset.y = 0;
            quad.subImage.imageRect.extent.width = (int32_t)x->sc_width;
            quad.subImage.imageRect.extent.height = (int32_t)x->sc_height;
        }

        const XrCompositionLayerBaseHeader *layers[] = { (XrCompositionLayerBaseHeader *)&quad };
        XrFrameEndInfo ei = { XR_TYPE_FRAME_END_INFO };
        ei.displayTime = fs.predictedDisplayTime;
        ei.environmentBlendMode = XR_ENVIRONMENT_BLEND_MODE_OPAQUE;
        ei.layerCount = fs.shouldRender ? 1 : 0;
        ei.layers = layers;
        xrEndFrame(x->session, &ei);

        x->frames_submitted++;
        if (x->frames_submitted % STAT_INTERVAL_FRAMES == 0) {
            LOGI("frames=%llu guest_rx=%llu dropped=%llu state=%d",
                 (unsigned long long)x->frames_submitted,
                 (unsigned long long)x->guest_frames_rx,
                 (unsigned long long)x->frames_dropped,
                 (int)x->session_state);
        }
    }

done:
    destroy_ring(x);
    if (x->swapchain != XR_NULL_HANDLE) { xrDestroySwapchain(x->swapchain); x->swapchain = XR_NULL_HANDLE; }
    free(x->sc_images); x->sc_images = NULL;
    for (int h = 0; h < 2; h++) {
        if (x->hand_space[h] != XR_NULL_HANDLE) { xrDestroySpace(x->hand_space[h]); x->hand_space[h] = XR_NULL_HANDLE; }
    }
    if (x->action_set != XR_NULL_HANDLE) { xrDestroyActionSet(x->action_set); x->action_set = XR_NULL_HANDLE; }
    if (x->local_space != XR_NULL_HANDLE) { xrDestroySpace(x->local_space); x->local_space = XR_NULL_HANDLE; }
    if (x->view_space != XR_NULL_HANDLE) { xrDestroySpace(x->view_space); x->view_space = XR_NULL_HANDLE; }
    if (x->session != XR_NULL_HANDLE) { xrDestroySession(x->session); x->session = XR_NULL_HANDLE; }
    if (x->instance != XR_NULL_HANDLE) { xrDestroyInstance(x->instance); x->instance = XR_NULL_HANDLE; }
    if (x->egl_display != EGL_NO_DISPLAY) {
        if (x->sc_fbo) glDeleteFramebuffers(1, &x->sc_fbo);
        if (x->vao) glDeleteVertexArrays(1, &x->vao);
        if (x->program) glDeleteProgram(x->program);
        eglMakeCurrent(x->egl_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (x->egl_pbuffer != EGL_NO_SURFACE) eglDestroySurface(x->egl_display, x->egl_pbuffer);
        if (x->egl_context != EGL_NO_CONTEXT) eglDestroyContext(x->egl_display, x->egl_context);
        eglTerminate(x->egl_display);
    }
    (*x->vm)->DetachCurrentThread(x->vm);
    return NULL;
}

JNIEXPORT jboolean JNICALL
Java_com_asoft_ios_VisionVrActivity_nStart(JNIEnv *env, jobject thiz, jobject activity, jstring sock_path) {
    memset(&g_xr, 0, sizeof g_xr);
    g_xr.sock_fd = -1;
    g_xr.newest_slot = -1;
    g_xr.egl_display = EGL_NO_DISPLAY;
    g_xr.egl_context = EGL_NO_CONTEXT;
    g_xr.egl_pbuffer = EGL_NO_SURFACE;
    (*env)->GetJavaVM(env, &g_xr.vm);
    g_xr.callback_obj = (*env)->NewGlobalRef(env, thiz);

    jclass cls = (*env)->GetObjectClass(env, thiz);
    g_xr.mid_pose = (*env)->GetMethodID(env, cls, "onXrPose", "(IIIIIII)V");
    g_xr.mid_recentre = (*env)->GetMethodID(env, cls, "onXrRecentre", "()V");
    g_xr.mid_pointer = (*env)->GetMethodID(env, cls, "onXrPointer", "(FFZ)V");
    g_xr.mid_trigger = (*env)->GetMethodID(env, cls, "onXrTrigger", "(Z)V");
    g_xr.mid_buttons = (*env)->GetMethodID(env, cls, "onXrButtons", "(I)V");
    g_xr.mid_axes = (*env)->GetMethodID(env, cls, "onXrAxes", "(FFFFZ)V");
    g_xr.mid_state = (*env)->GetMethodID(env, cls, "onXrState", "(I)V");

    if (sock_path) {
        const char *p = (*env)->GetStringUTFChars(env, sock_path, NULL);
        strncpy(g_xr.sock_path, p, sizeof g_xr.sock_path - 1);
        (*env)->ReleaseStringUTFChars(env, sock_path, p);
    }

    // Initialize Khronos Android loader.
    PFN_xrInitializeLoaderKHR init_loader = NULL;
    xrGetInstanceProcAddr(XR_NULL_HANDLE, "xrInitializeLoaderKHR", (PFN_xrVoidFunction *)&init_loader);
    if (init_loader) {
        XrLoaderInitInfoAndroidKHR li = { XR_TYPE_LOADER_INIT_INFO_ANDROID_KHR };
        li.applicationVM = g_xr.vm;
        li.applicationContext = activity;
        init_loader((XrLoaderInitInfoBaseHeaderKHR *)&li);
    }

    const char *exts[] = {
        XR_KHR_ANDROID_CREATE_INSTANCE_EXTENSION_NAME,
        XR_KHR_OPENGL_ES_ENABLE_EXTENSION_NAME,
    };
    XrInstanceCreateInfoAndroidKHR aci = { XR_TYPE_INSTANCE_CREATE_INFO_ANDROID_KHR };
    aci.applicationVM = g_xr.vm;
    aci.applicationActivity = activity;
    XrInstanceCreateInfo ici = { XR_TYPE_INSTANCE_CREATE_INFO };
    ici.next = &aci;
    strcpy(ici.applicationInfo.applicationName, "ASoftXR");
    ici.applicationInfo.applicationVersion = 1;
    strcpy(ici.applicationInfo.engineName, "xnuhost");
    ici.applicationInfo.engineVersion = 1;
    ici.applicationInfo.apiVersion = XR_CURRENT_API_VERSION;
    ici.enabledExtensionCount = 2;
    ici.enabledExtensionNames = exts;

    XrResult r = xrCreateInstance(&ici, &g_xr.instance);
    if (XR_FAILED(r)) {
        LOGE("xrCreateInstance failed: %d", (int)r);
        return JNI_FALSE;
    }

    XrSystemGetInfo sgi = { XR_TYPE_SYSTEM_GET_INFO };
    sgi.formFactor = XR_FORM_FACTOR_HEAD_MOUNTED_DISPLAY;
    if (XR_FAILED(xrGetSystem(g_xr.instance, &sgi, &g_xr.system_id))) {
        LOGE("xrGetSystem failed");
        xrDestroyInstance(g_xr.instance);
        g_xr.instance = XR_NULL_HANDLE;
        return JNI_FALSE;
    }

    // Required query before xrCreateSession for OpenGL ES.
    PFN_xrGetOpenGLESGraphicsRequirementsKHR get_req = NULL;
    xrGetInstanceProcAddr(g_xr.instance, "xrGetOpenGLESGraphicsRequirementsKHR",
                          (PFN_xrVoidFunction *)&get_req);
    if (get_req) {
        XrGraphicsRequirementsOpenGLESKHR req = { XR_TYPE_GRAPHICS_REQUIREMENTS_OPENGL_ES_KHR };
        get_req(g_xr.instance, g_xr.system_id, &req);
    }

    if (!init_egl(&g_xr)) {
        LOGE("EGL setup failed on main thread");
        return JNI_FALSE;
    }
    XrGraphicsBindingOpenGLESAndroidKHR gb = { XR_TYPE_GRAPHICS_BINDING_OPENGL_ES_ANDROID_KHR };
    gb.display = g_xr.egl_display;
    gb.config = g_xr.egl_config;
    gb.context = g_xr.egl_context;
    XrSessionCreateInfo sci = { XR_TYPE_SESSION_CREATE_INFO };
    sci.next = &gb;
    sci.systemId = g_xr.system_id;
    r = xrCreateSession(g_xr.instance, &sci, &g_xr.session);
    // Release context from caller thread; xr_main will bind its own.
    eglMakeCurrent(g_xr.egl_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (XR_FAILED(r)) {
        LOGE("xrCreateSession failed: %d", (int)r);
        return JNI_FALSE;
    }

    XrReferenceSpaceCreateInfo rsci = { XR_TYPE_REFERENCE_SPACE_CREATE_INFO };
    rsci.poseInReferenceSpace.orientation.w = 1.0f;
    rsci.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_LOCAL;
    xrCreateReferenceSpace(g_xr.session, &rsci, &g_xr.local_space);
    rsci.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_VIEW;
    xrCreateReferenceSpace(g_xr.session, &rsci, &g_xr.view_space);

    if (pthread_create(&g_xr.thread, NULL, xr_main, &g_xr) != 0) {
        LOGE("pthread_create failed");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_asoft_ios_VisionVrActivity_nStop(JNIEnv *env, jobject thiz) {
    (void)thiz;
    g_xr.stop = 1;
    if (g_xr.thread) {
        pthread_join(g_xr.thread, NULL);
        g_xr.thread = 0;
    }
    if (g_xr.callback_obj) {
        (*env)->DeleteGlobalRef(env, g_xr.callback_obj);
        g_xr.callback_obj = NULL;
    }
}
