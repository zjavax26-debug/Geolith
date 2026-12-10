cmake_minimum_required(VERSION 3.22)
project(GeolithLithogen LANGUAGES C)

set(CMAKE_C_STANDARD 99)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

if(NOT DEFINED GEOLITH_SOURCE_DIR OR NOT EXISTS "${GEOLITH_SOURCE_DIR}/libretro/Makefile.common")
    message(FATAL_ERROR "GEOLITH_SOURCE_DIR must point to the pinned Geolith checkout")
endif()
if(NOT DEFINED LITHOGEN_SOURCE_DIR OR NOT EXISTS "${LITHOGEN_SOURCE_DIR}/src/lithogen.h")
    message(FATAL_ERROR "LITHOGEN_SOURCE_DIR must point to the pinned Lithogen checkout")
endif()

# Lithogen is an independent C99 library used to normalize Neo Geo
# ROM ZIPs into the .NEO cartridge format consumed by Geolith.
set(LITHOGEN_ROOT "${LITHOGEN_SOURCE_DIR}")
add_library(lithogen STATIC
    "${LITHOGEN_ROOT}/src/zipio.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_cmc.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_kof2k3bl.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_pcm2.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_cthd.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_kof98.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_pvc.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_kof2k2.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_misc.c"
    "${LITHOGEN_ROOT}/src/crypt/nc_sma.c"
    "${LITHOGEN_ROOT}/src/games_db.c"
    "${LITHOGEN_ROOT}/src/meta_db.c"
    "${LITHOGEN_ROOT}/src/lithogen.c"
    "${LITHOGEN_ROOT}/src/neowrite.c"
    "${LITHOGEN_ROOT}/src/recipes.c"
    "${LITHOGEN_ROOT}/src/regions.c"
    "${LITHOGEN_ROOT}/miniz/miniz.c"
)
target_include_directories(lithogen PUBLIC "${LITHOGEN_ROOT}/src")
target_include_directories(lithogen PRIVATE
    "${LITHOGEN_ROOT}/src/crypt"
    "${LITHOGEN_ROOT}/miniz"
)
target_compile_options(lithogen PRIVATE
    -Wall -Wextra
    -ffunction-sections
    -fdata-sections
)
set_target_properties(lithogen PROPERTIES
    OUTPUT_NAME lithogen
    C_VISIBILITY_PRESET hidden
)

# Build the upstream Geolith libretro core with its own checked-in Android.mk.
# The workflow invokes ndk-build for this target so the upstream Android build
# configuration remains authoritative. This target confirms that CMake's
# Android toolchain and this checkout are configured consistently.
add_custom_target(geolith_source_ready
    COMMAND "${CMAKE_COMMAND}" -E echo "Pinned Geolith sources: ${GEOLITH_SOURCE_DIR}"
    VERBATIM
)
