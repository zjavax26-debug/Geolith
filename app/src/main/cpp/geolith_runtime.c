#include <jni.h>
#include <android/log.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <stdarg.h>
#include <pthread.h>
#include <errno.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include "libretro.h"

#define LOG_TAG "Geolith"
#define FRAME_MAX_WIDTH 320
#define FRAME_MAX_HEIGHT 256
#define AUDIO_RING_FRAMES 8192
#define AUDIO_RING_SAMPLES (AUDIO_RING_FRAMES * 2)

static char *g_system_dir;
static char *g_save_dir;
static char g_system_type[8] = "aes";
static char g_region[8] = "eu";
static bool g_initialized;
static bool g_game_loaded;
/* 68000 clock as a percentage of the console's, and its core option text. */
static int g_overclock = 100;
static char g_overclock_value[8] = "off";
static bool g_variables_changed;
static char g_last_error[512];

static uint32_t g_frame[FRAME_MAX_WIDTH * FRAME_MAX_HEIGHT];
/* Frame producer and consumer run sequentially on the single emulation thread. */
static unsigned g_frame_width = 304;
static unsigned g_frame_height = 224;

static int16_t g_audio_ring[AUDIO_RING_SAMPLES];
static size_t g_audio_read;
static size_t g_audio_write;
static size_t g_audio_count;
static pthread_mutex_t g_audio_mutex = PTHREAD_MUTEX_INITIALIZER;

static uint16_t g_input_masks[2];
static uint64_t g_emulated_frame_count;

static void core_log(enum retro_log_level level, const char *format, ...) {
    char message[512];
    va_list args;
    va_start(args, format);
    vsnprintf(message, sizeof(message), format, args);
    va_end(args);

    int priority = ANDROID_LOG_INFO;
    if (level == RETRO_LOG_WARN) priority = ANDROID_LOG_WARN;
    else if (level >= RETRO_LOG_ERROR) priority = ANDROID_LOG_ERROR;
    else if (level == RETRO_LOG_DEBUG) priority = ANDROID_LOG_DEBUG;
    __android_log_write(priority, LOG_TAG, message);

    if (level >= RETRO_LOG_ERROR) {
        strncpy(g_last_error, message, sizeof(g_last_error) - 1);
        g_last_error[sizeof(g_last_error) - 1] = '\0';
    }
}

static const char *core_option_value(const char *key) {
    if (!key) return NULL;
    if (!strcmp(key, "geolith_system_type")) return g_system_type;
    if (!strcmp(key, "geolith_region")) return g_region;
    if (!strcmp(key, "geolith_unibios_hw")) return "mvs";
    if (!strcmp(key, "geolith_cd_system_type")) return "cdz";
    if (!strcmp(key, "geolith_memcard")) return "on";
    if (!strcmp(key, "geolith_memcard_wp")) return "off";
    if (!strcmp(key, "geolith_settingmode")) return "off";
    if (!strcmp(key, "geolith_4player")) return "off";
    if (!strcmp(key, "geolith_freeplay")) return "off";
    if (!strcmp(key, "geolith_overscan_t")) return "8";
    if (!strcmp(key, "geolith_overscan_b")) return "8";
    if (!strcmp(key, "geolith_overscan_l")) return "8";
    if (!strcmp(key, "geolith_overscan_r")) return "8";
    if (!strcmp(key, "geolith_palette")) return "resnet";
    if (!strcmp(key, "geolith_aspect")) return "4:3";
    if (!strcmp(key, "geolith_sprlimit")) return "96";
    if (!strcmp(key, "geolith_oc")) return g_overclock_value;
    if (!strcmp(key, "geolith_disable_adpcm_wrap")) return "off";
    if (!strcmp(key, "geolith_cd_speed_hack")) return "disabled";
    if (!strcmp(key, "geolith_cd_dma_len_limit")) return "disabled";
    if (!strcmp(key, "geolith_cd_skip_loading")) return "disabled";
    return NULL;
}

