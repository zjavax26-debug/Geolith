# Geolith

Geolith is a lightweight Android emulator for Neo Geo AES/MVS games, built around the Geolith core and Lithogen converter. It is intended for personal, non-commercial use and is not being prepared for Google Play.

## Targets

- Android 11 / API 30 minimum.
- ARM64 only (arm64-v8a).
- Neo Geo AES/MVS only.
- Keep the APK small and avoid bundling unrelated runtimes.
- Preserve imported game and BIOS ZIP files.
- Retain legacy .ngcombo.json imports while replacing the old combo concept with full-match Replay and TAS. The `.gg` example is a compact-size reference only, not a format sample for reverse engineering.

## Components

| Component | Responsibility |
|---|---|
| Geolith core | Neo Geo AES/MVS emulation, cartridge boards, video, audio and runtime protection |
| Lithogen | Builds supported Neo Geo ZIP sets into .NEO cartridge images |
| Android app | ROM/BIOS library, conversion, MVS/AES selection, BIOS inspection, touch controls and Replay/TAS library |
| JNI bridge | Starts the core, runs frames, transfers video/audio and forwards input |
| Replay/input layer | Captures and replays both players at the native frame boundary; .ngreplay files contain compressed initial states, delta-encoded inputs and integrity checks |

Geolith consumes .NEO cartridge images rather than raw game ZIPs. The original ZIP is never modified; converted images are stored in the in-app Converted ROM Library. You can open any saved image directly in Geolith, import an existing .NEO file, or export a copy to a location you choose.

## Import and play

1. Import a supported game ZIP. The filename without .zip identifies the Lithogen recipe, for example mslug.zip or kof2002.zip.
2. Import neogeo.zip for MVS. AES can use a separate aes.zip, or Geolith can build a private minimal AES archive from neo-epo.bin / neo-po.bin and 000-lo.lo when those members are already inside neogeo.zip.
3. Tap Convert & Play.
4. Conversion first checks the recipe's reference CRCs. If the only rejection is a CRC mismatch, Geolith silently retries in compatibility mode.
5. Missing required ROMs, unknown set names, unsupported recipes and I/O errors remain hard failures.
6. Choose MVS or AES after conversion succeeds. The resulting .NEO image remains in the Converted ROM Library, even when you cancel the launch dialog; open it later from that library.

The compatibility retry allows some legacy ROM variants to open even when their bytes differ from the reference dump. This can result in incorrect graphics or other differences; it is not a guarantee of full compatibility. Standard reference-matching sets continue to use the strict conversion path.

The ZIP reader accepts a different extension only when the member basename is unique and matches a recipe name. Ambiguous names and missing required members are not guessed.

There is no DAT import, ROM-set catalog or DAT asset in the app.

## BIOS

- MVS mode uses neogeo.zip. The Europe path requires sp-s2.sp1, 000-lo.lo, sfix.sfix and sm1.sm1.
- AES mode uses aes.zip. When it is absent, the app can create a private aes.zip from the AES BIOS members inside neogeo.zip: neo-epo.bin (Europe/export) or neo-po.bin (Japan), plus 000-lo.lo. The original neogeo.zip remains unchanged.
- The BIOS inspector lists archive members, checks required MVS filenames and shows whether neogeo.zip also contains the members needed to derive an AES BIOS archive.
- A small set of alternate BIOS names is accepted only when an explicit CRC32 fingerprint matches. Original ZIP contents are never changed.

## Replay

- Press **REC** during gameplay to capture a core save-state checkpoint, then record P1/P2 logical button snapshots for each emulated frame.
- Press **STOP** to write a compact `.ngreplay` file to the local Replay Library.
- The Replay Library supports import, export, delete and playback. Playback requires the exact same `.NEO` image, Geolith core version, BIOS contents, system and region.
- The file stores input changes rather than audio/video. Playback regenerates audiovisual output by running the emulation core.
- The initial serialized state is compressed and included so a replay can begin from the precise point where recording started.
- Pause during a Replay and press **BRANCH P1** or **BRANCH P2** to create a TAS continuation. The selected player becomes live; the other player's inputs continue from the source Replay while it has remaining frames.
- Press **STOP** to save the branch as a separate Replay. It stores a compressed checkpoint from the fork frame and the source Replay SHA-256/frame index. The source file is never overwritten.
- Replay format version 2 stores branch provenance and remains able to read version 1 linear Replays.

