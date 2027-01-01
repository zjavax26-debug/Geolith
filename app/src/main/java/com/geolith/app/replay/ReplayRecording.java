package com.geolith.app.replay;

import com.geolith.app.combo.ComboSequence;
import com.geolith.app.state.GameIdentity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A recorded session: the machine state it started from and every change of
 * both players' buttons, counted in emulated frames.
 */
public final class ReplayRecording {
    public static final int FORMAT_VERSION = 3;
    public static final int INPUT_MAP_VERSION = 1;
    public static final int MAX_STATE_BYTES = 16 * 1024 * 1024;
    public static final int MAX_EVENTS = 2_000_000;
    public static final long MAX_FRAMES = 100_000_000L;

    private final GameIdentity identity;
    private final byte[] initialState;
    private final long frameCount;
    private final List<InputEvent> events;
    private final int overclockPercent;

    public ReplayRecording(GameIdentity identity, byte[] initialState,
                           long frameCount, List<InputEvent> events, int overclockPercent) {
        if (identity == null) throw new IllegalArgumentException("Replay identity is required.");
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
        if (overclockPercent < 100 || overclockPercent > 200) {
            throw new IllegalArgumentException("Replay CPU clock is outside 100-200%.");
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

        this.identity = identity;
        this.initialState = initialState.clone();
        this.frameCount = frameCount;
        this.events = Collections.unmodifiableList(copy);
        this.overclockPercent = overclockPercent;
    }

    public GameIdentity getIdentity() { return identity; }
    public byte[] getInitialState() { return initialState.clone(); }
    public long getFrameCount() { return frameCount; }
    public List<InputEvent> getEvents() { return events; }
    /** CPU clock the session ran with; playback must use the same one. */
    public int getOverclockPercent() { return overclockPercent; }
    public double getDurationSeconds() { return frameCount / identity.getFrameRateHz(); }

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
