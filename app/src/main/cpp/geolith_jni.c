#include <jni.h>
#include <android/log.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "lithogen.h"
#include "libretro.h"

static void lithogen_silent_log(lithogen_log_level level, const char *message,
                                void *user) {
    (void)level;
    (void)message;
    (void)user;
}

/* Only the compatibility retry reports CRC differences. Forward those
 * warnings into the same Logcat tag displayed by NeoLith's EVENTS window.
 */
static void lithogen_compat_log(lithogen_log_level level, const char *message,
                                void *user) {
    (void)user;
    if (level == LITHOGEN_LOG_WARN && message && message[0]) {
        __android_log_write(ANDROID_LOG_WARN, "Geolith", message);
    }
}

static int open_zip_stream_from_fd(int source_fd, FILE **out_file,
                                    uint64_t *out_size) {
    if (source_fd < 0 || out_file == NULL || out_size == NULL) return 0;
    *out_file = NULL;
    *out_size = 0;

    int owned_fd = dup(source_fd);
    if (owned_fd < 0) return 0;

    struct stat info;
    if (fstat(owned_fd, &info) != 0 || !S_ISREG(info.st_mode) ||
            info.st_size <= 0) {
        close(owned_fd);
        return 0;
    }

    FILE *stream = fdopen(owned_fd, "rb");
    if (stream == NULL) {
        close(owned_fd);
        return 0;
    }
    *out_file = stream;
    *out_size = (uint64_t)info.st_size;
    return 1;
}

static void close_zip_streams(FILE **files, size_t count) {
    if (!files) return;
    for (size_t i = 0; i < count; i++) {
        if (files[i]) fclose(files[i]);
    }
}

