package com.geolith.app;

/**
 * Timing and geometry of the NeoLith start-up animation, measured frame by
 * frame from a screen recording of the NeoRAGEx PC interface.
 *
 * <p>What the PC interface does when it starts:
 * <ol>
 *   <li>Every window draws its blue border as <b>one continuous line</b>, all
 *       windows at the same time and with the same duration (about 2.7 s,
 *       constant speed).</li>
 *   <li>The line starts in the <b>lower-left corner</b>, runs right along the
 *       <b>bottom</b> edge, climbs the <b>right</b> edge, comes back leftwards
 *       along the <b>top</b> edge and goes down the <b>left</b> edge until it
 *       closes where it started.</li>
 *   <li>A window's title ("GAMELIST", "PREVIEW"...) appears as soon as its top
 *       edge has been drawn.</li>
 *   <li>About 0.6 s after the borders close, the dark panels, the list, the
 *       menu, the buttons and the event text appear all at once.</li>
 * </ol>
 *
 * <p>No Android dependencies: all the maths lives here so it can be unit tested.
 */
public final class NeoLithIntro {
    /** Time the border line takes to go once around a window. */
    public static final long BORDER_MS = 2700L;
    /** Pause between the borders closing and the contents appearing. */
    public static final long CONTENT_DELAY_MS = 580L;
    /** Short cross-fade so the contents do not pop on a phone screen. */
    public static final long CONTENT_FADE_MS = 120L;

    private NeoLithIntro() {
    }

    public static long totalMs() {
        return totalMs(BORDER_MS, CONTENT_DELAY_MS, CONTENT_FADE_MS);
    }

    /** Total animation duration for a user-configured NeoLith intro. */
    public static long totalMs(long borderMs, long contentDelayMs, long contentFadeMs) {
        return Math.max(1L, borderMs) + Math.max(0L, contentDelayMs)
                + Math.max(0L, contentFadeMs);
    }

    /** Fraction (0..1) of the border line already drawn after {@code elapsedMs}. */
    public static float borderProgress(long elapsedMs) {
        return borderProgress(elapsedMs, BORDER_MS);
    }

    /** Fraction using a configurable border-draw duration. */
    public static float borderProgress(long elapsedMs, long borderMs) {
        long duration = Math.max(1L, borderMs);
        if (elapsedMs <= 0L) return 0f;
        if (elapsedMs >= duration) return 1f;
        return elapsedMs / (float) duration;
    }

    /** 0 while the windows are still empty, 1 once the contents are fully shown. */
    public static float contentAlpha(long elapsedMs) {
        return contentAlpha(elapsedMs, BORDER_MS, CONTENT_DELAY_MS, CONTENT_FADE_MS);
    }

    /** Content alpha using the three configurable intro timings. */
    public static float contentAlpha(long elapsedMs, long borderMs,
                                     long contentDelayMs, long contentFadeMs) {
        long start = Math.max(1L, borderMs) + Math.max(0L, contentDelayMs);
        long fade = Math.max(0L, contentFadeMs);
        if (elapsedMs <= start) return 0f;
        if (fade == 0L || elapsedMs >= start + fade) return 1f;
        return (elapsedMs - start) / (float) fade;
    }

