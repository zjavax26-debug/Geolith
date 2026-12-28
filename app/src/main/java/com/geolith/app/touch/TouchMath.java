package com.geolith.app.touch;

import com.geolith.app.combo.ComboSequence;

/** Geometry behind the stick and buttons. No Android dependencies. */
public final class TouchMath {
    private static final float[] DEAD_ZONES = {0.45f, 0.36f, 0.28f, 0.22f, 0.15f};
    private static final float[] MULTITOUCH_REACH = {1.0f, 1.5f, 1.7f, 1.95f};

    private TouchMath() { }

    /** Dead zone, as a fraction of the stick radius, for sensitivity 1 (low) to 5 (high). */
    public static float deadZone(int sensitivity) {
        int index = Math.max(1, Math.min(DEAD_ZONES.length, sensitivity)) - 1;
        return DEAD_ZONES[index];
    }

    /** Eight-way direction mask for a finger offset from the stick centre (screen axes). */
    public static int stickMask(float dx, float dy, float radius, int sensitivity) {
        if (radius <= 0 || Math.hypot(dx, dy) < radius * deadZone(sensitivity)) return 0;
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
