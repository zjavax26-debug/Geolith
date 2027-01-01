package com.geolith.app.state;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.*;

public final class SaveStateCodecTest {
    private SaveStateFile sample() {
        GameIdentity metadata = new GameIdentity(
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
        assertTrue(decoded.matches(original.getIdentity()));
        assertEquals("mvs", decoded.getIdentity().getSystemType());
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
        GameIdentity metadata = new GameIdentity(
                "mslug", "mslug.neo",
                "1123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                "0.5.1", "mvs", "eu", 59.1856);
        assertFalse(state.matches(metadata));
    }

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static SaveStateFile forGame(String game) {
        return new SaveStateFile(new GameIdentity(game, game + ".neo",
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                "0.5.1", "aes", "us", 59.1856), 5L, new byte[] {1, 2, 3});
    }

    @Test
    public void everyGameHasItsOwnSlots() throws Exception {
        SaveStateStore store = new SaveStateStore(folder.newFolder("states"));
        store.save(1, forGame("mslug"));
        assertTrue(store.savedAt("mslug", 1) > 0);
        assertEquals(0, store.savedAt("kof98", 1));
        store.save(1, forGame("kof98"));
        assertEquals("mslug", store.load("mslug", 1).getIdentity().getGameId());
        assertEquals("kof98", store.load("kof98", 1).getIdentity().getGameId());
        assertNull(store.loadAuto("mslug"));
    }

    @Test
    public void sharedSlotsFromOlderVersionsMoveToTheirGame() throws Exception {
        File directory = folder.newFolder("old");
        File shared = new File(directory, "slot-3.ngstate");
        SaveStateCodec.writeAtomic(forGame("mslug"), shared);
        SaveStateStore store = new SaveStateStore(directory);
        assertFalse(shared.exists());
        assertTrue(store.savedAt("mslug", 3) > 0);
        assertEquals(0, store.savedAt("kof98", 3));
    }
}
