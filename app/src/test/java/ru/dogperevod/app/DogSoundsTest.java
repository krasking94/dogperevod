package ru.dogperevod.app;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static ru.dogperevod.app.DogSounds.Kind;

public class DogSoundsTest {
    private static float[] frame(float dog, int subtype, float score) {
        float[] values = new float[521];
        values[69] = dog;
        values[subtype] = score;
        return values;
    }

    private static Kind decision(float[]... windows) {
        return DogSounds.describe(DogSounds.select(windows));
    }

    @Test public void coversShortRecordingsAndLastPartialHop() {
        assertEquals(1, DogSounds.windowCount(900));
        assertEquals(1, DogSounds.windowCount(15600));
        assertEquals(2, DogSounds.windowCount(15601));
        assertEquals(2, DogSounds.windowCount(15600 + 7680));
        assertEquals(12, DogSounds.windowCount(96000));
        assertEquals(Kind.BARK, decision(frame(.42f, 70, .27f)));
        assertEquals(Kind.UNKNOWN, decision(new float[521]));
    }

    @Test public void rejectsPlausibleAlternativeSourceInTheSameWindow() {
        for (int source : new int[]{0, 19, 20, 21, 76, 93, 94, 96, 106, 107, 132}) {
            float[] mixed = frame(.73f, 70, .53f);
            mixed[source] = .68f;
            assertEquals("rival " + source, Kind.UNKNOWN, decision(mixed));
        }
    }

    @Test public void preservesDominantDogAgainstQuietBackgroundAndSharedLabels() {
        float[] mixed = frame(.82f, 72, .67f);
        mixed[0] = .25f;
        mixed[67] = mixed[68] = 1;
        assertEquals(Kind.HOWL, decision(mixed));
    }

    @Test public void doesNotJoinDogAndSubtypeFromSeparateWindows() {
        float[] generic = frame(.84f, 70, .10f);
        float[] uncertainHowl = frame(.23f, 72, .78f);
        assertEquals(Kind.DOG, decision(generic, uncertainHowl));
        assertEquals(Kind.UNKNOWN, decision(frame(.47f, 75, .11f), uncertainHowl));
    }

    @Test public void selectsOneCleanWindowRegardlessOfOrder() {
        float[] cry = frame(.81f, 74, .77f);
        cry[20] = .85f;
        float[] bark = frame(.67f, 73, .4f);
        assertEquals(Kind.BARK, decision(cry, bark));
        assertEquals(Kind.BARK, decision(bark, cry));
        assertArrayEquals(new float[]{.67f, 0, 0, 0, .4f, 0, 0},
                DogSounds.select(new float[][]{cry, bark}), 0);
    }

    @Test public void treatsBarkSynonymsDifferentlyFromATieBetweenCalls() {
        float[] bark = frame(.8f, 70, .65f);
        bark[73] = .65f;
        assertEquals(Kind.BARK, decision(bark));
        bark[74] = .65f;
        assertEquals(Kind.DOG, decision(bark));
        assertEquals(Kind.WHIMPER, decision(frame(.75f, 75, .34f)));
        assertEquals(Kind.YIP, decision(frame(.7f, 71, .46f)));
    }
}
