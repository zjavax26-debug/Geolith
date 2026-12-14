package com.geolith.app.emu;

import org.junit.Test;

import static org.junit.Assert.*;

public final class FrameAdvanceGateTest {
    @Test
    public void runsNormallyWhenNotPaused() throws Exception {
        FrameAdvanceGate gate = new FrameAdvanceGate();
        gate.reset();
        assertEquals(FrameAdvanceGate.Permission.FRAME, gate.awaitPermission());
    }

    @Test
    public void oneRequestGrantsExactlyOneFrameWhilePaused() throws Exception {
        FrameAdvanceGate gate = new FrameAdvanceGate();
        gate.reset();
        gate.setPaused(true);

        assertTrue(gate.requestSingleStep());
        assertEquals(1, gate.getQueuedStepCount());
        assertEquals(FrameAdvanceGate.Permission.FRAME, gate.awaitPermission());
        assertEquals(0, gate.getQueuedStepCount());
        assertTrue(gate.isPaused());
    }

    @Test
    public void controlWakeDoesNotAdvanceTheGame() throws Exception {
        FrameAdvanceGate gate = new FrameAdvanceGate();
        gate.reset();
        gate.setPaused(true);
        gate.wakeForControl();

        assertEquals(FrameAdvanceGate.Permission.CONTROL_ONLY, gate.awaitPermission());
        assertEquals(0, gate.getQueuedStepCount());
        assertTrue(gate.isPaused());
    }

    @Test
    public void resumeDiscardsUnconsumedStepRequests() throws Exception {
        FrameAdvanceGate gate = new FrameAdvanceGate();
        gate.reset();
        gate.setPaused(true);
        assertTrue(gate.requestSingleStep());
        gate.setPaused(false);

        assertEquals(0, gate.getQueuedStepCount());
        assertEquals(FrameAdvanceGate.Permission.FRAME, gate.awaitPermission());
    }

    @Test
    public void rewindPauseCancelsQueuedSingleFrameRequests() {
        FrameAdvanceGate gate = new FrameAdvanceGate();
        gate.reset();
        gate.setPaused(true);
        assertTrue(gate.requestSingleStep());
        assertTrue(gate.requestSingleStep());

        gate.pauseAndCancelSteps();

        assertTrue(gate.isPaused());
        assertEquals(0, gate.getQueuedStepCount());
    }

    @Test
    public void stoppingReleasesAPausedRenderThread() throws Exception {
        FrameAdvanceGate gate = new FrameAdvanceGate();
        gate.reset();
        gate.setPaused(true);
        gate.stop();

        assertEquals(FrameAdvanceGate.Permission.STOP, gate.awaitPermission());
    }

    @Test
    public void rejectsStepsWhenRunningOrAfterSixtyQueuedSteps() {
        FrameAdvanceGate gate = new FrameAdvanceGate();
        gate.reset();
        assertFalse(gate.requestSingleStep());
        gate.setPaused(true);
        for (int i = 0; i < 60; i++) assertTrue(gate.requestSingleStep());
        assertFalse(gate.requestSingleStep());
        assertEquals(60, gate.getQueuedStepCount());
    }
}
