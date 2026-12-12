import ru.dogperevod.app.BarkModel;

/** Runs the exported Android model on the same input stream used for training. */
public final class Verify {
    public static void main(String[] args) throws Exception {
        Features.run(BarkModel::score);
    }
}
