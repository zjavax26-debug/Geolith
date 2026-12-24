package com.geolith.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NeoLithSynthTest {
    private static double rms(short[] pcm, double fromMs, double toMs) {
        int from = (int) (fromMs / 1000.0 * NeoLithSynth.SAMPLE_RATE);
        int to = Math.min(pcm.length, (int) (toMs / 1000.0 * NeoLithSynth.SAMPLE_RATE));
        double sum = 0;
        for (int i = from; i < to; i++) sum += (pcm[i] / 32768.0) * (pcm[i] / 32768.0);
        return Math.sqrt(sum / Math.max(1, to - from));
    }

    private static double peak(short[] pcm) {
        double peak = 0;
        for (short sample : pcm) peak = Math.max(peak, Math.abs(sample / 32768.0));
        return peak;
    }

    /** Spectral centroid in Hz, plain DFT on a 50 Hz grid up to 12 kHz. */
    private static double centroid(short[] pcm) {
        double weighted = 0;
        double total = 0;
        for (double f = 50; f <= 12000; f += 50) {
            double re = 0;
            double im = 0;
            for (int i = 0; i < pcm.length; i++) {
                double phase = 2 * Math.PI * f * i / NeoLithSynth.SAMPLE_RATE;
                re += pcm[i] * Math.cos(phase);
                im -= pcm[i] * Math.sin(phase);
            }
            double magnitude = Math.sqrt(re * re + im * im);
            weighted += magnitude * f;
            total += magnitude;
        }
        return weighted / total;
    }

    @Test
    public void clickHasTheMeasuredShape() {
        short[] click = NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 1f);
        assertEquals(NeoLithSynth.lengthSamples(NeoLithSynth.Kind.CLICK), click.length);
        // About 70 ms long, ends on exact silence.
        assertEquals(75.0, click.length * 1000.0 / NeoLithSynth.SAMPLE_RATE, 1.0);
        assertEquals(0, click[click.length - 1]);
        // Peak close to the 0.19 full scale measured on the PC click.
        double peak = peak(click);
        assertTrue("peak " + peak, peak > 0.14 && peak < 0.25);
        // Two bursts: the "tick" at the start and the "tock" at ~30 ms, with a quiet gap between.
        double tick = rms(click, 0, 4);
        double gap = rms(click, 10, 24);
        double tock = rms(click, 30, 40);
        assertTrue("tick vs gap " + tick + " " + gap, tick > gap * 3);
        assertTrue("tock vs gap " + tock + " " + gap, tock > gap * 3);
        // The sound dies away by the end.
        assertTrue(rms(click, 60, 75) < tock / 20);
    }

    @Test
    public void clickIsBrightLikeTheOriginal() {
        double centroid = centroid(NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 1f));
        // The recorded click has a spectral centroid of ~4.3 kHz.
        assertTrue("centroid " + centroid, centroid > 3500 && centroid < 5200);
    }

    @Test
    public void tickIsShorterAndSofterThanClick() {
        short[] click = NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 1f);
        short[] tick = NeoLithSynth.render(NeoLithSynth.Kind.TICK, 1f);
        assertTrue(tick.length < click.length);
        assertTrue(peak(tick) < peak(click));
        assertEquals(0, tick[tick.length - 1]);
    }

    @Test
    public void renderingIsDeterministicAndScalesWithVolume() {
        short[] a = NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 1f);
        short[] b = NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 1f);
        assertTrue(java.util.Arrays.equals(a, b));
        short[] half = NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 0.5f);
        assertEquals(peak(a) / 2, peak(half), 0.002);
        short[] silent = NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 0f);
        assertEquals(0.0, peak(silent), 0.0);
        // Out of range volumes are clamped.
        assertEquals(peak(a), peak(NeoLithSynth.render(NeoLithSynth.Kind.CLICK, 7f)), 0.0);
    }

    @Test
    public void wavContainerIsWellFormed() {
        short[] pcm = {0, 1000, -1000, 32767};
        byte[] wav = NeoLithSynth.toWav(pcm, 44100);
        assertEquals(44 + 8, wav.length);
        assertEquals("RIFF", new String(wav, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals("WAVE", new String(wav, 8, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals("data", new String(wav, 36, 4, java.nio.charset.StandardCharsets.US_ASCII));
        int riffSize = (wav[4] & 0xff) | (wav[5] & 0xff) << 8 | (wav[6] & 0xff) << 16
                | (wav[7] & 0xff) << 24;
        assertEquals(wav.length - 8, riffSize);
        int rate = (wav[24] & 0xff) | (wav[25] & 0xff) << 8 | (wav[26] & 0xff) << 16;
        assertEquals(44100, rate);
        // Second sample (offset 46) is 1000, little-endian.
        assertEquals(1000, (short) ((wav[46] & 0xff) | (wav[47] << 8)));
    }
}
