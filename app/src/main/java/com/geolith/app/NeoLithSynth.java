package com.geolith.app;

/**
 * Procedural menu sounds for the NeoLith theme.
 *
 * <p>Nothing is bundled and nothing is decoded: every sound is computed from a
 * few numbers when the theme starts (a few KB of PCM). The shape of
 * {@link Kind#CLICK} follows what the NeoRAGEx PC menu does when a button is
 * pressed: a very short, bright "tick" followed about 30 ms later by a softer,
 * lower "tock" around 3 kHz, 70 ms in total. It is an imitation measured from a
 * screen recording, not a copy of the original sample.
 *
 * <p>This class has no Android dependencies so it can be unit tested on the JVM.
 */
public final class NeoLithSynth {
    public static final int SAMPLE_RATE = 44100;

    public enum Kind {
        /** Button press: menu items, LAUNCH / IMPORT / EXIT, game rows. */
        CLICK,
        /** Softer single tick: scrollbar arrows and small steps. */
        TICK
    }

    private static final int NOISE_SEED = 12345;

    private NeoLithSynth() {
    }

    /** Length in samples of a sound at {@link #SAMPLE_RATE}. */
    public static int lengthSamples(Kind kind) {
        return (int) ((kind == Kind.CLICK ? 0.075 : 0.030) * SAMPLE_RATE);
    }

    /** Renders one sound as signed 16-bit mono PCM. {@code volume} is 0..1. */
    public static short[] render(Kind kind, float volume) {
        float level = Math.max(0f, Math.min(1f, volume));
        int n = lengthSamples(kind);
        double[] noise = lowPassedNoise(n, 0.52);
        double[] out = new double[n];

        boolean click = kind == Kind.CLICK;
        double pop = click ? 0.264 : 0.170;
        double popTau = click ? 0.00192 : 0.00120;
        double ring = click ? 0.023 : 0.008;
        double ringTau = click ? 0.016 : 0.006;

        for (int i = 0; i < n; i++) {
            double t = i / (double) SAMPLE_RATE;
            double v = pop * noise[i] * Math.exp(-t / popTau);
            v += ring * Math.sin(2 * Math.PI * 2400.0 * t) * Math.exp(-t / ringTau);
            if (click) {
                double t0 = 0.0313;
                if (t >= t0) {
                    double tt = t - t0;
                    double attack = Math.min(1.0, tt / 0.0006);
                    v += attack * (
                            0.0727 * Math.sin(2 * Math.PI * 3050.0 * tt) * Math.exp(-tt / 0.00713)
                            + 0.0418 * Math.sin(2 * Math.PI * 1900.0 * tt) * Math.exp(-tt / 0.002)
                            + 0.0209 * noise[i] * Math.exp(-tt / 0.003));
                }
            }
            // Short fade-out so the last sample is exactly zero.
            double fade = Math.min(1.0, (n - 1 - i) / (0.004 * SAMPLE_RATE));
            out[i] = v * fade;
        }

        short[] pcm = new short[n];
        for (int i = 0; i < n; i++) {
            double scaled = out[i] * level * 32767.0;
            pcm[i] = (short) Math.max(-32767, Math.min(32767, Math.round(scaled)));
        }
        return pcm;
    }

    /** Wraps mono 16-bit PCM in a minimal RIFF/WAVE container. */
    public static byte[] toWav(short[] pcm, int sampleRate) {
        int dataBytes = pcm.length * 2;
        byte[] wav = new byte[44 + dataBytes];
        putAscii(wav, 0, "RIFF");
        putIntLe(wav, 4, 36 + dataBytes);
        putAscii(wav, 8, "WAVE");
        putAscii(wav, 12, "fmt ");
        putIntLe(wav, 16, 16);
        putShortLe(wav, 20, 1);          // PCM
        putShortLe(wav, 22, 1);          // mono
        putIntLe(wav, 24, sampleRate);
        putIntLe(wav, 28, sampleRate * 2);
        putShortLe(wav, 32, 2);          // block align
        putShortLe(wav, 34, 16);         // bits
        putAscii(wav, 36, "data");
        putIntLe(wav, 40, dataBytes);
        for (int i = 0; i < pcm.length; i++) {
            putShortLe(wav, 44 + i * 2, pcm[i]);
        }
        return wav;
    }

    /** Deterministic white noise (LCG), passed through a one-pole low-pass. */
    private static double[] lowPassedNoise(int n, double alpha) {
        double[] out = new double[n];
        long state = NOISE_SEED;
        double previous = 0.0;
        for (int i = 0; i < n; i++) {
            state = (state * 1664525L + 1013904223L) & 0xFFFFFFFFL;
            double white = ((state >>> 8) & 0xFFFF) / 32768.0 - 1.0;
            if (i == 0) {
                previous = 0.0;
            } else {
                previous = previous + alpha * (white - previous);
            }
            out[i] = previous;
        }
        return out;
    }

    private static void putAscii(byte[] target, int offset, String text) {
        for (int i = 0; i < text.length(); i++) target[offset + i] = (byte) text.charAt(i);
    }

    private static void putIntLe(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
        target[offset + 2] = (byte) (value >>> 16);
        target[offset + 3] = (byte) (value >>> 24);
    }

    private static void putShortLe(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
    }
}
