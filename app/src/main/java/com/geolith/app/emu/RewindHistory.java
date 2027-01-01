package com.geolith.app.emu;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Recent machine states, newest first, for Rewind.
 *
 * <p>Only the newest state is kept whole. Each older one is stored as the bytes
 * that differ from the state after it, which for a Neo Geo is a few kilobytes,
 * so many seconds fit in little memory. Nothing is re-emulated: stepping back
 * restores a real state. Every state carries a caller defined tag.
 */
public final class RewindHistory {
    /** Equal runs shorter than this are stored, which costs less than a new record. */
    private static final int MIN_SKIP = 8;

    private static final class Step {
        /** Turns the following state back into this one. */
        final byte[] patch;
        final long tag;

        Step(byte[] patch, long tag) {
            this.patch = patch;
            this.tag = tag;
        }
    }

    private final ArrayDeque<Step> older = new ArrayDeque<>();
    private final int maxSteps;
    private final long maxBytes;
    private byte[] head;
    private long headTag;
    private long bytes;
    private byte[] scratch = new byte[0];

    public RewindHistory(int maxSteps, long maxBytes) {
        if (maxSteps < 1 || maxBytes < 1) throw new IllegalArgumentException("Invalid limits.");
        this.maxSteps = maxSteps;
        this.maxBytes = maxBytes;
    }

    /** Adds the newest state. The array is kept, so the caller must not change it. */
    public synchronized void push(byte[] state, long tag) {
        if (state == null || state.length == 0) {
            throw new IllegalArgumentException("State is required.");
        }
        if (head != null && head.length == state.length) {
            byte[] patch = diff(state, head);
            older.addLast(new Step(patch, headTag));
            bytes += patch.length;
        } else {
            older.clear();
            bytes = 0;
        }
        head = state;
        headTag = tag;
        while (!older.isEmpty() && (older.size() > maxSteps || bytes > maxBytes)) {
            bytes -= older.removeFirst().patch.length;
        }
    }

    /** Drops the newest state. Returns false, keeping it, when it is the only one. */
    public synchronized boolean stepBack() {
        Step step = older.pollLast();
        if (step == null) return false;
        byte[] previous = head.clone();
        apply(previous, step.patch);
        head = previous;
        headTag = step.tag;
        bytes -= step.patch.length;
        return true;
    }

    /** The newest state, or null when empty. Not a copy: do not change it. */
    public synchronized byte[] head() {
        return head;
    }

    public synchronized long headTag() {
        return headTag;
    }

    /** How many times {@link #stepBack} can succeed. */
    public synchronized int steps() {
        return older.size();
    }

    public synchronized long storedBytes() {
        return bytes;
    }

    public synchronized boolean isEmpty() {
        return head == null;
    }

    public synchronized void clear() {
        older.clear();
        head = null;
        headTag = 0;
        bytes = 0;
    }

    /** Records of [equal run][length][bytes of {@code old}], sizes as varints. */
    private byte[] diff(byte[] current, byte[] old) {
        int length = old.length;
        int worst = length + length / MIN_SKIP * 2 + 16;
        if (scratch.length < worst) scratch = new byte[worst];
        int out = 0;
        int i = 0;
        int copied = 0;
        while (i < length) {
            if (current[i] == old[i]) {
                i++;
                continue;
            }
            int start = i;
            int equal = 0;
            while (i < length && equal < MIN_SKIP) {
                equal = current[i] == old[i] ? equal + 1 : 0;
                i++;
            }
            int end = i - equal;
            out = writeVar(scratch, out, start - copied);
            out = writeVar(scratch, out, end - start);
            System.arraycopy(old, start, scratch, out, end - start);
            out += end - start;
            copied = end;
            i = end;
        }
        return Arrays.copyOf(scratch, out);
    }

    private static void apply(byte[] state, byte[] patch) {
        int in = 0;
        int at = 0;
        while (in < patch.length) {
            int value = 0;
            int shift = 0;
            int next;
            do {
                next = patch[in++];
                value |= (next & 0x7f) << shift;
                shift += 7;
            } while (next < 0);
            at += value;
            value = 0;
            shift = 0;
            do {
                next = patch[in++];
                value |= (next & 0x7f) << shift;
                shift += 7;
            } while (next < 0);
            System.arraycopy(patch, in, state, at, value);
            in += value;
            at += value;
        }
    }

    private static int writeVar(byte[] out, int at, int value) {
        while ((value & ~0x7f) != 0) {
            out[at++] = (byte) (value | 0x80);
            value >>>= 7;
        }
        out[at++] = (byte) value;
        return at;
    }
}
