# Legacy input-sequence format

The former combo scaffold used versioned JSON files with the .ngcombo.json extension. These files contain a single player's button-state changes indexed by emulated frame. They remain supported as legacy imports only; they are not the new full-match Replay format.

## Legacy schema

- format identifies the stable combo serialization format.
- schemaVersion is currently 1.
- gameId identifies the target Neo Geo game.
- player identifies the player.
- frameRateHz records the source frame rate.
- durationFrames records the sequence duration.
- events contains frame-indexed button snapshots.

The serialization format identifier and schema are intentionally unchanged so existing locally saved combos remain compatible.

## Legacy storage and transfer

Combo files are stored in the app-private combo library. Import and export use Android's document picker. No broad storage permission is required. Imports are limited to 8 MB and validated by the versioned JSON codec.

## Legacy playback and recording

The legacy sequence model is frame-indexed but single-player. The Java controller scaffold is not connected to GeolithActivity's live retro_run() loop. New Replay files will record both player ports at the native frame boundary and include game/core/BIOS identity.