static bool core_environment(unsigned command, void *data) {
    switch (command) {
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE: {
            struct retro_log_callback *callback =
                    (struct retro_log_callback *)data;
            if (!callback) return false;
            callback->log = core_log;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true;
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            if (!data || !g_system_dir) return false;
            *(const char **)data = g_system_dir;
            return true;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            if (!data || !g_save_dir) return false;
            *(const char **)data = g_save_dir;
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            struct retro_variable *variable = (struct retro_variable *)data;
            if (!variable) return false;
            variable->value = core_option_value(variable->key);
            return variable->value != NULL;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            if (data) *(bool *)data = g_variables_changed;
            g_variables_changed = false;
            return true;
        case RETRO_ENVIRONMENT_GET_LANGUAGE:
            if (data) *(unsigned *)data = RETRO_LANGUAGE_ENGLISH;
            return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
            return data && *(enum retro_pixel_format *)data == RETRO_PIXEL_FORMAT_XRGB8888;
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_UPDATE_DISPLAY_CALLBACK:
            return true;
        case RETRO_ENVIRONMENT_GET_VFS_INTERFACE:
        case RETRO_ENVIRONMENT_GET_CALENDAR_TIME_INTERFACE:
            // Use Geolith's built-in stdio VFS implementation.
            return false;
        default:
            // Core options and optional frontend capabilities are not required
            // for gameplay. Runtime defaults are supplied above.
            return false;
    }
}

static void video_refresh(const void *data, unsigned width, unsigned height,
                          size_t pitch) {
    if (!data || !width || !height ||
        width > FRAME_MAX_WIDTH || height > FRAME_MAX_HEIGHT ||
        pitch < width * sizeof(uint32_t)) return;

    const uint8_t *source = (const uint8_t *)data;
    for (unsigned y = 0; y < height; ++y) {
        const uint32_t *row = (const uint32_t *)(source + (size_t)y * pitch);
        uint32_t *destination = g_frame + (size_t)y * width;
        for (unsigned x = 0; x < width; ++x) {
            // Libretro XRGB8888 has an unused high byte. Give Android Bitmap
            // an opaque ARGB pixel while preserving the RGB channels.
            destination[x] = 0xff000000u | (row[x] & 0x00ffffffu);
        }
    }
    g_frame_width = width;
    g_frame_height = height;
}

static void audio_sample(int16_t left, int16_t right) {
    int16_t pair[2] = { left, right };
    pthread_mutex_lock(&g_audio_mutex);
    for (unsigned i = 0; i < 2; ++i) {
        if (g_audio_count == AUDIO_RING_SAMPLES) {
            g_audio_read = (g_audio_read + 1) % AUDIO_RING_SAMPLES;
            --g_audio_count;
        }
        g_audio_ring[g_audio_write] = pair[i];
        g_audio_write = (g_audio_write + 1) % AUDIO_RING_SAMPLES;
        ++g_audio_count;
    }
    pthread_mutex_unlock(&g_audio_mutex);
}

static size_t audio_sample_batch(const int16_t *samples, size_t frames) {
    if (!samples || !frames) return 0;
    size_t count = frames * 2;
    pthread_mutex_lock(&g_audio_mutex);
    for (size_t i = 0; i < count; ++i) {
        if (g_audio_count == AUDIO_RING_SAMPLES) {
            g_audio_read = (g_audio_read + 1) % AUDIO_RING_SAMPLES;
            --g_audio_count;
        }
        g_audio_ring[g_audio_write] = samples[i];
        g_audio_write = (g_audio_write + 1) % AUDIO_RING_SAMPLES;
        ++g_audio_count;
    }
    pthread_mutex_unlock(&g_audio_mutex);
    return frames;
}

static void input_poll(void) {
    // Input state is an atomic-style snapshot updated by the Android UI.
}

static int16_t input_state(unsigned port, unsigned device, unsigned index,
                           unsigned id) {
    if (port >= 2 || device != RETRO_DEVICE_JOYPAD || index != 0) return 0;
    uint16_t mask = g_input_masks[port];
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return (int16_t)mask;
    if (id >= 16) return 0;
    return (mask & (1u << id)) ? 1 : 0;
}

static void reset_audio_queue(void) {
    pthread_mutex_lock(&g_audio_mutex);
    g_audio_read = 0;
    g_audio_write = 0;
    g_audio_count = 0;
    pthread_mutex_unlock(&g_audio_mutex);
}

static void release_runtime_paths(void) {
    free(g_system_dir);
    free(g_save_dir);
    g_system_dir = NULL;
    g_save_dir = NULL;
}

/*
 * Read an Android Storage Access Framework descriptor into temporary native
 * memory for the Geolith BIOS ZIP loader. The source document is never staged
 * in app files or cache. Geolith extracts its BIOS members before this buffer
 * is freed.
 */
static uint8_t *read_bios_document_fd(int fd, size_t *out_size) {
    if (fd < 0 || !out_size) return NULL;
    *out_size = 0;

    int owned_fd = dup(fd);
    if (owned_fd < 0) return NULL;

    struct stat info;
    if (fstat(owned_fd, &info) != 0 || !S_ISREG(info.st_mode) ||
            info.st_size <= 0 || (uint64_t)info.st_size > 64u * 1024u * 1024u) {
        close(owned_fd);
        return NULL;
    }

    size_t expected = (size_t)info.st_size;
    uint8_t *bytes = (uint8_t *)malloc(expected);
    if (!bytes) {
        close(owned_fd);
        return NULL;
    }

    size_t offset = 0;
    while (offset < expected) {
        ssize_t amount = pread(owned_fd, bytes + offset, expected - offset,
                               (off_t)offset);
        if (amount < 0 && errno == EINTR) continue;
        if (amount <= 0) {
            free(bytes);
            close(owned_fd);
            return NULL;
        }
        offset += (size_t)amount;
    }

    close(owned_fd);
    *out_size = expected;
    return bytes;
}

JNIEXPORT jboolean JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeStartGame(
        JNIEnv *env, jclass clazz, jstring neo_path, jstring system_dir,
        jstring save_dir, jstring system_type, jstring region, jint bios_fd) {
    (void)clazz;
    if (!neo_path || !system_dir || !save_dir) return JNI_FALSE;

    if (g_game_loaded) {
        retro_unload_game();
        g_game_loaded = false;
    }
    if (g_initialized) {
        retro_deinit();
        g_initialized = false;
    }
    release_runtime_paths();

    const char *neo = (*env)->GetStringUTFChars(env, neo_path, NULL);
    const char *sys = (*env)->GetStringUTFChars(env, system_dir, NULL);
    const char *save = (*env)->GetStringUTFChars(env, save_dir, NULL);
    const char *mode = system_type ? (*env)->GetStringUTFChars(env, system_type, NULL) : NULL;
    const char *reg = region ? (*env)->GetStringUTFChars(env, region, NULL) : NULL;

    if (!neo || !sys || !save) {
        if (neo) (*env)->ReleaseStringUTFChars(env, neo_path, neo);
        if (sys) (*env)->ReleaseStringUTFChars(env, system_dir, sys);
        if (save) (*env)->ReleaseStringUTFChars(env, save_dir, save);
        if (mode) (*env)->ReleaseStringUTFChars(env, system_type, mode);
        if (reg) (*env)->ReleaseStringUTFChars(env, region, reg);
        return JNI_FALSE;
    }

    g_system_dir = strdup(sys);
    g_save_dir = strdup(save);
    if (mode && !strcmp(mode, "mvs")) strcpy(g_system_type, "mvs");
    else strcpy(g_system_type, "aes");
    if (reg && (!strcmp(reg, "us") || !strcmp(reg, "jp") ||
                !strcmp(reg, "as") || !strcmp(reg, "eu"))) {
        strncpy(g_region, reg, sizeof(g_region) - 1);
        g_region[sizeof(g_region) - 1] = '\0';
    } else {
        strcpy(g_region, "eu");
    }

    (*env)->ReleaseStringUTFChars(env, neo_path, neo);
    (*env)->ReleaseStringUTFChars(env, system_dir, sys);
    (*env)->ReleaseStringUTFChars(env, save_dir, save);
    if (mode) (*env)->ReleaseStringUTFChars(env, system_type, mode);
    if (reg) (*env)->ReleaseStringUTFChars(env, region, reg);

    if (!g_system_dir || !g_save_dir) {
        strncpy(g_last_error, "Could not allocate the BIOS or save directory path.",
                sizeof(g_last_error) - 1);
        release_runtime_paths();
        return JNI_FALSE;
    }

    size_t bios_data_size = 0;
    uint8_t *bios_data = NULL;
    if (bios_fd >= 0) {
        bios_data = read_bios_document_fd(bios_fd, &bios_data_size);
        if (!bios_data || bios_data_size == 0) {
            free(bios_data);
            strncpy(g_last_error,
                    "Android could not read the selected BIOS ZIP descriptor. Choose a local BIOS ZIP in the selected ROM folder.",
                    sizeof(g_last_error) - 1);
            g_last_error[sizeof(g_last_error) - 1] = '\0';
            release_runtime_paths();
            return JNI_FALSE;
        }
    }

    g_last_error[0] = '\0';
    g_input_masks[0] = 0;
    g_input_masks[1] = 0;
    g_emulated_frame_count = 0;
    reset_audio_queue();
    memset(g_frame, 0, sizeof(g_frame));
    g_frame_width = 304;
    g_frame_height = 224;

    retro_set_environment(core_environment);
    retro_set_video_refresh(video_refresh);
    retro_set_audio_sample(audio_sample);
    retro_set_audio_sample_batch(audio_sample_batch);
    retro_set_input_poll(input_poll);
    retro_set_input_state(input_state);
    retro_init();
    g_initialized = true;

    const char *path = (*env)->GetStringUTFChars(env, neo_path, NULL);
    if (!path) {
        strncpy(g_last_error, "Could not read the converted .NEO image path.",
                sizeof(g_last_error) - 1);
        free(bios_data);
        retro_deinit();
        g_initialized = false;
        release_runtime_paths();
        return JNI_FALSE;
    }

    struct retro_game_info info;
    memset(&info, 0, sizeof(info));
    info.path = path;
    if (bios_data && bios_data_size > 0) {
        retro_set_bios_memory(bios_data, bios_data_size);
    }
    bool loaded = retro_load_game(&info);
    retro_set_bios_memory(NULL, 0);
    free(bios_data);
    bios_data = NULL;
    bios_data_size = 0;
    (*env)->ReleaseStringUTFChars(env, neo_path, path);

    if (!loaded) {
        if (!g_last_error[0]) {
            strncpy(g_last_error,
                    "Geolith could not load this image. Check that the selected BIOS matches the requested system and region.",
                    sizeof(g_last_error) - 1);
            g_last_error[sizeof(g_last_error) - 1] = '\0';
        }
        retro_deinit();
        g_initialized = false;
        release_runtime_paths();
        return JNI_FALSE;
    }

    retro_set_controller_port_device(0, RETRO_DEVICE_JOYPAD);
    retro_set_controller_port_device(1, RETRO_DEVICE_JOYPAD);
    g_game_loaded = true;
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeRunFrame(
        JNIEnv *env, jclass clazz, jint player_one_mask, jint player_two_mask) {
    (void)env;
    (void)clazz;
    if (!g_game_loaded) return (jlong)-1;

    // Freeze complete P1/P2 input snapshots immediately before retro_run().
    // input_state() reads these values until this frame has completed.
    g_input_masks[0] = (uint16_t)((uint32_t)player_one_mask & 0xffffu);
    g_input_masks[1] = (uint16_t)((uint32_t)player_two_mask & 0xffffu);

    uint64_t completed_frame_index = g_emulated_frame_count;
    retro_run();
    ++g_emulated_frame_count;
    return (jlong)completed_frame_index;
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeReadVideo(
        JNIEnv *env, jclass clazz, jintArray pixels) {
    (void)clazz;
    if (!pixels) return 0;
    jsize capacity = (*env)->GetArrayLength(env, pixels);
    unsigned width = g_frame_width;
    unsigned height = g_frame_height;
    size_t count = (size_t)width * height;
    if ((size_t)capacity < count) {
            return 0;
    }
    jint *output = (*env)->GetIntArrayElements(env, pixels, NULL);
    if (!output) {
            return 0;
    }
    for (unsigned y = 0; y < height; ++y) {
        memcpy(output + (size_t)y * width,
               g_frame + (size_t)y * width,
               width * sizeof(uint32_t));
    }
    (*env)->ReleaseIntArrayElements(env, pixels, output, 0);
    return (jint)count;
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetVideoWidth(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)g_frame_width;
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetVideoHeight(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)g_frame_height;
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeReadAudio(
        JNIEnv *env, jclass clazz, jshortArray output) {
    (void)clazz;
    if (!output) return 0;
    jsize capacity = (*env)->GetArrayLength(env, output);
    jshort *samples = (*env)->GetShortArrayElements(env, output, NULL);
    if (!samples) return 0;

    size_t copied = 0;
    pthread_mutex_lock(&g_audio_mutex);
    size_t limit = (size_t)capacity < g_audio_count ? (size_t)capacity : g_audio_count;
    while (copied < limit) {
        samples[copied++] = g_audio_ring[g_audio_read];
        g_audio_read = (g_audio_read + 1) % AUDIO_RING_SAMPLES;
        --g_audio_count;
    }
    pthread_mutex_unlock(&g_audio_mutex);

    (*env)->ReleaseShortArrayElements(env, output, samples, 0);
    return (jint)copied;
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetAudioSampleRate(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    if (!g_initialized) return 55555;
    struct retro_system_av_info info;
    memset(&info, 0, sizeof(info));
    retro_get_system_av_info(&info);
    return (jint)info.timing.sample_rate;
}

JNIEXPORT jfloat JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetFrameRate(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    if (!g_initialized) return 59.1856f;
    struct retro_system_av_info info;
    memset(&info, 0, sizeof(info));
    retro_get_system_av_info(&info);
    return (jfloat)info.timing.fps;
}



/* Called before a game loads, or from the emulation thread between frames. */
JNIEXPORT void JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeSetOverclock(
        JNIEnv *env, jclass clazz, jint percent) {
    (void)env;
    (void)clazz;
    int overclock = percent < 100 ? 100 : percent > 200 ? 200 : (int)percent;
    if (overclock == g_overclock) return;
    g_overclock = overclock;
    /* "off" and "on" are the core's own values for 100% and 200%. */
    if (overclock == 100) {
        strcpy(g_overclock_value, "off");
    } else if (overclock == 200) {
        strcpy(g_overclock_value, "on");
    } else {
        snprintf(g_overclock_value, sizeof(g_overclock_value), "%d", overclock);
    }
    g_variables_changed = true;
}

JNIEXPORT void JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeReset(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    if (g_game_loaded) retro_reset();
}

JNIEXPORT jstring JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetLastError(
        JNIEnv *env, jclass clazz) {
    (void)clazz;
    return (*env)->NewStringUTF(env, g_last_error[0] ? g_last_error : "");
}

JNIEXPORT jbyteArray JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeSerializeState(
        JNIEnv *env, jclass clazz) {
    (void)clazz;
    if (!g_game_loaded) return NULL;

    size_t state_size = retro_serialize_size();
    if (state_size == 0 || state_size > 16u * 1024u * 1024u
            || state_size > (size_t)INT32_MAX) {
        strncpy(g_last_error, "Geolith returned an invalid save-state size.",
                sizeof(g_last_error) - 1);
        return NULL;
    }

    void *state = malloc(state_size);
    if (!state) {
        strncpy(g_last_error, "Not enough memory to capture the Replay start state.",
                sizeof(g_last_error) - 1);
        return NULL;
    }
    if (!retro_serialize(state, state_size)) {
        memset(state, 0, state_size);
        free(state);
        strncpy(g_last_error, "Geolith could not serialize the current game state.",
                sizeof(g_last_error) - 1);
        return NULL;
    }

    jbyteArray result = (*env)->NewByteArray(env, (jsize)state_size);
    if (result) {
        (*env)->SetByteArrayRegion(env, result, 0, (jsize)state_size,
                                   (const jbyte *)state);
    }
    memset(state, 0, state_size);
    free(state);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeUnserializeState(
        JNIEnv *env, jclass clazz, jbyteArray serialized) {
    (void)clazz;
    if (!g_game_loaded || !serialized) return JNI_FALSE;

    jsize supplied_size = (*env)->GetArrayLength(env, serialized);
    size_t expected_size = retro_serialize_size();
    if (supplied_size <= 0 || supplied_size > 16 * 1024 * 1024
            || expected_size == 0 || (size_t)supplied_size != expected_size) {
        strncpy(g_last_error, "Save-state size does not match this Geolith core/game.",
                sizeof(g_last_error) - 1);
        return JNI_FALSE;
    }

    void *state = malloc((size_t)supplied_size);
    if (!state) {
        strncpy(g_last_error, "Not enough memory to load the Replay start state.",
                sizeof(g_last_error) - 1);
        return JNI_FALSE;
    }
    (*env)->GetByteArrayRegion(env, serialized, 0, supplied_size, (jbyte *)state);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        memset(state, 0, (size_t)supplied_size);
        free(state);
        strncpy(g_last_error, "Could not read the Replay start state.",
                sizeof(g_last_error) - 1);
        return JNI_FALSE;
    }

    bool loaded = retro_unserialize(state, (size_t)supplied_size);
    memset(state, 0, (size_t)supplied_size);
    free(state);
    if (!loaded) {
        strncpy(g_last_error, "Geolith rejected the Replay start state.",
                sizeof(g_last_error) - 1);
        return JNI_FALSE;
    }

    g_input_masks[0] = 0;
    g_input_masks[1] = 0;
    reset_audio_queue();
    g_last_error[0] = '\0';
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeStopGame(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    g_input_masks[0] = 0;
    g_input_masks[1] = 0;
    g_emulated_frame_count = 0;
    if (g_game_loaded) {
        retro_unload_game();
        g_game_loaded = false;
    }
    if (g_initialized) {
        retro_deinit();
        g_initialized = false;
    }
    reset_audio_queue();
    release_runtime_paths();
}
