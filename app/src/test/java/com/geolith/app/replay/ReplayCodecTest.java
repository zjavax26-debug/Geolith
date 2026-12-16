package com.geolith.app.replay;

import org.junit.Test;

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
    public void peekNextFrameDoesNotAdvanceOrConsumeInputChanges() {
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(sample());
        ReplayPlaybackCursor.FrameInput firstPeek = cursor.peekNextFrame();
        assertNotNull(firstPeek);
        assertEquals(0L, firstPeek.getFrame());
        assertEquals(0, firstPeek.getPlayerOne());
        assertEquals(0L, cursor.getCurrentFrame());

        ReplayPlaybackCursor.FrameInput first = cursor.nextFrame();
        assertEquals(firstPeek.getFrame(), first.getFrame());
        assertEquals(firstPeek.getPlayerOne(), first.getPlayerOne());
        for (int i = 1; i < 5; i++) cursor.nextFrame();

        ReplayPlaybackCursor.FrameInput nextPeek = cursor.peekNextFrame();
        assertEquals(5L, nextPeek.getFrame());
        assertEquals(16, nextPeek.getPlayerOne());
        assertEquals(5L, cursor.getCurrentFrame());
        ReplayPlaybackCursor.FrameInput next = cursor.nextFrame();
        assertEquals(16, next.getPlayerOne());
    }

    @Test
    public void seekRestoresHeldInputsAndLeavesTargetEventPending() {
        ReplayRecording replay = sample();
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(replay);

        cursor.seekToFrame(5);
        assertEquals(5L, cursor.getCurrentFrame());
        ReplayPlaybackCursor.FrameInput frameFive = cursor.peekNextFrame();
        assertEquals(5L, frameFive.getFrame());
        assertEquals(16, frameFive.getPlayerOne());
        assertEquals(0, frameFive.getPlayerTwo());

        cursor.seekToFrame(20);
        ReplayPlaybackCursor.FrameInput frameTwenty = cursor.nextFrame();
        assertEquals(20L, frameTwenty.getFrame());
        assertEquals(48, frameTwenty.getPlayerOne());
        assertEquals(128, frameTwenty.getPlayerTwo());

        cursor.seekToFrame(30);
        ReplayPlaybackCursor.FrameInput frameThirty = cursor.nextFrame();
        assertEquals(30L, frameThirty.getFrame());
        assertEquals(0, frameThirty.getPlayerOne());
        assertEquals(0, frameThirty.getPlayerTwo());
    }

    @Test
    public void seekAllowsReplayEndButRejectsOutOfRangeFrames() {
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(sample());
        cursor.seekToFrame(45);
        assertEquals(45L, cursor.getCurrentFrame());
        assertNull(cursor.peekNextFrame());

        try {
            cursor.seekToFrame(46);
            fail("Expected out-of-range seek to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("outside"));
        }
        try {
            cursor.seekToFrame(-1);
            fail("Expected negative seek to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("outside"));
        }
    }

    @Test
    public void singleFrameOverrideChangesOnlySelectedPlayerForOneFrame() {
        ReplayRecording original = sample();
        ReplayRecording edited = original.withSingleFrameInputOverride(6, 1, 16 | 32 | 64);

        assertEquals(45L, edited.getFrameCount());
        ReplayPlaybackCursor originalCursor = new ReplayPlaybackCursor(original);
        originalCursor.seekToFrame(6);
        assertEquals(16, originalCursor.nextFrame().getPlayerOne());

        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(edited);
        cursor.seekToFrame(6);
        ReplayPlaybackCursor.FrameInput changed = cursor.nextFrame();
        assertEquals(16 | 32 | 64, changed.getPlayerOne());
        assertEquals(0, changed.getPlayerTwo());
        ReplayPlaybackCursor.FrameInput restored = cursor.nextFrame();
        assertEquals(16, restored.getPlayerOne());
        assertEquals(0, restored.getPlayerTwo());

        cursor.seekToFrame(12);
        ReplayPlaybackCursor.FrameInput later = cursor.nextFrame();
        assertEquals(16 | 32, later.getPlayerOne());
        assertEquals(128, later.getPlayerTwo());
    }

    @Test
    public void singleFrameOverrideCanEditEitherPlayerAndFinalFrame() {
        ReplayRecording original = sample();
        ReplayRecording playerTwo = original.withSingleFrameInputOverride(13, 2, 128 | 64);
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(playerTwo);
        cursor.seekToFrame(13);
        ReplayPlaybackCursor.FrameInput edited = cursor.nextFrame();
        assertEquals(16 | 32, edited.getPlayerOne());
        assertEquals(128 | 64, edited.getPlayerTwo());
        ReplayPlaybackCursor.FrameInput restored = cursor.nextFrame();
        assertEquals(16 | 32, restored.getPlayerOne());
        assertEquals(128, restored.getPlayerTwo());

        ReplayRecording finalFrame = original.withSingleFrameInputOverride(44, 1, 16);
        cursor = new ReplayPlaybackCursor(finalFrame);
        cursor.seekToFrame(44);
        assertEquals(16, cursor.nextFrame().getPlayerOne());
        assertNull(cursor.nextFrame());
    }

    @Test
    public void singleFrameOverrideRejectsInvalidPlayerFrameAndMask() {
        ReplayRecording original = sample();
        try {
            original.withSingleFrameInputOverride(3, 3, 0);
            fail("Expected invalid player to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("P1 or P2"));
        }
        try {
            original.withSingleFrameInputOverride(45, 1, 0);
            fail("Expected invalid frame to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("outside"));
        }
        try {
            original.withSingleFrameInputOverride(3, 1, 1 << 14);
            fail("Expected unsupported button to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("unsupported"));
        }
    }

    @Test
    public void inputRangeOverrideHoldsSelectedPlayerAndPreservesOtherPlayerEvents() {
        ReplayRecording original = sample();
        ReplayRecording edited = original.withInputRangeOverride(6, 20, 1, 16 | 8);
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(edited);

        cursor.seekToFrame(6);
        ReplayPlaybackCursor.FrameInput frameSix = cursor.nextFrame();
        assertEquals(16 | 8, frameSix.getPlayerOne());
        assertEquals(0, frameSix.getPlayerTwo());

        cursor.seekToFrame(11);
        assertEquals(16 | 8, cursor.nextFrame().getPlayerOne());

        cursor.seekToFrame(12);
        ReplayPlaybackCursor.FrameInput frameTwelve = cursor.nextFrame();
        assertEquals(16 | 8, frameTwelve.getPlayerOne());
        assertEquals(128, frameTwelve.getPlayerTwo());

        cursor.seekToFrame(20);
        ReplayPlaybackCursor.FrameInput frameTwenty = cursor.nextFrame();
        assertEquals(16 | 8, frameTwenty.getPlayerOne());
        assertEquals(128, frameTwenty.getPlayerTwo());

        cursor.seekToFrame(21);
        ReplayPlaybackCursor.FrameInput restored = cursor.nextFrame();
        assertEquals(16 | 32, restored.getPlayerOne());
        assertEquals(128, restored.getPlayerTwo());

        cursor.seekToFrame(30);
        ReplayPlaybackCursor.FrameInput later = cursor.nextFrame();
        assertEquals(0, later.getPlayerOne());
        assertEquals(0, later.getPlayerTwo());
    }

    @Test
    public void inputRangeOverrideCanEditPlayerTwoAndEndAtLastFrame() {
        ReplayRecording edited = sample().withInputRangeOverride(10, 44, 2, 128 | 64);
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(edited);

        cursor.seekToFrame(10);
        ReplayPlaybackCursor.FrameInput first = cursor.nextFrame();
        assertEquals(16, first.getPlayerOne());
        assertEquals(128 | 64, first.getPlayerTwo());

        cursor.seekToFrame(12);
        ReplayPlaybackCursor.FrameInput changed = cursor.nextFrame();
        assertEquals(16 | 32, changed.getPlayerOne());
        assertEquals(128 | 64, changed.getPlayerTwo());

        cursor.seekToFrame(44);
        ReplayPlaybackCursor.FrameInput last = cursor.nextFrame();
        assertEquals(0, last.getPlayerOne());
        assertEquals(128 | 64, last.getPlayerTwo());
        assertNull(cursor.nextFrame());
    }

    @Test
    public void inputRangeOverrideRejectsInvalidRangesPlayersAndMasks() {
        ReplayRecording original = sample();
        try {
            original.withInputRangeOverride(-1, 2, 1, 0);
            fail("Expected negative start frame to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("range"));
        }
        try {
            original.withInputRangeOverride(10, 9, 1, 0);
            fail("Expected reversed range to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("range"));
        }
        try {
            original.withInputRangeOverride(0, 45, 1, 0);
            fail("Expected end past the Replay to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("range"));
        }
        try {
            original.withInputRangeOverride(0, 2, 0, 0);
            fail("Expected invalid player to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("P1 or P2"));
        }
        try {
            original.withInputRangeOverride(0, 2, 1, 1 << 14);
            fail("Expected unsupported button mask to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("unsupported"));
        }
    }

    @Test
    public void editedEventListCanAddMoveAndChangeEvents() {
        ReplayRecording original = sample();
        List<ReplayRecording.InputEvent> draft = new ArrayList<>(original.getEvents());

        draft.add(new ReplayRecording.InputEvent(8, 16 | 64, 128));
        draft.set(2, new ReplayRecording.InputEvent(14, 16 | 32 | 64, 128));
        ReplayRecording edited = original.withEditedEvents(draft);
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(edited);

        cursor.seekToFrame(8);
        ReplayPlaybackCursor.FrameInput added = cursor.nextFrame();
        assertEquals(16 | 64, added.getPlayerOne());
        assertEquals(128, added.getPlayerTwo());

        cursor.seekToFrame(14);
        ReplayPlaybackCursor.FrameInput moved = cursor.nextFrame();
        assertEquals(16 | 32 | 64, moved.getPlayerOne());
        assertEquals(128, moved.getPlayerTwo());

        cursor.seekToFrame(15);
        ReplayPlaybackCursor.FrameInput afterMovedEvent = cursor.nextFrame();
        assertEquals(16 | 32 | 64, afterMovedEvent.getPlayerOne());
        assertEquals(128, afterMovedEvent.getPlayerTwo());

        assertEquals(4, original.getEvents().size());
        assertEquals(12L, original.getEvents().get(2).getFrame());
    }

    @Test
    public void editedEventListCanDeleteEventAndPreservesHeldStateUntilNextEvent() {
        ReplayRecording original = sample();
        List<ReplayRecording.InputEvent> draft = new ArrayList<>(original.getEvents());
        draft.remove(2);
        ReplayRecording edited = original.withEditedEvents(draft);
        ReplayPlaybackCursor cursor = new ReplayPlaybackCursor(edited);

        cursor.seekToFrame(12);
        ReplayPlaybackCursor.FrameInput held = cursor.nextFrame();
        assertEquals(16, held.getPlayerOne());
        assertEquals(0, held.getPlayerTwo());

        cursor.seekToFrame(30);
        ReplayPlaybackCursor.FrameInput next = cursor.nextFrame();
        assertEquals(0, next.getPlayerOne());
        assertEquals(0, next.getPlayerTwo());
        assertEquals(4, original.getEvents().size());
    }

    @Test
    public void editedEventListRejectsMissingFrameZeroDuplicateAndOutOfRange() {
        ReplayRecording original = sample();

        List<ReplayRecording.InputEvent> missingZero = new ArrayList<>(original.getEvents());
        missingZero.remove(0);
        try {
            original.withEditedEvents(missingZero);
            fail("Expected mandatory frame-zero event to be preserved.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("frame-zero"));
        }

        List<ReplayRecording.InputEvent> duplicate = new ArrayList<>(original.getEvents());
        duplicate.add(new ReplayRecording.InputEvent(5, 0, 0));
        try {
            original.withEditedEvents(duplicate);
            fail("Expected duplicate frame to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("one input event"));
        }

        List<ReplayRecording.InputEvent> outside = new ArrayList<>(original.getEvents());
        outside.add(new ReplayRecording.InputEvent(45, 0, 0));
        try {
            original.withEditedEvents(outside);
            fail("Expected out-of-range event to be rejected.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("outside"));
        }
    }

    @Test
    public void recorderPreservesBranchSourceAndForkFrame() {
        ReplayRecorder recorder = new ReplayRecorder();
        String sourceHash = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
        recorder.startBranch(sample().getMetadata(), new byte[] {9, 8, 7},
                new ReplayRecording.BranchInfo(sourceHash, 900));
        recorder.recordFrame(16, 0);
        recorder.recordFrame(16, 128);
        ReplayRecording branch = recorder.finish();

        assertTrue(branch.isBranch());
        assertEquals(900L, branch.getBranchInfo().getSourceFrame());
        assertEquals(sourceHash, branch.getBranchInfo().getSourceReplaySha256());
        assertEquals(2L, branch.getFrameCount());
        assertEquals(128, branch.getEvents().get(1).getPlayerTwo());
    }

    @Test
    public void versionOneLinearReplaysRemainReadable() throws Exception {
        ReplayRecording original = sample();
        ReplayRecording decoded = ReplayCodec.decode(encodeLegacyVersionOne(original));

        assertFalse(decoded.isBranch());
        assertEquals(original.getFrameCount(), decoded.getFrameCount());
        assertEquals(original.getEvents().size(), decoded.getEvents().size());
        assertArrayEquals(original.getInitialState(), decoded.getInitialState());
        assertEquals(original.getMetadata().getRomSha256(), decoded.getMetadata().getRomSha256());
    }

    private byte[] encodeLegacyVersionOne(ReplayRecording replay) throws Exception {
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bodyBytes)) {
            ReplayRecording.Metadata meta = replay.getMetadata();
            out.write(new byte[] {'G', 'E', 'O', 'R', 'P', 'L', 'Y', '1'});
            out.writeInt(1);
            out.writeUTF(meta.getGameId());
            out.writeUTF(meta.getRomFileName());
            out.writeUTF(meta.getRomSha256());
            out.writeUTF(meta.getBiosSha256());
            out.writeUTF(meta.getCoreVersion());
            out.writeUTF(meta.getSystemType());
            out.writeUTF(meta.getRegion());
            out.writeDouble(meta.getFrameRateHz());
            out.writeInt(ReplayRecording.INPUT_MAP_VERSION);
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
