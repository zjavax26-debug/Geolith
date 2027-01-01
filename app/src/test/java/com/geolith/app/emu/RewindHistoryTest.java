package com.geolith.app.emu;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.*;

public final class RewindHistoryTest {
    /** A few scattered changes and one block, like a running machine. */
    private static byte[] next(byte[] state, Random random) {
        byte[] result = state.clone();
        for (int i = 0; i < 40; i++) {
            result[random.nextInt(result.length)] = (byte) random.nextInt();
        }
        int block = random.nextInt(result.length - 300);
        for (int i = 0; i < 200; i++) result[block + i] ^= (byte) (i + 1);
        result[0]++;
        result[result.length - 1]--;
        return result;
    }

    @Test
    public void stepsBackThroughExactStates() {
        Random random = new Random(7);
        RewindHistory history = new RewindHistory(100, 1 << 20);
        List<byte[]> states = new ArrayList<>();
        byte[] state = new byte[64 * 1024];
        for (int i = 0; i < 50; i++) {
            state = next(state, random);
            states.add(state);
            history.push(state.clone(), i);
        }
        assertEquals(49, history.steps());
        assertTrue("older states are stored as differences",
                history.storedBytes() < 50 * 2048);
        for (int i = 48; i >= 0; i--) {
            assertTrue(history.stepBack());
            assertArrayEquals(states.get(i), history.head());
            assertEquals(i, history.headTag());
        }
        assertFalse(history.stepBack());
        assertArrayEquals(states.get(0), history.head());
    }

    @Test
    public void keepsGoingAfterSteppingBack() {
        Random random = new Random(3);
        RewindHistory history = new RewindHistory(10, 1 << 20);
        byte[] first = next(new byte[4096], random);
        byte[] second = next(first, random);
        history.push(first.clone(), 1);
        history.push(second, 2);
        assertTrue(history.stepBack());
        history.push(next(first, random), 3);
        assertTrue(history.stepBack());
        assertArrayEquals(first, history.head());
        assertEquals(0, history.storedBytes());
    }

    @Test
    public void dropsTheOldestStatesAtEitherLimit() {
        Random random = new Random(11);
        RewindHistory byCount = new RewindHistory(3, 1 << 20);
        byte[] state = new byte[4096];
        for (int i = 0; i < 9; i++) {
            state = next(state, random);
            byCount.push(state, i);
        }
        assertEquals(3, byCount.steps());

        RewindHistory byBytes = new RewindHistory(1000, 1000);
        for (int i = 0; i < 30; i++) {
            state = next(state, random);
            byBytes.push(state, i);
        }
        assertTrue(byBytes.storedBytes() <= 1000);
        assertTrue(byBytes.steps() < 29);
    }

    @Test
    public void clearEmptiesEverything() {
        RewindHistory history = new RewindHistory(5, 100);
        assertTrue(history.isEmpty());
        history.push(new byte[] {1}, 4);
        history.push(new byte[] {2}, 5);
        history.clear();
        assertTrue(history.isEmpty());
        assertEquals(0, history.steps());
        assertFalse(history.stepBack());
    }
}
