# Geolith roadmap

The current priority is to consolidate the new Geolith repository and preserve the two device-tested games.

## Phase 1 — Repository and release consolidation
- [x] Pin Geolith and Lithogen source revisions.
- [x] Build the Android ARM64 native integration.
- [x] Add the Android SurfaceView/AudioTrack frontend.
- [x] Verify Metal Slug and The King of Fighters 2002 standard-compatible archives on the user's device.
- [x] Remove ROM-set DAT import and catalog from the app.
- [x] Add a silent CRC-only compatibility retry while retaining strict-first conversion.
- [ ] Build and install the first signed APK from the new Geolith repository.
- [ ] Verify that the existing app installation updates without uninstalling.

## Phase 2 — Core gameplay
- [ ] Confirm MVS and AES BIOS paths on the device.
- [ ] Stress-test long play sessions, audio continuity and frame pacing.
- [ ] Test Activity pause/resume and save-data persistence.
- [ ] Improve physical game-controller support.
- [ ] Add configurable touch-control size and placement.

## Phase 3 — Replay foundation
- [x] Retain .ngcombo.json as a legacy import format; stop treating isolated combos as the main feature.
- [x] Add independent P1/P2 joypad snapshots to the native runtime and apply them immediately before each retro_run() call.
- [x] Return a zero-based emulated-frame index from each native frame call.
- [x] Connect persistent input capture/playback to the native frame boundary using both logical player masks.
- [x] Define the versioned binary .ngreplay format with ROM and BIOS content SHA-256, core version, BIOS mode/region, frame rate, compressed initial state, delta-encoded P1/P2 inputs and integrity digest.
- [x] Add local Replay Library import/export, delete, metadata validation and linear playback.
- [x] Expose Geolith serialization/deserialization through JNI for Replay start checkpoints.
- [ ] Verify deterministic round trips and long replays on-device across MVS/AES, BIOS regions and supported ROM variants.

## Phase 4 — Save states and TAS
- [x] Expose retro_serialize_size(), retro_serialize() and retro_unserialize() through JNI for Replay checkpoints.
- [x] Add five standalone save-state slots with compressed payloads, ROM/BIOS/core identity, timestamps and SHA-256 integrity checks.
- [x] Add pause/resume at native frame boundaries and exact one-frame advance with bounded queued steps.
- [ ] Add named state bookmarks on top of the five persistent save-state slots.
- [x] Add replay takeover from a paused frame: one selected player becomes live while the other keeps the source Replay's input stream.
- [x] Save a takeover as a separate branch Replay with an independent serialized starting state, source Replay SHA-256 and exact fork frame; never overwrite the source Replay.
- [x] Add paused Replay timeline seeking to an exact frame by rebuilding native state from the embedded initial checkpoint.
- [x] Allow P1/P2 takeover branches to start from the selected timeline frame without modifying the source Replay.
- [x] Add a one-frame input editor for either player at a paused timeline position; preserve the original Replay and restore its inputs on the following frame.
- [x] Add inclusive multi-frame input ranges for either player, preserving the other player's events and restoring the original input after the range.
- [x] Add direct event-list editing: add, move, modify or delete sparse P1/P2 events, with frame-zero and duplicate-frame validation.
- [ ] Add multi-event range selection, event filtering and a dedicated deterministic re-recording editor.
- [x] Remove the obsolete Legacy Input Sequences section from the main screen; Replay remains the single full-match recording library.

## Phase 5 — ROM support expansion
- [x] Preserve strict conversion for standard-compatible sets.
- [x] Allow a quiet retry only for CRC-only mismatches.
- [ ] Add explicit recipes only when a set has verified region layouts and transforms.
- [ ] Keep unsupported or ambiguous sets blocked rather than guessing.

## Release principles

- Android 11 / API 30 minimum.
- ARM64 only.
- Keep the APK small and avoid optional bundled dependencies.
- Do not include ROMs or BIOS files.
- A successful conversion is not proof of successful gameplay; verify each title on-device.
- Keep the source ZIP unchanged and write converted .NEO images separately.
