#include <jni.h>
#include <stdint.h>
#include <stdio.h>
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
        JNIEnv *env, jclass clazz, jint zip_fd, jstring output_path,
        jstring set_name) {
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

    /*
     * SAF descriptors are already-open file handles. Reopening
     * /proc/self/fd/<n> with fopen() is not reliable for Android document
     * providers, so duplicate the descriptor and let Lithogen read the FILE
     * directly through miniz's cfile interface. The source ZIP is never
     * copied into app storage or cache.
     */
    int owned_fd = dup((int)zip_fd);
    if (owned_fd < 0) {
        (*env)->ReleaseStringUTFChars(env, output_path, out);
        (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env, "ERROR: Could not duplicate the opened ROM ZIP descriptor.");
    }

    struct stat zip_stat;
    if (fstat(owned_fd, &zip_stat) != 0 || !S_ISREG(zip_stat.st_mode)
            || zip_stat.st_size <= 0) {
        close(owned_fd);
        (*env)->ReleaseStringUTFChars(env, output_path, out);
        (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env,
                "ERROR: Android did not provide a seekable local ZIP file. Move the ROM ZIP to device storage and choose that folder.");
    }

    FILE *zip_file = fdopen(owned_fd, "rb");
    if (zip_file == NULL) {
        close(owned_fd);
        (*env)->ReleaseStringUTFChars(env, output_path, out);
        (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env, "ERROR: Could not create a readable stream for the ROM ZIP.");
    }

    lithogen_options options;
    lithogen_options_init(&options);
    options.set_name = set;
    options.strict_crc = 1;
    options.log = lithogen_silent_log;

    lithogen_report report;
    memset(&report, 0, sizeof(report));
    lithogen_status status = lithogen_convert_cfile(
            zip_file, (uint64_t)zip_stat.st_size, out, &options, &report);

    /*
     * Preserve the existing compatibility retry: only a CRC-only rejection
     * is retried with strict CRC checking disabled. The stream API rewinds
     * the same open descriptor before each read; no source file is copied.
     */
    int usedCompatibilityFallback = 0;
    if (status == LITHOGEN_ERR_CRC && report.crc_mismatches > 0) {
        (void)remove(out);
        lithogen_options_init(&options);
        options.set_name = set;
        options.strict_crc = 0;
        options.log = lithogen_silent_log;
        memset(&report, 0, sizeof(report));
        status = lithogen_convert_cfile(
                zip_file, (uint64_t)zip_stat.st_size, out, &options, &report);
        usedCompatibilityFallback = status == LITHOGEN_OK;
    }

    char result[512];
    if (status == LITHOGEN_OK) {
        (void)usedCompatibilityFallback;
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

    fclose(zip_file);
    (*env)->ReleaseStringUTFChars(env, output_path, out);
    (*env)->ReleaseStringUTFChars(env, set_name, set);
    return (*env)->NewStringUTF(env, result);
}