JNIEXPORT jstring JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetLithogenVersion(
        JNIEnv *env, jclass clazz) {
    (void)clazz;
    const char *version = lithogen_version();
    return (*env)->NewStringUTF(env, version ? version : "unknown");
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetLithogenGameCount(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    size_t count = lithogen_game_count();
    return count > 2147483647U ? 2147483647 : (jint)count;
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeFindLithogenGame(
        JNIEnv *env, jclass clazz, jstring set_name) {
    (void)clazz;
    if (set_name == NULL) return -1;
    const char *name = (*env)->GetStringUTFChars(env, set_name, NULL);
    if (name == NULL) return -1;
    int result = lithogen_find_game(name);
    (*env)->ReleaseStringUTFChars(env, set_name, name);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetLithogenParent(
        JNIEnv *env, jclass clazz, jstring set_name) {
    (void)clazz;
    if (set_name == NULL) return NULL;
    const char *name = (*env)->GetStringUTFChars(env, set_name, NULL);
    if (name == NULL) return NULL;

    int index = lithogen_find_game(name);
    const char *parent = NULL;
    if (index >= 0) {
        (void)lithogen_game_info((size_t)index, NULL, &parent, NULL, NULL, NULL);
    }
    jstring result = (parent && parent[0]) ? (*env)->NewStringUTF(env, parent) : NULL;
    (*env)->ReleaseStringUTFChars(env, set_name, name);
    return result;
}

JNIEXPORT jobjectArray JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetLithogenGameInfo(
        JNIEnv *env, jclass clazz, jint index) {
    (void)clazz;
    if (index < 0) return NULL;

    lithogen_game_desc game;
    memset(&game, 0, sizeof(game));
    if (!lithogen_game_desc_get((size_t)index, &game) || !game.name || !game.title) {
        return NULL;
    }

    jclass string_class = (*env)->FindClass(env, "java/lang/String");
    if (string_class == NULL) return NULL;
    jobjectArray result = (*env)->NewObjectArray(env, 3, string_class, NULL);
    (*env)->DeleteLocalRef(env, string_class);
    if (result == NULL) return NULL;

    /* Some compact display titles in the upstream metadata table reach
     * their fixed 32-character limit. In that case prefer the complete
     * MAME description so the catalog does not show cut-off game names.
     */
    const char *display_title = game.title;
    if (strlen(display_title) >= 32 && game.mame_title &&
            strlen(game.mame_title) > strlen(display_title)) {
        display_title = game.mame_title;
    }

    jstring set_id = (*env)->NewStringUTF(env, game.name);
    jstring title = (*env)->NewStringUTF(env, display_title);
    jstring parent = (*env)->NewStringUTF(env, game.parent ? game.parent : "");
    if (set_id == NULL || title == NULL || parent == NULL) {
        if (set_id) (*env)->DeleteLocalRef(env, set_id);
        if (title) (*env)->DeleteLocalRef(env, title);
        if (parent) (*env)->DeleteLocalRef(env, parent);
        (*env)->DeleteLocalRef(env, result);
        return NULL;
    }

    (*env)->SetObjectArrayElement(env, result, 0, set_id);
    (*env)->SetObjectArrayElement(env, result, 1, title);
    (*env)->SetObjectArrayElement(env, result, 2, parent);
    (*env)->DeleteLocalRef(env, set_id);
    (*env)->DeleteLocalRef(env, title);
    (*env)->DeleteLocalRef(env, parent);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetGeolithApiVersion(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)retro_api_version();
}

JNIEXPORT jstring JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeGetGeolithVersion(
        JNIEnv *env, jclass clazz) {
    (void)clazz;
    struct retro_system_info info;
    memset(&info, 0, sizeof(info));
    retro_get_system_info(&info);
    const char *version = info.library_version ? info.library_version : "unknown";
    return (*env)->NewStringUTF(env, version);
}

JNIEXPORT jstring JNICALL
Java_com_geolith_app_emu_GeolithNative_nativeConvertRomZipToNeo(
        JNIEnv *env, jclass clazz, jint zip_fd, jintArray auxiliary_fds,
        jstring output_path, jstring set_name) {
    (void)clazz;
    if (zip_fd < 0 || output_path == NULL || set_name == NULL) {
        return (*env)->NewStringUTF(env,
                "ERROR: An open ROM ZIP descriptor, output path and set ID are required.");
    }

    const char *out = (*env)->GetStringUTFChars(env, output_path, NULL);
    const char *set = (*env)->GetStringUTFChars(env, set_name, NULL);
    if (out == NULL || set == NULL) {
        if (out != NULL) (*env)->ReleaseStringUTFChars(env, output_path, out);
        if (set != NULL) (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env, "ERROR: Could not read the output path or set ID.");
    }

    FILE *zip_file = NULL;
    uint64_t zip_size = 0;
    if (!open_zip_stream_from_fd(zip_fd, &zip_file, &zip_size)) {
        (*env)->ReleaseStringUTFChars(env, output_path, out);
        (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env,
                "ERROR: Android did not provide a readable local ROM ZIP descriptor.");
    }

    jsize aux_count = auxiliary_fds ? (*env)->GetArrayLength(env, auxiliary_fds) : 0;
    if (aux_count < 0 || aux_count > 8) {
        fclose(zip_file);
        (*env)->ReleaseStringUTFChars(env, output_path, out);
        (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env, "ERROR: Too many parent/BIOS ZIP archives were supplied.");
    }

    FILE **aux_files = aux_count
            ? (FILE **)calloc((size_t)aux_count, sizeof(FILE *)) : NULL;
    uint64_t *aux_sizes = aux_count
            ? (uint64_t *)calloc((size_t)aux_count, sizeof(uint64_t)) : NULL;
    jint *aux_input = aux_count
            ? (*env)->GetIntArrayElements(env, auxiliary_fds, NULL) : NULL;
    if (aux_count && (!aux_files || !aux_sizes || !aux_input)) {
        if (aux_input) (*env)->ReleaseIntArrayElements(env, auxiliary_fds, aux_input, JNI_ABORT);
        free(aux_files);
        free(aux_sizes);
        fclose(zip_file);
        (*env)->ReleaseStringUTFChars(env, output_path, out);
        (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env, "ERROR: Could not prepare the parent/BIOS ZIP list.");
    }

    int aux_ok = 1;
    for (jsize i = 0; i < aux_count; i++) {
        if (!open_zip_stream_from_fd(aux_input[i], &aux_files[i], &aux_sizes[i])) {
            aux_ok = 0;
            break;
        }
    }
    if (aux_input) (*env)->ReleaseIntArrayElements(env, auxiliary_fds, aux_input, JNI_ABORT);
    if (!aux_ok) {
        close_zip_streams(aux_files, (size_t)aux_count);
        free(aux_files);
        free(aux_sizes);
        fclose(zip_file);
        (*env)->ReleaseStringUTFChars(env, output_path, out);
        (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env,
                "ERROR: Android could not read one of the parent/BIOS ZIP descriptors.");
    }

    lithogen_options options;
    lithogen_options_init(&options);
    options.set_name = set;
    options.strict_crc = 1;
    options.log = lithogen_silent_log;

    lithogen_report report;
    memset(&report, 0, sizeof(report));
    lithogen_status status = lithogen_convert_cfiles(
            zip_file, zip_size, aux_files, aux_sizes, (size_t)aux_count,
            out, &options, &report);

    /* Retry only CRC-only differences, as before. The stream API rewinds
     * each already-open archive before re-reading; no ROM source is copied.
     */
    if (status == LITHOGEN_ERR_CRC && report.crc_mismatches > 0) {
        (void)remove(out);
        lithogen_options_init(&options);
        options.set_name = set;
        options.strict_crc = 0;
        options.log = lithogen_compat_log;
        memset(&report, 0, sizeof(report));
        status = lithogen_convert_cfiles(
                zip_file, zip_size, aux_files, aux_sizes, (size_t)aux_count,
                out, &options, &report);
    }

    char result[512];
    if (status == LITHOGEN_OK) {
        snprintf(result, sizeof(result),
                 "OK: Converted %s to .NEO (NGH %03X).",
                 set, report.ngh);
    } else {
        (void)remove(out);
        snprintf(result, sizeof(result), "ERROR: %s%s%s",
                 lithogen_status_str(status),
                 report.errstr[0] ? " — " : "",
                 report.errstr);
    }

    close_zip_streams(aux_files, (size_t)aux_count);
    free(aux_files);
    free(aux_sizes);
    fclose(zip_file);
    (*env)->ReleaseStringUTFChars(env, output_path, out);
    (*env)->ReleaseStringUTFChars(env, set_name, set);
    return (*env)->NewStringUTF(env, result);
}
