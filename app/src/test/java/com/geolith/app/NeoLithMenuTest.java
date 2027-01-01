package com.geolith.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NeoLithMenuTest {
    @Test
    public void mainListHasNoTitleAndTheExpectedEntries() {
        NeoLithMenu menu = new NeoLithMenu();
        NeoLithMenu.Page page = menu.page(new NeoLithMenu.State());
        assertEquals(NeoLithMenu.PAGE_MAIN, page.id);
        assertNull(page.title);
        String[] ids = {NeoLithMenu.OPEN_CONTROLS, NeoLithMenu.DIRECTORIES,
                NeoLithMenu.OPEN_AUDIO, NeoLithMenu.MACHINE, NeoLithMenu.OPEN_MISC};
        assertEquals(ids.length, page.entries.size());
        for (int i = 0; i < ids.length; i++) {
            assertEquals(ids[i], page.entries.get(i).id);
            assertTrue(page.entries.get(i).enabled);
        }
        assertEquals("CONTROLS", page.entries.get(0).label);
    }

    @Test
    public void subMenusShowTheirTitleAndEndWithBackToMain() {
        NeoLithMenu menu = new NeoLithMenu();
        NeoLithMenu.State state = new NeoLithMenu.State();
        assertTrue(menu.open(NeoLithMenu.OPEN_CONTROLS));
        NeoLithMenu.Page page = menu.page(state);
        assertEquals("CONTROLS", page.title);
        assertEquals(NeoLithMenu.BACK, page.entries.get(page.entries.size() - 1).id);
        assertEquals("BACK TO MAIN", page.entries.get(page.entries.size() - 1).label);
        assertEquals(2, menu.depth());
        assertTrue(menu.back());
        assertEquals(NeoLithMenu.PAGE_MAIN, menu.currentPageId());
        assertFalse(menu.back());

        for (String open : new String[]{NeoLithMenu.OPEN_AUDIO, NeoLithMenu.OPEN_MISC}) {
            assertTrue(menu.open(open));
            NeoLithMenu.Page sub = menu.page(state);
            assertTrue(sub.title != null && !sub.title.isEmpty());
            assertEquals(NeoLithMenu.BACK, sub.entries.get(sub.entries.size() - 1).id);
            menu.reset();
            assertEquals(1, menu.depth());
        }
    }

    @Test
    public void miscPageIncludesNeoLithStartupAnimationSettings() {
        NeoLithMenu menu = new NeoLithMenu();
        assertTrue(menu.open(NeoLithMenu.OPEN_MISC));
        NeoLithMenu.Page page = menu.page(new NeoLithMenu.State());
        boolean found = false;
        for (NeoLithMenu.Entry entry : page.entries) {
            if (NeoLithMenu.INTRO_TIMING.equals(entry.id)) {
                found = true;
                assertEquals("STARTUP ANIMATION", entry.label);
                assertTrue(entry.enabled);
            }
        }
        assertTrue("MISC must expose intro timing controls", found);
        assertEquals("REPLAYS live in MISC", NeoLithMenu.REPLAY,
                page.entries.get(page.entries.size() - 2).id);
        assertEquals(NeoLithMenu.BACK, page.entries.get(page.entries.size() - 1).id);
    }

    @Test
    public void onlyOpenEntriesChangeThePage() {
        NeoLithMenu menu = new NeoLithMenu();
        assertFalse(menu.open(NeoLithMenu.DIRECTORIES));
        assertFalse(menu.open(NeoLithMenu.BACK));
        assertEquals(NeoLithMenu.PAGE_MAIN, menu.currentPageId());
    }

    @Test
    public void controlsPageLeavesRewindToTheInGameMenu() {
        NeoLithMenu.Page page = NeoLithMenu.build(
                NeoLithMenu.PAGE_CONTROLS, new NeoLithMenu.State());
        assertEquals(2, page.entries.size());
        assertEquals(NeoLithMenu.TOUCH_CONTROLS, page.entries.get(0).id);
        assertEquals(NeoLithMenu.BACK, page.entries.get(1).id);
    }

    @Test
    public void valueEntriesShowTheirCurrentValue() {
        NeoLithMenu.State state = new NeoLithMenu.State();
        state.sounds = true;
        state.volumePercent = 50;
        NeoLithMenu.Page audio = NeoLithMenu.build(NeoLithMenu.PAGE_AUDIO, state);
        assertEquals("SOUNDS < ON >", audio.entries.get(0).label);
        assertEquals("VOLUME < 50% >", audio.entries.get(1).label);
        assertTrue(audio.entries.get(1).enabled);

        state.sounds = false;
        audio = NeoLithMenu.build(NeoLithMenu.PAGE_AUDIO, state);
        assertEquals("SOUNDS < OFF >", audio.entries.get(0).label);
        assertFalse("volume is greyed out while sounds are off", audio.entries.get(1).enabled);
    }

    @Test
    public void volumeCyclesThroughFourSteps() {
        int value = 100;
        int[] expected = {25, 50, 75, 100, 25};
        for (int step : expected) {
            value = NeoLithMenu.nextVolume(value);
            assertEquals(step, value);
        }
    }
}
