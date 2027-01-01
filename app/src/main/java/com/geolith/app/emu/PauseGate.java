package com.geolith.app.emu;

/**
 * Holds the emulation thread while the game is paused. A control wake-up lets
 * it serve save, load or Replay requests without running a game frame.
 */
public final class PauseGate {
    public enum Permission {
        FRAME,
        CONTROL_ONLY,
        STOP
    }

    private boolean paused;
    private boolean stopped;
    private boolean controlWake;

    public synchronized void reset() {
        paused = false;
        stopped = false;
        controlWake = false;
        notifyAll();
    }

    public synchronized void setPaused(boolean value) {
        if (stopped) return;
        paused = value;
        notifyAll();
    }

    public synchronized boolean isPaused() {
        return paused;
    }

    public synchronized void wakeForControl() {
        if (stopped) return;
        controlWake = true;
        notifyAll();
    }

    public synchronized Permission awaitPermission() throws InterruptedException {
        while (!stopped && paused && !controlWake) {
            wait();
        }
        if (stopped) return Permission.STOP;
        if (controlWake) {
            controlWake = false;
            return Permission.CONTROL_ONLY;
        }
        return Permission.FRAME;
    }

    public synchronized void stop() {
        stopped = true;
        controlWake = false;
        notifyAll();
    }
}
