package ru.dogperevod.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static ru.dogperevod.app.Signals.*;

public final class MainActivity extends Ui {
    private static final int MIC = 10, IMPORT = 11, EXPORT = 12;
    private static final int[] RAW = {R.raw.cue_voice, R.raw.cue_come, R.raw.cue_place};
    private static final Locale RU = Locale.forLanguageTag("ru");
    private final Sound sound = new Sound();
    private final Random random = new Random();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<Long, Acoustics.Result> cache = new HashMap<>();
    private final short[][] cues = new short[3][];
    private final long[] sources = new long[3];
    private Journal db;
    private boolean playing, recording, reading;
    private int task;
    private short[] sample;
    private Acoustics.Result result;
    private String match;
    private String verdict;
    private AlertDialog dialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        db = new Journal(this);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        if (state != null) tab = state.getInt("tab");
        if (getLastNonConfigurationInstance() instanceof short[]) {
            analyze((short[]) getLastNonConfigurationInstance());
        } else render();
    }

    @Override public Object onRetainNonConfigurationInstance() { return sample; }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("tab", tab);
        super.onSaveInstanceState(out);
    }

    @Override protected void onPause() {
        super.onPause();
        boolean refresh = recording || playing;
        if (playing && dialog != null && dialog.isShowing()) dialog.dismiss();
        sound.cancel();
        playing = recording = false;
        if (refresh) render();
    }

    @Override protected void onDestroy() {
        task++;
        if (dialog != null) dialog.dismiss();
        sound.close();
        worker.execute(db::close);
        worker.shutdown();
        super.onDestroy();
    }

    private void render() {
        shell();
        if (tab == 0) commands();
        else if (tab == 1) listen();
        else history();
    }

    @Override void navigate(int destination) {
        if (reading) { toast("Подождите, идёт разбор звука"); return; }
        if (tab == destination) return;
        sound.cancel();
        playing = recording = false;
        tab = destination;
        render();
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }

    private void show(AlertDialog.Builder builder) {
        dialog = builder.create();
        dialog.show();
    }

    private void message(String title, String body) {
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("Понятно", null));
    }

    @Override void help() {
        if (playing || recording) return;
        show(new AlertDialog.Builder(this).setTitle("Как провести пробу")
                .setMessage("Три кнопки включают разные записи лая. Их значения выбраны для опыта. " +
                        "Собака может не знать их или реагировать просто на чужой лай.\n\n" +
                        "1. Выберите спокойное место. Начните тихо, держите телефон подальше от ушей. " +
                        "Прекратите при испуге, напряжении или возбуждении.\n\n" +
                        "2. Нажмите один раз. Не говорите и не показывайте жестов. За пять секунд отметьте первое действие. " +
                        "В случайной пробе иногда будет тишина.\n\n" +
                        "3. Для обучения после звука покажите знакомый жест и сразу поощрите нужное действие. " +
                        "Отметьте подсказку. Проверяйте без неё отдельно. Не полагайтесь на телефон возле дороги.\n\n" +
                        "В «Разборе» можно записать лай своей собаки, подписать ситуацию и заменить им любой сигнал. " +
                        "Сохранённые записи остаются на устройстве.")
                .setPositiveButton("Понятно", null)
                .setNeutralButton("Источники", (d, i) -> message("Об аудио",
                        "Обрезка, приведение к 16 кГц и выравнивание уровня. Все три оригинала на Freesound под CC0.\n\n" +
                        "Голос · nfrae · 100032\nКо мне · UnderlinedDesigns · 191687\nМесто · davidmenke · 231762\n\n" +
                        "Сигналы и резервная модель используют ESC-10, Karol J. Piczak, CC BY 3.0. " +
                        "creativecommons.org/licenses/by/3.0/\n\nОсновной анализ · Google YAMNet и LiteRT. " +
                        "Apache 2.0, apache.org/licenses/LICENSE-2.0\n\nДанные, авторы и проверка модели\n" +
                        "github.com/krasking94/dogperevod/tree/main/research")));
    }

    private short[] builtIn(int index) {
        try (InputStream in = getResources().openRawResource(RAW[index])) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return decode(out.toByteArray());
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    private void commands() {
        hero("Команды", "Звучит только лай. Начните с низкой громкости.", SUN);
        List<Journal.Clip> clips = db.clips();
        add(page, label("Подать сигнал", 20, INK, true), 21);
        for (int i = 0; i < 3; i++) {
            final int cue = i;
            String detail = DESCRIPTIONS[i];
            sources[i] = 0;
            for (Journal.Clip clip : clips) {
                if (clip.binding == i) {
                    sources[i] = clip.id;
                    detail = "Моя запись №" + clip.id;
                }
            }
            cues[i] = sources[i] == 0 ? builtIn(i) : db.audio(sources[i]);
            LinearLayout item = add(page, row(), 11);
            action(item, WHITE, 22, () -> trial(cue, false));
            pad(item, 14, 15);
            item.addView(icon(ICONS[i], ACCENTS[i], PALE[i], 26, 50));
            LinearLayout copy = flex(item, column());
            copy.setPadding(dp(13), 0, dp(6), 0);
            add(copy, label(NAMES[i], 20, INK, true), 0);
            add(copy, label(detail, 13, MUTED, false), 4);
            if (getResources().getConfiguration().screenWidthDp >= 360 &&
                    getResources().getConfiguration().fontScale <= 1.15f) {
                Wave wave = new Wave(cues[i], ACCENTS[i], 21);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(68), dp(34));
                params.rightMargin = dp(12);
                item.addView(wave, params);
            }
            item.addView(icon(R.drawable.ic_play, WHITE, INK, 20, 42));
        }
        LinearLayout probe = add(page, row(), 14);
        action(probe, LILAC, 18, () -> trial(random.nextInt(4), true));
        pad(probe, 13, 11);
        probe.addView(icon(R.drawable.ic_random, BLUE, 0, 23, 34));
        TextView name = flex(probe, label("Случайная проба", 16, BLUE, true));
        pad(name, 8, 0);
        probe.addView(icon(R.drawable.ic_chevron, BLUE, 0, 18, 28));
        note(page, "Собаке нужно выучить сигналы. В случайной пробе иногда будет тишина для сравнения.", 12);
    }

    private void trial(int cue, boolean blind) {
        if (playing) return;
        if (getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            toast("Включите тихий звук мультимедиа");
            return;
        }
        playing = true;
        long at = System.currentTimeMillis();
        long clip = cue == SILENT ? 0 : sources[cue];
        short[] audio = cue == SILENT ? new short[RATE] : cues[cue];
        LinearLayout box = column();
        pad(box, 20, 8);
        TextView status = add(box, label("Идёт проба…", 16, INK, true), 8);
        CheckBox assisted = new CheckBox(this);
        assisted.setText("Была подсказка или жест");
        assisted.setTextColor(INK);
        assisted.setSoundEffectsEnabled(false);
        if (!blind) add(box, assisted, 6);
        for (int i = 0; i < REACTIONS.length; i++) {
            int response = i;
            TextView choice = button(REACTIONS[i], LILAC, BLUE, () -> {
                if (playing) return;
                db.trial(at, cue, clip, blind, assisted.isChecked(), response);
                dialog.dismiss();
                toast("В журнале · " + NAMES[cue] + " → " + REACTIONS[response]);
            });
            choice.setEnabled(false);
            choice.setAlpha(.45f);
            add(box, choice, 6);
        }
        android.widget.ScrollView sheet = new android.widget.ScrollView(this);
        sheet.addView(box);
        show(new AlertDialog.Builder(this).setTitle(blind ? "Случайная проба" : "Сигнал «" + NAMES[cue] + "»")
                .setView(sheet).setNegativeButton("Отменить", null));
        dialog.setOnDismissListener(d -> {
            if (playing) { sound.cancel(); playing = false; }
        });
        sound.play(audio, () -> {
            playing = false;
            status.setText("Первое действие за 5 секунд");
            for (int i = 1; i < box.getChildCount(); i++) {
                box.getChildAt(i).setEnabled(true);
                box.getChildAt(i).setAlpha(1f);
            }
        }, () -> {
            playing = false;
            dialog.dismiss();
            toast("Не удалось воспроизвести сигнал");
        });
    }

    private void play(short[] samples) {
        if (playing) { sound.cancel(); playing = false; render(); return; }
        playing = true;
        render();
        sound.play(samples, () -> { playing = false; render(); }, () -> {
            playing = false;
            render();
            toast("Не удалось воспроизвести звук");
        });
    }

    private void listen() {
        title("Разбор звука");
        if (reading) {
            add(page, new ProgressBar(this), 30);
            note(page, "Сравниваю с записями…", 14);
            return;
        }
        if (recording) {
            LinearLayout box = card(20);
            add(box, label("Слушаю…", 22, RED, true), 0);
            TextView count = note(box, "До 6 секунд", 12);
            ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            progress.setMax(LIMIT);
            add(box, progress, 17);
            add(box, button("Завершить запись", RED, WHITE, sound::finishRecording), 24);
            add(box, button("Отменить", BG, MUTED, () -> {
                sound.cancel();
                recording = false;
                render();
            }), 8);
            sound.record(n -> {
                count.setText(String.format(RU, "%.1f из 6 с", n / (double) RATE));
                progress.setProgress(n);
            }, pcm -> {
                recording = false;
                analyze(pcm);
            }, () -> {
                recording = false;
                render();
                message("Микрофон недоступен", "Проверьте доступ в настройках и закройте приложения, которые записывают звук.");
            });
            return;
        }
        if (sample != null && result != null) report();
        else {
            note(page, "Запишите лай или выберите файл. Для сравнения подойдут первые 6 секунд звука.", 9);
            LinearLayout box = card(17);
            box.setGravity(android.view.Gravity.CENTER);
            android.widget.ImageView mic = icon(R.drawable.ic_mic, BLUE, LILAC, 40, 84);
            action(mic, LILAC, 42, this::startRecording);
            pad(mic, 22, 22);
            box.addView(mic);
            add(box, button("Записать собаку", BLUE, WHITE, this::startRecording), 18);
            add(box, button("Выбрать аудио или видео", LILAC, BLUE, this::openFile), 10);
            note(page, "Разбор идёт на телефоне. Запись попадёт в коллекцию только после сохранения.", 14);
        }
        List<Journal.Clip> clips = db.clips();
        add(page, label("Мои записи  ·  " + clips.size(), 20, INK, true), 23);
        if (clips.isEmpty()) note(page, "Сохраните примеры и подпишите ситуации, например «У двери» или «Во время игры».", 9);
        if (playing) add(page, button("Остановить звук", INK, WHITE, () -> play(null)), 10);
        for (Journal.Clip clip : clips) {
            LinearLayout item = add(page, row(), 10);
            action(item, WHITE, 18, () -> clipMenu(clip));
            pad(item, 14, 12);
            LinearLayout text = flex(item, column());
            add(text, label(clip.label, 17, INK, true), 0);
            add(text, label("№" + clip.id + "  ·  " + date(clip.time), 13, MUTED, false), 4);
            if (clip.binding >= 0) add(text, label("Сигнал «" + NAMES[clip.binding] + "»", 14, BLUE, true), 5);
            item.addView(icon(R.drawable.ic_chevron, BLUE, LILAC, 18, 36));
        }
    }

    private void startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
            return;
        }
        sound.cancel();
        playing = false;
        recording = true;
        render();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(requestCode, perms, grants);
        if (requestCode != MIC) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) startRecording();
        else show(new AlertDialog.Builder(this).setTitle("Нет доступа к микрофону")
                .setMessage("Разрешите запись в настройках или выберите готовый файл. Команды доступны без микрофона.")
                .setPositiveButton("Настройки", (d, i) -> startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Закрыть", null));
    }

    private void openFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
        startActivityForResult(intent, IMPORT);
    }

    @Override protected void onActivityResult(int request, int code, Intent data) {
        super.onActivityResult(request, code, data);
        if (code != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == IMPORT) {
            reading = true;
            render();
            int epoch = ++task;
            worker.execute(() -> {
                try {
                    short[] pcm = MediaInput.read(this, uri);
                    runOnUiThread(() -> { if (task == epoch) analyze(pcm); });
                } catch (IOException | RuntimeException e) {
                    runOnUiThread(() -> {
                        if (task != epoch) return;
                        reading = false;
                        render();
                        message("Не удалось прочитать файл", e instanceof IOException && e.getMessage() != null
                                ? e.getMessage() : "Попробуйте WAV, MP3 или видео MP4 со звуком.");
                    });
                }
            });
        } else if (request == EXPORT) {
            worker.execute(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException();
                    db.export(out);
                } catch (IOException | RuntimeException e) {
                    runOnUiThread(() -> toast("Ошибка сохранения CSV"));
                    return;
                }
                runOnUiThread(() -> toast("Журнал сохранён в CSV"));
            });
        }
    }

    private void analyze(short[] pcm) {
        sample = pcm;
        result = null;
        reading = true;
        render();
        int epoch = ++task;
        worker.execute(() -> {
            Acoustics.Result fresh = Acoustics.analyze(pcm, RATE);
            String audioType = fresh.usable ? classify(pcm, fresh) : null;
            double best = Double.POSITIVE_INFINITY;
            String nearest = null;
            if (fresh.usable) {
                for (Journal.Clip clip : db.clips()) {
                    if (Thread.currentThread().isInterrupted()) return;
                    Acoustics.Result other = cache.computeIfAbsent(clip.id,
                            id -> Acoustics.analyze(db.audio(id), RATE));
                    double dist = Acoustics.distance(fresh, other);
                    if (dist < best) {
                        best = dist;
                        nearest = clip.label + " · №" + clip.id;
                    }
                }
            }
            String suggestion = best <= .23 ? nearest : null;
            runOnUiThread(() -> {
                if (epoch != task) return;
                reading = false;
                result = fresh;
                verdict = audioType;
                match = suggestion;
                render();
            });
        });
    }

    private String classify(short[] pcm, Acoustics.Result features) {
        try (DogSounds detector = new DogSounds(this)) {
            return DogSounds.describe(detector.classify(pcm)).text;
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            double score = BarkModel.score(features);
            String estimate = score >= BarkModel.HIGH ? "Похоже на лай" :
                    score <= BarkModel.LOW ? "Мало похоже на лай" : "Неясно, есть ли лай";
            return estimate + " · упрощённый разбор";
        }
    }

    private void report() {
        LinearLayout box = card(14);
        if (!result.usable) {
            add(box, label("Нет чёткого звука", 20, INK, true), 0);
            note(box, "Фрагмент слишком тихий, короткий или с ровным фоном. Попробуйте ещё раз.", 8);
        } else {
            add(box, label(verdict, 22, INK, true), 0);
            Wave wave = add(box, new Wave(sample, BLUE, 60), 14);
            wave.getLayoutParams().height = dp(60);
            note(box, String.format(RU, "Длина %.1f с   ·   Звуковых фрагментов %d\nАктивный звук %.2f с   ·   Пик %.0f дБFS",
                    result.durationSeconds, result.bursts, result.activeSeconds, result.peakDb), 10);
            if (result.clipped) add(box, label("Возможна перегрузка микрофона. Отойдите чуть дальше.", 14, RED, true), 8);
            if (match != null) {
                add(box, label("Похожая запись", 15, GREEN, true), 15);
                add(box, label(match, 18, INK, true), 4);
            } else note(box, "В вашей коллекции пока нет близкого примера.", 12);
            note(box, "Модель может ошибаться. Сходство по звуку не доказывает, что ситуации совпадают.", 9);
            add(box, button(playing ? "Остановить" : "Прослушать", LILAC, BLUE, () -> play(sample)), 14);
            add(box, button("Сохранить с подписью", BLUE, WHITE, this::saveSample), 8);
        }
        add(page, button("Сбросить и записать снова", BG, BLUE, this::discard), 7);
    }

    private void discard() {
        sound.cancel();
        playing = false;
        sample = null;
        result = null;
        match = null;
        render();
    }

    private void saveSample() {
        EditText input = new EditText(this);
        input.setHint("Например, у двери");
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        LinearLayout form = column();
        pad(form, 18, 10);
        add(form, input, 0);
        show(new AlertDialog.Builder(this).setTitle("Что происходило?").setView(form)
                .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String label = input.getText().toString().trim();
            if (label.isEmpty()) { input.setError("Добавьте описание"); return; }
            db.save(label, sample);
            dialog.dismiss();
            discard();
            toast("Запись сохранена. Нажмите на неё для настройки сигнала.");
        });
    }

    private void clipMenu(Journal.Clip clip) {
        String[] options = {"Прослушать", "Назначить сигналом", "Вернуть исходный сигнал", "Удалить запись"};
        if (clip.binding < 0) options = new String[]{options[0], options[1], options[3]};
        show(new AlertDialog.Builder(this).setTitle(clip.label).setItems(options, (d, index) -> {
            if (index == 0) play(db.audio(clip.id));
            else if (index == 1) {
                show(new AlertDialog.Builder(this).setTitle("Какой сигнал заменить?")
                        .setItems(new String[]{NAMES[0], NAMES[1], NAMES[2]}, (dlg, cue) -> {
                            db.bind(cue, clip.id);
                            render();
                            toast("Назначено · " + NAMES[cue]);
                        }).setNegativeButton("Отмена", null));
            } else if (index == 2 && clip.binding >= 0) {
                db.bind(-1, clip.id);
                render();
            } else {
                show(new AlertDialog.Builder(this).setTitle("Удалить запись?")
                        .setMessage("Аудио и подпись будут удалены. Для связанной команды вернётся исходный звук.")
                        .setPositiveButton("Удалить", (dlg, i) -> {
                            sound.cancel();
                            playing = false;
                            db.delete(clip.id);
                            cache.remove(clip.id);
                            match = null;
                            render();
                        }).setNegativeButton("Отмена", null));
            }
        }).setNegativeButton("Закрыть", null));
    }

    private static String date(long time) {
        return new SimpleDateFormat("d MMM, HH:mm", RU).format(new Date(time));
    }

    private void history() {
        title("Журнал");
        LinearLayout stats = card(15);
        add(stats, label("Без подсказок", 19, INK, true), 0);
        int[] totals = new int[4], hits = new int[4];
        int index = 0;
        long lastId = -1;
        TextView heading = add(page, label("Последние пробы", 20, INK, true), 22);
        try (Cursor c = db.trials()) {
            while (c.moveToNext()) {
                int cue = c.getInt(2), reaction = c.getInt(6);
                boolean assisted = c.getInt(5) == 1;
                boolean success = matched(cue, reaction);
                if (!assisted) {
                    totals[cue]++;
                    if (success || (cue == SILENT && reaction != 4)) hits[cue]++;
                }
                if (index++ >= 30) continue;
                if (lastId == -1) lastId = c.getLong(0);
                LinearLayout item = card(9);
                add(item, label(NAMES[cue] + " → " + REACTIONS[reaction], 16, success ? GREEN : INK, true), 0);
                String kind = c.getInt(4) == 1 ? "случайная" : assisted ? "с подсказкой" : "без подсказки";
                String source = c.getLong(3) == 0 ? "" : "  ·  №" + c.getLong(3);
                add(item, label(date(c.getLong(1)) + "  ·  " + kind + source, 13, MUTED, false), 6);
            }
        }
        for (int i = 0; i < 4; i++) {
            LinearLayout line = add(stats, row(), 13);
            flex(line, label(i == SILENT ? "Реакция на тишину" : NAMES[i], 16, INK, false));
            add(line, label(totals[i] == 0 ? "—" : hits[i] + " из " + totals[i], 16, BLUE, true), 0);
        }
        note(stats, "Для команд считаются точные совпадения, для тишины — любая реакция. Включены все версии сигналов.", 15);
        if (index == 0) {
            heading.setText("Пока нет проб");
            note(page, "Включите сигнал в разделе «Команды» и отметьте первое действие собаки.", 8);
            add(page, button("К командам", BLUE, WHITE, () -> navigate(0)), 16);
        } else {
            long id = lastId;
            add(stats, button("Выгрузить все пробы в CSV", LILAC, BLUE, () ->
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .setType("text/csv").addCategory(Intent.CATEGORY_OPENABLE)
                            .putExtra(Intent.EXTRA_TITLE, "DogPerevod.csv"), EXPORT)), 16);
            add(stats, button("Отменить последнюю пробу", WHITE, RED, () ->
                    show(new AlertDialog.Builder(this).setTitle("Удалить последнюю пробу?")
                            .setPositiveButton("Удалить", (d, i) -> { db.undo(id); render(); })
                            .setNegativeButton("Отмена", null))), 4);
        }
    }
}
