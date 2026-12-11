package com.geolith.app.emu;

import com.geolith.app.combo.ComboSequence;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class NeoGeoInputMapperTest {
    @Test
    public void mapsLogicalNeoGeoButtonsToGeolithLibretroBindings() {
        int logical = ComboSequence.UP | ComboSequence.LEFT
                | ComboSequence.A | ComboSequence.C
                | ComboSequence.START | ComboSequence.COIN;
        int expected = (1 << 4) | (1 << 6) | (1 << 0)
                | (1 << 1) | (1 << 3) | (1 << 2);
        assertEquals(expected, NeoGeoInputMapper.toLibretroMask(logical));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsUnknownLogicalBits() {
        NeoGeoInputMapper.toLibretroMask(1 << 15);
    }
}
