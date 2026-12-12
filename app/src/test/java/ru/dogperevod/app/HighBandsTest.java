package ru.dogperevod.app;

import org.junit.Test;
import java.util.Arrays;

import static org.junit.Assert.*;

public class HighBandsTest {
    // Numerical test vectors only, never sent to the speaker.
    private static short[] tone(int hz, int peak, int length) {
        short[] values = new short[length];
        for (int i = 0; i < length; i++) {
            values[i] = (short) Math.round(peak * Math.sin(2 * Math.PI * hz * i / HighBands.RATE));
        }
        return values;
    }

    @Test public void resolvesEachBandAndNormalizesWindowPower() {
        int[] frequencies = {983, 18_750, 21_111};
        for (int i = 0; i < frequencies.length; i++) {
            HighBands.Result result = HighBands.analyze(tone(frequencies[i], 16_384, 48_000));
            assertTrue(result.usable);
            assertFalse(result.clipped);
            double[] db = {result.lowDb, result.highDb, result.ultraDb};
            for (int j = 0; j < db.length; j++) {
                if (i == j) assertEquals(-9.0309, db[j], .01);
                else assertTrue(db[j] < -90);
            }
        }
    }

    @Test public void measuresMixedTonesWithoutNormalizingToLoudestBand() {
        short[] low = tone(1000, 16_384, 48_000);
        short[] high = tone(19_000, 8192, 48_000);
        short[] ultra = tone(21_000, 4096, 48_000);
        for (int i = 0; i < low.length; i++) low[i] += high[i] + ultra[i];
        HighBands.Result x = HighBands.analyze(low);
        assertEquals(-9.0309, x.lowDb, .01);
        assertEquals(-15.0515, x.highDb, .01);
        assertEquals(-21.0721, x.ultraDb, .01);
    }

    @Test public void sumsSharedBoundaryOnlyOnce() {
        HighBands.Result x = HighBands.analyze(tone(20_000, 16_384, 48_000));
        double sum = Math.pow(10, x.highDb / 10) + Math.pow(10, x.ultraDb / 10);
        assertEquals(.125, sum, .0001);
    }

    @Test public void silenceDcAndShortFragmentsHaveFiniteFloor() {
        short[] dc = new short[48_000];
        Arrays.fill(dc, (short) 1700);
        for (short[] samples : new short[][] {
                new short[0], new short[48_000], dc, tone(21_000, 16_384, 3839)}) {
            HighBands.Result x = HighBands.analyze(samples);
            assertFalse(x.usable);
            assertEquals(HighBands.FLOOR_DB, x.lowDb, 0);
            assertEquals(HighBands.FLOOR_DB, x.highDb, 0);
            assertEquals(HighBands.FLOOR_DB, x.ultraDb, 0);
        }
        assertTrue(HighBands.analyze(tone(21_000, 16_384, 3840)).usable);
    }

    @Test public void flagsBothClippingPolaritiesEvenInIncompleteFinalFrame() {
        for (short value : new short[]{Short.MIN_VALUE, Short.MAX_VALUE}) {
            short[] pcm = tone(300, 8000, 3850);
            pcm[pcm.length - 1] = value;
            assertTrue(HighBands.analyze(pcm).clipped);
        }
    }

    @Test public void sixSecondsOfDataFitAndLongerInputIsRefused() {
        HighBands.Result x = HighBands.analyze(tone(21_000, 16_384, 288_000));
        assertEquals(6, x.durationSeconds, 0);
        assertEquals(-9.0309, x.ultraDb, .01);
        assertThrows(IllegalArgumentException.class, () -> HighBands.analyze(new short[288_001]));
    }
}
