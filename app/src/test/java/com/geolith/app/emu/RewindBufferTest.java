package com.geolith.app.emu;

import org.junit.Test;

import static org.junit.Assert.*;

public class RewindBufferTest {
    @Test
    public void planRestoresNearestCheckpointAndRetainsExactInputs() {
        RewindBuffer buffer = new RewindBuffer();
        buffer.start(60.0, new byte[] {0});

        for (int frame = 0; frame < 360; frame++) {
            boolean checkpointDue = buffer.recordFrame(frame, frame + 1000);
            if (checkpointDue) {
                buffer.addCheckpoint(new byte[] {(byte) buffer.getCurrentFrame()}, 1_000_000L);
            }
        }

        RewindBuffer.RewindPlan plan = buffer.createPlan(45);
        assertNotNull(plan);
        assertEquals(300L, plan.getCheckpointFrame());
        assertEquals(315L, plan.getTargetFrame());
        assertEquals(300 & 0xff, plan.getCheckpointState()[0] & 0xff);

        int[] inputs = new int[2];
        buffer.readInputs(300, inputs);
        assertArrayEquals(new int[] {300, 1300}, inputs);
        buffer.readInputs(314, inputs);
        assertArrayEquals(new int[] {314, 1314}, inputs);
        plan.release();
    }

    @Test
    public void eachRewindStepSelectsExactlyOnePreviousCheckpoint() {
        RewindBuffer buffer = new RewindBuffer();
        buffer.start(60.0, new byte[] {0});
        for (int frame = 0; frame < 120; frame++) {
            if (buffer.recordFrame(frame, frame)) {
                buffer.addCheckpoint(new byte[] {(byte) buffer.getCurrentFrame()}, 1L);
            }
        }

        RewindBuffer.RewindPlan first = buffer.createPreviousCheckpointPlan();
        assertNotNull(first);
        assertEquals(90L, first.getTargetFrame());
        buffer.setCurrentFrame(first.getTargetFrame());
        first.release();

        RewindBuffer.RewindPlan second = buffer.createPreviousCheckpointPlan();
        assertNotNull(second);
        assertEquals(60L, second.getTargetFrame());
        buffer.setCurrentFrame(second.getTargetFrame());
        second.release();

        RewindBuffer.RewindPlan third = buffer.createPreviousCheckpointPlan();
        assertNotNull(third);
        assertEquals(30L, third.getTargetFrame());
        buffer.setCurrentFrame(third.getTargetFrame());
        third.release();

        RewindBuffer.RewindPlan fourth = buffer.createPreviousCheckpointPlan();
        assertNotNull(fourth);
        assertEquals(0L, fourth.getTargetFrame());
        buffer.setCurrentFrame(fourth.getTargetFrame());
        fourth.release();

        assertFalse(buffer.canStepBackOneCheckpoint());
    }

    @Test
    public void committingARewindDiscardsTheAlternateFuture() {
        RewindBuffer buffer = new RewindBuffer();
        buffer.start(60.0, new byte[] {0});
        for (int frame = 0; frame < 360; frame++) {
            if (buffer.recordFrame(frame, 0)) {
                buffer.addCheckpoint(new byte[] {(byte) buffer.getCurrentFrame()}, 1L);
            }
        }

        RewindBuffer.RewindPlan plan = buffer.createPlan(45);
        assertNotNull(plan);
        buffer.setCurrentFrame(plan.getTargetFrame());
        plan.release();
        assertEquals(315L, buffer.getCurrentFrame());

        buffer.commitBranch();
        assertEquals(315L, buffer.getCurrentFrame());

        boolean checkpointDue = buffer.recordFrame(7, 8);
        assertFalse(checkpointDue);
        assertEquals(316L, buffer.getCurrentFrame());

        int[] inputs = new int[2];
        buffer.readInputs(315, inputs);
        assertArrayEquals(new int[] {7, 8}, inputs);
        assertFalse(bufferHasFrame(buffer, 316));
    }

    @Test
    public void historyIsBoundedToConfiguredDuration() {
        RewindBuffer buffer = new RewindBuffer();
        buffer.start(60.0, new byte[] {0});
        for (int frame = 0; frame < 1200; frame++) {
            if (buffer.recordFrame(frame, 0)) {
                buffer.addCheckpoint(new byte[] {(byte) buffer.getCurrentFrame()}, 1L);
            }
        }

        assertTrue(buffer.getBufferedSeconds() <= RewindBuffer.MAX_HISTORY_SECONDS);
        assertTrue(buffer.getBufferedSeconds() >= 4.4);
        assertTrue(buffer.getCheckpointCount() <= 12);
        assertTrue(buffer.getMemoryBytes() <= RewindBuffer.MAX_MEMORY_BYTES);
    }

    private static boolean bufferHasFrame(RewindBuffer buffer, long frame) {
        try {
            buffer.readInputs(frame, new int[2]);
            return true;
        } catch (IllegalStateException expected) {
            return false;
        }
    }
}
