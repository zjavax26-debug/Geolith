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

/** App-private library of .rpl Replay files. */
public final class ReplayStore {
    public static final String EXTENSION = ".rpl";
    /** Extension used by earlier versions; those files are renamed when listed. */
    private static final String OLD_EXTENSION = ".ngreplay";
    private static final String AUTO_MARK = "_auto_";
    /** Automatic recordings beyond this many are removed, oldest first. */
    public static final int MAX_AUTOMATIC = 20;

    private final File directory;

    public ReplayStore(Context context) throws IOException {
        this(new File(context.getFilesDir(), "replays"));
    }

    public ReplayStore(File directory) throws IOException {
        if (directory == null) throw new IllegalArgumentException("Directory is required.");
        this.directory = directory;
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create the Replay library.");
        }
    }

    public synchronized File save(ReplayRecording recording, boolean automatic)
            throws IOException {
        String base = recording.getIdentity().getGameId() + (automatic ? AUTO_MARK : "_")
                + new SimpleDateFormat("yyMMdd_HHmmss", Locale.US).format(new Date());
        File target = new File(directory, base + EXTENSION);
        int suffix = 1;
        while (target.exists()) {
            target = new File(directory, base + "_" + suffix++ + EXTENSION);
        }
        ReplayCodec.writeAtomic(recording, target);
        if (automatic) pruneAutomatic();
        return target;
    }

    public static boolean isAutomatic(File file) {
        return file.getName().contains(AUTO_MARK);
    }

    /** Newest first. */
    public synchronized List<File> list() {
        renameOldFiles();
        File[] files = directory.listFiles((dir, name) ->
                name.toLowerCase(Locale.ROOT).endsWith(EXTENSION));
        if (files == null) return new ArrayList<>();
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed()
                .thenComparing(File::getName, Comparator.reverseOrder()));
        return new ArrayList<>(Arrays.asList(files));
    }

    public synchronized void delete(File file) throws IOException {
        if (file == null || !file.isFile()
                || !file.getCanonicalFile().getParentFile().equals(directory.getCanonicalFile())) {
            throw new IOException("Replay file is outside the local Replay library.");
        }
        if (!file.delete()) throw new IOException("Could not delete Replay file.");
    }

    private void pruneAutomatic() {
        int kept = 0;
        for (File file : list()) {
            if (isAutomatic(file) && ++kept > MAX_AUTOMATIC) file.delete();
        }
    }

    private void renameOldFiles() {
        File[] old = directory.listFiles((dir, name) ->
                name.toLowerCase(Locale.ROOT).endsWith(OLD_EXTENSION));
        if (old == null) return;
        for (File file : old) {
            String name = file.getName();
            String base = name.substring(0, name.length() - OLD_EXTENSION.length());
            File target = new File(directory, base + EXTENSION);
            long written = file.lastModified();
            if (!target.exists() && file.renameTo(target)) target.setLastModified(written);
        }
    }
}
