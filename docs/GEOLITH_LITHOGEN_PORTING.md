# Geolith and Lithogen Android integration

## Pinned components

- Geolith libretro core: b165a0dfbfcb3b048f6da3f61cbeab2cc57f9a43
- Lithogen converter: ef0f9bd94e31689def44b49e0f8351e0206b622d

Both sources are built for Android API 30 / arm64-v8a. Their licenses and the notices for embedded dependencies are documented in third_party/licenses/.

## Android integration

The upstream Geolith core is built using its checked-in Android NDK makefiles. Lithogen is compiled as C99 and linked statically into the JNI bridge. The Java app loads libretro.so and libgeolith_native.so.

The JNI layer passes the selected BIOS ZIP to the core through its in-memory BIOS loader, manages app-private save data, converts supported game ZIPs, drives retro_run frame execution, transfers XRGB8888 video and stereo PCM audio, and forwards touch input.

## ROM ZIP member resolution

The catalog supplies the exact set ID and real game title for each supported entry. Lithogen searches the selected game ZIP first by exact ROM member name, then searches the supplied parent-set and BIOS archives, and finally uses its CRC-based fallback where supported. Android opens these archives through their persisted SAF document descriptors; source ZIPs are not copied into app storage or cache.

Members are not substituted solely because their basenames match with different extensions. Missing required members remain conversion failures rather than guesses.

## Conversion policy

The app attempts strict CRC validation first. If Lithogen returns only a CRC mismatch, JNI removes any partial output and retries with strict_crc = 0. Warnings are suppressed from the user-facing flow. Missing required members, unknown set IDs, unsupported recipes and I/O errors remain failures.

This is an interoperability fallback, not proof that the archive is byte-identical to the reference dump. A successful conversion may still contain graphics or other differences. Standard matching archives continue to convert on the strict path.

Conversion calls must remain serialized because Lithogen's decryption code retains translation-unit state. Do not run multiple conversions concurrently.

## BIOS aliases

The Geolith integration contains a small table of alternate BIOS filenames with exact CRC32 checks. Only explicitly listed names and fingerprints are accepted. Do not generalize this into blind file renaming or generate missing BIOS data.

## Verification checklist

1. Build the Geolith ARM64 core and Lithogen.
2. Compile the integrated JNI bridge.
3. Run Java unit tests and assemble the Android debug APK.
4. Convert standard-compatible Metal Slug and KOF 2002 archives; verify that strict conversion remains successful.
5. Convert a clone or hack that depends on its parent ZIP; verify that the parent archive is searched.
6. Verify that missing ROMs and unknown set names still fail.
7. Test MVS/AES startup, graphics, audio, touch, pause/resume and save data on the Android device.
