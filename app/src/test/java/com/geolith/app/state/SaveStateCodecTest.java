package com.geolith.app.state;

import com.geolith.app.replay.ReplayRecording;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.*;

public final class SaveStateCodecTest {
    private SaveStateFile sample() {
        ReplayRecording.Metadata metadata = new ReplayRecording.Metadata(
                "mslug", "mslug.neo",
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                "0.5.1", "mvs", "eu", 59.1856);
        byte[] payload = new byte[16 * 1024];
        Arrays.fill(payload, (byte) 0x37);
        return new SaveStateFile(metadata, 1797000000000L, payload);
    }

    @Test
    public void encodesAndDecodesFullStateAndMetadata() throws Exception {
        SaveStateFile original = sample();
        SaveStateFile decoded = SaveStateCodec.decode(SaveStateCodec.encode(original));
        assertArrayEquals(original.getPayload(), decoded.getPayload());
        assertEquals(original.getCapturedAtMillis(), decoded.getCapturedAtMillis());
        assertTrue(decoded.matches(original.getMetadata()));
        assertEquals("mvs", decoded.getMetadata().getSystemType());
    }

    @Test
    public void rejectsCorruptedSaveState() throws Exception {
        byte[] encoded = SaveStateCodec.encode(sample());
        encoded[encoded.length / 2] ^= 1;
        try {
            SaveStateCodec.decode(encoded);
            fail("Expected checksum validation to fail.");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("integrity"));
        }
    }

    @Test
    public void rejectsStateFromDifferentRomOrBios() throws Exception {
        SaveStateFile state = SaveStateCodec.decode(SaveStateCodec.encode(sample()));
        ReplayRecording.Metadata metadata = new ReplayRecording.Metadata(
                "mslug", "mslug.neo",
                "1123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                "0.5.1", "mvs", "eu", 59.1856);
        assertFalse(state.matches(metadata));
    }
}
