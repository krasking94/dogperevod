package ru.dogperevod.app;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public class AcousticsTest {
    private static final int RATE = 16000;

    private static void tone(short[] pcm, int startMs, int lengthMs, double hz, int amplitude) {
        int start = startMs * RATE / 1000;
        int end = start + lengthMs * RATE / 1000;
        for (int i = start; i < end; i++) {
            pcm[i] += (short) Math.round(amplitude * Math.sin(2 * Math.PI * hz * (i - start) / RATE));
        }
    }

    private static short[] noise(int amplitude) {
        Random random = new Random(984);
        short[] pcm = new short[RATE];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (random.nextGaussian() * amplitude);
        return pcm;
    }

    private static Acoustics.Result analyze(short[] pcm) {
        Acoustics.Result result = Acoustics.analyze(pcm, RATE);
        assertTrue(Double.isFinite(result.peakDb));
        assertEquals(Acoustics.FEATURE_COUNT, result.features().length);
        for (double value : result.features()) assertTrue(Double.isFinite(value));
        return result;
    }

    @Test public void silenceDcAndShortClipsAreUnusable() {
        short[] bias = new short[RATE];
        Arrays.fill(bias, (short) 7777);
        short[] shortSound = new short[960];
        tone(shortSound, 0, 60, 900, 3000);
        for (short[] pcm : new short[][]{new short[0], new short[RATE], bias, shortSound}) {
            Acoustics.Result r = analyze(pcm);
            assertFalse(r.usable);
            assertEquals(0, r.bursts);
            assertArrayEquals(new double[44], r.features(), 0);
            assertEquals(Double.POSITIVE_INFINITY, Acoustics.distance(r, r), 0);
        }
    }

    @Test public void isolatedClickReportsPeakWithoutAnEvent() {
        short[] pcm = new short[RATE];
        pcm[20] = Short.MIN_VALUE;
        Acoustics.Result r = analyze(pcm);
        assertFalse(r.usable);
        assertTrue(r.clipped);
        assertEquals(0, r.peakDb, 0);
    }

    @Test public void stationaryBroadbandNoiseAndFaintInputAreRejected() {
        assertFalse(analyze(noise(1400)).usable);
        short[] faint = new short[RATE];
        tone(faint, 0, 1000, 500, 70);
        assertFalse(analyze(faint).usable);
    }

    @Test public void continuousToneHasExpectedCentroidAndPeak() {
        short[] pcm = new short[8 * RATE];
        tone(pcm, 0, 8000, 1000, 16384);
        Acoustics.Result r = analyze(pcm);
        assertTrue(r.usable);
        assertFalse(r.clipped);
        assertEquals(-6.0206, r.peakDb, .001);
        assertEquals(8, r.durationSeconds, 0);
        assertEquals(8, r.activeSeconds, 0);
        assertEquals(1, r.bursts);
        assertEquals(1000, r.centroidHz, .1);
        assertEquals(0, r.features()[41], .01);
        assertEquals(0, Acoustics.distance(r, r), 0);
    }

    @Test public void gapMergingExcludesPausesFromActiveTime() {
        short[] pcm = new short[RATE];
        tone(pcm, 100, 100, 500, 8000);
        tone(pcm, 240, 100, 500, 8000);
        tone(pcm, 500, 200, 2000, 4000);
        Acoustics.Result r = analyze(pcm);
        assertTrue(r.usable);
        assertEquals(2, r.bursts);
        assertEquals(.4, r.activeSeconds, 1e-8);
        double[] features = r.features();
        assertEquals(1250, features[40], .1);
        assertEquals(750, features[41], .1);
        assertEquals(.2, features[42], 1e-8);
        assertEquals(.16, features[43], 1e-8);
        assertTrue(features[28] > .3);
        features[40] = -1;
        assertEquals(r.centroidHz, r.features()[40], 0);
    }

    @Test public void comparableDespiteDifferentGainPaddingAndBackgroundNoise() {
        short[] source = new short[RATE];
        short[] louder = new short[2 * RATE];
        short[] withNoise = noise(300);
        short[] other = new short[RATE];
        tone(source, 200, 300, 730, 3000);
        tone(louder, 1020, 300, 730, 21000);
        tone(withNoise, 80, 300, 730, 6000);
        tone(other, 200, 300, 1740, 9000);
        Acoustics.Result a = analyze(source);
        Acoustics.Result b = analyze(louder);
        Acoustics.Result c = analyze(withNoise);
        Acoustics.Result d = analyze(other);
        assertEquals(0, Acoustics.distance(a, b), .002);
        assertEquals(.3, c.activeSeconds, 1e-8);
        assertTrue(Acoustics.distance(a, c) < .1);
        assertTrue(Acoustics.distance(a, d) > .5);
        assertTrue(Acoustics.distance(a, d) <= 1);
        assertEquals(Acoustics.distance(a, d), Acoustics.distance(d, a), 0);
    }

    @Test public void alternateSampleRateUsesCorrectTimeAndFrequency() {
        short[] pcm = new short[RATE];
        tone(pcm, 0, 1000, 800, 10000);
        Acoustics.Result r = Acoustics.analyze(pcm, 32000);
        assertEquals(.5, r.activeSeconds, 0);
        assertEquals(1600, r.centroidHz, .1);
    }

    @Test(expected = IllegalArgumentException.class)
    public void invalidSampleRateFailsEarly() {
        Acoustics.analyze(new short[1], 0);
    }
}
