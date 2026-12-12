package ru.dogperevod.app;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class Sound {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService microphone = Executors.newSingleThreadExecutor();
    private volatile int generation;
    private volatile boolean finish;
    private AudioTrack player;
    private Runnable poll;

    /** One foreground sound at a time. Completion is based on actual playback position. */
    void play(short[] src, Runnable done, Runnable failure) {
        cancel();
        try {
            short[] pcm = Signals.quietCopy(src);
            player = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(Signals.RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2).build();
            if (player.write(pcm, 0, pcm.length) != pcm.length) throw new IllegalStateException();
            player.play();
            long deadline = SystemClock.elapsedRealtime() + 2000L + pcm.length * 1000L / Signals.RATE;
            poll = () -> {
                if (player.getPlaybackHeadPosition() >= pcm.length) {
                    cancel();
                    done.run();
                } else if (SystemClock.elapsedRealtime() > deadline) {
                    cancel();
                    failure.run();
                } else {
                    ui.postDelayed(poll, 35);
                }
            };
            ui.postDelayed(poll, 40);
        } catch (RuntimeException e) {
            cancel();
            failure.run();
        }
    }

    @SuppressLint("MissingPermission") // Caller checks RECORD_AUDIO before starting.
    void record(IntConsumer progress, Consumer<short[]> complete, Runnable failure) {
        cancel();
        int epoch = generation;
        finish = false;
        microphone.execute(() -> {
            AudioRecord input = null;
            try {
                int channel = AudioFormat.CHANNEL_IN_MONO;
                int format = AudioFormat.ENCODING_PCM_16BIT;
                int min = AudioRecord.getMinBufferSize(Signals.RATE, channel, format);
                if (min <= 0 || generation != epoch) throw new IllegalStateException();
                input = new AudioRecord(MediaRecorder.AudioSource.MIC, Signals.RATE,
                        channel, format, Math.max(min * 2, 8192));
                input.startRecording();
                if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IllegalStateException();
                }
                short[] pcm = new short[Signals.LIMIT];
                int count = 0;
                while (count < pcm.length && generation == epoch && !finish) {
                    int n = input.read(pcm, count, Math.min(1600, pcm.length - count));
                    if (n <= 0) throw new IllegalStateException();
                    count += n;
                    int current = count;
                    ui.post(() -> { if (generation == epoch) progress.accept(current); });
                }
                input.stop();
                short[] result = Arrays.copyOf(pcm, count);
                ui.post(() -> { if (generation == epoch) complete.accept(result); });
            } catch (RuntimeException e) {
                ui.post(() -> { if (generation == epoch) failure.run(); });
            } finally {
                if (input != null) input.release();
            }
        });
    }

    void finishRecording() { finish = true; }

    void cancel() {
        generation++;
        if (poll != null) ui.removeCallbacks(poll);
        poll = null;
        if (player != null) {
            player.release();
            player = null;
        }
    }

    void close() {
        cancel();
        microphone.shutdownNow();
    }
}
