package com.geolith.app.combo;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.assertEquals;

public final class ComboPlaybackCursorTest {
    @Test
    public void replaysStateSnapshotsAndReleasesAtEnd() {
        ComboSequence sequence = new ComboSequence(
                "test", "kof2002", 1, 60.0, 7,
                Arrays.asList(
                        new ComboSequence.Event(0, ComboSequence.DOWN),
                        new ComboSequence.Event(3, ComboSequence.DOWN | ComboSequence.A),
                        new ComboSequence.Event(5, 0)));
        ComboPlaybackCursor cursor = new ComboPlaybackCursor(sequence);

        assertEquals(ComboSequence.DOWN, cursor.buttonsAtFrame(0));
        assertEquals(ComboSequence.DOWN, cursor.buttonsAtFrame(2));
        assertEquals(ComboSequence.DOWN | ComboSequence.A, cursor.buttonsAtFrame(3));
        assertEquals(ComboSequence.DOWN | ComboSequence.A, cursor.buttonsAtFrame(4));
        assertEquals(0, cursor.buttonsAtFrame(5));
        assertEquals(0, cursor.buttonsAtFrame(7));
        assertEquals(ComboSequence.DOWN, cursor.buttonsAtFrame(0));
    }
}
