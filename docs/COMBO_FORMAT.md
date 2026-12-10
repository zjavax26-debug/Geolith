# Combo file format

Geolith stores input sequences as versioned JSON files using the .ngcombo.json extension. A combo records button-state changes at emulated-frame positions so it can be replayed independently of screen resolution or touch-control layout.

## Schema

- format identifies the stable combo serialization format.
- schemaVersion is currently 1.
- gameId identifies the target Neo Geo game.
- player identifies the player.
- frameRateHz records the source frame rate.
- durationFrames records the sequence duration.
- events contains frame-indexed button snapshots.

The serialization format identifier and schema are intentionally unchanged so existing locally saved combos remain compatible.

## Storage and transfer

Combo files are stored in the app-private combo library. Import and export use Android's document picker. No broad storage permission is required. Imports are limited to 8 MB and validated by the versioned JSON codec.

## Playback and recording

The combo model is frame-indexed. Deterministic playback requires recording and replay to be connected to the emulator's completed-frame boundary. The shared Java controller maintains logical button snapshots; native integration remains a follow-on feature.

The external macro overlay is separate from emulator-native playback. It uses per-app calibration and time-based Android gestures, so it is not a frame-accurate substitute for native replay.
