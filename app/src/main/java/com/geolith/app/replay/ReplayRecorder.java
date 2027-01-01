package com.geolith.app.replay;

import com.geolith.app.combo.ComboSequence;
import com.geolith.app.state.GameIdentity;

import java.util.ArrayList;

/** Collects lossless input changes against the emulated frame counter. */
public final class ReplayRecorder {
    private GameIdentity identity;
    private byte[] initialState;
    private final ArrayList<ReplayRecording.InputEvent> events = new ArrayList<>();
    private long frameCount;
    private int overclockPercent;
    private boolean recording;

    public synchronized void start(GameIdentity identity, byte[] initialState,
                                   int overclockPercent) {
        if (recording) throw new IllegalStateException("A Replay is already being recorded.");
        if (identity == null || initialState == null || initialState.length == 0
                || initialState.length > ReplayRecording.MAX_STATE_BYTES) {
            throw new IllegalArgumentException("Replay identity and an initial state are required.");
        }
        this.identity = identity;
        this.initialState = initialState.clone();
        this.overclockPercent = overclockPercent;
        events.clear();
        frameCount = 0;
        recording = true;
    }

    /** Call exactly once after each native frame that used these logical input masks. */
    public synchronized void recordFrame(int playerOne, int playerTwo) {
        if (!recording) return;
        if ((playerOne & ~ComboSequence.ALL_BUTTONS) != 0
                || (playerTwo & ~ComboSequence.ALL_BUTTONS) != 0) {
            throw new IllegalArgumentException("Replay input contains unsupported button bits.");
        }
        if (frameCount >= ReplayRecording.MAX_FRAMES) {
            throw new IllegalStateException("Replay reached the maximum supported duration.");
        }
        ReplayRecording.InputEvent last = events.isEmpty() ? null : events.get(events.size() - 1);
        if (last == null || playerOne != last.getPlayerOne() || playerTwo != last.getPlayerTwo()) {
            if (events.size() >= ReplayRecording.MAX_EVENTS) {
                throw new IllegalStateException("Replay contains too many input changes.");
            }
            events.add(new ReplayRecording.InputEvent(frameCount, playerOne, playerTwo));
        }
        frameCount++;
    }

    /** Forgets everything after the first {@code frames} frames, as Rewind does. */
    public synchronized void truncate(long frames) {
        if (!recording || frames < 0 || frames >= frameCount) return;
        while (!events.isEmpty() && events.get(events.size() - 1).getFrame() >= frames) {
            events.remove(events.size() - 1);
        }
        frameCount = frames;
    }

    public synchronized boolean isRecording() { return recording; }

    public synchronized long getFrameCount() { return frameCount; }

    /** Ends the recording. Returns null when no frame was captured. */
    public synchronized ReplayRecording finish() {
        if (!recording) return null;
        recording = false;
        try {
            return frameCount < 1 ? null : new ReplayRecording(
                    identity, initialState, frameCount, events, overclockPercent);
        } finally {
            clearWorkingData();
        }
    }

    public synchronized void cancel() {
        recording = false;
        clearWorkingData();
    }

    private void clearWorkingData() {
        if (initialState != null) java.util.Arrays.fill(initialState, (byte) 0);
        initialState = null;
        identity = null;
        events.clear();
        frameCount = 0;
    }
}
