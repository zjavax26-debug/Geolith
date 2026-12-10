package com.geolith.app.combo;

import java.util.List;

/** Efficient sequential frame cursor shared by every Neo Geo backend. */
public final class ComboPlaybackCursor {
    private final ComboSequence sequence;
    private final List<ComboSequence.Event> events;
    private int nextEvent;
    private int buttons;
    private int lastFrame = -1;

    public ComboPlaybackCursor(ComboSequence sequence) {
        if (sequence == null) throw new IllegalArgumentException("sequence cannot be null");
        this.sequence = sequence;
        this.events = sequence.getEvents();
    }

    public synchronized int buttonsAtFrame(int frameOffset) {
        if (frameOffset < 0) throw new IllegalArgumentException("frameOffset cannot be negative");
        if (frameOffset >= sequence.getDurationFrames()) {
            reset();
            lastFrame = frameOffset;
            return 0;
        }
        if (lastFrame >= 0 && frameOffset < lastFrame) reset();
        while (nextEvent < events.size() && events.get(nextEvent).getFrame() <= frameOffset) {
            buttons = events.get(nextEvent).getButtons();
            nextEvent++;
        }
        lastFrame = frameOffset;
        return buttons;
    }

    public synchronized void reset() {
        nextEvent = 0;
        buttons = 0;
        lastFrame = -1;
    }

    public ComboSequence getSequence() { return sequence; }
}
