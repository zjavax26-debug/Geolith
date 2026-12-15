package com.geolith.app.emu;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Iterator;

/**
 * In-memory rolling rewind history for ordinary live gameplay.
 *
 * Save states are captured at frame boundaries, while both players' logical
 * inputs are stored for each frame between checkpoints. The oldest history is
 * discarded automatically and the total checkpoint memory is bounded.
 */
public final class RewindBuffer {
    public static final double MAX_HISTORY_SECONDS = 5.0;
    public static final double CHECKPOINT_INTERVAL_SECONDS = 0.5;
    public static final long MAX_MEMORY_BYTES = 32L * 1024L * 1024L;
    private static final int MAX_STATE_BYTES = 16 * 1024 * 1024;

    private final ArrayDeque<Checkpoint> checkpoints = new ArrayDeque<>();
    private double frameRateHz;
    private long historyFrames;
    private int checkpointIntervalFrames;
    private long[] inputFrameTags = new long[0];
    private int[] playerOneInputs = new int[0];
    private int[] playerTwoInputs = new int[0];
    private long currentFrame;
    private long tipFrame;
    private long memoryBytes;
    private long totalCaptureNanos;
    private long maxCaptureNanos;
    private int captureCount;
    private boolean active;

    /** Starts a new rolling history at frame boundary zero. */
    public synchronized void start(double framesPerSecond, byte[] initialState) {
        clearInternal();
        if (!(framesPerSecond > 1.0 && framesPerSecond < 240.0)) {
            throw new IllegalArgumentException("Rewind frame rate is invalid.");
        }
        validateState(initialState);

        frameRateHz = framesPerSecond;
        historyFrames = Math.max(1L,
                (long) Math.ceil(framesPerSecond * MAX_HISTORY_SECONDS));
        checkpointIntervalFrames = Math.max(1,
                (int) Math.round(framesPerSecond * CHECKPOINT_INTERVAL_SECONDS));
        int inputCapacity = (int) Math.min(12000L,
                historyFrames + checkpointIntervalFrames + 2L);
        inputFrameTags = new long[inputCapacity];
        Arrays.fill(inputFrameTags, -1L);
        playerOneInputs = new int[inputCapacity];
        playerTwoInputs = new int[inputCapacity];

        byte[] copy = initialState.clone();
        checkpoints.addLast(new Checkpoint(0L, copy));
        memoryBytes = copy.length;
        active = true;
    }

    /**
     * Records the logical input pair used for one completed native frame.
     *
     * @return true when the caller should capture a checkpoint at this boundary.
     */
    public synchronized boolean recordFrame(int playerOne, int playerTwo) {
        if (!active) return false;
        if (currentFrame < tipFrame) commitBranchInternal();

        long frame = tipFrame;
        int slot = (int) (frame % inputFrameTags.length);
        inputFrameTags[slot] = frame;
        playerOneInputs[slot] = playerOne;
        playerTwoInputs[slot] = playerTwo;

        currentFrame = frame + 1L;
        tipFrame = currentFrame;
        return currentFrame % checkpointIntervalFrames == 0L;
    }

    /** Adds the save state captured immediately after the current frame boundary. */
    public synchronized void addCheckpoint(byte[] state, long captureNanos) {
        if (!active) return;
        validateState(state);
        if (currentFrame != tipFrame
                || currentFrame % checkpointIntervalFrames != 0L) {
            throw new IllegalStateException("Rewind checkpoint is not at a scheduled frame boundary.");
        }
        Checkpoint last = checkpoints.peekLast();
        if (last != null && last.frame == currentFrame) return;

        byte[] copy = state.clone();
        checkpoints.addLast(new Checkpoint(currentFrame, copy));
        memoryBytes += copy.length;
        captureCount++;
        totalCaptureNanos += Math.max(0L, captureNanos);
        maxCaptureNanos = Math.max(maxCaptureNanos, Math.max(0L, captureNanos));
        prune();
    }

