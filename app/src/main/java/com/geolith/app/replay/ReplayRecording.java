package com.geolith.app.replay;

import com.geolith.app.combo.ComboSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Immutable full-match recording of both Neo Geo players at emulated-frame boundaries. */
public final class ReplayRecording {
    public static final int FORMAT_VERSION = 2;
    public static final int INPUT_MAP_VERSION = 1;
    public static final int MAX_STATE_BYTES = 16 * 1024 * 1024;
    public static final int MAX_EVENTS = 2_000_000;
    public static final long MAX_FRAMES = 100_000_000L;

    private final Metadata metadata;
    private final byte[] initialState;
    private final long frameCount;
    private final List<InputEvent> events;
    private final BranchInfo branchInfo;

    public ReplayRecording(Metadata metadata, byte[] initialState,
                           long frameCount, List<InputEvent> events) {
        this(metadata, initialState, frameCount, events, null);
    }

    public ReplayRecording(Metadata metadata, byte[] initialState,
                           long frameCount, List<InputEvent> events,
                           BranchInfo branchInfo) {
        if (metadata == null) throw new IllegalArgumentException("Replay metadata is required.");
        if (initialState == null || initialState.length == 0
                || initialState.length > MAX_STATE_BYTES) {
            throw new IllegalArgumentException("Replay initial state is missing or too large.");
        }
        if (frameCount < 1 || frameCount > MAX_FRAMES) {
            throw new IllegalArgumentException("Replay frame count is outside the supported range.");
        }
        if (events == null || events.isEmpty() || events.size() > MAX_EVENTS) {
            throw new IllegalArgumentException("Replay input event list is empty or too large.");
        }

        ArrayList<InputEvent> copy = new ArrayList<>(events.size());
        long previousFrame = -1;
        for (InputEvent event : events) {
            if (event == null || event.getFrame() <= previousFrame
                    || event.getFrame() >= frameCount) {
                throw new IllegalArgumentException("Replay events must be strictly ordered and within the recording.");
            }
            copy.add(event);
            previousFrame = event.getFrame();
        }
        if (copy.get(0).getFrame() != 0) {
            throw new IllegalArgumentException("Replay must define both players' inputs at frame zero.");
        }

        this.metadata = metadata;
        this.initialState = initialState.clone();
        this.frameCount = frameCount;
        this.events = Collections.unmodifiableList(copy);
        this.branchInfo = branchInfo;
    }

    public Metadata getMetadata() { return metadata; }
    public byte[] getInitialState() { return initialState.clone(); }
    public long getFrameCount() { return frameCount; }
    public List<InputEvent> getEvents() { return events; }
    public BranchInfo getBranchInfo() { return branchInfo; }
    public boolean isBranch() { return branchInfo != null; }
    public double getDurationSeconds() { return frameCount / metadata.getFrameRateHz(); }

    /**
     * Creates an independent Replay variant that replaces one player's input
     * for exactly one frame, then restores the original P1/P2 input snapshots.
     */
    public ReplayRecording withSingleFrameInputOverride(long targetFrame,
                                                         int player,
                                                         int replacementMask) {
        return withInputRangeOverride(targetFrame, targetFrame, player, replacementMask);
    }

