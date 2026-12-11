package com.geolith.app.replay;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** App-private persistent library for native .ngreplay files. */
public final class ReplayStore {
    private final File directory;

    public ReplayStore(Context context) throws IOException {
        if (context == null) throw new IllegalArgumentException("Context is required.");
        directory = new File(context.getFilesDir(), "replays");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create the Replay library.");
        }
    }

    public synchronized File save(ReplayRecording recording) throws IOException {
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
        String base = recording.getMetadata().getGameId()
                + (recording.isBranch() ? "_branch_" : "_") + timestamp;
        File target = new File(directory, base + ".ngreplay");
        int suffix = 1;
        while (target.exists()) {
            target = new File(directory, base + "_" + suffix++ + ".ngreplay");
        }
        ReplayCodec.writeAtomic(recording, target);
        return target;
    }

    /** Saves an edited Replay as a new library entry without replacing its source. */
    public synchronized File saveEdited(ReplayRecording recording) throws IOException {
        if (recording == null) throw new IllegalArgumentException("Replay is required.");
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
        String base = recording.getMetadata().getGameId() + "_edited_" + timestamp;
        File target = new File(directory, base + ".ngreplay");
        int suffix = 1;
        while (target.exists()) target = new File(directory, base + "_" + suffix++ + ".ngreplay");
        ReplayCodec.writeAtomic(recording, target);
        return target;
    }

    public synchronized List<File> list() {
        File[] files = directory.listFiles((dir, name) ->
                name.toLowerCase(Locale.ROOT).endsWith(".ngreplay"));
        if (files == null) return new ArrayList<>();
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        return new ArrayList<>(Arrays.asList(files));
    }

    public synchronized void delete(File file) throws IOException {
        if (file == null || !file.isFile()
                || !file.getCanonicalFile().getParentFile().equals(directory.getCanonicalFile())) {
            throw new IOException("Replay file is outside the local Replay library.");
        }
        if (!file.delete()) throw new IOException("Could not delete Replay file.");
    }
}
