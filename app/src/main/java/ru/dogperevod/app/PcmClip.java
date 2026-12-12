package ru.dogperevod.app;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Bounded mono mix, then one resampling pass across all decoder buffers. */
final class PcmClip {
    private static final int SECONDS = 6;
    private static final int TARGET = 16000;
    private static final int RADIUS = 12;
    private static final int RESOLUTION = 512;
    private static final double[] KERNEL = kernel();

    private float[] mono;
    private int rate;
    private int count;

    static void checkFormat(int sampleRate, int channels) throws IOException {
        if (sampleRate < 8000 || sampleRate > 192000 || channels < 1 || channels > 8) {
            throw new IOException("Неподдерживаемая частота записи или число каналов.");
        }
    }

    void append(ByteBuffer data, int sampleRate, int channels, boolean floating) throws IOException {
        checkFormat(sampleRate, channels);
        if (mono == null) {
            rate = sampleRate;
            mono = new float[rate * SECONDS];
        } else if (rate != sampleRate) {
            throw new IOException("Внутри записи меняется частота звука. Выберите другой файл.");
        }
        data.order(ByteOrder.nativeOrder());
        int frameBytes = channels * (floating ? 4 : 2);
        if (data.remaining() % frameBytes != 0) {
            throw new IOException("В файле повреждена звуковая дорожка.");
        }
        while (data.hasRemaining() && !full()) {
            double sum = 0;
            for (int i = 0; i < channels; i++) {
                double amplitude = floating ? data.getFloat() * 32768.0 : data.getShort();
                if (!Double.isFinite(amplitude)) throw new IOException("Повреждённые аудиоданные.");
                sum += Math.max(-32768, Math.min(32767, amplitude));
            }
            mono[count++] = (float) (sum / channels);
        }
    }

    boolean full() {
        return mono != null && count == mono.length;
    }

    short[] finish() throws IOException {
        if (count == 0) throw new IOException("Звуковая дорожка пуста.");
        short[] result = new short[(int) ((long) count * TARGET / rate)];
        if (result.length == 0) throw new IOException("Слишком короткая запись.");
        double step = (double) rate / TARGET;
        double scale = Math.max(1, step);
        double radius = RADIUS * scale;
        for (int i = 0; i < result.length; i++) {
            if (rate == TARGET) {
                result[i] = (short) Math.round(mono[i]);
                continue;
            }
            // Low-pass at the smaller Nyquist frequency before downsampling.
            double center = i * step;
            int first = Math.max(0, (int) Math.ceil(center - radius));
            int last = Math.min(count - 1, (int) (center + radius));
            double sum = 0, total = 0;
            for (int j = first; j <= last; j++) {
                int index = (int) Math.round(Math.abs(center - j) * RESOLUTION / scale);
                double weight = KERNEL[index];
                sum += mono[j] * weight;
                total += weight;
            }
            result[i] = (short) Math.max(-32768, Math.min(32767, Math.round(sum / total)));
        }
        return result;
    }

    /** Hann-windowed sinc. The table includes the endpoint for rounded lookups. */
    private static double[] kernel() {
        double[] table = new double[RADIUS * RESOLUTION + 1];
        table[0] = 1;
        for (int i = 1; i < table.length; i++) {
            double angle = Math.PI * i / RESOLUTION;
            table[i] = Math.sin(angle) / angle * (.5 + .5 * Math.cos(angle / RADIUS));
        }
        return table;
    }
}
