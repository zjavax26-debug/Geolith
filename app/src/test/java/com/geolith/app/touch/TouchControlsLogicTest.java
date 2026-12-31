package com.geolith.app.touch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.geolith.app.combo.ComboSequence;

import org.junit.Test;

import java.util.Arrays;

public class TouchControlsLogicTest {
    @Test
    public void stickReportsEightDirectionsOutsideTheDeadZone() {
        assertEquals(0, TouchMath.stickMask(5, 0, 100));
        assertEquals(ComboSequence.RIGHT, TouchMath.stickMask(80, 0, 100));
        assertEquals(ComboSequence.UP, TouchMath.stickMask(0, -80, 100));
        assertEquals(ComboSequence.LEFT, TouchMath.stickMask(-80, 0, 100));
        assertEquals(ComboSequence.DOWN, TouchMath.stickMask(0, 80, 100));
        assertEquals(ComboSequence.DOWN | ComboSequence.RIGHT,
                TouchMath.stickMask(60, 60, 100));
        assertEquals(ComboSequence.UP | ComboSequence.LEFT,
                TouchMath.stickMask(-60, -60, 100));
    }

    @Test
    public void stickStylesGrowTheRingThenBecomeADpad() {
        float previous = 0f;
        for (int style = 1; style <= TouchMath.STICK_LEVELS; style++) {
            assertTrue(TouchMath.stickRadius(style) > previous);
            previous = TouchMath.stickRadius(style);
        }
        assertEquals("Stick 1", TouchMath.stickStyleName(1));
        assertEquals("DPAD", TouchMath.stickStyleName(TouchMath.STICK_DPAD));
        assertEquals(TouchMath.STICK_DPAD, TouchMath.nextStickStyle(TouchMath.STICK_LEVELS));
        assertEquals(1, TouchMath.nextStickStyle(TouchMath.STICK_DPAD));
    }

