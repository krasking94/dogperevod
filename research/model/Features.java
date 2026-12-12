import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.function.ToDoubleFunction;
import ru.dogperevod.app.Acoustics;

/** Feed the Android extractor from a sequence of big-endian mono PCM16 clips. */
public final class Features {
    public static void main(String[] args) throws Exception {
        run(null);
    }

    static void run(ToDoubleFunction<Acoustics.Result> scorer) throws Exception {
        DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(System.out));
        for (int length; (length = in.readInt()) != 0; ) {
            short[] samples = new short[length];
            for (int i = 0; i < length; i++) samples[i] = in.readShort();
            Acoustics.Result r = Acoustics.analyze(samples, 16000);
            if (scorer == null) {
                out.writeDouble(r.usable ? 1 : 0);
                for (double x : r.features()) out.writeDouble(x);
            } else {
                out.writeDouble(scorer.applyAsDouble(r));
            }
        }
        out.flush();
    }
}
