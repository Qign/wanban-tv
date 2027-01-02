/*
 * A3: libretro FCEUmm adapter.
 *
 * The core is shipped as a prebuilt shared object (jniLibs/arm64-v8a) and is
 * dlopen'ed at runtime, so this bridge only owns the libretro callback contract:
 * environment, video, audio, input, and savestate. No NES emulation lives here.
 *
 * IMPORTANT: exported JNI symbols below are named after the Java class
 * {@code tv.wanban.service.nes.NesCore} (v0.4.0.7). If that class moves to a
 * different package, rename every Java_tv_wanban_service_nes_NesCore_* symbol
 * here AND rebuild libwanban_nes.so with the NDK, otherwise the JVM throws
 * UnsatisfiedLinkError ("No implementation found") the moment the core is used.
 */

#include <jni.h>
#include <dlfcn.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include <setjmp.h>
#include <signal.h>

#define LOG_TAG "wanban-nes"
/* Soname of the bundled FCEUmm core; used as the fallback dlopen handle. */
#define CORE_SONAME "libfceumm_libretro_android.so"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define FB_W 256
#define FB_H 240

/* ---------------------------------------------------------------------------
 * v0.2.5.1: 原生崩溃守护。
 *
 * 真机上「打开 FC 游戏直接闪退」很可能是核心内部非法内存访问（SIGSEGV/SIGBUS），
 * Java 层 try/catch 完全兜不住。这里在调用核心前后装一个信号守卫：崩溃发生在守卫
 * 区间内就 siglongjmp 回 JNI 函数并返回失败码，由 Java 层回大厅并写日志；崩在守卫
 * 之外（或守护未武装）时恢复默认处理，仍然交给系统出 tombstone，不掩盖其它问题。
 * ------------------------------------------------------------------------- */
static sigjmp_buf g_fault_jmp;
static volatile sig_atomic_t g_fault_armed = 0;
static volatile sig_atomic_t g_fault_signal = 0;
static int g_guard_installed = 0;
static struct sigaction g_prev_segv;
static struct sigaction g_prev_bus;

static void fault_handler(int sig, siginfo_t *info, void *ctx) {
    (void) info;
    (void) ctx;
    if (g_fault_armed) {
        g_fault_signal = sig;
        g_fault_armed = 0;
        siglongjmp(g_fault_jmp, 1);
    }
    /* 不在核心调用区间：还原默认处理并重新抛出，保持原有崩溃表现。 */
    sigaction(sig, (sig == SIGBUS) ? &g_prev_bus : &g_prev_segv, NULL);
    raise(sig);
}

static void guard_install(void) {
    if (g_guard_installed) {
        return;
    }
    g_guard_installed = 1;
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = fault_handler;
    sa.sa_flags = SA_SIGINFO;
    sigemptyset(&sa.sa_mask);
    sigaction(SIGSEGV, &sa, &g_prev_segv);
    sigaction(SIGBUS, &sa, &g_prev_bus);
}


/* ---- libretro ABI (only the pieces the core actually touches) ---- */

struct retro_game_info {
    const char *path;
    const void *data;
    size_t size;
    const char *meta;
};

struct retro_game_geometry {
    unsigned base_width;
    unsigned base_height;
    unsigned max_width;
    unsigned max_height;
    float aspect_ratio;
};

struct retro_system_timing {
    double fps;
    double sample_rate;
};

struct retro_system_av_info {
    struct retro_game_geometry geometry;
    struct retro_system_timing timing;
};

struct retro_log_callback {
    void (*log)(int level, const char *fmt, ...);
};

struct retro_system_info {
    const char *library_name;
    const char *library_version;
    const char *valid_extensions;
    bool need_fullpath;
    bool block_extract;
};

enum {
    RETRO_PIXEL_FORMAT_0RGB1555 = 0,
    RETRO_PIXEL_FORMAT_XRGB8888 = 1,
    RETRO_PIXEL_FORMAT_RGB565 = 2
};

