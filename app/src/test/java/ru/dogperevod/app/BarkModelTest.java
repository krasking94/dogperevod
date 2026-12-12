package ru.dogperevod.app;

import static org.junit.Assert.*;

import java.util.Random;
import org.junit.Test;

public class BarkModelTest {
    private static final int RATE = 16000;

    @Test public void rejectsSilenceAndAbstainsOnPureTones() {
        short[] pcm = new short[RATE];
        assertEquals(.5, BarkModel.score(Acoustics.analyze(pcm, RATE)), 0);
        for (int hz : new int[]{250, 900, 1000, 4400}) {
            for (int i = 0; i < pcm.length; i++) {
                pcm[i] = (short) (14000 * Math.sin(2 * Math.PI * hz * i / RATE));
            }
            Acoustics.Result r = Acoustics.analyze(pcm, RATE);
            assertTrue(r.usable);
            assertTrue(BarkModel.score(r) > BarkModel.LOW);
            assertTrue(BarkModel.score(r) < BarkModel.HIGH);
        }
    }

    @Test public void scoreRespondsToSpectralDifferencesAndIgnoresUniformGain() {
        double low = scoreSweep(350);
        double high = scoreSweep(3200);
        assertTrue(low >= 0 && low <= 1);
        assertTrue(high >= 0 && high <= 1);
        assertNotEquals(low, high, .01);
    }

    // Synthetic test of the scoring path, with no species or intent label.
    private static double scoreSweep(int startHz) {
        Random random = new Random(7);
        short[] pcm = new short[RATE];
        for (int i = 0; i < RATE / 2; i++) {
            double t = i / (double) RATE;
            double wave = Math.sin(2 * Math.PI * (startHz * t + 600 * t * t));
            pcm[i] = (short) (6000 * wave + 300 * random.nextGaussian());
        }
        Acoustics.Result result = Acoustics.analyze(pcm, RATE);
        assertTrue(result.usable);
        double score = BarkModel.score(result);
        for (int i = 0; i < RATE; i++) pcm[i] *= 2;
        assertEquals(score, BarkModel.score(Acoustics.analyze(pcm, RATE)), 1e-6);
        return score;
    }
}