    @Test
    public void overclockCyclesThroughItsLevels() {
        int level = 100;
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            names.append(TouchSettings.overclockName(level)).append(' ');
            level = TouchSettings.nextOverclock(level);
        }
        assertEquals("Apagado 125% 150% 175% 200% Apagado ", names.toString());
    }

    @Test
    public void eightWayStickRestsOnlyOnEightPoints() {
        float[] centre = TouchMath.stickDirection(0);
        assertEquals(0f, centre[0], 0f);
        assertEquals(0f, centre[1], 0f);
        float[] up = TouchMath.stickDirection(ComboSequence.UP);
        assertEquals(0f, up[0], 0f);
        assertEquals(-1f, up[1], 0f);
        float[] downLeft = TouchMath.stickDirection(ComboSequence.DOWN | ComboSequence.LEFT);
        assertEquals(-0.7071f, downLeft[0], 0.001f);
        assertEquals(0.7071f, downLeft[1], 0.001f);
    }

    @Test
    public void gridSnapping() {
        assertEquals(60f, TouchMath.snap(52f, 30), 0f);
        assertEquals(52f, TouchMath.snap(52f, 0), 0f);
    }

    @Test
    public void layoutSurvivesSavingAndLoading() {
        ControlLayout layout = new ControlLayout();
        ControlLayout.Placement a = layout.get(ControlLayout.A);
        a.x = 0.25f;
        a.y = 0.5f;
        a.scale = 1.5f;
        a.alpha = 0.4f;
        a.custom = true;
        ControlLayout copy = new ControlLayout();
        copy.load(layout.serialize());
        assertEquals(layout.serialize(), copy.serialize());
        assertEquals(1.5f, copy.get(ControlLayout.A).scale, 0.001f);
        assertEquals(0.25f, copy.get(ControlLayout.A).x, 0.001f);
    }

    @Test
    public void damagedLayoutFallsBackToDefaults() {
        ControlLayout defaults = new ControlLayout();
        ControlLayout layout = new ControlLayout();
        layout.load("nonsense;a:x:y:z:w;unknown:1:1:1:1;b:NaN:0:1:1;");
        assertEquals("", layout.serialize());
        assertEquals(defaults.get(ControlLayout.B).x, layout.get(ControlLayout.B).x, 0f);
        layout.load("a:9:-3:50:0;");
        ControlLayout.Placement a = layout.get(ControlLayout.A);
        assertEquals(1f, a.x, 0f);
        assertEquals(0f, a.y, 0f);
        assertEquals(ControlLayout.MAX_SCALE, a.scale, 0f);
        assertEquals(ControlLayout.MIN_ALPHA, a.alpha, 0f);
    }

    @Test
    public void defaultControlsStayOnScreenWithoutOverlapping() {
        ControlLayout layout = new ControlLayout();
        for (ControlLayout.Spec first : ControlLayout.specs()) {
            ControlLayout.Placement p = layout.get(first.id);
            float x = p.x * ControlLayout.DESIGN_WIDTH;
            float y = p.y * ControlLayout.DESIGN_HEIGHT;
            assertTrue(first.id, x - first.width / 2 >= 0 && y - first.height / 2 >= 0);
            assertTrue(first.id, x + first.width / 2 <= ControlLayout.DESIGN_WIDTH
                    && y + first.height / 2 <= ControlLayout.DESIGN_HEIGHT + 1);
            for (ControlLayout.Spec second : ControlLayout.specs()) {
                if (first == second) continue;
                ControlLayout.Placement q = layout.get(second.id);
                float dx = Math.abs(x - q.x * ControlLayout.DESIGN_WIDTH);
                float dy = Math.abs(y - q.y * ControlLayout.DESIGN_HEIGHT);
                boolean round = first.width == first.height && second.width == second.height;
                boolean overlap = round
                        ? Math.hypot(dx, dy) < (first.width + second.width) / 2
                        : dx < (first.width + second.width) / 2
                                && dy < (first.height + second.height) / 2;
                assertTrue(first.id + " overlaps " + second.id, !overlap);
            }
        }
    }

    @Test
    public void defaultsMatchTheReferenceScreen() {
        ControlLayout layout = new ControlLayout();
        assertPosition(layout, ControlLayout.START, 77, 92);
        assertPosition(layout, ControlLayout.COIN, 234, 92);
        assertPosition(layout, ControlLayout.EXTRA, 1378, 92);
        assertPosition(layout, ControlLayout.MENU, 1535, 92);
        assertPosition(layout, ControlLayout.STICK, 201, 482);
        assertPosition(layout, ControlLayout.A, 1290, 480);
        assertPosition(layout, ControlLayout.B, 1402, 592);
        assertPosition(layout, ControlLayout.C, 1402, 368);
        assertPosition(layout, ControlLayout.D, 1515, 480);
        assertNull(ControlLayout.spec("select"));
    }

    @Test
    public void macrosTakePlacesInTheOrderTheyAreAdded() {
        ControlLayout layout = new ControlLayout();
        layout.setMacroOrder(Arrays.asList(ControlLayout.ABCD, ControlLayout.AB));
        assertPosition(layout, ControlLayout.ABCD, 1495, 235);
        assertPosition(layout, ControlLayout.AB, 1335, 235);
        // Loading a saved layout keeps the order.
        layout.load(null);
        assertPosition(layout, ControlLayout.ABCD, 1495, 235);
    }

    @Test
    public void aMovedMacroKeepsItsPlaceAndNewOnesAvoidIt() {
        ControlLayout layout = new ControlLayout();
        layout.load("cd:" + 1495f / 1612f + ":" + 235f / 720f + ":1:1;");
        layout.setMacroOrder(Arrays.asList(ControlLayout.AB, ControlLayout.CD));
        assertPosition(layout, ControlLayout.CD, 1495, 235);
        assertPosition(layout, ControlLayout.AB, 1335, 235);
    }

    @Test
    public void defaultControllerKeys() {
        HardwareMap map = new HardwareMap();
        assertEquals(HardwareMap.Action.A, map.actionFor(99));
        assertEquals(HardwareMap.Action.B, map.actionFor(96));
        assertEquals(HardwareMap.Action.C, map.actionFor(100));
        assertEquals(HardwareMap.Action.D, map.actionFor(97));
        assertEquals(HardwareMap.Action.COIN, map.actionFor(109));
        assertEquals(HardwareMap.Action.MENU, map.actionFor(82));
        assertNull(map.actionFor(HardwareMap.NONE));
    }

    @Test
    public void aControllerKeyDoesOneThingAndSurvivesSaving() {
        HardwareMap map = new HardwareMap();
        map.assign(HardwareMap.Action.AB, 99);
        assertEquals(HardwareMap.NONE, map.key(HardwareMap.Action.A));
        assertEquals(ComboSequence.A | ComboSequence.B, map.actionFor(99).mask);
        HardwareMap copy = new HardwareMap();
        copy.load(map.serialize());
        assertEquals(map.serialize(), copy.serialize());
        copy.load("a=oops;b=-4;nothing;");
        assertEquals(new HardwareMap().serialize(), copy.serialize());
    }

    private static void assertPosition(ControlLayout layout, String id, float x, float y) {
        ControlLayout.Placement p = layout.get(id);
        assertEquals(id, x, p.x * ControlLayout.DESIGN_WIDTH, 0.6f);
        assertEquals(id, y, p.y * ControlLayout.DESIGN_HEIGHT, 0.6f);
    }
}