enum {
    ENV_SET_ROTATION = 1,
    ENV_GET_OVERSCAN = 2,
    ENV_GET_CAN_DUPE = 3,
    ENV_SET_MESSAGE = 6,
    ENV_SHUTDOWN = 7,
    ENV_SET_PERFORMANCE_LEVEL = 8,
    ENV_GET_SYSTEM_DIRECTORY = 9,
    ENV_SET_PIXEL_FORMAT = 10,
    ENV_SET_INPUT_DESCRIPTORS = 11,
    ENV_SET_KEYBOARD_CALLBACK = 12,
    ENV_SET_DISK_CONTROL_INTERFACE = 13,
    ENV_SET_HW_RENDER = 14,
    ENV_GET_VARIABLE = 15,
    ENV_SET_VARIABLES = 16,
    ENV_GET_VARIABLE_UPDATE = 17,
    ENV_SET_SUPPORT_NO_GAME = 18,
    ENV_GET_LIBRETRO_PATH = 19,
    ENV_SET_FRAME_TIME_CALLBACK = 21,
    ENV_SET_AUDIO_CALLBACK = 22,
    ENV_GET_RUMBLE_INTERFACE = 23,
    ENV_GET_INPUT_DEVICE_CAPABILITIES = 24,
    ENV_GET_LOG_INTERFACE = 27,
    ENV_GET_SAVE_DIRECTORY = 31,
    ENV_SET_SYSTEM_AV_INFO = 32,
    ENV_SET_SUBSYSTEM_INFO = 34,
    ENV_SET_CONTROLLER_INFO = 35,
    ENV_GET_LANGUAGE = 39,
    ENV_GET_VFS_INTERFACE = 45,
    ENV_GET_FASTFORWARDING = 49,
    ENV_GET_TARGET_REFRESH_RATE = 50,
    ENV_GET_INPUT_BITMASKS = 51
};

typedef bool (*env_cb_t)(unsigned cmd, void *data);
typedef void (*video_cb_t)(const void *data, unsigned width, unsigned height, size_t pitch);
typedef void (*audio_cb_t)(int16_t left, int16_t right);
typedef size_t (*audio_batch_cb_t)(const int16_t *data, size_t frames);
typedef void (*input_poll_cb_t)(void);
typedef int16_t (*input_state_cb_t)(unsigned port, unsigned device, unsigned index, unsigned id);

/* ---- resolved core entry points ---- */

static void *g_core;
static int g_need_fullpath = 0;

static void (*p_set_environment)(env_cb_t);
static void (*p_set_video_refresh)(video_cb_t);
static void (*p_set_audio_sample)(audio_cb_t);
static void (*p_set_audio_sample_batch)(audio_batch_cb_t);

/* ---------------------------------------------------------------- audio ---
 * The core pushes interleaved stereo s16 batches. They are forwarded to a Java
 * sink (tv.wanban.arcade.NesAudio) which owns the AudioTrack. Any failure on
 * the Java side leaves the counters untouched and the core keeps running.
 */
static JavaVM *g_jvm = NULL;
static jobject g_audio_sink = NULL;
static jmethodID g_audio_push = NULL;
static jshortArray g_audio_buf = NULL;
static jsize g_audio_cap = 0;
static int g_sample_rate = 0;
static int g_audio_enabled = 1;
static long long g_audio_frames = 0;

