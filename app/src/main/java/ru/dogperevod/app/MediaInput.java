package ru.dogperevod.app;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.CancellationSignal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Reads the first audio track of a document selected by the user. Call off the UI thread. */
final class MediaInput {
    private static final int MAX_PACKET = 1024 * 1024;
    private static final int MAX_INPUT = 48 * MAX_PACKET;
    private static final String INVALID = "Не удалось прочитать звук. Попробуйте WAV, MP3 или MP4 с AAC.";
    // The provider itself can stall inside a native call. Never accumulate blocked workers.
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(
            0, 1, 5, TimeUnit.SECONDS, new SynchronousQueue<>());

    private MediaInput() {}

    static short[] read(Context context, Uri uri) throws IOException {
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            throw new IOException("Выберите аудио или видео в приложении «Файлы».");
        }
        CancellationSignal signal = new CancellationSignal();
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        Future<short[]> job;
        try {
            job = WORKER.submit(() -> extract(resolver, uri, signal));
        } catch (RejectedExecutionException e) {
            throw new IOException("Предыдущий файл ещё обрабатывается. Попробуйте чуть позже.", e);
        }
        try {
            return job.get(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Чтение файла отменено.", e);
        } catch (TimeoutException e) {
            throw new IOException("Файл открывается слишком долго. Выберите запись из памяти телефона.", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            if (cause instanceof SecurityException) {
                throw new IOException("Нет доступа к файлу. Выберите его заново.", cause);
            }
            throw new IOException(INVALID, cause);
        } finally {
            if (!job.isDone()) {
                job.cancel(true);
                signal.cancel();
            }
        }
    }

    private static short[] extract(ContentResolver resolver, Uri uri, CancellationSignal signal)
            throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            try (AssetFileDescriptor file = resolver.openAssetFileDescriptor(uri, "r", signal)) {
                if (file == null) throw new IOException();
                extractor.setDataSource(file);
            } catch (IOException e) {
                throw new IOException(INVALID, e);
            }
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                extractor.selectTrack(i);
                PcmClip.checkFormat(format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)
                        && format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) > MAX_PACKET) {
                    throw new IOException("Аудиоблоки слишком большие. Выберите другой файл.");
                }
                if (MediaFormat.MIMETYPE_AUDIO_RAW.equals(mime)) return raw(extractor, format);
                MediaCodec codec;
                try {
                    codec = MediaCodec.createDecoderByType(mime);
                } catch (IOException e) {
                    throw new IOException("Телефон не поддерживает этот формат звука.", e);
                }
                try {
                    codec.configure(format, null, null, 0);
                    codec.start();
                    return decode(extractor, codec);
                } finally {
                    codec.release();
                }
            }
            throw new IOException("В выбранном файле нет звуковой дорожки.");
        } finally {
            extractor.release();
        }
    }

    private static short[] raw(MediaExtractor extractor, MediaFormat format) throws IOException {
        PcmClip clip = new PcmClip();
        ByteBuffer buffer = ByteBuffer.allocateDirect(MAX_PACKET);
        while (!clip.full()) {
            checkCancelled();
            buffer.clear();
            int bytes = extractor.readSampleData(buffer, 0);
            if (bytes < 0) break;
            buffer.position(0).limit(bytes);
            append(clip, buffer, format);
            if (!extractor.advance()) break;
        }
        return clip.finish();
    }

    private static short[] decode(MediaExtractor extractor, MediaCodec codec) throws IOException {
        PcmClip clip = new PcmClip();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean end = false;
        int remaining = MAX_INPUT;
        while (!clip.full()) {
            checkCancelled();
            int input = end ? -1 : codec.dequeueInputBuffer(1000);
            if (input >= 0) {
                ByteBuffer buffer = codec.getInputBuffer(input);
                if (buffer == null) throw new IOException(INVALID);
                buffer.clear();
                int bytes = extractor.readSampleData(buffer, 0);
                if (bytes < 0) {
                    codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    end = true;
                } else {
                    if (bytes > MAX_PACKET || bytes > remaining) throw new IOException(INVALID);
                    remaining -= bytes;
                    codec.queueInputBuffer(input, 0, bytes, extractor.getSampleTime(), 0);
                    extractor.advance();
                }
            }
            int output = codec.dequeueOutputBuffer(info, end ? 10000 : 0);
            if (output < 0) continue;
            try {
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ByteBuffer buffer = codec.getOutputBuffer(output);
                    if (buffer == null) throw new IOException(INVALID);
                    buffer.position(info.offset).limit(info.offset + info.size);
                    append(clip, buffer, codec.getOutputFormat(output));
                }
            } finally {
                codec.releaseOutputBuffer(output, false);
            }
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
        }
        return clip.finish();
    }

    private static void checkCancelled() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("Чтение файла отменено.");
    }

    private static void append(PcmClip clip, ByteBuffer buffer, MediaFormat format) throws IOException {
        int encoding = format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                ? format.getInteger(MediaFormat.KEY_PCM_ENCODING) : AudioFormat.ENCODING_PCM_16BIT;
        if (encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT) {
            throw new IOException("Выберите файл с 16-битным звуком или звуком AAC.");
        }
        clip.append(buffer, format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT), encoding == AudioFormat.ENCODING_PCM_FLOAT);
    }
}
