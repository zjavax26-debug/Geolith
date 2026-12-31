# Geolith

Geolith is a lightweight Android emulator for Neo Geo AES/MVS games, built around the Geolith core and Lithogen converter. It is intended for personal, non-commercial use and is not being prepared for Google Play.

## Targets

- Android 11 / API 30 minimum.
- ARM64 only (arm64-v8a).
- Neo Geo AES/MVS only.
- Keep the APK small and avoid bundling unrelated runtimes.
- Read game and BIOS ZIPs directly from one user-selected folder with a persistent Android folder grant; never copy the source archives into the app.
- Retain legacy .ngcombo.json imports while replacing the old combo concept with full-match Replay and TAS. The `.gg` example is a compact-size reference only, not a format sample for reverse engineering.

## Components

| Component | Responsibility |
|---|---|
| Geolith core | Neo Geo AES/MVS emulation, cartridge boards, video, audio and runtime protection |
| Lithogen | Builds supported Neo Geo ZIP sets into .NEO cartridge images |
| Android app | Persistent SAF ROM/BIOS folder, in-place source access, private converted-image library, MVS/AES launch, touch controls and Replay/TAS library |
| JNI bridge | Starts the core, runs frames, transfers video/audio and forwards input |
| Replay/input layer | Captures and replays both players at the native frame boundary; .ngreplay files contain compressed initial states, delta-encoded inputs and integrity checks |

Geolith consumes .NEO cartridge images rather than raw game ZIPs. The selected source folder remains the source of truth: game ZIPs and BIOS ZIPs are opened through their Android document descriptors, not copied into the app or cache. Converted .NEO images are stored privately in Geolith while their matching source ZIP remains in the selected folder. Changing the selected ROM folder clears all converted .NEO images from the previous folder; a normal folder scan also removes any converted image whose source ZIP has been deleted or renamed.

## ROM folder and play

1. On first launch, choose one folder containing game ZIPs and the BIOS archive(s). Android persists the folder permission until the user changes it.
2. The app displays the complete 282-set catalog embedded in the pinned Lithogen database. Game rows use their catalog titles rather than ZIP filenames; supported AES variants, prototypes and bootleg/hack sets are included.
3. A game name is enabled when its matching `.zip` archive exists in the selected folder or its converted `.NEO` image is already stored by Geolith. Games with neither are shown disabled.
4. Tap an enabled game. If its `.NEO` image already exists, Geolith starts it immediately. Otherwise Geolith converts the matching ZIP and automatically launches the game after a successful conversion; a brief toast reports the conversion.
5. Hold a converted game name to export a copy of its `.NEO` image or delete the converted image. Deleting the `.NEO` never deletes the source ZIP.
6. Parent-set and `neogeo.zip` archives are opened directly from the selected folder when a conversion needs them. The original ZIP files are never copied or changed.

The catalog is searchable and displayed in a bounded, scrollable list. Only ten rows are visible at once. `neogeo.zip` and `aes.zip` are detected separately as BIOS archives and are not shown as games.

Each conversion checks the recipe's reference CRCs. If the only rejection is a CRC mismatch, Geolith silently retries in compatibility mode. Missing required ROMs, unknown set names, unsupported recipes and I/O errors remain hard failures. The compatibility retry allows some legacy variants to open when their bytes differ from the reference dump; this can result in incorrect graphics or other differences and is not a guarantee of full compatibility.

There is no DAT import step: the supported game catalog and its conversion recipes are included with Lithogen. ROMs are identified by their catalog set IDs; ZIP members with unrelated filenames or extensions are not guessed.

## BIOS

- MVS mode opens neogeo.zip directly from the selected folder.
- AES mode opens aes.zip when present; otherwise Geolith can use neogeo.zip directly when it also contains neo-epo.bin / neo-po.bin and 000-lo.lo.
- Geolith keeps the selected BIOS document descriptor open and passes its contents to the core's in-memory BIOS loader. No symbolic link or temporary BIOS archive is created, and the BIOS ZIP is never copied into app storage or cache.
- The core performs the authoritative BIOS checks, including its CRC-verified alternate member handling.

