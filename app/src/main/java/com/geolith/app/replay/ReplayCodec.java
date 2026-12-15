package com.geolith.app.replay;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Versioned compact binary format for full-match two-player input recordings. */
public final class ReplayCodec {
    private static final byte[] MAGIC = new byte[] {
            'G', 'E', 'O', 'R', 'P', 'L', 'Y', '1'
    };
    private static final int DIGEST_BYTES = 32;
    public static final int MAX_FILE_BYTES = 48 * 1024 * 1024;
    private static final int MAX_COMPRESSED_STATE_BYTES = ReplayRecording.MAX_STATE_BYTES;
    private static final int MAX_STRING_BYTES = 256;

    private ReplayCodec() { }

    public static byte[] encode(ReplayRecording recording) throws IOException {
        if (recording == null) throw new IllegalArgumentException("Replay is required.");
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bodyBytes)) {
            ReplayRecording.Metadata meta = recording.getMetadata();
            out.write(MAGIC);
            out.writeInt(ReplayRecording.FORMAT_VERSION);
            out.writeUTF(meta.getGameId());
            out.writeUTF(meta.getRomFileName());
            out.writeUTF(meta.getRomSha256());
            out.writeUTF(meta.getBiosSha256());
            out.writeUTF(meta.getCoreVersion());
            out.writeUTF(meta.getSystemType());
            out.writeUTF(meta.getRegion());
            out.writeDouble(meta.getFrameRateHz());
            out.writeInt(ReplayRecording.INPUT_MAP_VERSION);
            ReplayRecording.BranchInfo branch = recording.getBranchInfo();
            out.writeBoolean(branch != null);
            if (branch != null) {
                out.writeUTF(branch.getSourceReplaySha256());
                out.writeLong(branch.getSourceFrame());
            }
            out.writeLong(recording.getFrameCount());

            byte[] compressedState = compress(recording.getInitialState());
            if (compressedState.length > MAX_COMPRESSED_STATE_BYTES) {
                throw new IOException("Replay initial state exceeds the supported compressed size.");
            }
            out.writeInt(compressedState.length);
            out.write(compressedState);

            out.writeInt(recording.getEvents().size());
            long previousFrame = 0;
            for (ReplayRecording.InputEvent event : recording.getEvents()) {
                long delta = event.getFrame() - previousFrame;
                if (delta < 0) throw new IOException("Replay events are not ordered.");
                writeVarLong(out, delta);
                out.writeShort(event.getPlayerOne());
                out.writeShort(event.getPlayerTwo());
                previousFrame = event.getFrame();
            }
            out.flush();
        }

        byte[] body = bodyBytes.toByteArray();
        if (body.length + DIGEST_BYTES > MAX_FILE_BYTES) {
            throw new IOException("Replay file exceeds the supported size limit.");
        }
        byte[] digest = sha256(body);
        ByteArrayOutputStream result = new ByteArrayOutputStream(body.length + DIGEST_BYTES);
        result.write(body);
        result.write(digest);
        return result.toByteArray();
    }

    public static void write(ReplayRecording recording, OutputStream destination)
            throws IOException {
        if (destination == null) throw new IllegalArgumentException("Destination is required.");
        destination.write(encode(recording));
        destination.flush();
    }

    public static void writeAtomic(ReplayRecording recording, File destination)
            throws IOException {
        if (destination == null) throw new IllegalArgumentException("Destination is required.");
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create the Replay library directory.");
        }
        File temporary = new File(parent, destination.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            write(recording, output);
            output.getFD().sync();
        } catch (Exception exception) {
            temporary.delete();
            if (exception instanceof IOException) throw (IOException) exception;
            throw new IOException("Could not write Replay file.", exception);
        }
        try {
            Files.move(temporary.toPath(), destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFailure) {
            try {
                Files.move(temporary.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveFailure) {
                temporary.delete();
                throw moveFailure;
            }
        }
    }

    public static ReplayRecording read(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("Replay file was not found.");
        if (file.length() < MAGIC.length + 4 + DIGEST_BYTES
                || file.length() > MAX_FILE_BYTES) {
            throw new IOException("Replay file size is invalid.");
        }
        try (InputStream input = new FileInputStream(file)) {
            return decode(readBounded(input, MAX_FILE_BYTES));
        }
    }

    public static ReplayRecording read(InputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("Input is required.");
        return decode(readBounded(input, MAX_FILE_BYTES));
    }

    public static ReplayRecording decode(byte[] data) throws IOException {
        if (data == null || data.length < MAGIC.length + 4 + DIGEST_BYTES
                || data.length > MAX_FILE_BYTES) {
            throw new IOException("Replay file size is invalid.");
        }
        int bodyLength = data.length - DIGEST_BYTES;
        byte[] expectedDigest = sha256(Arrays.copyOf(data, bodyLength));
        byte[] actualDigest = Arrays.copyOfRange(data, bodyLength, data.length);
        if (!MessageDigest.isEqual(expectedDigest, actualDigest)) {
            throw new IOException("Replay integrity check failed (SHA-256 mismatch).");
        }

        try (DataInputStream in = new DataInputStream(
                new ByteArrayInputStream(data, 0, bodyLength))) {
            byte[] magic = new byte[MAGIC.length];
            in.readFully(magic);
            if (!Arrays.equals(MAGIC, magic)) throw new IOException("This is not a Geolith Replay file.");

            int version = in.readInt();
            if (version < 1 || version > ReplayRecording.FORMAT_VERSION) {
                throw new IOException("Unsupported Replay format version: " + version);
            }

            String gameId = readString(in);
            String romFileName = readString(in);
            String romSha256 = readString(in);
            String biosSha256 = readString(in);
            String coreVersion = readString(in);
            String systemType = readString(in);
            String region = readString(in);
            double fps = in.readDouble();
            int inputMapVersion = in.readInt();
            if (inputMapVersion != ReplayRecording.INPUT_MAP_VERSION) {
                throw new IOException("Replay uses an unsupported input mapping version.");
            }

            ReplayRecording.BranchInfo branchInfo = null;
            if (version >= 2 && in.readBoolean()) {
                String sourceHash = readString(in);
                long sourceFrame = in.readLong();
                try {
                    branchInfo = new ReplayRecording.BranchInfo(sourceHash, sourceFrame);
                } catch (IllegalArgumentException exception) {
                    throw new IOException("Replay branch provenance is invalid.", exception);
                }
            }

            long frameCount = in.readLong();
            if (frameCount < 1 || frameCount > ReplayRecording.MAX_FRAMES) {
                throw new IOException("Replay frame count is invalid.");
            }

            int stateLength = in.readInt();
            if (stateLength < 1 || stateLength > MAX_COMPRESSED_STATE_BYTES
                    || stateLength > in.available()) {
                throw new IOException("Replay initial-state length is invalid.");
            }
            byte[] compressedState = new byte[stateLength];
            in.readFully(compressedState);
            byte[] initialState = decompress(compressedState, ReplayRecording.MAX_STATE_BYTES);

            int eventCount = in.readInt();
            if (eventCount < 1 || eventCount > ReplayRecording.MAX_EVENTS
                    || eventCount > in.available() / 5) {
                throw new IOException("Replay input-event count is invalid or truncated.");
            }
            java.util.ArrayList<ReplayRecording.InputEvent> events =
                    new java.util.ArrayList<>(eventCount);
            long currentFrame = 0;
            for (int i = 0; i < eventCount; i++) {
                long delta = readVarLong(in);
                if (i > 0 && delta == 0) {
                    throw new IOException("Replay contains duplicate input-event frames.");
                }
                if (Long.MAX_VALUE - currentFrame < delta) {
                    throw new IOException("Replay event frame overflows.");
                }
                currentFrame += delta;
                int playerOne = in.readUnsignedShort();
                int playerTwo = in.readUnsignedShort();
                try {
                    events.add(new ReplayRecording.InputEvent(currentFrame, playerOne, playerTwo));
                } catch (IllegalArgumentException exception) {
                    throw new IOException("Replay contains invalid player input.", exception);
                }
            }
            if (in.available() != 0) throw new IOException("Replay file contains unexpected trailing data.");

            try {
                ReplayRecording.Metadata metadata = new ReplayRecording.Metadata(
                        gameId, romFileName, romSha256, biosSha256, coreVersion,
                        systemType, region, fps);
                return new ReplayRecording(metadata, initialState, frameCount, events, branchInfo);
            } catch (IllegalArgumentException exception) {
                throw new IOException("Replay metadata is invalid: " + exception.getMessage(), exception);
            }
        } catch (EOFException exception) {
            throw new IOException("Replay file is truncated.", exception);
        }
    }

    /**
     * Hashes ZIP members by normalized name and uncompressed bytes. This ignores
     * ZIP timestamps, compression level and central-directory ordering, while
     * still detecting BIOS content changes.
     */
    public static String sha256ZipContents(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("BIOS archive was not found.");
        java.util.TreeMap<String, byte[]> members = new java.util.TreeMap<>();
        long totalBytes = 0;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/')
                        .toLowerCase(java.util.Locale.ROOT);
                if (members.containsKey(name)) {
                    throw new IOException("BIOS archive contains duplicate member names: " + name);
                }
                ByteArrayOutputStream content = new ByteArrayOutputStream();
                try (InputStream input = zip.getInputStream(entry)) {
                    byte[] buffer = new byte[32 * 1024];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        totalBytes += count;
                        if (totalBytes > 128L * 1024L * 1024L) {
                            throw new IOException("BIOS archive expands beyond the supported size.");
                        }
                        content.write(buffer, 0, count);
                    }
                }
                members.put(name, content.toByteArray());
            }
        }

        return sha256ZipMembers(members);
    }

    /**
     * Hashes ZIP members from an already-open stream, allowing SAF documents
     * to be checked without reopening /proc/self/fd paths or copying the ZIP.
     * The supplied stream is closed by this method.
     */
    public static String sha256ZipContents(InputStream archiveInput) throws IOException {
        if (archiveInput == null) throw new IOException("BIOS archive stream is unavailable.");
        java.util.TreeMap<String, byte[]> members = new java.util.TreeMap<>();
        long totalBytes = 0;
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(archiveInput)) {
            java.util.zip.ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    zip.closeEntry();
                    continue;
                }
                String name = entry.getName().replace('\\', '/')
                        .toLowerCase(java.util.Locale.ROOT);
                if (members.containsKey(name)) {
                    throw new IOException("BIOS archive contains duplicate member names: " + name);
                }
                ByteArrayOutputStream content = new ByteArrayOutputStream();
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = zip.read(buffer)) != -1) {
                    totalBytes += count;
                    if (totalBytes > 128L * 1024L * 1024L) {
                        throw new IOException("BIOS archive expands beyond the supported size.");
                    }
                    content.write(buffer, 0, count);
                }
                members.put(name, content.toByteArray());
                zip.closeEntry();
            }
        }
        if (members.isEmpty()) throw new IOException("BIOS archive contains no readable files.");
        return sha256ZipMembers(members);
    }

    private static String sha256ZipMembers(java.util.TreeMap<String, byte[]> members)
            throws IOException {
        MessageDigest digest = newDigest();
        for (java.util.Map.Entry<String, byte[]> member : members.entrySet()) {
            byte[] name = member.getKey().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] value = member.getValue();
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(name.length).array());
            digest.update(name);
            digest.update(java.nio.ByteBuffer.allocate(8).putLong(value.length).array());
            digest.update(value);
        }
        return toHex(digest.digest());
    }

    public static String sha256File(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("ROM image was not found.");
        MessageDigest digest = newDigest();
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return toHex(digest.digest());
    }

    private static byte[] compress(byte[] value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(value);
        }
        return bytes.toByteArray();
    }

    private static byte[] decompress(byte[] value, int maximum) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(value));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            int total = 0;
            while ((count = gzip.read(buffer)) != -1) {
                total += count;
                if (total > maximum) throw new IOException("Replay initial state is too large.");
                output.write(buffer, 0, count);
            }
            if (total == 0) throw new IOException("Replay initial state is empty.");
            return output.toByteArray();
        }
    }

    private static String readString(DataInputStream in) throws IOException {
        String value = in.readUTF();
        if (value.length() > MAX_STRING_BYTES) throw new IOException("Replay metadata field is too long.");
        return value;
    }

    private static void writeVarLong(DataOutputStream out, long value) throws IOException {
        if (value < 0) throw new IOException("Negative Replay frame delta.");
        while ((value & ~0x7fL) != 0) {
            out.writeByte((int) ((value & 0x7f) | 0x80));
            value >>>= 7;
        }
        out.writeByte((int) value);
    }

    private static long readVarLong(DataInputStream in) throws IOException {
        long result = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int value = in.readUnsignedByte();
            if (shift == 63 && (value & 0xfe) != 0) {
                throw new IOException("Replay frame delta is invalid.");
            }
            result |= (long) (value & 0x7f) << shift;
            if ((value & 0x80) == 0) return result;
        }
        throw new IOException("Replay frame delta is too long.");
    }

    private static byte[] readBounded(InputStream input, int maximum) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[32 * 1024];
        int count;
        int total = 0;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > maximum) throw new IOException("Replay file exceeds the 48 MB import limit.");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static byte[] sha256(byte[] data) {
        return newDigest().digest(data);
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("SHA-256 is required on Android.", exception);
        }
    }

    private static String toHex(byte[] value) {
        StringBuilder result = new StringBuilder(value.length * 2);
        for (byte b : value) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        return result.toString();
    }
}