    /**
     * Builds a restore plan for a point up to framesBack frames before the
     * current cursor. The returned state is a private copy owned by the plan.
     */
    public synchronized RewindPlan createPlan(long framesBack) {
        if (!active || framesBack <= 0L || currentFrame <= 0L) return null;
        long oldest = oldestRestorableFrameInternal();
        long target = Math.max(oldest, currentFrame - framesBack);
        if (target >= currentFrame) return null;

        long oldestInput = Math.max(0L, tipFrame - inputFrameTags.length);
        Checkpoint selected = null;
        for (Checkpoint checkpoint : checkpoints) {
            if (checkpoint.frame < oldestInput) continue;
            if (checkpoint.frame > target) break;
            selected = checkpoint;
        }
        if (selected == null) return null;

        for (long frame = selected.frame; frame < target; frame++) {
            if (!hasInputInternal(frame)) return null;
        }
        return new RewindPlan(selected.frame, target, selected.state.clone());
    }

    /**
     * Returns a plan that restores exactly the immediately preceding retained
     * checkpoint. Repeated REWIND taps therefore step backward checkpoint by
     * checkpoint while gameplay remains paused.
     */
    public synchronized RewindPlan createPreviousCheckpointPlan() {
        if (!active || currentFrame <= 0L || checkpoints.size() < 2) return null;
        long oldestInput = Math.max(0L, tipFrame - inputFrameTags.length);
        Checkpoint previous = null;
        for (Checkpoint checkpoint : checkpoints) {
            if (checkpoint.frame < oldestInput) continue;
            if (checkpoint.frame >= currentFrame) break;
            previous = checkpoint;
        }
        if (previous == null) return null;
        return new RewindPlan(previous.frame, previous.frame, previous.state.clone());
    }

    /** Reads the logical input pair for a recorded frame into a two-element array. */
    public synchronized void readInputs(long frame, int[] destination) {
        if (destination == null || destination.length < 2) {
            throw new IllegalArgumentException("A two-element input destination is required.");
        }
        if (!hasInputInternal(frame)) {
            throw new IllegalStateException("Rewind input history is incomplete at frame " + frame + ".");
        }
        int slot = (int) (frame % inputFrameTags.length);
        destination[0] = playerOneInputs[slot];
        destination[1] = playerTwoInputs[slot];
    }

    /** Moves the logical cursor after the native state has been restored and rebuilt. */
    public synchronized void setCurrentFrame(long frame) {
        if (!active || frame < oldestRestorableFrameInternal()
                || frame > tipFrame) {
            throw new IllegalArgumentException("Rewind cursor is outside the retained history.");
        }
        currentFrame = frame;
    }

    /**
     * Keeps the restored point and discards the alternate future. Call when
     * the player chooses CONTINUE, or before recording a new live frame.
     */
    public synchronized void commitBranch() {
        if (active) commitBranchInternal();
    }

    public synchronized boolean isActive() {
        return active;
    }

    public synchronized long getCurrentFrame() {
        return currentFrame;
    }

    public synchronized long getBufferedFrames() {
        if (!active) return 0L;
        return Math.max(0L, currentFrame - oldestRestorableFrameInternal());
    }

    public synchronized boolean canStepBackOneCheckpoint() {
        if (!active || currentFrame <= 0L || checkpoints.size() < 2) return false;
        long oldestInput = Math.max(0L, tipFrame - inputFrameTags.length);
        for (Checkpoint checkpoint : checkpoints) {
            if (checkpoint.frame < oldestInput) continue;
            if (checkpoint.frame < currentFrame) return true;
            break;
        }
        return false;
    }

    public synchronized double getBufferedSeconds() {
        if (!active || frameRateHz <= 0.0) return 0.0;
        return Math.min(MAX_HISTORY_SECONDS, getBufferedFrames() / frameRateHz);
    }

    public synchronized long getMemoryBytes() {
        return memoryBytes;
    }

    public synchronized int getCheckpointCount() {
        return checkpoints.size();
    }

    public synchronized long getLastCaptureMillis() {
        return captureCount == 0 ? 0L : totalCaptureNanos / captureCount / 1_000_000L;
    }

    public synchronized long getMaxCaptureMillis() {
        return maxCaptureNanos / 1_000_000L;
    }

    public synchronized int getCheckpointIntervalFrames() {
        return checkpointIntervalFrames;
    }