## Interface themes

The current home screen is the **Default** theme. Its Classic/Neon **Skin** and Auto/Light/Dark **Mode** choices are separate overflow-menu options and apply only to Default. The **NeoLith** theme (inspired by NeoRAGEx PC) now has GAMES/PREVIEW and OPTIONS/EVENTS pages, horizontal navigation, lazy-loaded previews, a panning WebP background, a one-time first-page startup animation that follows the NeoRAGEx PC frame-drawing order (tap to skip), PC-style OPTIONS menu with sub-menus, procedural button sounds (can be switched off or replaced by your own `res/raw/neolith_click.wav`), transparent preview panel, bitmap-style Pixel Operator Mono text and a classic arrow/drag scrollbar. Both themes reuse Geolith's existing catalog, ROM conversion, emulation and Replay/TAS logic. The implementation plan and preview archive naming rules are documented in [docs/NEORAGEX_THEME_SPEC.md](docs/NEORAGEX_THEME_SPEC.md).

## In-game controls

- All touch controls are drawn over the game. **MENU** (or the Android back gesture) pauses and opens Controles, Display, Move List, System, Minimizar and Salir. Only the four tabs scroll; Minimizar and Salir stay in place.
- **Minimizar** works like the phone's Home button: the game is saved in memory and continues when you return.
- **Sensibilidad del Stick** changes with each tap: Stick 1 to Stick 6 (the ring grows and the stick needs a longer throw), then DPAD. With **Palo Suave** off the stick only rests in the centre or on eight points.
- The default screen has START, COIN, LOAD, MENU, the stick and A, B, C, D. COIN is also the AES **Select** button: Geolith reads both from the same input.
- **Software Macro** adds or removes the combination buttons (AB, AC, AD, BC, BD, CD, ABC, ABD, BCD, ABCD).
- **Extra Button** and **Extra Button2** can Load, Save, switch between player 1 and 2, Pause, Rewind or stay hidden.
- **Controles: Táctil** opens the layout editor over the running game: tap to select several controls, drag to move them, resize or fade with the slider, snap to a grid, Undo, Reset and Done. A layout can apply to the system (MVS/AES) or to one game only.
- With **Usar controlador**, **Controles: Hardware** maps the gamepad per port (P1/P2) and per system or game. The first controller drives the selected player and a second one drives the other.
- **Display**: scale, scanlines, smoothing, auto rotate, play time and a framed background picture.
- **System**: mute, frame skip, save states, per-game auto-save, Rewind and TAS Buttons switches (off by default), the MVS service button and restart.
- **Overclock CPU** (System) runs the 68000 at 125%, 150%, 175% or 200% and is remembered for each game. It does not speed the game up: it reduces the slowdown the original hardware had in busy scenes. It can cause glitches. Replays cannot be recorded or played while it is on. The levels need `patches/geolith/apply-overclock-levels.py`, which the workflows run.
- **Picture in Picture** (System, off by default): leaving the game shrinks it to a floating window that keeps running, so the home screen and the ROM list stay usable. Choosing another game there replaces it.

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
- Automatic Rewind can be enabled or disabled in the in-game menu (MENU > Controles > Rewind). The preference is saved.
- Each **REWIND** tap restores exactly one preceding checkpoint (normally 0.5 seconds), and the game remains paused. Additional taps step farther back without resuming.
- **CONTINUE** resumes from the selected checkpoint and discards the later alternate future.
- Rebuild does not render intermediate frames or play their audio. The rewind ring is separate from Replay/TAS and is disabled during Replay recording/playback, TAS branching, and save-state operations.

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

Geolith does not include ROMs, BIOS files, proprietary executables or game assets. Select only folders and files you are legally entitled to use. Source ROM and BIOS ZIPs remain in their original folder; only converted .NEO images are stored by the app.
