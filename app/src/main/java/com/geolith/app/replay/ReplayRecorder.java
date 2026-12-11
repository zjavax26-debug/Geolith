package com.geolith.app.replay;

import com.geolith.app.combo.ComboSequence;

import java.util.ArrayList;
import java.util.List;

/** Collects lossless input changes against the emulated frame counter. */
public final class ReplayRecorder {
    private ReplayRecording.Metadata metadata;
    private byte[] initialState;
    private final ArrayList<ReplayRecording.InputEvent> events = new ArrayList<>();
    private long frameCount;
    private int lastPlayerOne;
    private int lastPlayerTwo;
    private ReplayRecording.BranchInfo branchInfo;
    private boolean recording;

    public synchronized void start(ReplayRecording.Metadata metadata, byte[] initialState) {
        startInternal(metadata, initialState, null);
    }

    public synchronized void startBranch(ReplayRecording.Metadata metadata, byte[] initialState,
                                         ReplayRecording.BranchInfo branchInfo) {
        if (branchInfo == null) {
            throw new IllegalArgumentException("Branch provenance is required.");
        }
        startInternal(metadata, initialState, branchInfo);
    }

    private void startInternal(ReplayRecording.Metadata metadata, byte[] initialState,
                               ReplayRecording.BranchInfo branchInfo) {
        if (recording) throw new IllegalStateException("A Replay is already being recorded.");
        if (metadata == null || initialState == null || initialState.length == 0
                || initialState.length > ReplayRecording.MAX_STATE_BYTES) {
            throw new IllegalArgumentException("Replay metadata and an initial state are required.");
        }
        this.metadata = metadata;
        this.initialState = initialState.clone();
        this.events.clear();
        this.frameCount = 0;
        this.lastPlayerOne = -1;
        this.lastPlayerTwo = -1;
        this.branchInfo = branchInfo;
        this.recording = true;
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
        if (events.isEmpty() || playerOne != lastPlayerOne || playerTwo != lastPlayerTwo) {
            if (events.size() >= ReplayRecording.MAX_EVENTS) {
                throw new IllegalStateException("Replay contains too many input changes.");
            }
            events.add(new ReplayRecording.InputEvent(frameCount, playerOne, playerTwo));
            lastPlayerOne = playerOne;
            lastPlayerTwo = playerTwo;
        }
        frameCount++;
    }

    public synchronized boolean isRecording() { return recording; }

    public synchronized long getFrameCount() { return frameCount; }

    public synchronized ReplayRecording finish() {
        if (!recording) throw new IllegalStateException("No Replay recording is active.");
        recording = false;
        ReplayRecording result = new ReplayRecording(
                metadata, initialState, frameCount, new ArrayList<>(events), branchInfo);
        clearWorkingData();
        return result;
    }

    public synchronized void cancel() {
        recording = false;
        clearWorkingData();
    }

    private void clearWorkingData() {
        if (initialState != null) java.util.Arrays.fill(initialState, (byte) 0);
        initialState = null;
        metadata = null;
        branchInfo = null;
        events.clear();
        frameCount = 0;
        lastPlayerOne = -1;
        lastPlayerTwo = -1;
    }
}
