package ru.dogperevod.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import org.tensorflow.lite.Interpreter;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.Arrays;

/** On-device YAMNet. The label indices are from yamnet_label_list.txt inside this model. */
final class DogSounds implements AutoCloseable {
    private static final int FRAME = 15600, HOP = 7680, CLASSES = 521;
    private static final int DOG = 69, DOG_LABELS = 7;
    private static final float DOG_MIN = .40f, SUBTYPE_MIN = .25f, GENERIC_MIN = .65f;
    private static final float MARGIN = .15f;
    // Competing sources, excluding shared parent labels Animal and Domestic animals.
    // The "Whimper" at 21 belongs to human vocalizations. "Whimper (dog)" is 75.
    private static final int[] RIVALS = {
            0, 6, 11, 13, 19, 20, 21, 22, 24, 42, 44, // voice, crying, singing, cough, sneeze
            76, 78, 80, 81, 93, 94, 95, 96, 106, 107, // cats, livestock, poultry, birds
            132 // music
    };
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

    /** One window's Dog, Bark, Yip, Howl, Bow-wow, Growling and Whimper scores. */
    float[] classify(short[] pcm) {
        float[][] windows = new float[windowCount(pcm.length)][CLASSES];
        for (int index = 0; index < windows.length; index++) {
            int start = Math.min(index * HOP, Math.max(0, pcm.length - FRAME));
            input.clear();
            for (int i = 0; i < FRAME; i++)
                input.putFloat(start + i < pcm.length ? pcm[start + i] / 32768f : 0f);
            input.rewind();
            output.clear();
            network.run(input, output);
            output.rewind();
            output.asFloatBuffer().get(windows[index]);
        }
        return select(windows);
    }

    static int windowCount(int length) {
        return 1 + (Math.max(0, length - FRAME) + HOP - 1) / HOP;
    }

    /** Never borrow a subtype from another moment. Reject ambiguous sources locally,
     * so a person speaking elsewhere in the recording need not suppress a clean bark.
     * A six-second clip has at most twelve windows. The rank is not a probability. */
    static float[] select(float[][] windows) {
        float[] best = null;
        float rank = 0;
        for (float[] frame : windows) {
            float dog = frame[DOG];
            if (!(dog >= DOG_MIN)) continue;
            float rival = 0;
            for (int index : RIVALS) rival = Math.max(rival, frame[index]);
            if (!(dog >= rival + MARGIN)) continue;
            float type = 0;
            for (int i = 1; i < DOG_LABELS; i++) type = Math.max(type, frame[DOG + i]);
            // A generic dog score needs stronger evidence without a specific call.
            if (type < SUBTYPE_MIN && dog < GENERIC_MIN) continue;
            float score = (dog - rival) * (1 + type);
            if (score > rank) {
                rank = score;
                best = frame;
            }
        }
        return best == null ? new float[DOG_LABELS] : Arrays.copyOfRange(best, DOG, DOG + DOG_LABELS);
    }

    enum Kind {
        UNKNOWN("Тип звука неясен"), DOG("Похоже на звук собаки"), BARK("Похоже на лай"),
        YIP("Похоже на взвизгивание"), HOWL("Похоже на вой"),
        GROWL("Похоже на рычание"), WHIMPER("Похоже на скуление");
        final String text;
        Kind(String text) { this.text = text; }
    }

    static Kind describe(float[] peaks) {
        if (peaks[0] < DOG_MIN) return Kind.UNKNOWN;
        Kind[] kinds = {Kind.DOG, Kind.BARK, Kind.YIP, Kind.HOWL, Kind.BARK, Kind.GROWL, Kind.WHIMPER};
        int strongest = 1;
        for (int i = 2; i < peaks.length; i++) if (peaks[i] > peaks[strongest]) strongest = i;
        if (peaks[strongest] < SUBTYPE_MIN) return peaks[0] >= GENERIC_MIN ? Kind.DOG : Kind.UNKNOWN;
        for (int i = 1; i < peaks.length; i++) {
            if (kinds[i] != kinds[strongest] && peaks[i] == peaks[strongest]) return Kind.DOG;
        }
        return kinds[strongest];
    }

    @Override public void close() { network.close(); }
}
