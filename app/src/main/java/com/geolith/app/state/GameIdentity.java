package com.geolith.app.state;

import java.util.Locale;

/**
 * Exactly which game, BIOS, region and core a saved machine state belongs to.
 * Save states and Replays share it: neither can be loaded into anything else.
 */
public final class GameIdentity {
    private final String gameId;
    private final String romFileName;
    private final String romSha256;
    private final String biosSha256;
    private final String coreVersion;
    private final String systemType;
    private final String region;
    private final double frameRateHz;

    public GameIdentity(String gameId, String romFileName, String romSha256,
                        String biosSha256, String coreVersion, String systemType,
                        String region, double frameRateHz) {
        this.gameId = require(gameId, "gameId", 64);
        if (!this.gameId.matches("[a-z0-9][a-z0-9_-]*")) {
            throw new IllegalArgumentException("Game ID is invalid.");
        }
        this.romFileName = require(romFileName, "ROM file name", 128);
        if (this.romFileName.contains("/") || this.romFileName.contains("\\\\")
                || !this.romFileName.toLowerCase(Locale.ROOT).endsWith(".neo")) {
            throw new IllegalArgumentException("ROM file name must be a .NEO basename.");
        }
        this.romSha256 = requireSha256(romSha256, "ROM SHA-256");
        this.biosSha256 = requireSha256(biosSha256, "BIOS ZIP SHA-256");
        this.coreVersion = require(coreVersion, "core version", 64);
        this.systemType = require(systemType, "system type", 8).toLowerCase(Locale.ROOT);
        this.region = require(region, "region", 8).toLowerCase(Locale.ROOT);
        if (!this.systemType.equals("mvs") && !this.systemType.equals("aes")) {
            throw new IllegalArgumentException("System must be MVS or AES.");
        }
        if (!this.region.equals("us") && !this.region.equals("jp")
                && !this.region.equals("as") && !this.region.equals("eu")) {
            throw new IllegalArgumentException("Region is unsupported.");
        }
        if (!Double.isFinite(frameRateHz) || frameRateHz < 1.0 || frameRateHz > 240.0) {
            throw new IllegalArgumentException("Frame rate is invalid.");
        }
        this.frameRateHz = frameRateHz;
    }

    public String getGameId() { return gameId; }
    public String getRomFileName() { return romFileName; }
    public String getRomSha256() { return romSha256; }
    public String getBiosSha256() { return biosSha256; }
    public String getCoreVersion() { return coreVersion; }
    public String getSystemType() { return systemType; }
    public String getRegion() { return region; }
    public double getFrameRateHz() { return frameRateHz; }

    /** True when a state made under {@code other} can be restored under this one. */
    public boolean matches(GameIdentity other) {
        return other != null
                && gameId.equals(other.gameId)
                && romFileName.equals(other.romFileName)
                && romSha256.equals(other.romSha256)
                && biosSha256.equals(other.biosSha256)
                && coreVersion.equals(other.coreVersion)
                && systemType.equals(other.systemType)
                && region.equals(other.region)
                && Math.abs(frameRateHz - other.frameRateHz) <= 0.05;
    }

    private static String requireSha256(String value, String label) {
        String hash = require(value, label, 64).toLowerCase(Locale.ROOT);
        if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException(label + " is invalid.");
        return hash;
    }

    private static String require(String value, String label, int max) {
        if (value == null) throw new IllegalArgumentException(label + " is missing.");
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > max) {
            throw new IllegalArgumentException(label + " is invalid.");
        }
        return trimmed;
    }
}
