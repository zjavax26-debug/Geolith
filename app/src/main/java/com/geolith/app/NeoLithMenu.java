package com.geolith.app;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * Menu tree of the NeoLith OPTIONS window, laid out the way the NeoRAGEx PC
 * menu works: a main list of entries, sub-menus that show their own title and
 * end with "BACK TO MAIN", and "&lt; ON &gt;" style values that change when
 * pressed.
 *
 * <p>This class only holds the structure and the navigation. The Activity
 * decides what each entry id does, so no existing Geolith behaviour is copied
 * or changed. No Android dependencies.
 */
public final class NeoLithMenu {
    public static final String PAGE_MAIN = "main";
    public static final String PAGE_CONTROLS = "controls";
    public static final String PAGE_AUDIO = "audio";
    public static final String PAGE_MISC = "misc";

    // Entry ids that open a sub-menu.
    public static final String OPEN_CONTROLS = "open:controls";
    public static final String OPEN_AUDIO = "open:audio";
    public static final String OPEN_MISC = "open:misc";
    public static final String BACK = "back";

    // Entry ids that run something.
    public static final String DIRECTORIES = "directories";
    public static final String MACHINE = "machine";
    public static final String REPLAY = "replay";
    public static final String TOUCH_CONTROLS = "touch-controls";
    public static final String REWIND = "rewind";
    public static final String TAS = "tas";
    public static final String SOUNDS = "sounds";
    public static final String SOUND_VOLUME = "sound-volume";
    public static final String THEME_FILES = "theme-files";
    public static final String CHANGE_THEME = "change-theme";
    public static final String INTRO_TIMING = "intro-timing";

    /** Values shown in "&lt; ... &gt;" entries. */
    public static final class State {
        public boolean rewind = true;
        public boolean tas = true;
        public boolean sounds = true;
        public int volumePercent = 100;
    }

    public static final class Entry {
        public final String id;
        public final String label;
        public final boolean enabled;

        Entry(String id, String label, boolean enabled) {
            this.id = id;
            this.label = label;
            this.enabled = enabled;
        }
    }

    public static final class Page {
        public final String id;
        /** Title line shown at the top, or null for the main list. */
        public final String title;
        public final List<Entry> entries;

        Page(String id, String title, List<Entry> entries) {
            this.id = id;
            this.title = title;
            this.entries = Collections.unmodifiableList(entries);
        }
    }

    private final Deque<String> stack = new ArrayDeque<>();

    public NeoLithMenu() {
        stack.push(PAGE_MAIN);
    }

    public String currentPageId() {
        return stack.peek();
    }

    public int depth() {
        return stack.size();
    }

    public void reset() {
        stack.clear();
        stack.push(PAGE_MAIN);
    }

    /** Opens the sub-menu named by an {@code open:*} entry id. Returns false for other ids. */
    public boolean open(String entryId) {
        String page;
        if (OPEN_CONTROLS.equals(entryId)) page = PAGE_CONTROLS;
        else if (OPEN_AUDIO.equals(entryId)) page = PAGE_AUDIO;
        else if (OPEN_MISC.equals(entryId)) page = PAGE_MISC;
        else return false;
        stack.push(page);
        return true;
    }

    /** Goes back one level. Returns false if already on the main list. */
    public boolean back() {
        if (stack.size() <= 1) return false;
        stack.pop();
        return true;
    }

    /** Next value of the volume entry: 100 -> 25 -> 50 -> 75 -> 100. */
    public static int nextVolume(int percent) {
        if (percent >= 100) return 25;
        if (percent >= 75) return 100;
        if (percent >= 50) return 75;
        return 50;
    }

    public static String onOff(boolean value) {
        return value ? "< ON >" : "< OFF >";
    }

    public Page page(State state) {
        return build(currentPageId(), state);
    }

    public static Page build(String pageId, State state) {
        List<Entry> entries = new ArrayList<>();
        if (PAGE_CONTROLS.equals(pageId)) {
            entries.add(new Entry(TOUCH_CONTROLS, "PLAYER CONTROLS", true));
            entries.add(new Entry(REWIND, "REWIND " + onOff(state.rewind), true));
            entries.add(new Entry(TAS, "TAS BUTTONS " + onOff(state.tas), true));
            entries.add(new Entry(BACK, "BACK TO MAIN", true));
            return new Page(pageId, "CONTROLS", entries);
        }
        if (PAGE_AUDIO.equals(pageId)) {
            entries.add(new Entry(SOUNDS, "SOUNDS " + onOff(state.sounds), true));
            entries.add(new Entry(SOUND_VOLUME,
                    "VOLUME < " + state.volumePercent + "% >", state.sounds));
            entries.add(new Entry(BACK, "BACK TO MAIN", true));
            return new Page(pageId, "AUDIO OPTIONS", entries);
        }
        if (PAGE_MISC.equals(pageId)) {
            entries.add(new Entry(THEME_FILES, "THEME FILES", true));
            entries.add(new Entry(CHANGE_THEME, "CHANGE THEME", true));
            entries.add(new Entry(INTRO_TIMING, "STARTUP ANIMATION", true));
            entries.add(new Entry(BACK, "BACK TO MAIN", true));
            return new Page(pageId, "MISC OPTIONS", entries);
        }
        entries.add(new Entry(OPEN_CONTROLS, "CONTROLS", true));
        entries.add(new Entry(DIRECTORIES, "DIRECTORIES", true));
        entries.add(new Entry(OPEN_AUDIO, "AUDIO OPTIONS", true));
        entries.add(new Entry(MACHINE, "MACHINE SETTINGS", true));
        entries.add(new Entry(REPLAY, "REPLAY & TAS", true));
        entries.add(new Entry(OPEN_MISC, "MISC OPTIONS", true));
        return new Page(PAGE_MAIN, null, entries);
    }
}