    public synchronized long getRequestedRewindFrames() {
        return Math.max(1L, Math.round(frameRateHz * MAX_HISTORY_SECONDS));
    }

    public synchronized void clear() {
        clearInternal();
    }

    private long oldestRestorableFrameInternal() {
        if (checkpoints.isEmpty()) return currentFrame;
        long oldestInput = Math.max(0L, tipFrame - inputFrameTags.length);
        for (Checkpoint checkpoint : checkpoints) {
            if (checkpoint.frame >= oldestInput && checkpoint.frame <= currentFrame) {
                return checkpoint.frame;
            }
        }
        return currentFrame;
    }

    private boolean hasInputInternal(long frame) {
        if (frame < 0L || frame >= tipFrame || inputFrameTags.length == 0) return false;
        int slot = (int) (frame % inputFrameTags.length);
        return inputFrameTags[slot] == frame;
    }

    private void prune() {
        long desiredOldest = Math.max(0L, tipFrame - historyFrames);
        while (checkpoints.size() > 1) {
            Iterator<Checkpoint> iterator = checkpoints.iterator();
            iterator.next();
            Checkpoint second = iterator.next();
            if (second.frame <= desiredOldest) {
                removeOldestCheckpoint();
            } else {
                break;
            }
        }
        while (memoryBytes > MAX_MEMORY_BYTES && checkpoints.size() > 1) {
            removeOldestCheckpoint();
        }
    }

    private void commitBranchInternal() {
        while (!checkpoints.isEmpty()
                && checkpoints.peekLast().frame > currentFrame) {
            Checkpoint removed = checkpoints.removeLast();
            memoryBytes -= removed.state.length;
            Arrays.fill(removed.state, (byte) 0);
        }
        for (long frame = currentFrame; frame < tipFrame; frame++) {
            int slot = (int) (frame % inputFrameTags.length);
            if (inputFrameTags[slot] == frame) {
                inputFrameTags[slot] = -1L;
                playerOneInputs[slot] = 0;
                playerTwoInputs[slot] = 0;
            }
        }
        tipFrame = currentFrame;
        prune();
    }

    private void removeOldestCheckpoint() {
        Checkpoint removed = checkpoints.removeFirst();
        memoryBytes -= removed.state.length;
        Arrays.fill(removed.state, (byte) 0);
    }

    private static void validateState(byte[] state) {
        if (state == null || state.length == 0 || state.length > MAX_STATE_BYTES) {
            throw new IllegalArgumentException("Rewind state is missing or exceeds 16 MB.");
        }
    }

    private void clearInternal() {
        for (Checkpoint checkpoint : checkpoints) {
            Arrays.fill(checkpoint.state, (byte) 0);
        }
        checkpoints.clear();
        Arrays.fill(inputFrameTags, -1L);
        Arrays.fill(playerOneInputs, 0);
        Arrays.fill(playerTwoInputs, 0);
        inputFrameTags = new long[0];
        playerOneInputs = new int[0];
        playerTwoInputs = new int[0];
        frameRateHz = 0.0;
        historyFrames = 0L;
        checkpointIntervalFrames = 0;
        currentFrame = 0L;
        tipFrame = 0L;
        memoryBytes = 0L;
        totalCaptureNanos = 0L;
        maxCaptureNanos = 0L;
        captureCount = 0;
        active = false;
    }

    private static final class Checkpoint {
        final long frame;
        final byte[] state;

        Checkpoint(long frame, byte[] state) {
            this.frame = frame;
            this.state = state;
        }
    }

    public static final class RewindPlan {
        private final long checkpointFrame;
        private final long targetFrame;
        private final byte[] checkpointState;

        private RewindPlan(long checkpointFrame, long targetFrame, byte[] checkpointState) {
            this.checkpointFrame = checkpointFrame;
            this.targetFrame = targetFrame;
            this.checkpointState = checkpointState;
        }

        public long getCheckpointFrame() { return checkpointFrame; }
        public long getTargetFrame() { return targetFrame; }
        public byte[] getCheckpointState() { return checkpointState; }

        public void release() {
            Arrays.fill(checkpointState, (byte) 0);
        }
    }
}
