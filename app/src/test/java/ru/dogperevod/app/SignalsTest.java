package ru.dogperevod.app;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.File;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

public class SignalsTest {
    @Test public void littleEndianAudioRoundTrip() {
        short[] pcm = {0, 1, -1, 1234, -32768, 32767};
        byte[] encoded = Signals.encode(pcm);
        assertEquals(1, encoded[2]);
        assertArrayEquals(pcm, Signals.decode(encoded));
    }

    @Test public void silenceIsAControlNotASuccess() {
        for (int i = 0; i < 11; i++) assertFalse(Cue.matched(Cue.SILENT, i));
        assertTrue(Cue.matched(2, 2));
        assertFalse(Cue.matched(2, 0));
    }

    @Test public void limitsLevelAndDoesNotAmplify() {
        short[] small = {0, 250, 10, -750};
        assertArrayEquals(small, Signals.quietCopy(small));
        short[] strong = Signals.quietCopy(new short[]{32767, -32768, 32000});
        assertTrue(Math.abs(strong[1]) < 2500);
        assertEquals(1, Signals.waveform(new short[]{Short.MIN_VALUE, 0}, 2)[0], .001);
    }

    @Test public void builtInCuesHaveDistinctBoundedAudio() throws Exception {
        Set<Integer> hashes = new HashSet<>();
        for (Cue cue : Cue.values()) {
            String name = cue.name().toLowerCase(java.util.Locale.ROOT);
            byte[] content = Files.readAllBytes(new File("src/main/res/raw/cue_" + name + ".pcm").toPath());
            short[] pcm = Signals.decode(content);
            assertTrue(pcm.length > Signals.RATE / 5 && pcm.length < Signals.RATE * 2);
            assertTrue(Acoustics.analyze(pcm, Signals.RATE).usable);
            for (short x : pcm) assertTrue(Math.abs((int) x) <= 11000);
            assertTrue(hashes.add(java.util.Arrays.hashCode(content)));
        }
    }
}
