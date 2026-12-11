APP_ABI := arm64-v8a
APP_PLATFORM := android-30
APP_OPTIM := release
APP_STL := none
APP_CFLAGS += -ffunction-sections -fdata-sections
APP_LDFLAGS += -Wl,--gc-sections
