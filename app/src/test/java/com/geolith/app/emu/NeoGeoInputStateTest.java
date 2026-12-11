package com.geolith.app.emu;

import com.geolith.app.combo.ComboSequence;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class NeoGeoInputStateTest {
    @Test
    public void playerOneAndPlayerTwoHaveIndependentSnapshots() {
        NeoGeoInputState state = new NeoGeoInputState();
        state.setButtons(1, NeoGeoInputState.Source.TOUCH,
                ComboSequence.LEFT | ComboSequence.A);
        state.setButtons(2, NeoGeoInputState.Source.TOUCH,
                ComboSequence.RIGHT | ComboSequence.D);

        assertEquals(ComboSequence.LEFT | ComboSequence.A, state.getButtons(1));
        assertEquals(ComboSequence.RIGHT | ComboSequence.D, state.getButtons(2));
        state.release(1, NeoGeoInputState.Source.TOUCH);
        assertEquals(0, state.getButtons(1));
        assertEquals(ComboSequence.RIGHT | ComboSequence.D, state.getButtons(2));
    }

    @Test
    public void releasingOneSourceDoesNotReleaseAnother() {
        NeoGeoInputState state = new NeoGeoInputState();
        state.setButtons(1, NeoGeoInputState.Source.TOUCH, ComboSequence.A);
        state.setButtons(1, NeoGeoInputState.Source.MACRO, ComboSequence.B);
        assertEquals(ComboSequence.A | ComboSequence.B, state.getButtons(1));
        state.release(1, NeoGeoInputState.Source.MACRO);
        assertEquals(ComboSequence.A, state.getButtons(1));
        state.releaseSource(NeoGeoInputState.Source.TOUCH);
        assertEquals(0, state.getButtons(1));
    }
}