The current implementation supports full-length Replay, five independent save-state slots, pause/resume, exact one-frame advance and TAS branching from a paused Replay. A branch captures its own core state, lets one player take live control while the other continues the source Replay, and saves as a separate `.ngreplay` file with source provenance. Frame-level editing and timeline seeking remain future work.

## Pause and Frame Advance

- **PAUSE** stops the emulation loop at a native frame boundary; video remains on the last completed image and Android audio playback pauses.
- **RESUME** continues normal-speed emulation.
- **STEP 1F** is enabled only while paused and grants exactly one native `retro_run()` call per press. Multiple requests can queue up to a bounded limit, and the game remains paused afterwards.
- Frame Advance works during live gameplay and Replay recording/playback. Save-state and Replay control requests can be serviced while paused without accidentally advancing the game.

## Live Rewind

- Ordinary live gameplay keeps a rolling rewind history of up to five seconds in app memory.
- The app captures a Geolith save-state checkpoint approximately every 0.5 seconds and stores the exact logical P1/P2 input pair for every intervening frame.
- Rewind checkpoint memory is capped at 32 MB. If the cap or the device's available history requires it, older checkpoints are discarded and the button shows the actual retained rewind duration.
- Press **REWIND** to restore the nearest checkpoint and rebuild the selected earlier frame using recorded inputs. Rebuild runs without rendering intermediate frames or playing their audio.
- Rewind leaves the game paused. Press **CONTINUE** to resume from that point; the later, abandoned input history and checkpoints are discarded.
- The rewind ring is separate from Replay/TAS and is disabled during Replay recording/playback, TAS branching, and save-state operations.

## Device verification

Metal Slug and The King of Fighters 2002 have been tested by the user on an Android handset using standard-compatible archives; both ran with correct graphics and no noticeable lag. The native JNI entry points now match the Geolith application package; verify MVS and AES launch again on-device after installing the latest signed APK.

## Build

Clone the repository with its pinned source submodules:

    git clone --recurse-submodules https://github.com/zjavax26-debug/Geolith.git
    cd Geolith
    gradle assembleRelease

The project uses JDK 17, Android compile SDK 36, NDK 30.0.16248370 and builds arm64-v8a only. Local Release builds require the same four signing environment variables; GitHub Actions restores the keystore from repository secrets.

GitHub Actions runs native Release checks and JVM unit tests without assembling, signing or uploading Debug APKs. A signed ARM64 Release APK is built automatically when application files change on main (or can be started manually). The release workflow requires these repository Actions secrets:

- ANDROID_KEYSTORE_BASE64
- ANDROID_KEYSTORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

The Android application ID, Gradle namespace and Java package are now all `com.geolith.app`. Geolith therefore installs separately from earlier NeoRAGEx packages and does not update an existing `com.neoragex.app` installation.

Use a dedicated Geolith release keystore for signed builds. Keep the keystore and its passwords outside the repository, back them up securely, and add the four values above under **Settings → Secrets and variables → Actions** in this repository. Never commit the keystore or signing passwords.

## Native sources and licenses

| Component | Pinned revision | License |
|---|---|---|
| Geolith | b165a0dfbfcb3b048f6da3f61cbeab2cc57f9a43 | BSD-3-Clause |
| Lithogen | ef0f9bd94e31689def44b49e0f8351e0206b622d | BSD-3-Clause |

Additional notices for Musashi, Jolly Good Z80, miniz, Speex, Zstd, libchdr and libretro are retained under third_party/licenses. Lithogen attributes relevant ROM layout data and decryption algorithms to MAME contributors under BSD-3-Clause; the MAME emulator/runtime itself is not included.

## Preservation

Geolith does not include ROMs, BIOS files, proprietary executables or game assets. Import only files you are legally entitled to use. The app keeps imported ZIPs local and writes converted images separately.
