package com.geolith.app.state;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/** Five app-private persistent save-state slots. */
public final class SaveStateStore {
    public static final int SLOT_COUNT = 5;
    private final File directory;

    public SaveStateStore(Context context) throws IOException {
        if (context == null) throw new IllegalArgumentException("Context is required.");
        directory = new File(context.getFilesDir(), "save-states");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create Geolith's save-state directory.");
        }
    }

    public File getSlotFile(int slot) {
        checkSlot(slot);
        return new File(directory, "slot-" + slot + ".ngstate");
    }

    public boolean exists(int slot) {
        return getSlotFile(slot).isFile();
    }

    public void save(int slot, SaveStateFile state) throws IOException {
        SaveStateCodec.writeAtomic(state, getSlotFile(slot));
    }

    public SaveStateFile load(int slot) throws IOException {
        return SaveStateCodec.read(getSlotFile(slot));
    }

    /** The automatic state of one game, separate from the numbered slots. */
    public File getAutoFile(String gameId) {
        if (gameId == null || !gameId.matches("[a-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid game ID.");
        }
        return new File(directory, "auto-" + gameId + ".ngstate");
    }

    public void saveAuto(String gameId, SaveStateFile state) throws IOException {
        SaveStateCodec.writeAtomic(state, getAutoFile(gameId));
    }

    /** Returns null when this game has no automatic state yet. */
    public SaveStateFile loadAuto(String gameId) throws IOException {
        File file = getAutoFile(gameId);
        return file.isFile() ? SaveStateCodec.read(file) : null;
    }

    private static void checkSlot(int slot) {
        if (slot < 1 || slot > SLOT_COUNT) {
            throw new IllegalArgumentException("Save-state slot must be between 1 and 5.");
        }
    }
}
