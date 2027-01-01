package com.geolith.app.touch;

import com.geolith.app.combo.ComboSequence;

import java.util.EnumMap;
import java.util.Map;

/**
 * Which physical gamepad key does what. Key codes are Android's
 * {@code KeyEvent.KEYCODE_*} values, written as numbers so this class has no
 * Android dependencies.
 */
public final class HardwareMap {
    public static final int NONE = 0;

    public enum Group { CONTROLS, MACROS, ADVANCED }

    public enum Action {
        UP("up", "Arriba", Group.CONTROLS, ComboSequence.UP, 19),
        DOWN("down", "Abajo", Group.CONTROLS, ComboSequence.DOWN, 20),
        LEFT("left", "Izquierda", Group.CONTROLS, ComboSequence.LEFT, 21),
        RIGHT("right", "Derecha", Group.CONTROLS, ComboSequence.RIGHT, 22),
        A("a", "A", Group.CONTROLS, ComboSequence.A, 99),
        B("b", "B", Group.CONTROLS, ComboSequence.B, 96),
        C("c", "C", Group.CONTROLS, ComboSequence.C, 100),
        D("d", "D", Group.CONTROLS, ComboSequence.D, 97),
        START("start", "Start", Group.CONTROLS, ComboSequence.START, 108),
        COIN("coin", "Coin / Select", Group.CONTROLS, ComboSequence.COIN, 109),
        AB("ab", "A+B", Group.MACROS, ComboSequence.A | ComboSequence.B, NONE),
        AC("ac", "A+C", Group.MACROS, ComboSequence.A | ComboSequence.C, NONE),
        AD("ad", "A+D", Group.MACROS, ComboSequence.A | ComboSequence.D, NONE),
        BC("bc", "B+C", Group.MACROS, ComboSequence.B | ComboSequence.C, NONE),
        BD("bd", "B+D", Group.MACROS, ComboSequence.B | ComboSequence.D, NONE),
        CD("cd", "C+D", Group.MACROS, ComboSequence.C | ComboSequence.D, NONE),
        ABC("abc", "A+B+C", Group.MACROS,
                ComboSequence.A | ComboSequence.B | ComboSequence.C, NONE),
        ABD("abd", "A+B+D", Group.MACROS,
                ComboSequence.A | ComboSequence.B | ComboSequence.D, NONE),
        BCD("bcd", "B+C+D", Group.MACROS,
                ComboSequence.B | ComboSequence.C | ComboSequence.D, NONE),
        ABCD("abcd", "A+B+C+D", Group.MACROS,
                ComboSequence.A | ComboSequence.B | ComboSequence.C | ComboSequence.D, NONE),
        SWAP("swap", "Cambiar J1 / J2", Group.ADVANCED, 0, NONE),
        SAVE("save", "Save", Group.ADVANCED, 0, NONE),
        LOAD("load", "Load", Group.ADVANCED, 0, NONE),
        REWIND("rewind", "Rewind (mantener)", Group.ADVANCED, 0, NONE),
        RECORD("record", "Grabar Replay", Group.ADVANCED, 0, NONE),
        MENU("menu", "Menu", Group.ADVANCED, 0, 82),
        EXIT("exit", "Salir", Group.ADVANCED, 0, 110);

        public final String id;
        public final String label;
        public final Group group;
        /** Neo Geo bits held while the key is down; 0 for commands. */
        public final int mask;
        public final int defaultKey;

        Action(String id, String label, Group group, int mask, int defaultKey) {
            this.id = id;
            this.label = label;
            this.group = group;
            this.mask = mask;
            this.defaultKey = defaultKey;
        }
    }

    private final Map<Action, Integer> keys = new EnumMap<>(Action.class);

    public HardwareMap() {
        reset();
    }

    public void reset() {
        for (Action action : Action.values()) keys.put(action, action.defaultKey);
    }

    public int key(Action action) {
        return keys.get(action);
    }

    /** A key does one thing only: assigning it frees it from any other action. */
    public void assign(Action action, int keyCode) {
        if (keyCode != NONE) {
            for (Action other : Action.values()) {
                if (keys.get(other) == keyCode) keys.put(other, NONE);
            }
        }
        keys.put(action, keyCode);
    }

    public Action actionFor(int keyCode) {
        if (keyCode == NONE) return null;
        for (Action action : Action.values()) {
            if (keys.get(action) == keyCode) return action;
        }
        return null;
    }

    public String serialize() {
        StringBuilder out = new StringBuilder();
        for (Action action : Action.values()) {
            out.append(action.id).append('=').append(keys.get(action).intValue()).append(';');
        }
        return out.toString();
    }

    /** Restores a saved map; anything missing or damaged keeps its default. */
    public void load(String text) {
        reset();
        if (text == null) return;
        for (String item : text.split(";")) {
            String[] parts = item.split("=");
            if (parts.length != 2) continue;
            for (Action action : Action.values()) {
                if (!action.id.equals(parts[0])) continue;
                try {
                    int code = Integer.parseInt(parts[1]);
                    if (code >= 0) assign(action, code);
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }
}
