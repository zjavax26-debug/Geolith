package com.geolith.app.replay;

import com.geolith.app.state.GameIdentity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public final class ReplayCodecTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static GameIdentity identity() {
        return new GameIdentity(
                "mslug", "mslug.neo",
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                "0.5.1", "aes", "eu", 59.1856);
    }

    private ReplayRecording sample() {
        List<ReplayRecording.InputEvent> events = new ArrayList<>();
        events.add(new ReplayRecording.InputEvent(0, 0, 0));
        events.add(new ReplayRecording.InputEvent(5, 16, 0));
        events.add(new ReplayRecording.InputEvent(12, 16 | 32, 128));
        events.add(new ReplayRecording.InputEvent(30, 0, 0));
        byte[] state = new byte[4096];
        Arrays.fill(state, (byte) 0x5a);
        return new ReplayRecording(identity(), state, 45, events, 150);
    }

    @Test
    public void encodesAndDecodesPlayersStateAndClock() throws Exception {
        ReplayRecording original = sample();
        ReplayRecording decoded = ReplayCodec.decode(ReplayCodec.encode(original));

        assertTrue(decoded.getIdentity().matches(original.getIdentity()));
        assertEquals(150, decoded.getOverclockPercent());
        assertEquals(original.getFrameCount(), decoded.getFrameCount());
        assertEquals(original.getEvents().size(), decoded.getEvents().size());
        assertArrayEquals(original.getInitialState(), decoded.getInitialState());
        assertEquals(128, decoded.getEvents().get(2).getPlayerTwo());
    }

    @Test
    public void streamZipHashMatchesFileBasedHash() throws Exception {
        ByteArrayOutputStream archiveBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(archiveBytes)) {
            zip.putNextEntry(new ZipEntry("sp-s2.sp1"));
            zip.write(new byte[] {1, 2, 3, 4, 5});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("000-lo.lo"));
            zip.write(new byte[] {9, 8, 7});
            zip.closeEntry();
        }

        byte[] archive = archiveBytes.toByteArray();
        File temporary = File.createTempFile("geolith-bios-hash", ".zip");
        try {
            java.nio.file.Files.write(temporary.toPath(), archive);
            assertEquals(
                    ReplayCodec.sha256ZipContents(temporary),
                    ReplayCodec.sha256ZipContents(new ByteArrayInputStream(archive)));
        } finally {
            temporary.delete();
        }
    }

    @Test
    public void playbackHoldsButtonsUntilNextChangeAndStopsExactly() {
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(sample());
        for (int frame = 0; frame < 45; frame++) {
            ReplayPlaybackCursor.FrameInput input = cursor.nextFrame();
            int one = frame < 5 ? 0 : frame < 12 ? 16 : frame < 30 ? 48 : 0;
            assertEquals("frame " + frame, one, input.getPlayerOne());
            assertEquals("frame " + frame, frame >= 12 && frame < 30 ? 128 : 0,
                    input.getPlayerTwo());
        }
        assertNull(cursor.nextFrame());
        assertEquals(45, cursor.getCurrentFrame());
    }

    @Test
    public void olderVersionsRemainReadableAtNormalClock() throws Exception {
        ReplayRecording original = sample();
        for (int version = 1; version <= 2; version++) {
            ReplayRecording decoded = ReplayCodec.decode(encodeOldVersion(original, version));
            assertEquals(100, decoded.getOverclockPercent());
            assertEquals(original.getFrameCount(), decoded.getFrameCount());
            assertEquals(original.getEvents().size(), decoded.getEvents().size());
            assertArrayEquals(original.getInitialState(), decoded.getInitialState());
        }
    }

    private byte[] encodeOldVersion(ReplayRecording replay, int version) throws Exception {
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bodyBytes)) {
            GameIdentity meta = replay.getIdentity();
            out.write(new byte[] {'G', 'E', 'O', 'R', 'P', 'L', 'Y', '1'});
            out.writeInt(version);
            out.writeUTF(meta.getGameId());
            out.writeUTF(meta.getRomFileName());
            out.writeUTF(meta.getRomSha256());
            out.writeUTF(meta.getBiosSha256());
            out.writeUTF(meta.getCoreVersion());
            out.writeUTF(meta.getSystemType());
            out.writeUTF(meta.getRegion());
            out.writeDouble(meta.getFrameRateHz());
            out.writeInt(ReplayRecording.INPUT_MAP_VERSION);
            if (version == 2) {
                out.writeBoolean(true);
                out.writeUTF(meta.getRomSha256());
                out.writeLong(900);
            }
            out.writeLong(replay.getFrameCount());
            ByteArrayOutputStream stateBytes = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(stateBytes)) {
                gzip.write(replay.getInitialState());
            }
            byte[] compressedState = stateBytes.toByteArray();
            out.writeInt(compressedState.length);
            out.write(compressedState);
            out.writeInt(replay.getEvents().size());
            long previousFrame = 0;
            for (ReplayRecording.InputEvent event : replay.getEvents()) {
                writeLegacyVarLong(out, event.getFrame() - previousFrame);
                out.writeShort(event.getPlayerOne());
                out.writeShort(event.getPlayerTwo());
                previousFrame = event.getFrame();
            }
        }
        byte[] body = bodyBytes.toByteArray();
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(body);
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        result.write(body);
        result.write(digest);
        return result.toByteArray();
    }

    private void writeLegacyVarLong(DataOutputStream out, long value) throws IOException {
        while ((value & ~0x7fL) != 0) {
            out.writeByte((int) ((value & 0x7f) | 0x80));
            value >>>= 7;
        }
        out.writeByte((int) value);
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
        recorder.start(identity(), new byte[] {1, 2, 3}, 100);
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

    @Test
    public void rewindingWhileRecordingForgetsTheUndoneFrames() {
        ReplayRecorder recorder = new ReplayRecorder();
        recorder.start(identity(), new byte[] {1}, 100);
        for (int i = 0; i < 10; i++) recorder.recordFrame(i < 6 ? 16 : 32, 0);
        recorder.truncate(6);
        assertEquals(6, recorder.getFrameCount());
        recorder.recordFrame(64, 0);
        ReplayRecording result = recorder.finish();

        assertEquals(7, result.getFrameCount());
        assertEquals(2, result.getEvents().size());
        assertEquals(6, result.getEvents().get(1).getFrame());
        assertEquals(64, result.getEvents().get(1).getPlayerOne());
    }

    @Test
    public void rewindingToTheStartLeavesNothingToSave() {
        ReplayRecorder recorder = new ReplayRecorder();
        recorder.start(identity(), new byte[] {1}, 100);
        recorder.recordFrame(16, 0);
        recorder.truncate(0);
        assertNull(recorder.finish());
        assertFalse(recorder.isRecording());
    }

    @Test
    public void libraryUsesShortExtensionAndRenamesOldFiles() throws Exception {
        File directory = folder.newFolder("replays");
        File old = new File(directory, "mslug-old.ngreplay");
        ReplayCodec.writeAtomic(sample(), old);
        ReplayStore store = new ReplayStore(directory);
        File saved = store.save(sample(), false);

        assertTrue(saved.getName().startsWith("mslug_"));
        assertTrue(saved.getName().endsWith(".rpl"));
        List<File> files = store.list();
        assertEquals(2, files.size());
        for (File file : files) assertTrue(file.getName().endsWith(".rpl"));
        assertFalse(old.exists());
        store.delete(saved);
        assertEquals(1, store.list().size());
    }

    @Test
    public void onlyTheNewestAutomaticRecordingsAreKept() throws Exception {
        ReplayStore store = new ReplayStore(folder.newFolder("auto"));
        File manual = store.save(sample(), false);
        manual.setLastModified(1_000L);
        for (int i = 0; i < ReplayStore.MAX_AUTOMATIC + 3; i++) {
            File file = store.save(sample(), true);
            assertTrue(ReplayStore.isAutomatic(file));
            file.setLastModified(1_000_000L + i * 1000L);
        }
        store.save(sample(), true);

        int automatic = 0;
        for (File file : store.list()) if (ReplayStore.isAutomatic(file)) automatic++;
        assertEquals(ReplayStore.MAX_AUTOMATIC, automatic);
        assertTrue("a recording made by hand is never removed", manual.exists());
    }
}
