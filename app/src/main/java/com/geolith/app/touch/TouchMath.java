package com.geolith.app.touch;

import com.geolith.app.combo.ComboSequence;

/** Geometry behind the stick and buttons. No Android dependencies. */
public final class TouchMath {
    /** Stick styles 1 to 6 are round sticks with a growing ring; 7 is a D-pad. */
    public static final int STICK_LEVELS = 6;
    public static final int STICK_DPAD = 7;
    /** Outer radius of each stick style, in design units. */
    private static final float[] STICK_RADII = {80f, 88f, 97f, 114f, 140f, 158f, 137f};
    /** Dead zone, as a fraction of the outer radius, so bigger rings need longer throws. */
    private static final float DEAD_ZONE = 0.24f;
    private static final float[] MULTITOUCH_REACH = {1.0f, 1.5f, 1.7f, 1.95f};

    private TouchMath() { }

    public static int stickStyle(int value) {
        return Math.max(1, Math.min(STICK_DPAD, value));
    }

    /** The style after this one: Stick 1 to 6, then DPAD, then Stick 1 again. */
    public static int nextStickStyle(int style) {
        return stickStyle(style) % STICK_DPAD + 1;
    }

    public static String stickStyleName(int style) {
        return stickStyle(style) == STICK_DPAD ? "DPAD" : "Stick " + stickStyle(style);
    }

    public static float stickRadius(int style) {
        return STICK_RADII[stickStyle(style) - 1];
    }

    /** Eight-way direction mask for a finger offset from the stick centre (screen axes). */
    public static int stickMask(float dx, float dy, float radius) {
        if (radius <= 0 || Math.hypot(dx, dy) < radius * DEAD_ZONE) return 0;
        double degrees = Math.toDegrees(Math.atan2(-dy, dx));
        int sector = (int) Math.round(degrees / 45.0);
        switch ((sector + 8) % 8) {
            case 0: return ComboSequence.RIGHT;
            case 1: return ComboSequence.UP | ComboSequence.RIGHT;
            case 2: return ComboSequence.UP;
            case 3: return ComboSequence.UP | ComboSequence.LEFT;
            case 4: return ComboSequence.LEFT;
            case 5: return ComboSequence.DOWN | ComboSequence.LEFT;
            case 6: return ComboSequence.DOWN;
            default: return ComboSequence.DOWN | ComboSequence.RIGHT;
        }
    }

    /**
     * Where an eight-way stick rests for a direction mask: a unit vector in
     * screen axes, or zero in the centre.
     */
    public static float[] stickDirection(int mask) {
        float x = (mask & ComboSequence.RIGHT) != 0 ? 1f
                : (mask & ComboSequence.LEFT) != 0 ? -1f : 0f;
        float y = (mask & ComboSequence.DOWN) != 0 ? 1f
                : (mask & ComboSequence.UP) != 0 ? -1f : 0f;
        float length = x != 0f && y != 0f ? (float) Math.sqrt(2.0) : 1f;
        return new float[]{x / length, y / length};
    }

    /**
     * How far from a button's centre, in multiples of its radius, a finger still
     * presses it as an additional button. Level 0 is off.
     */
    public static float multitouchReach(int level) {
        return MULTITOUCH_REACH[Math.max(0, Math.min(MULTITOUCH_REACH.length - 1, level))];
    }

    /** Rounds a coordinate to the editor grid; a grid of zero leaves it unchanged. */
    public static float snap(float value, int grid) {
        return grid <= 0 ? value : Math.round(value / grid) * (float) grid;
    }
}
