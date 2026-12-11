package com.geolith.app.combo;

import com.geolith.app.emu.NeoGeoRuntimeBackend;

/** Common frame-synchronous recorder/player used by engine adapters. */
public final class SharedComboController {
    private final ComboRecorder recorder = new ComboRecorder();
    private NeoGeoRuntimeBackend recordingBackend;
    private NeoGeoRuntimeBackend playbackBackend;
    private int recordingPlayer;
    private int playbackPlayer;
    private long playbackStartFrame;
    private ComboPlaybackCursor cursor;

    public synchronized void startRecording(NeoGeoRuntimeBackend backend, String name, int player) {
        requireBackend(backend);
        if (recordingBackend != null) throw new IllegalStateException("Recording is already active");
        recorder.start(name, backend.getGameId(), player, backend.getFrameRateHz());
        recordingBackend = backend;
        recordingPlayer = player;
    }

    /** Called after each completed emulated frame. */
    public synchronized boolean onFrameCompleted(NeoGeoRuntimeBackend backend) {
        if (recordingBackend != backend) return false;
        return recorder.recordFrame(backend.getEmulatedFrame(),
                backend.getPhysicalButtons(recordingPlayer));
    }

    public synchronized ComboSequence finishRecording() {
        if (recordingBackend == null) throw new IllegalStateException("No recording is active");
        ComboSequence result = recorder.finish();
        recordingBackend = null;
        recordingPlayer = 0;
        return result;
    }

    public synchronized void cancelRecording() {
        if (recordingBackend != null) {
            recorder.cancel();
            recordingBackend = null;
            recordingPlayer = 0;
        }
    }

    public synchronized void startPlayback(NeoGeoRuntimeBackend backend, ComboSequence sequence) {
        requireBackend(backend);
        if (sequence == null) throw new IllegalArgumentException("sequence cannot be null");
        if (cursor != null) throw new IllegalStateException("A combo is already playing");
        if (!backend.getGameId().equalsIgnoreCase(sequence.getGameId())) {
            throw new IllegalArgumentException("Combo belongs to " + sequence.getGameId()
                    + ", not " + backend.getGameId());
        }
        playbackBackend = backend;
        playbackPlayer = sequence.getPlayer();
        playbackStartFrame = backend.getEmulatedFrame();
        cursor = new ComboPlaybackCursor(sequence);
    }

    /** Called immediately before each emulated frame. */
    public synchronized void onFrameStarting(NeoGeoRuntimeBackend backend) {
        if (playbackBackend != backend || cursor == null) return;
        long offset = backend.getEmulatedFrame() - playbackStartFrame;
        if (offset < 0 || offset >= cursor.getSequence().getDurationFrames()) {
            stopPlayback();
            return;
        }
        backend.setPlaybackButtons(playbackPlayer, cursor.buttonsAtFrame((int) offset));
    }

    public synchronized void stopPlayback() {
        if (playbackBackend != null && playbackPlayer != 0) {
            playbackBackend.setPlaybackButtons(playbackPlayer, 0);
        }
        if (cursor != null) cursor.reset();
        playbackBackend = null;
        playbackPlayer = 0;
        playbackStartFrame = 0;
        cursor = null;
    }

    public synchronized boolean isRecording() { return recordingBackend != null; }
    public synchronized boolean isPlaying() { return cursor != null; }
    public synchronized long getRecordedFrameCount() { return recorder.getCapturedFrameCount(); }
    public synchronized int getRecordedEventCount() { return recorder.getEventCount(); }

    private static void requireBackend(NeoGeoRuntimeBackend backend) {
        if (backend == null || backend.getEngineId() == null
                || backend.getGameId() == null || backend.getGameId().trim().isEmpty()
                || !Double.isFinite(backend.getFrameRateHz()) || backend.getFrameRateHz() <= 0) {
            throw new IllegalArgumentException("Neo Geo backend is not ready");
        }
    }
}