static void audio_bind(JNIEnv *env, jobject sink) {
    if (g_audio_sink) {
        (*env)->DeleteGlobalRef(env, g_audio_sink);
        g_audio_sink = NULL;
    }
    if (g_audio_buf) {
        (*env)->DeleteGlobalRef(env, g_audio_buf);
        g_audio_buf = NULL;
    }
    g_audio_cap = 0;
    g_audio_push = NULL;
    if (!sink) return;
    jclass cls = (*env)->GetObjectClass(env, sink);
    if (!cls) return;
    g_audio_push = (*env)->GetMethodID(env, cls, "onAudio", "([SI)V");
    (*env)->DeleteLocalRef(env, cls);
    if (!g_audio_push) return;
    (*env)->ExceptionClear(env);
    g_audio_sink = (*env)->NewGlobalRef(env, sink);
    (*env)->GetJavaVM(env, &g_jvm);
}
static void (*p_set_input_poll)(input_poll_cb_t);
static void (*p_set_input_state)(input_state_cb_t);
static void (*p_set_controller_port_device)(unsigned, unsigned);
static void (*p_init)(void);
static void (*p_deinit)(void);
static bool (*p_load_game)(const struct retro_game_info *);
static void (*p_unload_game)(void);
static void (*p_run)(void);
static void (*p_reset)(void);
static void (*p_get_system_av_info)(struct retro_system_av_info *);
static void (*p_get_system_info)(struct retro_system_info *);
static size_t (*p_serialize_size)(void);
static bool (*p_serialize)(void *, size_t);
static bool (*p_unserialize)(const void *, size_t);

/* ---- runtime state ---- */

static uint32_t g_frame[FB_W * FB_H];
static int g_fmt = RETRO_PIXEL_FORMAT_0RGB1555;
static int g_has_frame = 0;
static unsigned g_width = FB_W;
static unsigned g_height = FB_H;
static int16_t g_buttons[2] = {0, 0};
static double g_fps = 60.0;
static int g_inited = 0;
static int g_loaded = 0;
static char g_system_dir[512];
static char g_save_dir[512];

static void copy_dir(char *dst, const char *src) {
    if (!src) { dst[0] = '\0'; return; }
    strncpy(dst, src, 511);
    dst[511] = '\0';
}

static void core_log(int level, const char *fmt, ...) {
    char line[512];
    va_list args;
    va_start(args, fmt);
    vsnprintf(line, sizeof(line), fmt, args);
    va_end(args);
    __android_log_print(level == 1 ? ANDROID_LOG_ERROR : ANDROID_LOG_DEBUG, LOG_TAG, "core: %s", line);
}

static void video_refresh(const void *data, unsigned width, unsigned height, size_t pitch) {
    if (!data || width == 0 || height == 0) return; /* dupe frame: keep the previous one */
    if (width > FB_W) width = FB_W;
    if (height > FB_H) height = FB_H;
    const uint8_t *base = (const uint8_t *) data;
    for (unsigned y = 0; y < height; y++) {
        uint32_t *dst = g_frame + (size_t) y * FB_W;
        if (g_fmt == RETRO_PIXEL_FORMAT_XRGB8888) {
            const uint32_t *row = (const uint32_t *) (base + y * pitch);
            for (unsigned x = 0; x < width; x++) dst[x] = 0xFF000000u | (row[x] & 0x00FFFFFFu);
        } else {
            const uint16_t *row = (const uint16_t *) (base + y * pitch);
            for (unsigned x = 0; x < width; x++) {
                uint16_t px = row[x];
                unsigned r, g, b;
                if (g_fmt == RETRO_PIXEL_FORMAT_RGB565) {
                    r = (px >> 11) & 0x1F;
                    g = (px >> 5) & 0x3F;
                    b = px & 0x1F;
                    r = (r << 3) | (r >> 2);
                    g = (g << 2) | (g >> 4);
                    b = (b << 3) | (b >> 2);
                } else { /* 0RGB1555 */
                    r = (px >> 10) & 0x1F;
                    g = (px >> 5) & 0x1F;
                    b = px & 0x1F;
                    r = (r << 3) | (r >> 2);
                    g = (g << 3) | (g >> 2);
                    b = (b << 3) | (b >> 2);
                }
                dst[x] = 0xFF000000u | (r << 16) | (g << 8) | b;
            }
        }
    }
    g_width = width;
    g_height = height;
    g_has_frame = 1;
}

