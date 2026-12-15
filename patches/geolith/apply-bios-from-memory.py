#!/usr/bin/env python3
"""Allow the Android frontend to give Geolith its SAF-selected BIOS ZIP in memory."""
from pathlib import Path
import sys

SOURCE = Path("third_party/geolith/libretro/libretro.c")
HEADER = Path("third_party/geolith/libretro/libretro.h")

GLOBAL_MARKER = "static void *romdata = NULL;\n"
SETTER_MARKER = "RETRO_API void retro_set_bios_memory("
OLD_LOAD = """    if (!geo_bios_load_file(biospath)) {
        log_cb(RETRO_LOG_ERROR, "Failed to load bios at: %s\\n", biospath);
        return false;
    }
"""
NEW_LOAD = """    bool bios_loaded = false;
    if (frontend_bios_data && frontend_bios_size) {
        const void *bios_data = frontend_bios_data;
        size_t bios_size = frontend_bios_size;
        frontend_bios_data = NULL;
        frontend_bios_size = 0;
        bios_loaded = geo_bios_load_mem((void *)bios_data, bios_size) != 0;
    } else {
        bios_loaded = geo_bios_load_file(biospath) != 0;
    }
    if (!bios_loaded) {
        log_cb(RETRO_LOG_ERROR, "Failed to load bios at: %s\\n", biospath);
        return false;
    }
"""

GLOBALS = """/* One-shot BIOS ZIP supplied by the Android SAF frontend. The core consumes
 * it during retro_load_game(), extracts the required members, and retains no
 * pointer to this buffer after geo_bios_load_mem() returns.
 */
static const void *frontend_bios_data = NULL;
static size_t frontend_bios_size = 0;

RETRO_API void retro_set_bios_memory(const void *data, size_t size) {
    frontend_bios_data = (data && size) ? data : NULL;
    frontend_bios_size = (data && size) ? size : 0;
}
"""

HEADER_ANCHOR = "RETRO_API bool retro_load_game(const struct retro_game_info *game);\n"
HEADER_DECL = """/* Android frontend extension: use an already-authorized BIOS ZIP descriptor
 * without creating a temporary copy or filesystem link.
 */
RETRO_API void retro_set_bios_memory(const void *data, size_t size);
"""

def replace_once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)
    if count != 1:
        raise RuntimeError(f"Expected exactly one {label}, found {count}")
    return text.replace(old, new, 1)

def main() -> int:
    if not SOURCE.is_file() or not HEADER.is_file():
        print("Pinned Geolith libretro sources were not checked out.", file=sys.stderr)
        return 2

    source = SOURCE.read_text(encoding="utf-8")
    header = HEADER.read_text(encoding="utf-8")

    if SETTER_MARKER in source:
        if "retro_set_bios_memory" in header and "frontend_bios_data" in source:
            print("Geolith in-memory BIOS loader already applied.")
            return 0
        print("Partial in-memory BIOS patch detected; refusing to continue.", file=sys.stderr)
        return 3

    source = replace_once(source, GLOBAL_MARKER, GLOBAL_MARKER + GLOBALS,
                          "ROM data global marker")
    source = replace_once(source, OLD_LOAD, NEW_LOAD, "BIOS file-load call")
    header = replace_once(header, HEADER_ANCHOR, HEADER_DECL + HEADER_ANCHOR,
                          "retro_load_game declaration")

    for token in ("frontend_bios_data", "frontend_bios_size",
                  "geo_bios_load_mem((void *)bios_data, bios_size)",
                  "retro_set_bios_memory"):
        if token not in source + header:
            print(f"Post-edit verification failed: {token}", file=sys.stderr)
            return 4

    SOURCE.write_text(source, encoding="utf-8")
    HEADER.write_text(header, encoding="utf-8")
    print("Applied and verified in-memory BIOS ZIP loading.")
    return 0

if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"Could not apply in-memory BIOS loader: {exc}", file=sys.stderr)
        raise SystemExit(5)
