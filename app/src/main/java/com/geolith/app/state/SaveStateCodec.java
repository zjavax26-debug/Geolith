package com.geolith.app.state;

import com.geolith.app.replay.ReplayRecording;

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

/** Versioned save-state container with game, BIOS and core identity checks. */
public final class SaveStateCodec {
    private static final byte[] MAGIC = new byte[] {
            'G', 'E', 'O', 'S', 'T', 'A', 'T', '1'
    };
    private static final int DIGEST_BYTES = 32;
    public static final int MAX_FILE_BYTES = 20 * 1024 * 1024;

    private SaveStateCodec() { }

    public static byte[] encode(SaveStateFile state) throws IOException {
        if (state == null) throw new IllegalArgumentException("Save state is required.");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            ReplayRecording.Metadata metadata = state.getMetadata();
            out.write(MAGIC);
            out.writeInt(1);
            out.writeLong(state.getCapturedAtMillis());
            out.writeUTF(metadata.getGameId());
            out.writeUTF(metadata.getRomFileName());
            out.writeUTF(metadata.getRomSha256());
            out.writeUTF(metadata.getBiosSha256());
            out.writeUTF(metadata.getCoreVersion());
            out.writeUTF(metadata.getSystemType());
            out.writeUTF(metadata.getRegion());
            out.writeDouble(metadata.getFrameRateHz());

            byte[] compressed = compress(state.getPayload());
            if (compressed.length == 0 || compressed.length > SaveStateFile.MAX_STATE_BYTES) {
                throw new IOException("Compressed save-state data exceeds the supported limit.");
            }
            out.writeInt(compressed.length);
            out.write(compressed);
            out.flush();
        }
        byte[] body = bytes.toByteArray();
        if (body.length + DIGEST_BYTES > MAX_FILE_BYTES) {
            throw new IOException("Save-state file exceeds the 20 MB limit.");
        }
        byte[] digest = sha256(body);
        ByteArrayOutputStream result = new ByteArrayOutputStream(body.length + DIGEST_BYTES);
        result.write(body);
        result.write(digest);
        return result.toByteArray();
    }

    public static void write(SaveStateFile state, OutputStream output) throws IOException {
        if (output == null) throw new IllegalArgumentException("Output stream is required.");
        output.write(encode(state));
        output.flush();
    }

    public static void writeAtomic(SaveStateFile state, File destination) throws IOException {
        if (destination == null) throw new IllegalArgumentException("Destination is required.");
        File parent = destination.getParentFile();
        if (parent == null) throw new IOException("Save-state destination has no parent directory.");
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create the save-state directory.");
        }
        File temporary = new File(parent, destination.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            write(state, output);
            output.getFD().sync();
        } catch (Exception exception) {
            temporary.delete();
            if (exception instanceof IOException) throw (IOException) exception;
            throw new IOException("Could not write save-state file.", exception);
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

    public static SaveStateFile read(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("Save-state slot is empty.");
        if (file.length() < MAGIC.length + 4 + DIGEST_BYTES || file.length() > MAX_FILE_BYTES) {
            throw new IOException("Save-state file size is invalid.");
        }
        try (InputStream input = new FileInputStream(file)) {
            return decode(readBounded(input));
        }
    }

    public static SaveStateFile read(InputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("Input stream is required.");
        return decode(readBounded(input));
    }

    public static SaveStateFile decode(byte[] data) throws IOException {
        if (data == null || data.length < MAGIC.length + 4 + DIGEST_BYTES
                || data.length > MAX_FILE_BYTES) {
            throw new IOException("Save-state file size is invalid.");
        }
        int bodyLength = data.length - DIGEST_BYTES;
        byte[] body = Arrays.copyOf(data, bodyLength);
        if (!MessageDigest.isEqual(sha256(body),
                Arrays.copyOfRange(data, bodyLength, data.length))) {
            throw new IOException("Save-state integrity check failed (SHA-256 mismatch).");
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(body))) {
            byte[] magic = new byte[MAGIC.length];
            in.readFully(magic);
            if (!Arrays.equals(MAGIC, magic)) {
                throw new IOException("This is not a Geolith save-state file.");
            }
            int version = in.readInt();
            if (version != 1) throw new IOException("Unsupported save-state format version: " + version);
            long timestamp = in.readLong();
            String gameId = readString(in);
            String romFileName = readString(in);
            String romSha256 = readString(in);
            String biosSha256 = readString(in);
            String coreVersion = readString(in);
            String systemType = readString(in);
            String region = readString(in);
            double fps = in.readDouble();

            int compressedLength = in.readInt();
            if (compressedLength < 1 || compressedLength > SaveStateFile.MAX_STATE_BYTES
                    || compressedLength > in.available()) {
                throw new IOException("Save-state payload length is invalid.");
            }
            byte[] compressed = new byte[compressedLength];
            in.readFully(compressed);
            if (in.available() != 0) throw new IOException("Save-state file has unexpected trailing data.");

            byte[] payload = decompress(compressed, SaveStateFile.MAX_STATE_BYTES);
            try {
                ReplayRecording.Metadata metadata = new ReplayRecording.Metadata(
                        gameId, romFileName, romSha256, biosSha256,
                        coreVersion, systemType, region, fps);
                return new SaveStateFile(metadata, timestamp, payload);
            } catch (IllegalArgumentException exception) {
                throw new IOException("Save-state metadata is invalid: " + exception.getMessage(), exception);
            }
        } catch (EOFException exception) {
            throw new IOException("Save-state file is truncated.", exception);
        }
    }

    private static String readString(DataInputStream in) throws IOException {
        String value = in.readUTF();
        if (value.length() > 256) throw new IOException("Save-state metadata field is too long.");
        return value;
    }

    private static byte[] compress(byte[] payload) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(payload);
        }
        return output.toByteArray();
    }

    private static byte[] decompress(byte[] compressed, int maximum) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            int total = 0;
            while ((count = gzip.read(buffer)) != -1) {
                total += count;
                if (total > maximum) throw new IOException("Uncompressed save state is too large.");
                output.write(buffer, 0, count);
            }
            if (total == 0) throw new IOException("Save-state payload is empty.");
            return output.toByteArray();
        }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[32 * 1024];
        int count;
        int total = 0;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_FILE_BYTES) throw new IOException("Save-state file exceeds the 20 MB limit.");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("SHA-256 is required on Android.", exception);
        }
    }
}