    /**
     * Replaces one player's complete input snapshot over an inclusive frame
     * range. Events for the other player remain active inside the range. The
     * edited player's original input is restored at endFrame + 1.
     */
    public ReplayRecording withInputRangeOverride(long startFrame,
                                                   long endFrame,
                                                   int player,
                                                   int replacementMask) {
        if (player != 1 && player != 2) {
            throw new IllegalArgumentException("Player must be P1 or P2.");
        }
        if (startFrame < 0 || endFrame < startFrame || endFrame >= frameCount) {
            throw new IllegalArgumentException("Edited frame range is outside the Replay.");
        }
        if ((replacementMask & ~ComboSequence.ALL_BUTTONS) != 0) {
            throw new IllegalArgumentException("Edited input contains unsupported button bits.");
        }

        ReplayPlaybackCursor startCursor = new ReplayPlaybackCursor(this);
        startCursor.seekToFrame(startFrame);
        ReplayPlaybackCursor.FrameInput atStart = startCursor.peekNextFrame();
        if (atStart == null) {
            throw new IllegalArgumentException("The selected starting frame is unavailable.");
        }

        java.util.TreeMap<Long, InputEvent> timeline = new java.util.TreeMap<>();
        for (InputEvent event : events) timeline.put(event.getFrame(), event);

        int startP1 = player == 1 ? replacementMask : atStart.getPlayerOne();
        int startP2 = player == 2 ? replacementMask : atStart.getPlayerTwo();
        timeline.put(startFrame, new InputEvent(startFrame, startP1, startP2));

        // Preserve all input changes for the opposite player while holding the
        // selected player's replacement mask across the complete interval.
        for (InputEvent event : events) {
            long eventFrame = event.getFrame();
            if (eventFrame <= startFrame || eventFrame > endFrame) continue;
            int p1 = player == 1 ? replacementMask : event.getPlayerOne();
            int p2 = player == 2 ? replacementMask : event.getPlayerTwo();
            timeline.put(eventFrame, new InputEvent(eventFrame, p1, p2));
        }

        if (endFrame + 1L < frameCount) {
            ReplayPlaybackCursor restoreCursor = new ReplayPlaybackCursor(this);
            restoreCursor.seekToFrame(endFrame + 1L);
            ReplayPlaybackCursor.FrameInput restore = restoreCursor.peekNextFrame();
            if (restore == null) {
                throw new IllegalStateException("The following Replay frame is unavailable.");
            }
            timeline.put(endFrame + 1L, new InputEvent(endFrame + 1L,
                    restore.getPlayerOne(), restore.getPlayerTwo()));
        }

        ArrayList<InputEvent> compact = new ArrayList<>(timeline.size());
        int previousP1 = -1;
        int previousP2 = -1;
        for (InputEvent event : timeline.values()) {
            if (compact.isEmpty() || event.getPlayerOne() != previousP1
                    || event.getPlayerTwo() != previousP2) {
                compact.add(event);
                previousP1 = event.getPlayerOne();
                previousP2 = event.getPlayerTwo();
            }
        }
        return new ReplayRecording(metadata, initialState, frameCount, compact, branchInfo);
    }

    /**
     * Builds a new Replay from a manually edited event list. Events are sorted,
     * duplicate frame positions are rejected, redundant consecutive snapshots
     * are compacted, and the mandatory frame-zero snapshot is preserved.
     */
    public ReplayRecording withEditedEvents(List<InputEvent> editedEvents) {
        if (editedEvents == null || editedEvents.isEmpty()
                || editedEvents.size() > MAX_EVENTS) {
            throw new IllegalArgumentException("Replay event list is empty or too large.");
        }

        java.util.TreeMap<Long, InputEvent> sorted = new java.util.TreeMap<>();
        for (InputEvent event : editedEvents) {
            if (event == null) {
                throw new IllegalArgumentException("Replay events cannot contain null entries.");
            }
            if (event.getFrame() >= frameCount) {
                throw new IllegalArgumentException("Event frame is outside the Replay.");
            }
            if (sorted.put(event.getFrame(), event) != null) {
                throw new IllegalArgumentException("Only one input event is allowed per frame.");
            }
        }
        if (!sorted.containsKey(0L)) {
            throw new IllegalArgumentException("The frame-zero event cannot be removed or moved.");
        }

        ArrayList<InputEvent> compact = new ArrayList<>(sorted.size());
        int previousP1 = -1;
        int previousP2 = -1;
        for (InputEvent event : sorted.values()) {
            if (compact.isEmpty() || event.getPlayerOne() != previousP1
                    || event.getPlayerTwo() != previousP2) {
                compact.add(event);
                previousP1 = event.getPlayerOne();
                previousP2 = event.getPlayerTwo();
            }
        }
        return new ReplayRecording(metadata, initialState, frameCount, compact, branchInfo);
    }

    /** Provenance for a self-contained continuation captured from a source Replay. */
    public static final class BranchInfo {
        private final String sourceReplaySha256;
        private final long sourceFrame;

