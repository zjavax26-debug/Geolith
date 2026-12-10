# Geolith and Lithogen Android integration

## Pinned components

- Geolith libretro core: b165a0dfbfcb3b048f6da3f61cbeab2cc57f9a43
- Lithogen converter: ef0f9bd94e31689def44b49e0f8351e0206b622d

Both sources are built for Android API 30 / arm64-v8a. Their licenses and the notices for embedded dependencies are documented in third_party/licenses/.

## Android integration

The upstream Geolith core is built using its checked-in Android NDK makefiles. Lithogen is compiled as C99 and linked statically into the JNI bridge. The Java app loads libretro.so and libgeolith_native.so.

The JNI layer initializes the core with app-private BIOS/save directories, converts supported game ZIPs, drives retro_run frame execution, transfers XRGB8888 video and stereo PCM audio, and forwards touch input.

## ROM ZIP member resolution

Lithogen recipes use board-specific suffixes such as .p1, .s1, .m1, .v1 and .c1. Some archives use another extension. The ZIP reader therefore performs:
1. exact member-name lookup;
2. unique equal-basename lookup with a different extension, requiring enough bytes for the recipe's first load extent;
3. the existing CRC-based lookup fallback where supported by Lithogen.

The same-basename lookup refuses ambiguous candidates. It does not infer parent sets or substitute unrelated files.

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
5. Convert an alternate-extension archive with CRC differences; verify that only CRC-only rejection uses the silent retry.
6. Verify that missing ROMs and unknown set names still fail.
7. Test MVS/AES startup, graphics, audio, touch, pause/resume and save data on the Android device.
