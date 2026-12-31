package com.geolith.app.touch;

import com.geolith.app.combo.ComboSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Position, size and opacity of every on-screen control.
 *
 * Centres are stored as fractions of the screen so a saved layout survives a
 * different resolution. Sizes are expressed in "design units" of a 1612 x 720
 * screen. No Android dependencies.
 */
public final class ControlLayout {
    public static final float DESIGN_WIDTH = 1612f;
    public static final float DESIGN_HEIGHT = 720f;
    public static final float MIN_SCALE = 0.5f;
    public static final float MAX_SCALE = 2.0f;
    public static final float MIN_ALPHA = 0.1f;

    public enum Kind {
        /** Joystick or D-pad. */
        STICK,
        /** Round arcade button; holds its mask while touched. */
        BUTTON,
        /** Rectangular button that holds its mask while touched (START, COIN). */
        KEY,
        /** Rectangular button that runs an action when released. */
        ACTION
    }

    public static final String STICK = "stick";
    public static final String A = "a";
    public static final String B = "b";
    public static final String C = "c";
    public static final String D = "d";
    public static final String AB = "ab";
    public static final String AC = "ac";
    public static final String AD = "ad";
    public static final String BC = "bc";
    public static final String BD = "bd";
    public static final String CD = "cd";
    public static final String ABC = "abc";
    public static final String ABD = "abd";
    public static final String BCD = "bcd";
    public static final String ABCD = "abcd";
    public static final String START = "start";
    public static final String COIN = "coin";
    public static final String EXTRA = "extra";
    public static final String EXTRA2 = "extra2";
    public static final String MENU = "menu";
    public static final String REWIND = "rewind";
    public static final String CONTINUE = "continue";
    public static final String TAS_REC = "tas_rec";
    public static final String TAS_STOP = "tas_stop";
    public static final String TAS_PLAY = "tas_play";
    public static final String TAS_PAUSE = "tas_pause";
    public static final String TAS_STEP = "tas_step";
    public static final String TAS_EDIT = "tas_edit";
    public static final String TAS_EVENTS = "tas_events";
    public static final String TAS_BRANCH_P1 = "tas_p1";
    public static final String TAS_BRANCH_P2 = "tas_p2";

    /** Button combinations; shown only after being added in Software Macro. */
    public static final String[] MACRO_IDS = {AB, AC, AD, BC, BD, CD, ABC, ABD, BCD, ABCD};
    public static final String[] TAS_IDS = {TAS_REC, TAS_STOP, TAS_PLAY, TAS_PAUSE, TAS_STEP,
            TAS_EDIT, TAS_EVENTS, TAS_BRANCH_P1, TAS_BRANCH_P2};

    /** Fixed description of a control. */
    public static final class Spec {
        public final String id;
        public final String label;
        public final Kind kind;
        public final int mask;
        /** Size in design units at scale 1. */
        public final float width;
        public final float height;
        final float defaultX;
        final float defaultY;

        Spec(String id, String label, Kind kind, int mask,
             float width, float height, float x, float y) {
            this.id = id;
            this.label = label;
            this.kind = kind;
            this.mask = mask;
            this.width = width;
            this.height = height;
            this.defaultX = x / DESIGN_WIDTH;
            this.defaultY = y / DESIGN_HEIGHT;
        }
    }

    /** Editable placement of a control. */
    public static final class Placement {
        public float x;
        public float y;
        public float scale = 1f;
        public float alpha = 1f;
        /** Set once the user edits the control; only these are saved. */
        public boolean custom;
    }

    /**
     * Places given to macro buttons, in the order they are added: leftwards
     * above C, then further rows towards the middle of the screen.
     */
    private static final float[][] MACRO_SLOTS = {
            {1495, 235}, {1335, 235}, {1175, 235}, {1015, 235}, {1140, 368},
            {980, 368}, {1140, 520}, {980, 520}, {820, 368}, {820, 520}};

    private static final Map<String, Spec> SPECS = new LinkedHashMap<>();