        public BranchInfo(String sourceReplaySha256, long sourceFrame) {
            if (sourceReplaySha256 == null) {
                throw new IllegalArgumentException("Source Replay SHA-256 is required.");
            }
            String normalized = sourceReplaySha256.trim().toLowerCase(Locale.ROOT);
            if (!normalized.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Source Replay SHA-256 is invalid.");
            }
            if (sourceFrame < 0 || sourceFrame >= MAX_FRAMES) {
                throw new IllegalArgumentException("Source Replay frame is invalid.");
            }
            this.sourceReplaySha256 = normalized;
            this.sourceFrame = sourceFrame;
        }

        public String getSourceReplaySha256() { return sourceReplaySha256; }
        /** Number of source frames completed; the branch begins at this next-frame boundary. */
        public long getSourceFrame() { return sourceFrame; }
    }

    public static final class Metadata {
        private final String gameId;
        private final String romFileName;
        private final String romSha256;
        private final String biosSha256;
        private final String coreVersion;
        private final String systemType;
        private final String region;
        private final double frameRateHz;

        public Metadata(String gameId, String romFileName, String romSha256,
                        String biosSha256, String coreVersion, String systemType,
                        String region, double frameRateHz) {
            this.gameId = require(gameId, "gameId", 64);
            if (!this.gameId.matches("[a-z0-9][a-z0-9_-]*")) {
                throw new IllegalArgumentException("Replay game ID is invalid.");
            }
            this.romFileName = require(romFileName, "ROM file name", 128);
            if (this.romFileName.contains("/") || this.romFileName.contains("\\\\")
                    || !this.romFileName.toLowerCase(Locale.ROOT).endsWith(".neo")) {
                throw new IllegalArgumentException("Replay ROM file name must be a .NEO basename.");
            }
            this.romSha256 = require(romSha256, "ROM SHA-256", 64).toLowerCase(Locale.ROOT);
            if (!this.romSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Replay ROM SHA-256 is invalid.");
            }
            this.biosSha256 = require(biosSha256, "BIOS ZIP SHA-256", 64)
                    .toLowerCase(Locale.ROOT);
            if (!this.biosSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Replay BIOS SHA-256 is invalid.");
            }
            this.coreVersion = require(coreVersion, "core version", 64);
            this.systemType = require(systemType, "system type", 8).toLowerCase(Locale.ROOT);
            this.region = require(region, "region", 8).toLowerCase(Locale.ROOT);
            if (!this.systemType.equals("mvs") && !this.systemType.equals("aes")) {
                throw new IllegalArgumentException("Replay system must be MVS or AES.");
            }
            if (!this.region.equals("us") && !this.region.equals("jp")
                    && !this.region.equals("as") && !this.region.equals("eu")) {
                throw new IllegalArgumentException("Replay region is unsupported.");
            }
            if (!Double.isFinite(frameRateHz) || frameRateHz < 1.0 || frameRateHz > 240.0) {
                throw new IllegalArgumentException("Replay frame rate is invalid.");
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

        private static String require(String value, String label, int max) {
            if (value == null) throw new IllegalArgumentException(label + " is missing.");
            String trimmed = value.trim();
            if (trimmed.isEmpty() || trimmed.length() > max) {
                throw new IllegalArgumentException(label + " is invalid.");
            }
            return trimmed;
        }
    }

    /** Complete logical button-state snapshot for both players at a frame offset. */
    public static final class InputEvent {
        private final long frame;
        private final int playerOne;
        private final int playerTwo;

        public InputEvent(long frame, int playerOne, int playerTwo) {
            if (frame < 0) throw new IllegalArgumentException("Replay frame cannot be negative.");
            if ((playerOne & ~ComboSequence.ALL_BUTTONS) != 0
                    || (playerTwo & ~ComboSequence.ALL_BUTTONS) != 0) {
                throw new IllegalArgumentException("Replay contains unsupported button bits.");
            }
            this.frame = frame;
            this.playerOne = playerOne;
            this.playerTwo = playerTwo;
        }

        public long getFrame() { return frame; }
        public int getPlayerOne() { return playerOne; }
        public int getPlayerTwo() { return playerTwo; }
    }
}
