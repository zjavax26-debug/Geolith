package com.geolith.app.emu;

/**
 * Frame-boundary gate for pausing emulation and advancing exactly one native
 * frame per request. Control-only wakeups let save/load/Replay requests be
 * processed while paused without accidentally executing a game frame.
 */
public final class FrameAdvanceGate {
    public enum Permission {
        FRAME,
        CONTROL_ONLY,
        STOP
    }

    private static final int MAX_QUEUED_STEPS = 60;

    private boolean paused;
    private boolean stopped;
    private boolean controlWake;
    private int queuedSteps;

    public synchronized void reset() {
        paused = false;
        stopped = false;
        controlWake = false;
        queuedSteps = 0;
        notifyAll();
    }

    public synchronized void setPaused(boolean value) {
        if (stopped) return;
        paused = value;
        if (!value) queuedSteps = 0;
        notifyAll();
    }

    /** Pauses immediately and cancels queued frame advances, for operations such as rewind. */
    public synchronized void pauseAndCancelSteps() {
        if (stopped) return;
        paused = true;
        queuedSteps = 0;
        notifyAll();
    }

    public synchronized boolean requestSingleStep() {
        if (stopped || !paused || queuedSteps >= MAX_QUEUED_STEPS) return false;
        queuedSteps++;
        notifyAll();
        return true;
    }

    public synchronized void wakeForControl() {
        if (stopped) return;
        controlWake = true;
        notifyAll();
    }

    public synchronized Permission awaitPermission() throws InterruptedException {
        while (!stopped && paused && queuedSteps == 0 && !controlWake) {
            wait();
        }
        if (stopped) return Permission.STOP;
        if (controlWake) {
            controlWake = false;
            return Permission.CONTROL_ONLY;
        }
        if (paused && queuedSteps > 0) queuedSteps--;
        return Permission.FRAME;
    }

    public synchronized boolean isPaused() {
        return paused;
    }

    public synchronized int getQueuedStepCount() {
        return queuedSteps;
    }

    public synchronized void stop() {
        stopped = true;
        queuedSteps = 0;
        controlWake = false;
        notifyAll();
    }
}
