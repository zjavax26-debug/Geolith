package com.geolith.app.replay;

/** Supplies the held P1/P2 button snapshots for consecutive playback frames. */
public final class ReplayPlaybackCursor {
    private final ReplayRecording recording;
    private int eventIndex;
    private long frame;
    private int playerOne;
    private int playerTwo;

    public ReplayPlaybackCursor(ReplayRecording recording) {
        if (recording == null) throw new IllegalArgumentException("Replay is required.");
        this.recording = recording;
    }

    /** Returns the next input snapshot without consuming a source frame. */
    public synchronized FrameInput peekNextFrame() {
        if (frame >= recording.getFrameCount()) return null;
        int nextPlayerOne = playerOne;
        int nextPlayerTwo = playerTwo;
        if (eventIndex < recording.getEvents().size()) {
            ReplayRecording.InputEvent event = recording.getEvents().get(eventIndex);
            if (event.getFrame() == frame) {
                nextPlayerOne = event.getPlayerOne();
                nextPlayerTwo = event.getPlayerTwo();
            }
        }
        return new FrameInput(frame, nextPlayerOne, nextPlayerTwo);
    }

    /** Returns null after the exact recorded frame count has been reached. */
    public synchronized FrameInput nextFrame() {
        FrameInput next = peekNextFrame();
        if (next == null) return null;
        if (eventIndex < recording.getEvents().size()
                && recording.getEvents().get(eventIndex).getFrame() == frame) {
            playerOne = next.getPlayerOne();
            playerTwo = next.getPlayerTwo();
            eventIndex++;
        }
        frame++;
        return next;
    }

    /**
     * Positions the cursor at the next frame to execute. Inputs from events
     * before that boundary are restored as held state; an event exactly at
     * the target remains pending so peekNextFrame() applies it to that frame.
     */
    public synchronized void seekToFrame(long targetFrame) {
        if (targetFrame < 0 || targetFrame > recording.getFrameCount()) {
            throw new IllegalArgumentException("Replay seek frame is outside the recording.");
        }
        eventIndex = 0;
        frame = 0;
        playerOne = 0;
        playerTwo = 0;
        while (eventIndex < recording.getEvents().size()) {
            ReplayRecording.InputEvent event = recording.getEvents().get(eventIndex);
            if (event.getFrame() >= targetFrame) break;
            playerOne = event.getPlayerOne();
            playerTwo = event.getPlayerTwo();
            eventIndex++;
        }
        frame = targetFrame;
    }

    public synchronized int getCurrentPlayerOne() { return playerOne; }
    public synchronized int getCurrentPlayerTwo() { return playerTwo; }
    public synchronized long getCurrentFrame() { return frame; }
    public long getTotalFrames() { return recording.getFrameCount(); }

    public static final class FrameInput {
        private final long frame;
        private final int playerOne;
        private final int playerTwo;

        private FrameInput(long frame, int playerOne, int playerTwo) {
            this.frame = frame;
            this.playerOne = playerOne;
            this.playerTwo = playerTwo;
        }

        public long getFrame() { return frame; }
        public int getPlayerOne() { return playerOne; }
        public int getPlayerTwo() { return playerTwo; }
    }
}
