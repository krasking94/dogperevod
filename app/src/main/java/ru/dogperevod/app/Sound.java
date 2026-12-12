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

/** Operations start and finish on the UI thread. Only the worker owns the recorder. */
final class Sound {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService microphone = Executors.newSingleThreadExecutor();
    private volatile int generation;
    private volatile boolean finish;
    private AudioTrack player;

    /** One foreground sound at a time. Completion is based on actual playback position. */
    void play(short[] src, Runnable done, Runnable failure) {
        cancel();
        try {
            if (src == null || src.length == 0 || src.length > Signals.LIMIT) {
                throw new IllegalArgumentException();
            }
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
            if (player.write(pcm, 0, pcm.length) != pcm.length ||
                    player.getState() != AudioTrack.STATE_INITIALIZED) throw new IllegalStateException();
            player.play();
            long deadline = SystemClock.elapsedRealtime() + 2000L + pcm.length * 1000L / Signals.RATE;
            int epoch = generation;
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    if (epoch != generation) return;
                    boolean completed;
                    try {
                        completed = player.getPlaybackHeadPosition() >= pcm.length;
                        if (!completed && SystemClock.elapsedRealtime() < deadline) {
                            ui.postDelayed(this, 35);
                            return;
                        }
                    } catch (RuntimeException lostDevice) {
                        completed = false;
                    }
                    cancel();
                    if (completed) done.run();
                    else failure.run();
                }
            }, 40);
        } catch (RuntimeException e) {
            cancel();
            failure.run();
        }
    }

    void record(IntConsumer progress, Consumer<short[]> complete, Runnable failure) {
        record(Signals.RATE, Signals.LIMIT, MediaRecorder.AudioSource.MIC, progress, complete, failure);
    }

    /** Measurement only. Never send wideband samples to the 16 kHz player. */
    void recordWide(boolean unprocessed, IntConsumer progress, Consumer<short[]> complete, Runnable failure) {
        int source = unprocessed ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.MIC;
        record(HighBands.RATE, HighBands.LIMIT, source, progress, complete, failure);
    }

    private void record(int rate, int limit, int source, IntConsumer progress,
                        Consumer<short[]> complete, Runnable failure) {
        cancel();
        int epoch = generation;
        finish = false;
        microphone.execute(() -> {
            if (generation != epoch) return;
            try {
                short[] result = capture(epoch, rate, limit, source, progress);
                ui.post(() -> { if (generation == epoch) complete.accept(result); });
            } catch (RuntimeException e) {
                ui.post(() -> { if (generation == epoch) failure.run(); });
            }
        });
    }

    @SuppressLint("MissingPermission") // Caller checks RECORD_AUDIO before starting.
    private short[] capture(int epoch, int rate, int limit, int source, IntConsumer progress) {
        int channel = AudioFormat.CHANNEL_IN_MONO;
        int format = AudioFormat.ENCODING_PCM_16BIT;
        int min = AudioRecord.getMinBufferSize(rate, channel, format);
        if (min <= 0) throw new IllegalStateException();
        AudioRecord input = new AudioRecord(source, rate, channel, format, Math.max(min * 2, rate / 2));
        try {
            if (input.getState() != AudioRecord.STATE_INITIALIZED || input.getSampleRate() != rate) {
                throw new IllegalStateException();
            }
            if (generation != epoch || finish) return new short[0];
            input.startRecording();
            if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException();
            }
            short[] pcm = new short[limit];
            int count = 0, reported = 0;
            long deadline = SystemClock.elapsedRealtime() + 2000L + pcm.length * 1000L / rate;
            while (count < pcm.length && generation == epoch && !finish) {
                // Never wait on a stalled microphone when the activity is paused or cancelled.
                int n = input.read(pcm, count, pcm.length - count, AudioRecord.READ_NON_BLOCKING);
                if (n < 0 || SystemClock.elapsedRealtime() >= deadline) throw new IllegalStateException();
                if (n == 0) {
                    SystemClock.sleep(10);
                    continue;
                }
                count += n;
                if (count - reported >= rate / 10 || count == pcm.length) {
                    int current = count;
                    reported = current;
                    ui.post(() -> { if (generation == epoch) progress.accept(current); });
                }
            }
            input.stop();
            return count == pcm.length ? pcm : Arrays.copyOf(pcm, count);
        } finally {
            input.release();
        }
    }

    void finishRecording() { finish = true; }

    void cancel() {
        generation++;
        ui.removeCallbacksAndMessages(null);
        if (player != null) {
            AudioTrack track = player;
            player = null;
            try {
                track.release();
            } catch (RuntimeException lostDevice) {
                // The audio service may have already invalidated this track.
            }
        }
    }

    void close() {
        cancel();
        microphone.shutdownNow();
    }
}
