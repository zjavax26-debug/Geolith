package com.geolith.app.state;

import com.geolith.app.replay.ReplayRecording;

/** Immutable standalone checkpoint for one exact Geolith game/BIOS configuration. */
public final class SaveStateFile {
    public static final int MAX_STATE_BYTES = 16 * 1024 * 1024;

    private final ReplayRecording.Metadata metadata;
    private final long capturedAtMillis;
    private final byte[] payload;

    public SaveStateFile(ReplayRecording.Metadata metadata, long capturedAtMillis,
                         byte[] payload) {
        if (metadata == null) throw new IllegalArgumentException("Save-state metadata is required.");
        if (capturedAtMillis <= 0) throw new IllegalArgumentException("Save-state timestamp is invalid.");
        if (payload == null || payload.length == 0 || payload.length > MAX_STATE_BYTES) {
            throw new IllegalArgumentException("Save-state payload is missing or too large.");
        }
        this.metadata = metadata;
        this.capturedAtMillis = capturedAtMillis;
        this.payload = payload.clone();
    }

    public ReplayRecording.Metadata getMetadata() { return metadata; }
    public long getCapturedAtMillis() { return capturedAtMillis; }
    public byte[] getPayload() { return payload.clone(); }

    public boolean matches(ReplayRecording.Metadata expected) {
        if (expected == null) return false;
        return metadata.getGameId().equals(expected.getGameId())
                && metadata.getRomFileName().equals(expected.getRomFileName())
                && metadata.getRomSha256().equalsIgnoreCase(expected.getRomSha256())
                && metadata.getBiosSha256().equalsIgnoreCase(expected.getBiosSha256())
                && metadata.getCoreVersion().equals(expected.getCoreVersion())
                && metadata.getSystemType().equals(expected.getSystemType())
                && metadata.getRegion().equals(expected.getRegion())
                && Math.abs(metadata.getFrameRateHz() - expected.getFrameRateHz()) <= 0.05;
    }
}
