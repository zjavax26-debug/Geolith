package com.geolith.app.emu;

import org.junit.Test;

import static org.junit.Assert.*;

public final class PauseGateTest {
    @Test
    public void runsFramesUnlessPaused() throws Exception {
        PauseGate gate = new PauseGate();
        assertEquals(PauseGate.Permission.FRAME, gate.awaitPermission());
        gate.setPaused(true);
        gate.wakeForControl();
        assertEquals(PauseGate.Permission.CONTROL_ONLY, gate.awaitPermission());
        assertTrue(gate.isPaused());
        gate.setPaused(false);
        assertEquals(PauseGate.Permission.FRAME, gate.awaitPermission());
    }

    @Test(timeout = 2000)
    public void stoppingReleasesAPausedThread() throws Exception {
        PauseGate gate = new PauseGate();
        gate.setPaused(true);
        PauseGate.Permission[] result = new PauseGate.Permission[1];
        Thread waiter = new Thread(() -> {
            try {
                result[0] = gate.awaitPermission();
            } catch (InterruptedException ignored) {
            }
        });
        waiter.start();
        gate.stop();
        waiter.join();
        assertEquals(PauseGate.Permission.STOP, result[0]);
        gate.reset();
        assertFalse(gate.isPaused());
        assertEquals(PauseGate.Permission.FRAME, gate.awaitPermission());
    }
}
