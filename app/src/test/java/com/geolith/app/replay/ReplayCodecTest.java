package com.geolith.app.replay;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public final class ReplayCodecTest {
    private ReplayRecording sample() {
        ReplayRecording.Metadata metadata = new ReplayRecording.Metadata(
                "mslug", "mslug.neo",
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                "0.5.1", "aes", "eu", 59.1856);
        List<ReplayRecording.InputEvent> events = new ArrayList<>();
        events.add(new ReplayRecording.InputEvent(0, 0, 0));
        events.add(new ReplayRecording.InputEvent(5, 16, 0));
        events.add(new ReplayRecording.InputEvent(12, 16 | 32, 128));
        events.add(new ReplayRecording.InputEvent(30, 0, 0));
        byte[] state = new byte[4096];
        Arrays.fill(state, (byte) 0x5a);
        return new ReplayRecording(metadata, state, 45, events);
    }

    @Test
    public void encodesAndDecodesBothPlayersAndInitialState() throws Exception {
        ReplayRecording original = sample();
        byte[] encoded = ReplayCodec.encode(original);
        ReplayRecording decoded = ReplayCodec.decode(encoded);

        assertEquals(original.getMetadata().getGameId(), decoded.getMetadata().getGameId());
        assertEquals(original.getMetadata().getRomSha256(), decoded.getMetadata().getRomSha256());
        assertEquals(original.getMetadata().getBiosSha256(), decoded.getMetadata().getBiosSha256());
        assertEquals(original.getFrameCount(), decoded.getFrameCount());
        assertEquals(original.getEvents().size(), decoded.getEvents().size());
        assertArrayEquals(original.getInitialState(), decoded.getInitialState());
        assertEquals(128, decoded.getEvents().get(2).getPlayerTwo());
    }

    @Test
    public void playbackHoldsButtonsUntilNextChangeAndStopsExactly() {
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(sample());
        ReplayPlaybackCursor.FrameInput first = cursor.nextFrame();
        assertEquals(0, first.getPlayerOne());
        assertEquals(0, first.getPlayerTwo());

        for (int i = 1; i < 5; i++) cursor.nextFrame();
        ReplayPlaybackCursor.FrameInput fifth = cursor.nextFrame();
        assertEquals(16, fifth.getPlayerOne());
        assertEquals(0, fifth.getPlayerTwo());

        ReplayPlaybackCursor.FrameInput thirtieth = null;
        while (cursor.getCurrentFrame() < 30) thirtieth = cursor.nextFrame();
        thirtieth = cursor.nextFrame();
        assertEquals(0, thirtieth.getPlayerOne());
        assertEquals(0, thirtieth.getPlayerTwo());

        while (cursor.nextFrame() != null) { }
        assertNull(cursor.nextFrame());
    }

    @Test
    public void checksumRejectsModifiedReplayBytes() throws Exception {
        byte[] encoded = ReplayCodec.encode(sample());
        encoded[encoded.length / 2] ^= 0x01;
        try {
            ReplayCodec.decode(encoded);
            fail("Expected checksum validation to reject the modified file.");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("integrity"));
        }
    }

    @Test
    public void recorderOnlyStoresChangedInputSnapshots() {
        ReplayRecorder recorder = new ReplayRecorder();
        ReplayRecording.Metadata metadata = sample().getMetadata();
        recorder.start(metadata, new byte[] {1, 2, 3});
        recorder.recordFrame(0, 0);
        recorder.recordFrame(0, 0);
        recorder.recordFrame(16, 0);
        recorder.recordFrame(16, 0);
        recorder.recordFrame(16, 128);
        ReplayRecording result = recorder.finish();

        assertEquals(5, result.getFrameCount());
        assertEquals(3, result.getEvents().size());
        assertEquals(0, result.getEvents().get(0).getFrame());
        assertEquals(2, result.getEvents().get(1).getFrame());
        assertEquals(4, result.getEvents().get(2).getFrame());
    }
}
