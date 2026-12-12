package ru.dogperevod.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.res.AssetManager;
import android.os.Bundle;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Runs the exact APK model, optionally with fixtures in the separate test APK. */
public final class CheckRunner extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        Bundle output = new Bundle();
        try (DogSounds model = new DogSounds(getTargetContext())) {
            int[] resources = {R.raw.cue_voice, R.raw.cue_come, R.raw.cue_place};
            for (int i = 0; i < resources.length; i++) {
                try (InputStream in = getTargetContext().getResources().openRawResource(resources[i])) {
                    check(model, "cue" + i, in);
                }
            }
            AssetManager assets = getContext().getAssets();
            String[] fixtures = assets.list("samples");
            if (fixtures == null) throw new IOException("Asset scan failed");
            for (String file : fixtures) {
                if (!file.endsWith(".pcm")) continue;
                try (InputStream in = assets.open("samples/" + file)) {
                    check(model, file, in);
                }
            }
            output.putString("checked", "3 cues + " + fixtures.length + " samples");
            finish(Activity.RESULT_OK, output);
        } catch (Throwable e) {
            output.putString("failure", Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED, output);
        }
    }

    private void check(DogSounds model, String name, InputStream in) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        short[] samples = Signals.decode(out.toByteArray());
        if (samples.length == 0) throw new IOException("Empty " + name);
        boolean usable = Acoustics.analyze(samples, Signals.RATE).usable;
        float[] peaks = model.classify(samples);
        StringBuilder row = new StringBuilder(name).append(',').append(usable ? 1 : 0);
        for (float peak : peaks) {
            if (!Float.isFinite(peak) || peak < 0 || peak > 1) throw new AssertionError(name);
            row.append(String.format(Locale.US, ",%.5f", peak));
        }
        row.append(',').append(usable ? DogSounds.describe(peaks).name() : "EMPTY");
        Bundle update = new Bundle();
        update.putString("sample", row.toString());
        sendStatus(1, update);
    }
}
