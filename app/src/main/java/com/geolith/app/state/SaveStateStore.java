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

    private static void checkSlot(int slot) {
        if (slot < 1 || slot > SLOT_COUNT) {
            throw new IllegalArgumentException("Save-state slot must be between 1 and 5.");
        }
    }
}
