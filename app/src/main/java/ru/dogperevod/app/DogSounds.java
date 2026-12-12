package ru.dogperevod.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import org.tensorflow.lite.Interpreter;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

/** On-device YAMNet. The label indices are from yamnet_label_list.txt inside this model. */
final class DogSounds implements AutoCloseable {
    private static final int FRAME = 15600, HOP = 7680, CLASSES = 521;
    private final Interpreter network;
    private final ByteBuffer input = allocate(FRAME);
    private final ByteBuffer output = allocate(CLASSES);

    private static ByteBuffer allocate(int length) {
        return ByteBuffer.allocateDirect(Float.BYTES * length).order(ByteOrder.nativeOrder());
    }

    DogSounds(Context context) throws IOException {
        try (AssetFileDescriptor fd = context.getAssets().openFd("yamnet.tflite");
             FileInputStream stream = fd.createInputStream()) {
            ByteBuffer file = stream.getChannel().map(FileChannel.MapMode.READ_ONLY,
                    fd.getStartOffset(), fd.getLength());
            network = new Interpreter(file, new Interpreter.Options().setNumThreads(2));
            if (network.getInputTensor(0).numElements() != FRAME ||
                    network.getOutputTensor(0).numElements() != CLASSES) {
                close();
                throw new IOException("Unexpected audio model");
            }
        }
    }

    /** Max across windows for Dog, Bark, Yip, Howl, Bow-wow, Growling and Whimper. */
    float[] classify(short[] pcm) {
        float[] peaks = new float[7];
        int last = Math.max(0, pcm.length - FRAME);
        for (int start = 0; ; start = Math.min(start + HOP, last)) {
            input.clear();
            for (int i = 0; i < FRAME; i++)
                input.putFloat(start + i < pcm.length ? pcm[start + i] / 32768f : 0f);
            input.rewind();
            output.clear();
            network.run(input, output);
            for (int i = 0; i < peaks.length; i++)
                peaks[i] = Math.max(peaks[i], output.getFloat((69 + i) * Float.BYTES));
            if (start == last) return peaks;
        }
    }

    enum Kind {
        UNKNOWN("Тип звука неясен"), DOG("Похоже на звук собаки"), BARK("Похоже на лай"),
        YIP("Похоже на взвизгивание"), HOWL("Похоже на вой"),
        GROWL("Похоже на рычание"), WHIMPER("Похоже на скуление");
        final String text;
        Kind(String text) { this.text = text; }
    }

    static Kind describe(float[] peaks) {
        if (peaks[0] < .40f) return Kind.UNKNOWN;
        Kind[] kinds = {Kind.DOG, Kind.BARK, Kind.YIP, Kind.HOWL, Kind.BARK, Kind.GROWL, Kind.WHIMPER};
        int strongest = 1;
        for (int i = 2; i < peaks.length; i++) if (peaks[i] > peaks[strongest]) strongest = i;
        if (peaks[strongest] < .25f) return Kind.DOG;
        for (int i = 1; i < peaks.length; i++) {
            if (kinds[i] != kinds[strongest] && peaks[i] == peaks[strongest]) return Kind.DOG;
        }
        return kinds[strongest];
    }

    @Override public void close() { network.close(); }
}
