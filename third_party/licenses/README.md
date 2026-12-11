# Third-party notices

The Geolith + Lithogen build uses the following upstream components. The
pinned repositories under `third_party/geolith` and `third_party/lithogen`
retain the source files and their original headers.

| Component | Purpose | Notice |
|---|---|---|
| Geolith | Neo Geo AES/MVS emulation core | GEOLITH-BSD-3-CLAUSE.txt |
| Lithogen | ZIP-to-.NEO conversion and static ROM decryption/layout | LITHOGEN-BSD-3-CLAUSE.txt |
| Musashi | 68000 CPU core | MUSASHI-MIT.txt |
| Jolly Good Z80 | Z80 CPU core | JOLLY-GOOD-Z80-MIT.txt |
| miniz | ZIP archive handling | MINIZ-MIT.txt |
| Speex | Audio resampler | SPEEX-BSD-3-CLAUSE.txt |
| Zstandard | CHD/decompression support | ZSTD-BSD-LICENSE.txt |
| libchdr | CHD support | LIBCHDR-BSD-3-CLAUSE.txt |
| libretro API header | Emulator frontend API | LIBRETRO-API-MIT.txt |
| libretro-common | Utility source files used by the core | LIBRETRO-COMMON-MIT.txt |
| LZMA SDK decoder components | Archive decompression support | LZMA-SDK-PUBLIC-DOMAIN.txt |

Lithogen's BSD-3-Clause notice explicitly attributes its decryption algorithms,
tables, and ROM layout data to MAME contributors. This project links Lithogen's
conversion library only; it does not bundle the MAME emulator/runtime,
frontend, drivers, plugins, or unrelated arcade systems.

When redistributing a binary, include these notices in the app's legal/about
materials and retain the corresponding upstream source and patch history.
