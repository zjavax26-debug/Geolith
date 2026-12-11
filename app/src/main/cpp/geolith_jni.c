#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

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
        JNIEnv *env, jclass clazz, jstring zip_path, jstring output_path,
        jstring set_name) {
    (void)clazz;
    if (zip_path == NULL || output_path == NULL || set_name == NULL) {
        return (*env)->NewStringUTF(env, "ERROR: ZIP path, output path and set ID are required.");
    }

    const char *zip = (*env)->GetStringUTFChars(env, zip_path, NULL);
    const char *out = (*env)->GetStringUTFChars(env, output_path, NULL);
    const char *set = (*env)->GetStringUTFChars(env, set_name, NULL);
    if (zip == NULL || out == NULL || set == NULL) {
        if (zip != NULL) (*env)->ReleaseStringUTFChars(env, zip_path, zip);
        if (out != NULL) (*env)->ReleaseStringUTFChars(env, output_path, out);
        if (set != NULL) (*env)->ReleaseStringUTFChars(env, set_name, set);
        return (*env)->NewStringUTF(env, "ERROR: Could not read one of the supplied paths.");
    }

    lithogen_options options;
    lithogen_options_init(&options);
    options.set_name = set;
    options.strict_crc = 1;
    options.log = lithogen_silent_log;

    lithogen_report report;
    memset(&report, 0, sizeof(report));
    lithogen_status status = lithogen_convert(zip, out, &options, &report);

    /*
     * Standard, reference-matching sets pass the strict conversion above.
     * Some legacy cartridge archives have a valid known set layout but
     * different ROM fingerprints. Retry only a CRC-only rejection in
     * non-strict mode; missing ROMs, unknown sets, IO errors and all other
     * hard failures remain errors. The ZIP is read-only and the fallback
     * output is kept separate from the source archive.
     */
    int usedCompatibilityFallback = 0;
    if (status == LITHOGEN_ERR_CRC && report.crc_mismatches > 0) {
        (void)remove(out);
        lithogen_options_init(&options);
        options.set_name = set;
        options.strict_crc = 0;
        options.log = lithogen_silent_log;
        memset(&report, 0, sizeof(report));
        status = lithogen_convert(zip, out, &options, &report);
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

    (*env)->ReleaseStringUTFChars(env, zip_path, zip);
    (*env)->ReleaseStringUTFChars(env, output_path, out);
    (*env)->ReleaseStringUTFChars(env, set_name, set);
    return (*env)->NewStringUTF(env, result);
}
