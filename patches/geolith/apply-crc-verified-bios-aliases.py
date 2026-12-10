#!/usr/bin/env python3
"""Apply CRC-verified aliases for known legacy Neo Geo BIOS ZIP member names."""
from pathlib import Path
import sys

SOURCE = Path("third_party/geolith/src/geo.c")
MARKER = "static void *geo_bios_extract_alias("

HELPERS = r'''
/*
 * Some BIOS archives use alternate member names from the ones expected by the
 * emulator. Accept only aliases whose CRC32 identifies the exact BIOS image
 * expected by the core. The input ZIP remains untouched.
 */
static void *geo_bios_extract_alias(mz_zip_archive *zip_archive,
                                    const char *canonical_name,
                                    size_t *out_size) {
    const char *alias = NULL;
    uint32_t expected_crc = 0;
    mz_uint32 file_index = 0;
    mz_zip_archive_file_stat stat;

    if (!strcmp(canonical_name, "sp-s2.sp1")) {
        alias = "neo-geo.rom";
        expected_crc = 0x9036d879;
    } else if (!strcmp(canonical_name, "000-lo.lo")) {
        alias = "ng-lo.rom";
        expected_crc = 0x5a86cff2;
    } else if (!strcmp(canonical_name, "sfix.sfix")) {
        alias = "ng-sfix.rom";
        expected_crc = 0xc2ea0cfd;
    } else if (!strcmp(canonical_name, "sm1.sm1")) {
        alias = "ng-sm1.rom";
        expected_crc = 0x94416d67;
    } else if (!strcmp(canonical_name, "uni-bios_4_0.rom")) {
        alias = "uni-bios.rom";
        expected_crc = 0xa7aab458;
    }

    if (alias == NULL ||
        !mz_zip_reader_locate_file_v2(zip_archive, alias, NULL, 0, &file_index) ||
        !mz_zip_reader_file_stat(zip_archive, file_index, &stat) ||
        (uint32_t)stat.m_crc32 != expected_crc) {
        return NULL;
    }

    geo_log(GEO_LOG_INF, "Using verified BIOS alias %s for %s\n",
            alias, canonical_name);
    return mz_zip_reader_extract_to_heap(zip_archive, file_index, out_size, 0);
}

static void *geo_bios_extract_file(mz_zip_archive *zip_archive,
                                   const char *filename,
                                   size_t *out_size) {
    void *data = mz_zip_reader_extract_file_to_heap(
        zip_archive, filename, out_size, 0);
    if (data != NULL)
        return data;
    return geo_bios_extract_alias(zip_archive, filename, out_size);
}

'''

REPLACEMENTS = [
    (
        'romdata.b = mz_zip_reader_extract_file_to_heap(zip_archive, biosrom,\n'
        '        &(romdata.bsz), 0);',
        'romdata.b = geo_bios_extract_file(zip_archive, biosrom,\n'
        '        &(romdata.bsz));',
    ),
    (
        'romdata.l0 = mz_zip_reader_extract_file_to_heap(zip_archive,\n'
        '        "000-lo.lo", &(romdata.l0sz), 0);',
        'romdata.l0 = geo_bios_extract_file(zip_archive,\n'
        '        "000-lo.lo", &(romdata.l0sz));',
    ),
    (
        'romdata.sfix = mz_zip_reader_extract_file_to_heap(zip_archive,\n'
        '            "sfix.sfix", &(romdata.sfixsz), 0);',
        'romdata.sfix = geo_bios_extract_file(zip_archive,\n'
        '            "sfix.sfix", &(romdata.sfixsz));',
    ),
    (
        'romdata.sm = mz_zip_reader_extract_file_to_heap(zip_archive,\n'
        '            "sm1.sm1", &(romdata.smsz), 0);',
        'romdata.sm = geo_bios_extract_file(zip_archive,\n'
        '            "sm1.sm1", &(romdata.smsz));',
    ),
]

def main() -> int:
    if not SOURCE.is_file():
        print(f"Geolith source file not found: {SOURCE}", file=sys.stderr)
        return 2

    source = SOURCE.read_text(encoding="utf-8")
    if MARKER in source:
        print("verified BIOS aliases already applied.")
        return 0

    loader = "static int geo_bios_load(mz_zip_archive *zip_archive) {"
    if source.count(loader) != 1:
        print("Expected exactly one Geolith BIOS loader.", file=sys.stderr)
        return 3

    for old, new in REPLACEMENTS:
        count = source.count(old)
        if count != 1:
            print(f"Expected one source occurrence, found {count}: {old.splitlines()[0]}",
                  file=sys.stderr)
            return 4
        source = source.replace(old, new, 1)

    source = source.replace(loader, HELPERS + loader, 1)

    required = [
        "geo_bios_extract_alias", "0x9036d879", "0x5a86cff2",
        "0xc2ea0cfd", "0x94416d67", "0xa7aab458",
        "geo_bios_extract_file(zip_archive, biosrom",
        'geo_bios_extract_file(zip_archive,\n        "000-lo.lo"',
    ]
    for item in required:
        if item not in source:
            print(f"Post-edit verification failed: {item}", file=sys.stderr)
            return 5

    SOURCE.write_text(source, encoding="utf-8")
    print("Applied and verified CRC-checked verified BIOS aliases.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
