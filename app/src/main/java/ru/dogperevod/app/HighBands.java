package ru.dogperevod.app;

import java.util.Arrays;

/** Passive digital level measurements. Neither sound pressure nor microphone bandwidth is known. */
final class HighBands {
    static final int RATE = 48_000;
    static final int LIMIT = RATE * 6;
    static final double FLOOR_DB = -120;
    private static final int FRAME = 3840; // 80 ms, 50% overlap
    private static final int FFT = 4096;

    private HighBands() {}

    static final class Result {
        final double lowDb, highDb, ultraDb, durationSeconds;
        final boolean clipped, usable;

        private Result(int length, boolean clipped, boolean usable, double[] powers) {
            durationSeconds = length / (double) RATE;
            this.clipped = clipped;
            this.usable = usable;
            lowDb = db(powers[0]);
            highDb = db(powers[1]);
            ultraDb = db(powers[2]);
        }

        private static double db(double meanSquare) {
            return meanSquare > 0 ? Math.max(FLOOR_DB, 10 * Math.log10(meanSquare)) : FLOOR_DB;
        }
    }

    /** Input must be mono PCM16 at 48 kHz. A full-scale sine has RMS level -3.01 dBFS. */
    static Result analyze(short[] pcm) {
        if (pcm.length > LIMIT) throw new IllegalArgumentException("Expected at most six seconds");
        boolean clipped = false;
        for (short x : pcm) {
            if (x == Short.MIN_VALUE || x == Short.MAX_VALUE) {
                clipped = true;
                break;
            }
        }
        double[] powers = new double[3];
        if (pcm.length < FRAME) return new Result(pcm.length, clipped, false, powers);
        double[] window = new double[FRAME];
        double windowPower = 0;
        for (int i = 0; i < FRAME; i++) {
            window[i] = .5 - .5 * Math.cos(2 * Math.PI * i / FRAME);
            windowPower += window[i] * window[i];
        }
        double[] real = new double[FFT], imag = new double[FFT];
        int frames = 0;
        double total = 0;
        for (int start = 0; start + FRAME <= pcm.length; start += FRAME / 2) {
            double mean = 0;
            for (int i = 0; i < FRAME; i++) mean += pcm[start + i];
            mean /= FRAME;
            for (int i = 0; i < FRAME; i++) {
                real[i] = (pcm[start + i] - mean) * window[i];
                total += real[i] * real[i];
            }
            Arrays.fill(real, FRAME, FFT, 0);
            Arrays.fill(imag, 0);
            Acoustics.fft(real, imag);
            powers[0] += sum(real, imag, 100, 8_000);
            powers[1] += sum(real, imag, 18_000, 20_000);
            powers[2] += sum(real, imag, 20_000, 22_000);
            frames++;
        }
        // Welch band power. Neither DC nor Nyquist is included, so every positive bin has a pair.
        double scale = 2.0 / (FFT * windowPower * frames * 32768.0 * 32768.0);
        for (int i = 0; i < powers.length; i++) powers[i] *= scale;
        // Require at least one PCM count of broadband AC RMS, independent of the chosen bands.
        return new Result(pcm.length, clipped, total >= windowPower * frames, powers);
    }

    private static double sum(double[] real, double[] imag, int fromHz, int toHz) {
        int first = (fromHz * FFT + RATE - 1) / RATE;
        int end = (toHz * FFT + RATE - 1) / RATE;
        double power = 0;
        for (int k = first; k < end; k++) power += real[k] * real[k] + imag[k] * imag[k];
        return power;
    }
}
