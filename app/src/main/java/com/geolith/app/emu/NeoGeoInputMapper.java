package com.geolith.app.emu;

import com.geolith.app.combo.ComboSequence;

/** Maps device-independent Neo Geo buttons to the libretro IDs used by Geolith. */
public final class NeoGeoInputMapper {
    private static final int RETRO_B = 0;
    private static final int RETRO_Y = 1;
    private static final int RETRO_SELECT = 2;
    private static final int RETRO_START = 3;
    private static final int RETRO_UP = 4;
    private static final int RETRO_DOWN = 5;
    private static final int RETRO_LEFT = 6;
    private static final int RETRO_RIGHT = 7;
    private static final int RETRO_A = 8;
    private static final int RETRO_X = 9;

    private NeoGeoInputMapper() { }

    public static int toLibretroMask(int neoGeoButtons) {
        if ((neoGeoButtons & ~ComboSequence.ALL_BUTTONS) != 0) {
            throw new IllegalArgumentException("Unsupported Neo Geo button bits");
        }
        int result = 0;
        result = map(result, neoGeoButtons, ComboSequence.UP, RETRO_UP);
        result = map(result, neoGeoButtons, ComboSequence.DOWN, RETRO_DOWN);
        result = map(result, neoGeoButtons, ComboSequence.LEFT, RETRO_LEFT);
        result = map(result, neoGeoButtons, ComboSequence.RIGHT, RETRO_RIGHT);
        result = map(result, neoGeoButtons, ComboSequence.A, RETRO_B);
        result = map(result, neoGeoButtons, ComboSequence.B, RETRO_A);
        result = map(result, neoGeoButtons, ComboSequence.C, RETRO_Y);
        result = map(result, neoGeoButtons, ComboSequence.D, RETRO_X);
        result = map(result, neoGeoButtons, ComboSequence.START, RETRO_START);
        if ((neoGeoButtons & (ComboSequence.SELECT | ComboSequence.COIN)) != 0) {
            result |= 1 << RETRO_SELECT;
        }
        return result;
    }

    private static int map(int result, int buttons, int logicalBit, int retroId) {
        return (buttons & logicalBit) != 0 ? result | (1 << retroId) : result;
    }
}
