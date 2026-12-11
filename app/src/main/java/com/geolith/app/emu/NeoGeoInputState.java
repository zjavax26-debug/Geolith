package com.geolith.app.emu;

import com.geolith.app.combo.ComboSequence;

/** Combines independent input sources so one source cannot release another's controls. */
public final class NeoGeoInputState {
    public enum Source { TOUCH, PHYSICAL, MACRO }
    private final int[][] masks = new int[2][Source.values().length];

    public synchronized void setButtons(int player, Source source, int buttons) {
        checkPlayer(player);
        if (source == null) throw new IllegalArgumentException("source cannot be null");
        if ((buttons & ~ComboSequence.ALL_BUTTONS) != 0) {
            throw new IllegalArgumentException("Unsupported Neo Geo button bits");
        }
        masks[player - 1][source.ordinal()] = buttons;
    }

    public synchronized void release(int player, Source source) {
        setButtons(player, source, 0);
    }

    public synchronized void releaseSource(Source source) {
        if (source == null) return;
        for (int player = 1; player <= 2; player++) masks[player - 1][source.ordinal()] = 0;
    }

    public synchronized void releaseAll() {
        for (int[] player : masks) java.util.Arrays.fill(player, 0);
    }

    public synchronized int getButtons(int player) {
        checkPlayer(player);
        int result = 0;
        for (int mask : masks[player - 1]) result |= mask;
        return result;
    }

    private static void checkPlayer(int player) {
        if (player != 1 && player != 2) {
            throw new IllegalArgumentException("player must be 1 or 2");
        }
    }
}