    static {
        add(STICK, "", Kind.STICK, 0, 242, 242, 201, 482);
        round(A, "A", ComboSequence.A, 1290, 480);
        round(B, "B", ComboSequence.B, 1402, 592);
        round(C, "C", ComboSequence.C, 1402, 368);
        round(D, "D", ComboSequence.D, 1515, 480);
        macro(AB, ComboSequence.A | ComboSequence.B, 0);
        macro(AC, ComboSequence.A | ComboSequence.C, 1);
        macro(AD, ComboSequence.A | ComboSequence.D, 2);
        macro(BC, ComboSequence.B | ComboSequence.C, 3);
        macro(BD, ComboSequence.B | ComboSequence.D, 4);
        macro(CD, ComboSequence.C | ComboSequence.D, 5);
        macro(ABC, ComboSequence.A | ComboSequence.B | ComboSequence.C, 6);
        macro(ABD, ComboSequence.A | ComboSequence.B | ComboSequence.D, 7);
        macro(BCD, ComboSequence.B | ComboSequence.C | ComboSequence.D, 8);
        macro(ABCD, ComboSequence.A | ComboSequence.B
                | ComboSequence.C | ComboSequence.D, 9);
        add(START, "START", Kind.KEY, ComboSequence.START, 136, 44, 77, 92);
        add(COIN, "COIN", Kind.KEY, ComboSequence.COIN, 136, 44, 234, 92);
        action(EXTRA, "LOAD", 1378, 92);
        action(EXTRA2, "EXTRA 2", 1222, 92);
        action(MENU, "MENU", 1535, 92);
        action(REWIND, "REWIND", 77, 160);
        action(CONTINUE, "CONTINUE", 234, 160);
        action(TAS_REC, "REC", 400, 40);
        action(TAS_STOP, "STOP", 550, 40);
        action(TAS_PLAY, "PLAY LAST", 700, 40);
        action(TAS_PAUSE, "PAUSE", 850, 40);
        action(TAS_STEP, "STEP 1F", 1000, 40);
        action(TAS_EDIT, "EDIT INPUT", 400, 94);
        action(TAS_EVENTS, "EVENTS", 550, 94);
        action(TAS_BRANCH_P1, "BRANCH P1", 700, 94);
        action(TAS_BRANCH_P2, "BRANCH P2", 850, 94);
    }

    private static void add(String id, String label, Kind kind, int mask,
                            float w, float h, float x, float y) {
        SPECS.put(id, new Spec(id, label, kind, mask, w, h, x, y));
    }

    private static void round(String id, String label, int mask, float x, float y) {
        add(id, label, Kind.BUTTON, mask, 110, 110, x, y);
    }

    private static void macro(String id, int mask, int slot) {
        round(id, id.toUpperCase(Locale.ROOT), mask,
                MACRO_SLOTS[slot][0], MACRO_SLOTS[slot][1]);
    }

    private static void action(String id, String label, float x, float y) {
        add(id, label, Kind.ACTION, 0, 136, 44, x, y);
    }

    public static List<Spec> specs() {
        return Collections.unmodifiableList(new ArrayList<>(SPECS.values()));
    }

    public static Spec spec(String id) {
        return SPECS.get(id);
    }

    private final Map<String, Placement> placements = new LinkedHashMap<>();
    private List<String> macroOrder = new ArrayList<>();

    public ControlLayout() {
        reset();
    }

    public Placement get(String id) {
        return placements.get(id);
    }

    public void reset() {
        placements.clear();
        for (Spec spec : SPECS.values()) {
            Placement placement = new Placement();
            placement.x = spec.defaultX;
            placement.y = spec.defaultY;
            placements.put(spec.id, placement);
        }
        arrangeMacros();
    }

    /** The macros on screen, oldest first. */
    public void setMacroOrder(List<String> ids) {
        macroOrder = new ArrayList<>(ids);
        arrangeMacros();
    }

    /** Gives each macro the user has not moved the first free slot. */
    private void arrangeMacros() {
        List<float[]> taken = new ArrayList<>();
        for (String id : macroOrder) {
            Placement p = placements.get(id);
            if (p != null && p.custom) {
                taken.add(new float[]{p.x * DESIGN_WIDTH, p.y * DESIGN_HEIGHT});
            }
        }
        for (String id : macroOrder) {
            Placement p = placements.get(id);
            if (p == null || p.custom) continue;
            for (float[] slot : MACRO_SLOTS) {
                boolean free = true;
                for (float[] other : taken) {
                    if (Math.hypot(slot[0] - other[0], slot[1] - other[1]) < 110) free = false;
                }
                if (!free) continue;
                p.x = slot[0] / DESIGN_WIDTH;
                p.y = slot[1] / DESIGN_HEIGHT;
                taken.add(slot);
                break;
            }
        }
    }

    public String serialize() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Placement> entry : placements.entrySet()) {
            Placement p = entry.getValue();
            if (!p.custom) continue;
            out.append(String.format(Locale.US, "%s:%.5f:%.5f:%.3f:%.3f;",
                    entry.getKey(), p.x, p.y, p.scale, p.alpha));
        }
        return out.toString();
    }

    /** Restores a saved layout. Unknown or damaged entries keep their default. */
    public void load(String text) {
        reset();
        if (text == null) return;
        for (String item : text.split(";")) {
            String[] parts = item.split(":");
            if (parts.length != 5) continue;
            Placement placement = placements.get(parts[0]);
            if (placement == null) continue;
            try {
                float x = Float.parseFloat(parts[1]);
                float y = Float.parseFloat(parts[2]);
                float scale = Float.parseFloat(parts[3]);
                float alpha = Float.parseFloat(parts[4]);
                if (Float.isNaN(x) || Float.isNaN(y)
                        || Float.isNaN(scale) || Float.isNaN(alpha)) continue;
                placement.x = clamp(x, 0f, 1f);
                placement.y = clamp(y, 0f, 1f);
                placement.scale = clamp(scale, MIN_SCALE, MAX_SCALE);
                placement.alpha = clamp(alpha, MIN_ALPHA, 1f);
                placement.custom = true;
            } catch (NumberFormatException ignored) {
            }
        }
        arrangeMacros();
    }

    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
