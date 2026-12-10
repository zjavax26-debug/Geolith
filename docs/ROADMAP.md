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

## Phase 3 — Combo integration
- [x] Retain the portable frame-indexed .ngcombo.json format and local combo library.
- [ ] Connect recording to Geolith's completed-frame boundary.
- [ ] Connect playback to frame-synchronous input injection.
- [ ] Verify timing and cancellation with longer combinations.

## Phase 4 — ROM support expansion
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