    /**
     * Segments of the border visible at {@code progress}, in drawing order.
     * Each segment is four floats (x1, y1, x2, y2) written to {@code out}, which
     * must have room for 16 values. The rectangle is the centre line of the
     * stroke. Returns the number of segments (0..4).
     */
    public static int segments(float left, float top, float right, float bottom,
                               float progress, float[] out) {
        float width = right - left;
        float height = bottom - top;
        if (width <= 0f || height <= 0f || progress <= 0f) return 0;

        float perimeter = 2f * (width + height);
        float remaining = Math.min(1f, progress) * perimeter;

        // Order: bottom (left to right), right (up), top (right to left), left (down).
        float[][] edges = {
                {left, bottom, right, bottom},
                {right, bottom, right, top},
                {right, top, left, top},
                {left, top, left, bottom},
        };
        float[] lengths = {width, height, width, height};

        int count = 0;
        for (int i = 0; i < 4 && remaining > 0f; i++) {
            float used = Math.min(remaining, lengths[i]);
            float fraction = used / lengths[i];
            float x1 = edges[i][0];
            float y1 = edges[i][1];
            out[count * 4] = x1;
            out[count * 4 + 1] = y1;
            out[count * 4 + 2] = x1 + (edges[i][2] - x1) * fraction;
            out[count * 4 + 3] = y1 + (edges[i][3] - y1) * fraction;
            count++;
            remaining -= used;

            // When progress lands exactly on a corner, include a zero-length
            // next edge. Its reveal mask paints the next side's starting
            // mitre triangle in this same frame, eliminating a one-frame notch.
            if (remaining <= 0f && used >= lengths[i] && i < 3 && count < 4) {
                int next = i + 1;
                out[count * 4] = edges[next][0];
                out[count * 4 + 1] = edges[next][1];
                out[count * 4 + 2] = edges[next][0];
                out[count * 4 + 3] = edges[next][1];
                count++;
                break;
            }
        }
        return count;
    }

    /**
     * Border progress at which the top edge is complete, i.e. when the PC
     * interface shows the window title.
     */
    public static float titleProgress(float width, float height) {
        float perimeter = 2f * (width + height);
        if (perimeter <= 0f) return 0f;
        return (width + height + width) / perimeter;
    }

    public static boolean titleVisible(float width, float height, float progress) {
        return progress >= titleProgress(width, height);
    }

    /**
     * Calculates the reveal rectangle for one animated frame edge.
     * At the beginning of a side, this includes its complete starting mitre
     * triangle; at the end, it includes the terminal triangle. The final
     * drawing pass still clips this rectangle to the edge's mitre polygon,
     * so adjoining bars share one diagonal and never paint over each other.
     *
     * Edge order: 0 bottom, 1 right, 2 top, 3 left.
     * Writes [left, top, right, bottom] into {@code out}.
     */
    public static void edgeRevealBounds(int edge,
                                        float segmentEndX, float segmentEndY,
                                        float frameLeft, float frameTop,
                                        float frameRight, float frameBottom,
                                        float border, float[] out) {
        if (out == null || out.length < 4) {
            throw new IllegalArgumentException("edge reveal output needs four floats");
        }
        float half = border * 0.5f;
        float epsilon = Math.max(0.01f, border * 0.001f);

        switch (edge) {
            case 0: { // Bottom: left -> right
                boolean complete = segmentEndX >= frameRight - half - epsilon;
                out[0] = frameLeft;
                out[1] = frameBottom - border;
                out[2] = complete ? frameRight
                        : Math.max(segmentEndX, frameLeft + border);
                out[3] = frameBottom;
                break;
            }
            case 1: { // Right: bottom -> top
                boolean complete = segmentEndY <= frameTop + half + epsilon;
                out[0] = frameRight - border;
                out[1] = complete ? frameTop
                        : Math.min(segmentEndY, frameBottom - border);
                out[2] = frameRight;
                out[3] = frameBottom;
                break;
            }
            case 2: { // Top: right -> left
                boolean complete = segmentEndX <= frameLeft + half + epsilon;
                out[0] = complete ? frameLeft
                        : Math.min(segmentEndX, frameRight - border);
                out[1] = frameTop;
                out[2] = frameRight;
                out[3] = frameTop + border;
                break;
            }
            case 3: { // Left: top -> bottom
                boolean complete = segmentEndY >= frameBottom - half - epsilon;
                out[0] = frameLeft;
                out[1] = frameTop;
                out[2] = frameLeft + border;
                out[3] = complete ? frameBottom
                        : Math.max(segmentEndY, frameTop + border);
                break;
            }
            default:
                throw new IllegalArgumentException("unknown frame edge: " + edge);
        }
    }
}
