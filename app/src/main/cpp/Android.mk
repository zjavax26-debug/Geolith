APP_CPP_PATH := $(call my-dir)
LOCAL_PATH := $(APP_CPP_PATH)
ROOT_DIR := $(APP_CPP_PATH)/../../../..
GEOLITH_DIR := $(ROOT_DIR)/third_party/geolith
LITHOGEN_DIR := $(ROOT_DIR)/third_party/lithogen
CORE_DIR := $(GEOLITH_DIR)

include $(CORE_DIR)/libretro/Makefile.common

# Upstream Geolith core. Export only the stable libretro ABI from this module.
include $(CLEAR_VARS)
LOCAL_MODULE := retro
LOCAL_SRC_FILES := $(SOURCES_C)
LOCAL_CFLAGS := -O3 -fomit-frame-pointer -DANDROID -D__LIBRETRO__ -DZ7_ST $(INCFLAGS) $(FLAGS) -ffunction-sections -fdata-sections
# The 68000 core arms a setjmp() trap on every instruction. Android's setjmp()
# saves the signal mask with a system call, as BSD's does, so select the core's
# BSD path, which uses _setjmp(). Without it games slow down, more so overclocked.
LOCAL_CFLAGS += -D_BSD_SETJMP_H
LOCAL_LDFLAGS := -Wl,-version-script=$(CORE_DIR)/libretro/link.T -Wl,--gc-sections
LOCAL_LDLIBS := -lz -llog
include $(BUILD_SHARED_LIBRARY)

# Lithogen is linked statically into the JNI bridge so its converter does not
# add another shared-library dependency to the APK.
include $(CLEAR_VARS)
LOCAL_MODULE := lithogen
LOCAL_SRC_FILES := \
    $(LITHOGEN_DIR)/src/zipio.c \
    $(LITHOGEN_DIR)/src/crypt/nc_cmc.c \
    $(LITHOGEN_DIR)/src/crypt/nc_kof2k3bl.c \
    $(LITHOGEN_DIR)/src/crypt/nc_pcm2.c \
    $(LITHOGEN_DIR)/src/crypt/nc_cthd.c \
    $(LITHOGEN_DIR)/src/crypt/nc_kof98.c \
    $(LITHOGEN_DIR)/src/crypt/nc_pvc.c \
    $(LITHOGEN_DIR)/src/crypt/nc_kof2k2.c \
    $(LITHOGEN_DIR)/src/crypt/nc_misc.c \
    $(LITHOGEN_DIR)/src/crypt/nc_sma.c \
    $(LITHOGEN_DIR)/src/games_db.c \
    $(LITHOGEN_DIR)/src/meta_db.c \
    $(LITHOGEN_DIR)/src/lithogen.c \
    $(LITHOGEN_DIR)/src/neowrite.c \
    $(LITHOGEN_DIR)/src/recipes.c \
    $(LITHOGEN_DIR)/src/regions.c \
    $(LITHOGEN_DIR)/miniz/miniz.c
LOCAL_C_INCLUDES := $(LITHOGEN_DIR)/src $(LITHOGEN_DIR)/src/crypt $(LITHOGEN_DIR)/miniz
LOCAL_CFLAGS := -std=c99 -Wall -Wextra -ffunction-sections -fdata-sections
include $(BUILD_STATIC_LIBRARY)

# JNI facade and Android frame/audio/input bridge.
include $(CLEAR_VARS)
LOCAL_MODULE := geolith_native
LOCAL_SRC_FILES := geolith_jni.c geolith_runtime.c
LOCAL_C_INCLUDES := $(LITHOGEN_DIR)/src $(CORE_DIR)/libretro
LOCAL_SHARED_LIBRARIES := retro
LOCAL_STATIC_LIBRARIES := lithogen
LOCAL_LDLIBS := -llog
include $(BUILD_SHARED_LIBRARY)

APP_CPP_PATH := $(call my-dir)
