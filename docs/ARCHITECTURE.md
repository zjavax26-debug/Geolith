# Geolith architecture

## Guiding principles

Geolith is a small Android application for Neo Geo AES/MVS. Keep the Android UI, cartridge conversion, emulation runtime and portable combo format independent. Do not bundle game data or unrelated emulator runtimes.

## Layers

### Android application

Owns the local game/BIOS ZIP library, conversion action, converted-image library, MVS/AES selection, BIOS inspection, touch controls and Replay/TAS browser. It does not import or store ROM-set DAT files.

### ROM identification and conversion

The game ZIP filename without extension selects a known Lithogen set recipe. Lithogen resolves recipe member names by exact filename first, then by a unique equal basename with a different extension. It checks required members and expected load extents.

Conversion uses a strict-first policy:
1. Attempt conversion with the recipe's expected CRC32 values.
2. If and only if the failure is a CRC mismatch, remove any partial output and retry with non-strict CRC handling.
3. Missing required ROMs, unknown set names, unsupported recipes and I/O errors remain hard failures.

The retry is quiet. It supports legacy variants whose bytes differ from the reference dump, but it can produce an image with incorrect graphics or other differences. It must not be described as lossless or fully compatible. The source ZIP remains read-only; the .NEO output is retained in the app-private Converted ROM Library, where it can be launched again or exported to user-selected storage. Imported .NEO images are stored in the same library and can be launched without reconversion.

### Geolith runtime

Geolith is the Neo Geo AES/MVS emulator. It consumes converted .NEO images, loads the selected system BIOS, initializes cartridge identity and board/protection behaviour, and executes frames through the libretro interface.

### Lithogen

Lithogen is a C99 library that assembles cartridge regions and performs supported static ROM layout/decryption recipes. Runtime protection remains in Geolith. Conversion calls are serialized because Lithogen's decryption implementation maintains translation-unit state.

### JNI and Android frontend

The JNI bridge initializes Geolith with the app's save directory and supplies the selected SAF BIOS ZIP through the core's in-memory BIOS loader; the original BIOS archive is not staged on disk. It exposes the frame call, copies XRGB8888 video frames, queues stereo PCM samples, forwards touch input and returns fatal error messages.

The Java gameplay Activity runs the core at its reported frame rate, draws to a landscape SurfaceView with nearest-neighbour scaling, writes audio through AudioTrack and supplies D-pad/A/B/C/D/Start/Select controls.

### BIOS

- MVS uses neogeo.zip; the Europe path requires sp-s2.sp1, 000-lo.lo, sfix.sfix and sm1.sm1.
- AES uses aes.zip. If it is not imported, the Android frontend may stage a minimal private aes.zip from neo-epo.bin / neo-po.bin and 000-lo.lo found in neogeo.zip. The source archive is never modified.
- The inspector lists ZIP members and checks required MVS filenames.
- Alternate BIOS member names are accepted only through explicit aliases with exact CRC32 fingerprints.

### Combo layer

NeoGeoInputState already combines TOUCH, PHYSICAL and MACRO input sources for two players. ComboSequence, ComboRecorder, ComboPlaybackCursor and SharedComboController provide a partial frame-indexed, single-player input timeline. They are not yet wired to GeolithActivity or the actual native retro_run() boundary. The old .ngcombo.json format is now legacy import compatibility; full-match Replay will use a new versioned format with both players, ROM identity, core/BIOS metadata and frame-count validation. Native TAS branching will build on deterministic save states.

## Android build

- Minimum Android API: 30.
- ABI: arm64-v8a only.
- Native dependencies: pinned Geolith and Lithogen submodules.
- JNI library: libgeolith_native.so.

GitHub Actions compiles the Release native libraries, runs JVM unit tests without packaging Debug APKs, and builds a signed ARM64 Release APK on application changes. The workflow also verifies the APK signature and packaged native libraries.

## Verification

The user has reported successful, smooth gameplay for tested Metal Slug and The King of Fighters 2002 standard-compatible archives. The silent CRC-only fallback and new Geolith application namespace require a fresh APK and regression test. Do not infer compatibility for every Lithogen-recognized set from those two games.