static void audio_push_batch(const int16_t *data, size_t frames) {
    if (!g_audio_enabled || !g_audio_sink || !g_audio_push || !g_jvm) {
        return;
    }
    JNIEnv *env = NULL;
    if ((*g_jvm)->GetEnv(g_jvm, (void **) &env, JNI_VERSION_1_6) != JNI_OK || !env) {
        return;
    }
    jsize need = (jsize) (frames * 2);
    if (g_audio_cap < need) {
        if (g_audio_buf) {
            (*env)->DeleteGlobalRef(env, g_audio_buf);
        }
        jsize cap = need < 4096 ? 4096 : need;
        jshortArray fresh = (*env)->NewShortArray(env, cap);
        if (!fresh) {
            (*env)->ExceptionClear(env);
            g_audio_buf = NULL;
            g_audio_cap = 0;
            return;
        }
        g_audio_buf = (jshortArray) (*env)->NewGlobalRef(env, fresh);
        (*env)->DeleteLocalRef(env, fresh);
        g_audio_cap = cap;
        if (!g_audio_buf) return;
    }
    (*env)->SetShortArrayRegion(env, g_audio_buf, 0, need, (const jshort *) data);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return;
    }
    (*env)->CallVoidMethod(env, g_audio_sink, g_audio_push, g_audio_buf, (jint) frames);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
    g_audio_frames += (long long) frames;
}

static void audio_sample(int16_t left, int16_t right) {
    const int16_t pair[2] = {left, right};
    audio_push_batch(pair, 1);
}

static size_t audio_sample_batch(const int16_t *data, size_t frames) {
    if (data && frames > 0) {
        audio_push_batch(data, frames);
    }
    return frames; /* always report full consumption so the core never stalls */
}

static void input_poll(void) { }

static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
    (void) device;
    (void) index;
    if (port >= 2) return 0;
    if (id > 11) return 0;
    return (int16_t) ((g_buttons[port] >> id) & 1);
}

static bool environment(unsigned cmd, void *data) {
    switch (cmd) {
        case ENV_GET_CAN_DUPE:
            if (data) *(bool *) data = true;
            return true;
        case ENV_GET_SYSTEM_DIRECTORY:
            if (data) *(const char **) data = g_system_dir;
            return g_system_dir[0] != '\0';
        case ENV_GET_SAVE_DIRECTORY:
            if (data) *(const char **) data = g_save_dir;
            return g_save_dir[0] != '\0';
        case ENV_SET_PIXEL_FORMAT:
            if (data) g_fmt = *(const int *) data;
            return true;
        case ENV_SET_INPUT_DESCRIPTORS:
        case ENV_SET_CONTROLLER_INFO:
        case ENV_SET_VARIABLES:
        case ENV_SET_PERFORMANCE_LEVEL:
        case ENV_SET_SUPPORT_NO_GAME:
        case ENV_SET_MESSAGE:
            return true;
        case ENV_GET_VARIABLE:
            return false; /* fall back to the core's defaults */
        case ENV_GET_VARIABLE_UPDATE:
            if (data) *(bool *) data = false;
            return true;
        case ENV_GET_LANGUAGE:
            if (data) *(unsigned *) data = 0;
            return true;
        case ENV_GET_LOG_INTERFACE:
            if (data) ((struct retro_log_callback *) data)->log = core_log;
            return true;
        case ENV_GET_INPUT_BITMASKS:
            if (data) *(bool *) data = false;
            return true;
        case ENV_GET_FASTFORWARDING:
            if (data) *(bool *) data = false;
            return true;
        case ENV_GET_TARGET_REFRESH_RATE:
            if (data) *(float *) data = 60.0f;
            return true;
        default:
            return false;
    }
}

