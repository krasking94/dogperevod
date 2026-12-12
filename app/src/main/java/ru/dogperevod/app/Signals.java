package ru.dogperevod.app;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class Signals {
    static final int RATE = 16000;
    static final int LIMIT = RATE * 6;
    static final int SILENT = 3;
    static final String[] NAMES = {"Голос", "Ко мне", "Место", "Тишина"};
    static final String[] DESCRIPTIONS = {"Один лай", "Два с паузой", "Короткая серия"};
    static final String[] REACTIONS = {"Подала голос", "Подошла ко мне", "Пошла на место",
            "Другая реакция", "Без реакции"};

    private Signals() {}

    static byte[] encode(short[] pcm) {
        ByteBuffer buffer = ByteBuffer.allocate(pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asShortBuffer().put(pcm);
        return buffer.array();
    }

    static short[] decode(byte[] bytes) {
        if (bytes.length % 2 != 0 || bytes.length > LIMIT * 2) throw new IllegalArgumentException();
        short[] out = new short[bytes.length / 2];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out);
        return out;
    }

    static short[] quietCopy(short[] src) {
        int peak = 0;
        double squares = 0;
        for (short value : src) {
            squares += (double) value * value;
            peak = Math.max(peak, Math.abs((int) value));
        }
        double gain = Math.min(1, Math.min(11000.0 / peak, 2400 / Math.sqrt(squares / src.length)));
        short[] out = new short[src.length];
        for (int i = 0; i < src.length; i++) out[i] = (short) Math.round(src[i] * gain);
        return out;
    }

    // Windows for drawing a waveform of the actual clip.
    static float[] waveform(short[] src, int bars) {
        float[] values = new float[bars];
        float max = 1;
        for (int i = 0; i < src.length; i++) {
            int index = i * bars / src.length;
            values[index] = Math.max(values[index], Math.abs((int) src[i]));
            max = Math.max(max, values[index]);
        }
        for (int i = 0; i < bars; i++) values[i] = (float) Math.sqrt(values[i] / max);
        return values;
    }

    static boolean matched(int cue, int reaction) {
        return cue != SILENT && cue == reaction;
    }
}
