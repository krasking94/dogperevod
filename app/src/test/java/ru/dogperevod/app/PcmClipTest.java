package ru.dogperevod.app;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;

public class PcmClipTest {
    private static ByteBuffer buffer(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.nativeOrder());
    }

    private static ByteBuffer tone(int rate, int hz, int length) {
        ByteBuffer data = buffer(length * 2);
        for (int i = 0; i < length; i++) {
            data.putShort((short) Math.round(16384 * Math.sin(2 * Math.PI * hz * i / rate)));
        }
        return flipped(data);
    }

    private static ByteBuffer flipped(ByteBuffer data) {
        data.flip();
        return data;
    }

    @Test public void mixesStereoRespectingPositionAndLimit() throws IOException {
        ByteBuffer data = buffer(16);
        data.putInt(10).putShort((short) 1500).putShort((short) -500);
        data.putShort(Short.MIN_VALUE).putShort(Short.MIN_VALUE).putInt(20);
        data.position(4).limit(12);
        PcmClip clip = new PcmClip();
        clip.append(data, 16000, 2, false);
        assertArrayEquals(new short[]{500, Short.MIN_VALUE}, clip.finish());
    }

    @Test public void handlesFloatAndSaturation() throws IOException {
        PcmClip clip = new PcmClip();
        clip.append(flipped(buffer(16).putFloat(-2).putFloat(.5f).putFloat(0).putFloat(1)),
                16000, 1, true);
        assertArrayEquals(new short[]{Short.MIN_VALUE, 16384, 0, Short.MAX_VALUE}, clip.finish());
    }

    @Test public void preservesTimingAndPitchAcrossOddBufferBoundaries() throws IOException {
        for (int rate : new int[]{8000, 11025, 16000, 22050, 44100, 48000, 96000, 192000}) {
            ByteBuffer data = tone(rate, 650, rate);
            PcmClip clip = new PcmClip();
            while (data.hasRemaining()) {
                data.limit(Math.min(data.capacity(), data.position() + 514));
                clip.append(data, rate, 1, false);
                data.limit(data.capacity());
            }
            short[] out = clip.finish();
            assertEquals(16000, out.length);
            double power = 0;
            for (int i = 50; i < out.length - 50; i++) {
                double error = out[i] - 16384 * Math.sin(2 * Math.PI * 650 * i / 16000);
                power += error * error;
            }
            assertTrue("Resampling error at " + rate, Math.sqrt(power / 15900) < 30);
        }
    }

    @Test public void attenuatesAboveNyquistInsteadOfAliasing() throws IOException {
        PcmClip clip = new PcmClip();
        clip.append(tone(48000, 12000, 48000), 48000, 1, false);
        short[] out = clip.finish();
        for (int i = 30; i < out.length - 30; i++) assertTrue(Math.abs(out[i]) < 30);
    }

    @Test public void boundsLengthEvenWhenFinalBufferExceedsLimit() throws IOException {
        PcmClip clip = new PcmClip();
        clip.append(tone(44100, 500, 44100 * 7), 44100, 1, false);
        assertTrue(clip.full());
        assertEquals(96000, clip.finish().length);
    }

    @Test public void rejectsTruncationBadSamplesAndChangingRate() throws IOException {
        assertThrows(IOException.class, () -> new PcmClip().finish());
        assertThrows(IOException.class, () -> PcmClip.checkFormat(Integer.MAX_VALUE, 1));
        assertThrows(IOException.class, () -> PcmClip.checkFormat(16000, 0));
        assertThrows(IOException.class, () -> PcmClip.checkFormat(16000, 10));
        assertThrows(IOException.class, () -> new PcmClip().append(buffer(3), 48000, 1, false));
        assertThrows(IOException.class, () -> new PcmClip().append(
                flipped(buffer(4).putFloat(Float.NaN)), 16000, 1, true));
        PcmClip clip = new PcmClip();
        clip.append(buffer(8), 16000, 1, false);
        assertThrows(IOException.class, () -> clip.append(buffer(8), 44100, 1, false));
    }
}
