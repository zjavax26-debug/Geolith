package com.geolith.app.state;

/** Immutable standalone checkpoint for one exact Geolith game/BIOS configuration. */
public final class SaveStateFile {
    public static final int MAX_STATE_BYTES = 16 * 1024 * 1024;

    private final GameIdentity identity;
    private final long capturedAtMillis;
    private final byte[] payload;

    public SaveStateFile(GameIdentity identity, long capturedAtMillis, byte[] payload) {
        if (identity == null) throw new IllegalArgumentException("Save-state identity is required.");
        if (capturedAtMillis <= 0) throw new IllegalArgumentException("Save-state timestamp is invalid.");
        if (payload == null || payload.length == 0 || payload.length > MAX_STATE_BYTES) {
            throw new IllegalArgumentException("Save-state payload is missing or too large.");
        }
        this.identity = identity;
        this.capturedAtMillis = capturedAtMillis;
        this.payload = payload.clone();
    }

    public GameIdentity getIdentity() { return identity; }
    public long getCapturedAtMillis() { return capturedAtMillis; }
    public byte[] getPayload() { return payload.clone(); }

    public boolean matches(GameIdentity expected) {
        return identity.matches(expected);
    }
}
