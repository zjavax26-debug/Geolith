package com.geolith.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NeoLithIntroTest {
    private static final float L = 10f;
    private static final float T = 20f;
    private static final float R = 110f;   // width 100
    private static final float B = 70f;    // height 50

    private static float length(float[] seg, int index) {
        float dx = seg[index * 4 + 2] - seg[index * 4];
        float dy = seg[index * 4 + 3] - seg[index * 4 + 1];
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    @Test
    public void nothingIsDrawnAtTheStart() {
        float[] out = new float[16];
        assertEquals(0, NeoLithIntro.segments(L, T, R, B, 0f, out));
        assertEquals(0f, NeoLithIntro.borderProgress(0), 0f);
        assertEquals(0f, NeoLithIntro.borderProgress(-5), 0f);
    }

    @Test
    public void lineStartsInTheLowerLeftCornerAndRunsRightAlongTheBottom() {
        float[] out = new float[16];
        int count = NeoLithIntro.segments(L, T, R, B, 0.1f, out);
        assertEquals(1, count);
        assertEquals(L, out[0], 0f);          // starts at the left...
        assertEquals(B, out[1], 0f);          // ...of the bottom edge
        assertTrue("moves right", out[2] > out[0]);
        assertEquals(B, out[3], 0f);          // and stays on the bottom edge
    }

    @Test
    public void edgesAreVisitedBottomRightTopLeft() {
        float[] out = new float[16];
        float perimeter = 300f;
        // Bottom complete (100) + 25 up the right edge.
        int count = NeoLithIntro.segments(L, T, R, B, 125f / perimeter, out);
        assertEquals(2, count);
        assertEquals(R, out[2], 0.001f);      // bottom reached the right corner
        assertEquals(R, out[4], 0.001f);      // right edge starts there
        assertEquals(B, out[5], 0.001f);
        assertEquals(R, out[6], 0.001f);
        assertEquals(B - 25f, out[7], 0.001f); // going up

        // Past the top edge: the line is heading left along y = T.
        count = NeoLithIntro.segments(L, T, R, B, 200f / perimeter, out);
        assertEquals(3, count);
        assertEquals(T, out[9], 0.001f);
        assertEquals(R - 50f, out[10], 0.001f);
        assertEquals(T, out[11], 0.001f);

        // And finally it comes down the left edge.
        count = NeoLithIntro.segments(L, T, R, B, 280f / perimeter, out);
        assertEquals(4, count);
        assertEquals(L, out[12], 0.001f);
        assertEquals(T, out[13], 0.001f);
        assertEquals(L, out[14], 0.001f);
        assertEquals(T + 30f, out[15], 0.001f);
    }

    @Test
    public void drawnLengthGrowsLinearlyAndClosesTheRectangle() {
        float[] out = new float[16];
        float previous = 0f;
        for (int step = 1; step <= 20; step++) {
            float progress = step / 20f;
            int count = NeoLithIntro.segments(L, T, R, B, progress, out);
            float total = 0f;
            for (int i = 0; i < count; i++) total += length(out, i);
            assertEquals(progress * 300f, total, 0.01f);
            assertTrue(total > previous);
            previous = total;
        }
        assertEquals(4, NeoLithIntro.segments(L, T, R, B, 1f, out));
        assertEquals(L, out[14], 0.001f);
        assertEquals(B, out[15], 0.001f);     // closes where it started
        assertEquals(4, NeoLithIntro.segments(L, T, R, B, 5f, out));
    }

    @Test
    public void degenerateRectanglesDrawNothing() {
        float[] out = new float[16];
        assertEquals(0, NeoLithIntro.segments(5, 5, 5, 50, 0.5f, out));
        assertEquals(0, NeoLithIntro.segments(5, 50, 100, 50, 0.5f, out));
    }

    @Test
    public void animatedRevealIncludesFullStartingAndEndingMitres() {
        float left = 10f, top = 20f, right = 110f, bottom = 70f;
        float border = 18f, half = border / 2f;
        float[] clip = new float[4];

        NeoLithIntro.edgeRevealBounds(0, left + half + 1f, bottom - half,
                left, top, right, bottom, border, clip);
        assertEquals(left, clip[0], 0f);
        assertEquals(bottom - border, clip[1], 0f);
        assertEquals(left + border, clip[2], 0f);
        assertEquals(bottom, clip[3], 0f);

        NeoLithIntro.edgeRevealBounds(0, right - half, bottom - half,
                left, top, right, bottom, border, clip);
        assertEquals(right, clip[2], 0f);

        NeoLithIntro.edgeRevealBounds(1, right - half, bottom - half - 1f,
                left, top, right, bottom, border, clip);
        assertEquals(bottom - border, clip[1], 0f);
        assertEquals(bottom, clip[3], 0f);

        NeoLithIntro.edgeRevealBounds(1, right - half, top + half,
                left, top, right, bottom, border, clip);
        assertEquals(top, clip[1], 0f);

        NeoLithIntro.edgeRevealBounds(2, right - half - 1f, top + half,
                left, top, right, bottom, border, clip);
        assertEquals(right - border, clip[0], 0f);
        assertEquals(right, clip[2], 0f);

        NeoLithIntro.edgeRevealBounds(2, left + half, top + half,
                left, top, right, bottom, border, clip);
        assertEquals(left, clip[0], 0f);

        NeoLithIntro.edgeRevealBounds(3, left + half, top + half + 1f,
                left, top, right, bottom, border, clip);
        assertEquals(top, clip[1], 0f);
        assertEquals(top + border, clip[3], 0f);

        NeoLithIntro.edgeRevealBounds(3, left + half, bottom - half,
                left, top, right, bottom, border, clip);
        assertEquals(bottom, clip[3], 0f);
    }

    @Test
    public void exactCornerBoundariesRevealTheNextMiterInTheSameFrame() {
        float[] out = new float[16];
        float[] fractions = {100f / 300f, 150f / 300f, 250f / 300f};
        int[] expectedCounts = {2, 3, 4};
        for (int n = 0; n < fractions.length; n++) {
            int count = NeoLithIntro.segments(10f, 20f, 110f, 70f,
                    fractions[n], out);
            assertEquals(expectedCounts[n], count);
            int start = (count - 1) * 4;
            assertEquals(out[start], out[start + 2], 0f);
            assertEquals(out[start + 1], out[start + 3], 0f);
        }
    }

    @Test
    public void animatedRevealTracksTheFrontAfterTheStartingMitre() {
        float[] clip = new float[4];
        NeoLithIntro.edgeRevealBounds(0, 55f, 61f,
                10f, 20f, 110f, 70f, 18f, clip);
        assertEquals(10f, clip[0], 0f);
        assertEquals(55f, clip[2], 0f);

        NeoLithIntro.edgeRevealBounds(1, 101f, 40f,
                10f, 20f, 110f, 70f, 18f, clip);
        assertEquals(40f, clip[1], 0f);

        NeoLithIntro.edgeRevealBounds(2, 80f, 29f,
                10f, 20f, 110f, 70f, 18f, clip);
        assertEquals(80f, clip[0], 0f);

        NeoLithIntro.edgeRevealBounds(3, 19f, 50f,
                10f, 20f, 110f, 70f, 18f, clip);
        assertEquals(50f, clip[3], 0f);
    }

    @Test
    public void titleAppearsWhenTheTopEdgeIsDone() {
        // Bottom (100) + right (50) + top (100) = 250 of 300.
        assertEquals(250f / 300f, NeoLithIntro.titleProgress(100f, 50f), 1e-6f);
        assertFalse(NeoLithIntro.titleVisible(100f, 50f, 0.8f));
        assertTrue(NeoLithIntro.titleVisible(100f, 50f, 0.84f));
        assertTrue(NeoLithIntro.titleVisible(100f, 50f, 1f));
    }

    @Test
    public void contentAppearsAfterTheBordersCloseAndAShortPause() {
        assertEquals(0f, NeoLithIntro.contentAlpha(0), 0f);
        assertEquals(0f, NeoLithIntro.contentAlpha(NeoLithIntro.BORDER_MS), 0f);
        assertEquals(0f, NeoLithIntro.contentAlpha(
                NeoLithIntro.BORDER_MS + NeoLithIntro.CONTENT_DELAY_MS), 0f);
        float mid = NeoLithIntro.contentAlpha(NeoLithIntro.BORDER_MS
                + NeoLithIntro.CONTENT_DELAY_MS + NeoLithIntro.CONTENT_FADE_MS / 2);
        assertEquals(0.5f, mid, 0.01f);
        assertEquals(1f, NeoLithIntro.contentAlpha(NeoLithIntro.totalMs()), 0f);
        assertEquals(1f, NeoLithIntro.borderProgress(NeoLithIntro.BORDER_MS), 0f);
        assertEquals(0.5f, NeoLithIntro.borderProgress(NeoLithIntro.BORDER_MS / 2), 1e-6f);
    }

    @Test
    public void customIntroTimingsAreUsedAndClampSafely() {
        assertEquals(2600L, NeoLithIntro.totalMs(2000L, 500L, 100L));
        assertEquals(0.5f, NeoLithIntro.borderProgress(1000L, 2000L), 0.0001f);
        assertEquals(1f, NeoLithIntro.borderProgress(2500L, 2000L), 0f);
        assertEquals(0f, NeoLithIntro.contentAlpha(2500L, 2000L, 500L, 100L), 0f);
        assertEquals(0.5f, NeoLithIntro.contentAlpha(2550L, 2000L, 500L, 100L), 0.0001f);
        assertEquals(1f, NeoLithIntro.contentAlpha(2600L, 2000L, 500L, 100L), 0f);
        assertEquals(1f, NeoLithIntro.contentAlpha(2001L, 2000L, 0L, 0L), 0f);
        assertEquals(0f, NeoLithIntro.borderProgress(0L, 0L), 0f);
        assertEquals(1f, NeoLithIntro.borderProgress(1L, 0L), 0f);
    }

    /**
     * Seconds at which each edge of each PC window was complete in the screen
     * recording (bottom, right, top, left), against the model. The recording
     * started about 0.23 s into the animation. The model has to stay within
     * 0.2 s for every edge of all four windows, which is what proves that they
     * share one progress value and the same direction.
     */
    @Test
    public void matchesTheTimingsMeasuredOnTheNeoRageXPcWindows() {
        double offset = 0.23;
        double[][] windows = {
                // width, height, measured end of bottom, right, top, left (s)
                {310, 453, 0.33, 1.13, 1.67, 2.47},   // GAMELIST
                {310, 227, 0.53, 1.07, 1.77, 2.33},   // PREVIEW
                {609, 415, 0.67, 1.20, 2.00, 2.60},   // OPTIONS
                {609, 227, 0.80, 1.20, 2.13, 2.53},   // EVENTS
        };
        for (double[] w : windows) {
            double perimeter = 2 * (w[0] + w[1]);
            double[] cumulative = {w[0], w[0] + w[1], 2 * w[0] + w[1], perimeter};
            for (int edge = 0; edge < 4; edge++) {
                double modelSeconds = cumulative[edge] / perimeter
                        * NeoLithIntro.BORDER_MS / 1000.0 - offset;
                assertEquals("window " + w[0] + "x" + w[1] + " edge " + edge,
                        w[2 + edge], modelSeconds, 0.2);
            }
        }
    }
}
