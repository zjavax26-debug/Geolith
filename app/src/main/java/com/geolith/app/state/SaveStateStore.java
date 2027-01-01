package com.geolith.app.state;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/**
 * App-private save states: five numbered slots and one automatic state, each
 * kept separately for every game.
 */
public final class SaveStateStore {
    public static final int SLOT_COUNT = 5;
    private final File directory;

    public SaveStateStore(Context context) throws IOException {
        this(new File(context.getFilesDir(), "save-states"));
    }

    public SaveStateStore(File directory) throws IOException {
        if (directory == null) throw new IllegalArgumentException("Directory is required.");
        this.directory = directory;
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create Geolith's save-state directory.");
        }
        adoptSharedSlots();
    }

    public File getSlotFile(String gameId, int slot) {
        checkGameId(gameId);
        if (slot < 1 || slot > SLOT_COUNT) {
            throw new IllegalArgumentException("Save-state slot must be between 1 and 5.");
        }
        return new File(directory, "slot" + slot + "-" + gameId + ".ngstate");
    }

    /** When the slot was written, or 0 when it is empty. */
    public long savedAt(String gameId, int slot) {
        return getSlotFile(gameId, slot).lastModified();
    }

    public void save(int slot, SaveStateFile state) throws IOException {
        SaveStateCodec.writeAtomic(state, getSlotFile(state.getIdentity().getGameId(), slot));
    }

    public SaveStateFile load(String gameId, int slot) throws IOException {
        return SaveStateCodec.read(getSlotFile(gameId, slot));
    }

    /** The automatic state of one game, separate from the numbered slots. */
    public File getAutoFile(String gameId) {
        checkGameId(gameId);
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

    /**
     * Older versions shared "slot-N.ngstate" between all games. Each one moves
     * to the game it was saved from, so nothing is lost.
     */
    private void adoptSharedSlots() {
        for (int slot = 1; slot <= SLOT_COUNT; slot++) {
            File shared = new File(directory, "slot-" + slot + ".ngstate");
            if (!shared.isFile()) continue;
            try {
                String gameId = SaveStateCodec.read(shared).getIdentity().getGameId();
                File own = getSlotFile(gameId, slot);
                long written = shared.lastModified();
                if (!own.exists() && shared.renameTo(own)) own.setLastModified(written);
            } catch (IOException | IllegalArgumentException unreadable) {
                // Left where it is; it could never have been loaded.
            }
        }
    }

    private static void checkGameId(String gameId) {
        if (gameId == null || !gameId.matches("[a-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid game ID.");
        }
    }
}
