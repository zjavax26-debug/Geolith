package com.geolith.app.combo;

import com.geolith.app.emu.NeoGeoRuntimeBackend;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SharedComboControllerTest {
    @Test
    public void recordsAndReplaysThroughTheBackendContract() {
        FakeBackend backend = new FakeBackend();
        SharedComboController controller = new SharedComboController();

        controller.startRecording(backend, "test", 1);
        backend.frame = 100;
        backend.physical = ComboSequence.A;
        assertTrue(controller.onFrameCompleted(backend));
        backend.frame = 101;
        assertFalse(controller.onFrameCompleted(backend));
        backend.frame = 102;
        backend.physical = ComboSequence.A | ComboSequence.B;
        assertTrue(controller.onFrameCompleted(backend));
        backend.frame = 103;
        assertFalse(controller.onFrameCompleted(backend));

        ComboSequence sequence = controller.finishRecording();
        assertEquals(4, sequence.getDurationFrames());
        assertEquals(2, sequence.getEvents().size());

        backend.frame = 500;
        controller.startPlayback(backend, sequence);
        controller.onFrameStarting(backend);
        assertEquals(ComboSequence.A, backend.playback);
        backend.frame = 501;
        controller.onFrameStarting(backend);
        assertEquals(ComboSequence.A, backend.playback);
        backend.frame = 502;
        controller.onFrameStarting(backend);
        assertEquals(ComboSequence.A | ComboSequence.B, backend.playback);
        backend.frame = 504;
        controller.onFrameStarting(backend);
        assertFalse(controller.isPlaying());
        assertEquals(0, backend.playback);
    }

    private static final class FakeBackend implements NeoGeoRuntimeBackend {
        long frame;
        int physical;
        int playback;
        @Override public String getEngineId() { return "fake-gngeo"; }
        @Override public String getGameId() { return "kof2002"; }
        @Override public double getFrameRateHz() { return 60.0; }
        @Override public long getEmulatedFrame() { return frame; }
        @Override public int getPhysicalButtons(int player) { return physical; }
        @Override public void setPlaybackButtons(int player, int buttons) { playback = buttons; }
    }
}