#define BIND(sym) \
    do { *(void **) (&p_##sym) = dlsym(g_core, "retro_" #sym); \
         if (!p_##sym) { LOGE("missing symbol: retro_" #sym); return false; } } while (0)

/* Reads a whole ROM into memory for cores that ask to be fed a buffer instead
 * of a path. Returns NULL on any failure; the caller frees the result. */
static void *read_file(const char *path, size_t *out_size) {
    FILE *file = fopen(path, "rb");
    if (!file) {
        LOGE("cannot open rom: %s", path);
        return NULL;
    }
    if (fseek(file, 0, SEEK_END) != 0) {
        fclose(file);
        return NULL;
    }
    long len = ftell(file);
    if (len <= 0) {
        fclose(file);
        return NULL;
    }
    rewind(file);
    void *buffer = malloc((size_t) len);
    if (!buffer) {
        fclose(file);
        return NULL;
    }
    size_t got = fread(buffer, 1, (size_t) len, file);
    fclose(file);
    if (got != (size_t) len) {
        free(buffer);
        return NULL;
    }
    *out_size = (size_t) len;
    return buffer;
}

static bool resolve_core(void) {
    BIND(set_environment);
    BIND(set_video_refresh);
    BIND(set_audio_sample);
    BIND(set_audio_sample_batch);
    BIND(set_input_poll);
    BIND(set_input_state);
    BIND(init);
    BIND(deinit);
    BIND(load_game);
    BIND(unload_game);
    BIND(run);
    BIND(reset);
    BIND(get_system_av_info);
    BIND(get_system_info);
    BIND(serialize_size);
    BIND(serialize);
    BIND(unserialize);
    return true;
}

static void teardown(void) {
    if (g_loaded) {
        if (p_unload_game) p_unload_game();
        g_loaded = 0;
    }
    if (g_inited) {
        if (p_deinit) p_deinit();
        g_inited = 0;
    }
    if (g_core) {
        dlclose(g_core);
        g_core = NULL;
    }
    g_has_frame = 0;
}

/* ---- JNI surface ---- */

/*
 * Loads the libretro core. A path is tried first (extractNativeLibs=true), then
 * the bare soname, which is the only handle available when the packaging keeps
 * the .so inside the APK (extractNativeLibs=false): the loader maps it straight
 * out of the APK and nothing ever lands in nativeLibraryDir.
 */
static void *open_core(const char *path) {
    void *handle = NULL;
    if (path && path[0]) {
        handle = dlopen(path, RTLD_NOW | RTLD_LOCAL);
        if (!handle) LOGE("dlopen(path) failed: %s", dlerror());
    }
    if (!handle) {
        handle = dlopen(CORE_SONAME, RTLD_NOW | RTLD_LOCAL);
        if (!handle) LOGE("dlopen(%s) failed: %s", CORE_SONAME, dlerror());
    }
    return handle;
}

JNIEXPORT jboolean JNICALL
Java_tv_wanban_service_nes_NesCore_create(JNIEnv *env, jclass clazz, jstring core_path,
                                     jstring system_dir, jstring save_dir) {
    (void) clazz;
    teardown();
    const char *path = core_path ? (*env)->GetStringUTFChars(env, core_path, NULL) : NULL;
    const char *sysdir = system_dir ? (*env)->GetStringUTFChars(env, system_dir, NULL) : NULL;
    const char *savedir = save_dir ? (*env)->GetStringUTFChars(env, save_dir, NULL) : NULL;
    copy_dir(g_system_dir, sysdir);
    copy_dir(g_save_dir, savedir);

    g_core = open_core(path);
    if (!g_core) {
        LOGE("core unavailable (path=%s)", path ? path : "null");
        if (sysdir) (*env)->ReleaseStringUTFChars(env, system_dir, sysdir);
        if (savedir) (*env)->ReleaseStringUTFChars(env, save_dir, savedir);
        if (path) (*env)->ReleaseStringUTFChars(env, core_path, path);
        return JNI_FALSE;
    }
    if (path) (*env)->ReleaseStringUTFChars(env, core_path, path);
    if (sysdir) (*env)->ReleaseStringUTFChars(env, system_dir, sysdir);
    if (savedir) (*env)->ReleaseStringUTFChars(env, save_dir, savedir);

    if (!resolve_core()) {
        teardown();
        return JNI_FALSE;
    }

    p_set_environment(environment);
    p_set_video_refresh(video_refresh);
    p_set_audio_sample(audio_sample);
    p_set_audio_sample_batch(audio_sample_batch);
    p_set_input_poll(input_poll);
    p_set_input_state(input_state);

    struct retro_system_info sysinfo;
    memset(&sysinfo, 0, sizeof(sysinfo));
    p_get_system_info(&sysinfo);
    g_need_fullpath = sysinfo.need_fullpath ? 1 : 0;
    LOGI("core %s %s, need_fullpath=%d", sysinfo.library_name ? sysinfo.library_name : "?",
         sysinfo.library_version ? sysinfo.library_version : "?", g_need_fullpath);

    p_init();
    p_set_controller_port_device = dlsym(g_core, "retro_set_controller_port_device");
    g_inited = 1;
    g_fmt = RETRO_PIXEL_FORMAT_0RGB1555;
    LOGI("core ready");
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_tv_wanban_service_nes_NesCore_load(JNIEnv *env, jclass clazz, jstring rom_path) {
    (void) clazz;
    if (!g_inited) return JNI_FALSE;
    if (g_loaded) {
        p_unload_game();
        g_loaded = 0;
    }
    const char *path = (*env)->GetStringUTFChars(env, rom_path, NULL);
    void *rom_data = NULL;
    size_t rom_size = 0;
    if (!g_need_fullpath) {
        rom_data = read_file(path, &rom_size);
        if (!rom_data) {
            (*env)->ReleaseStringUTFChars(env, rom_path, path);
            return JNI_FALSE;
        }
    }
    struct retro_game_info info;
    memset(&info, 0, sizeof(info));
    info.path = path;
    info.data = rom_data;
    info.size = rom_size;
    guard_install();
    g_fault_signal = 0;
    g_fault_armed = 1;
    if (sigsetjmp(g_fault_jmp, 1) != 0) {
        g_fault_armed = 0;
        LOGE("retro_load_game crashed, signal=%d", (int) g_fault_signal);
        return JNI_FALSE;
    }
    bool ok = p_load_game(&info);
    g_fault_armed = 0;
    free(rom_data);
    (*env)->ReleaseStringUTFChars(env, rom_path, path);
    if (!ok) {
        LOGE("retro_load_game failed");
        return JNI_FALSE;
    }
    g_loaded = 1;
    if (p_set_controller_port_device) {
        p_set_controller_port_device(0, 1); /* RETRO_DEVICE_JOYPAD */
        p_set_controller_port_device(1, 1);
    }
    g_buttons[0] = g_buttons[1] = 0;
    struct retro_system_av_info av;
    memset(&av, 0, sizeof(av));
    p_get_system_av_info(&av);
    if (av.timing.fps > 1.0) g_fps = av.timing.fps;
    if (av.timing.sample_rate > 1000.0) g_sample_rate = (int) (av.timing.sample_rate + 0.5);
    LOGI("rom loaded, %.2f fps", g_fps);
    return JNI_TRUE;
}


JNIEXPORT jint JNICALL
Java_tv_wanban_service_nes_NesCore_runFrame(JNIEnv *env, jclass clazz, jintArray out) {
    (void) clazz;
    if (!g_loaded) return -1;
    guard_install();
    g_fault_signal = 0;
    g_fault_armed = 1;
    if (sigsetjmp(g_fault_jmp, 1) != 0) {
        g_fault_armed = 0;
        g_loaded = 0;
        LOGE("retro_run crashed, signal=%d", (int) g_fault_signal);
        return -4;
    }
    p_run();
    g_fault_armed = 0;
    jsize len = (*env)->GetArrayLength(env, out);
    if (len < FB_W * FB_H) return -2;
    void *dst = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    if (!dst) return -3;
    memcpy(dst, g_frame, sizeof(g_frame));
    (*env)->ReleasePrimitiveArrayCritical(env, out, dst, 0);
    return g_has_frame ? 1 : 0;
}

JNIEXPORT void JNICALL
Java_tv_wanban_service_nes_NesCore_setButtons(JNIEnv *env, jclass clazz, jint mask) {
    (void) env;
    (void) clazz;
    g_buttons[0] = (int16_t) (mask & 0x0FFF);
}

JNIEXPORT void JNICALL
Java_tv_wanban_service_nes_NesCore_setPlayerButtons(JNIEnv *env, jclass clazz, jint port, jint mask) {
    (void) env;
    (void) clazz;
    if (port >= 0 && port < 2) g_buttons[port] = (int16_t) (mask & 0x0FFF);
}

JNIEXPORT jint JNICALL
Java_tv_wanban_service_nes_NesCore_stateSize(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    if (!g_loaded) return 0;
    size_t size = p_serialize_size();
    return (jint) size;
}

JNIEXPORT jint JNICALL
Java_tv_wanban_service_nes_NesCore_saveState(JNIEnv *env, jclass clazz, jbyteArray buffer) {
    (void) clazz;
    if (!g_loaded) return 0;
    size_t need = p_serialize_size();
    if (need == 0) return 0;
    jsize len = (*env)->GetArrayLength(env, buffer);
    if ((size_t) len < need) return -(jint) need;
    jbyte *raw = (*env)->GetByteArrayElements(env, buffer, NULL);
    bool ok = p_serialize(raw, need);
    (*env)->ReleaseByteArrayElements(env, buffer, raw, 0);
    return ok ? (jint) need : -1;
}

JNIEXPORT jboolean JNICALL
Java_tv_wanban_service_nes_NesCore_loadState(JNIEnv *env, jclass clazz, jbyteArray buffer, jint length) {
    (void) clazz;
    if (!g_loaded || length <= 0) return JNI_FALSE;
    jsize len = (*env)->GetArrayLength(env, buffer);
    if (len < length) return JNI_FALSE;
    jbyte *raw = (*env)->GetByteArrayElements(env, buffer, NULL);
    bool ok = p_unserialize(raw, (size_t) length);
    (*env)->ReleaseByteArrayElements(env, buffer, raw, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_tv_wanban_service_nes_NesCore_reset(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    if (g_loaded) p_reset();
}

JNIEXPORT void JNICALL
Java_tv_wanban_service_nes_NesCore_destroy(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    teardown();
}

JNIEXPORT jint JNICALL
Java_tv_wanban_service_nes_NesCore_width(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return (jint) g_width;
}

JNIEXPORT jint JNICALL
Java_tv_wanban_service_nes_NesCore_height(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return (jint) g_height;
}

JNIEXPORT jint JNICALL
Java_tv_wanban_service_nes_NesCore_fps(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return (jint) (g_fps + 0.5);
}

/* Binds/replaces the Java-side audio sink and caches the JavaVM. */
JNIEXPORT void JNICALL
Java_tv_wanban_service_nes_NesCore_bindAudio(JNIEnv *env, jclass clazz, jobject sink) {
    (void) clazz;
    audio_bind(env, sink);
}

/* 0 means "no ROM loaded yet"; the Java side keeps a silent AudioTrack then. */
JNIEXPORT jint JNICALL
Java_tv_wanban_service_nes_NesCore_sampleRate(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return (jint) g_sample_rate;
}

/* Toggled by the single in-game sound switch; does not touch the sink. */
JNIEXPORT void JNICALL
Java_tv_wanban_service_nes_NesCore_setAudioEnabled(JNIEnv *env, jclass clazz, jboolean on) {
    (void) env;
    (void) clazz;
    g_audio_enabled = on ? 1 : 0;
}

/* Diagnostic hook used by the unit tests / dev log. */
JNIEXPORT jlong JNICALL
Java_tv_wanban_service_nes_NesCore_audioFrames(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return (jlong) g_audio_frames;
}
