package ru.dogperevod.app;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.CountDownTimer;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Random;
import java.util.HashMap;
import java.util.Map;

import static ru.dogperevod.app.Ui.*;
import static ru.dogperevod.app.Cue.*;

/** Command deck and a single cancellable observation. Nothing is logged on playback alone. */
final class Commands {
    private final MainActivity ui;
    private final Sound sound;
    private final Journal db;
    private final SharedPreferences prefs;
    private final Random random = new Random();
    private final Map<Integer, Long> bindings = new HashMap<>();
    private final Map<Cue, short[]> clips = new HashMap<>();
    private View active;
    private AlertDialog trial;
    private CountDownTimer timer;
    private boolean canAnswer;

    Commands(MainActivity ui, Journal db, Sound sound) {
        this.ui = ui;
        this.db = db;
        this.sound = sound;
        prefs = ui.getPreferences(0);
    }

    private short[] builtIn(Cue cue) {
        try (InputStream in = ui.getResources().openRawResource(cue.raw)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return Signals.decode(out.toByteArray());
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    void render() {
        ui.hero("Команды", "Девять сигналов лаем. Начните тихо.", SUN);
        bindings.clear();
        clips.clear();
        for (Journal.Clip clip : db.clips()) {
            if (clip.binding >= 0) bindings.put(clip.binding, clip.id);
        }
        LinearLayout bar = ui.add(ui.page, ui.row(), 8);
        ui.flex(bar, ui.label("Подать сигнал", 19, INK, true));
        CheckBox record = new CheckBox(ui);
        record.setText("В журнал");
        record.setTextColor(BLUE);
        record.setTextSize(14);
        record.setSoundEffectsEnabled(false);
        record.setChecked(prefs.getBoolean("record", true));
        record.setOnCheckedChangeListener((v, checked) -> prefs.edit().putBoolean("record", checked).apply());
        record.setMinHeight(ui.dp(48));
        ui.add(bar, record, 0);
        LinearLayout line = null;
        int index = 0;
        for (Cue cue : values()) {
            if ((index % 2) == 0) line = ui.add(ui.page, ui.row(), index == 0 ? 3 : 10);
            long source = bindings.getOrDefault(cue.id, 0L);
            clips.put(cue, source == 0 ? builtIn(cue) : db.audio(source));
            int color = index % ACCENTS.length;
            LinearLayout tile = tile(line, index, cue.title, cue.icon, ACCENTS[color], PALE[color],
                    source == 0 ? cue.detail : "Моя запись №" + source, false);
            ui.action(tile, WHITE, 19, () -> play(cue.id, false, record.isChecked(), tile));
            ui.pad(tile, 13, 12);
            index++;
        }
        if ((index % 2) == 0) line = ui.add(ui.page, ui.row(), 10);
        LinearLayout probe = tile(line, index, "Проверка", R.drawable.ic_random, WHITE, BLUE,
                "Случайная проба", true);
        ui.action(probe, LILAC, 19, this::chooseTrial);
        ui.pad(probe, 13, 12);
        ui.note(ui.page, "Снимите «В журнал», чтобы только подать сигнал. Значения звуков собака узнаёт при обучении.", 13);
    }

    private LinearLayout tile(LinearLayout row, int i, String name, int icon, int color, int tint,
                              String detail, boolean probe) {
        LinearLayout tile = ui.flex(row, ui.column());
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) tile.getLayoutParams();
        p.height = LinearLayout.LayoutParams.MATCH_PARENT;
        if (i % 2 == 1) p.leftMargin = ui.dp(10);
        LinearLayout top = ui.add(tile, ui.row(), 0);
        top.addView(ui.icon(icon, color, tint, 20, 32));
        if (!probe && ui.getResources().getConfiguration().screenWidthDp >= 360) {
            Ui.Wave wave = ui.new Wave(clips.get(values()[i]), color, 16);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, ui.dp(22), 1);
            size.setMargins(ui.dp(9), 0, ui.dp(7), 0);
            top.addView(wave, size);
        } else top.addView(new View(ui), new LinearLayout.LayoutParams(0, 0, 1));
        top.addView(ui.icon(probe ? R.drawable.ic_gear : R.drawable.ic_play, probe ? BLUE : INK, 0, 18, 24));
        ui.add(tile, ui.label(name, 18, probe ? BLUE : INK, true), 6);
        ui.add(tile, ui.label(detail, 13, probe ? BLUE : MUTED, false), 3);
        return tile;
    }

    private void chooseTrial() {
        cancel();
        Cue[] all = values();
        String[] titles = new String[all.length];
        boolean[] enabled = new boolean[all.length];
        for (int i = 0; i < all.length; i++) {
            titles[i] = all[i].title;
            enabled[i] = prefs.getBoolean("include" + all[i].id, all[i].id < SILENT);
        }
        AlertDialog config = ui.show(new AlertDialog.Builder(ui)
                .setTitle("Выберите команды для случайной пробы с тишиной")
                .setMultiChoiceItems(titles, enabled, (d, i, on) -> enabled[i] = on)
                .setNegativeButton("Отмена", null).setPositiveButton("Начать", null));
        config.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int n = 0;
            for (boolean selected : enabled) if (selected) n++;
            if (n == 0) { ui.toast("Выберите хотя бы одну команду"); return; }
            int[] ids = new int[n];
            SharedPreferences.Editor editor = prefs.edit();
            for (int i = 0, k = 0; i < all.length; i++) {
                editor.putBoolean("include" + all[i].id, enabled[i]);
                if (enabled[i]) ids[k++] = all[i].id;
            }
            editor.apply();
            config.dismiss();
            play(draw(random, ids), true, true, null);
        });
    }

    private void play(int cue, boolean blind, boolean log, View tile) {
        boolean stop = tile != null && active == tile;
        cancel();
        if (stop) return;
        if (ui.getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            ui.toast("Включите тихий звук мультимедиа");
            return;
        }
        short[] audio = cue == SILENT ? new short[Signals.RATE] : clips.get(find(cue));
        if (log) {
            observe(cue, blind, audio);
        } else {
            active = tile;
            active.setAlpha(.55f);
            sound.play(audio, this::cancel, this::failed);
        }
    }

    private void failed() {
        cancel();
        ui.toast("Не удалось воспроизвести сигнал");
    }

    void cancel() {
        if (timer != null) timer.cancel();
        timer = null;
        canAnswer = false;
        if (trial != null) trial.dismiss();
        trial = null;
        if (active != null) active.setAlpha(1f);
        active = null;
        sound.cancel();
    }

    private void observe(int cue, boolean blind, short[] audio) {
        long at = System.currentTimeMillis();
        long clip = bindings.getOrDefault(cue, 0L);
        LinearLayout box = ui.column();
        ui.pad(box, 17, 6);
        TextView status = ui.add(box, ui.label("Идёт проба…", 16, INK, true), 6);
        CheckBox assisted = new CheckBox(ui);
        assisted.setText("Подсказка или жест");
        assisted.setTextColor(INK);
        assisted.setSoundEffectsEnabled(false);
        ui.add(box, assisted, 4);

        LinearLayout answers = ui.add(box, ui.column(), 4);
        java.util.function.IntConsumer answer = response -> {
            if (!canAnswer) return;
            canAnswer = false;
            db.trial(at, cue, clip, blind, assisted.isChecked(), response);
            cancel();
            ui.toast("В журнале · " + nameOf(cue) + " → " + reactionOf(response));
        };
        Cue target = blind ? null : find(cue);
        if (target != null) {
            ui.add(answers, ui.button(target.response, BLUE, WHITE, () -> answer.accept(target.reaction)), 0);
        }
        ui.add(answers, ui.button("Без реакции", LILAC, BLUE, () -> answer.accept(NONE)), 6);
        LinearLayout alternatives = ui.column();
        if (target != null) {
            ui.add(answers, ui.button("Другое действие", LILAC, BLUE, () -> {
                alternatives.setVisibility(View.VISIBLE);
                answers.getChildAt(2).setVisibility(View.GONE);
            }), 6);
            alternatives.setVisibility(View.GONE);
        }
        ui.add(answers, alternatives, 0);
        for (Cue item : values()) {
            if (item == target) continue;
            ui.add(alternatives, ui.button(item.response, BG, INK, () -> answer.accept(item.reaction)), 5);
        }
        ui.add(alternatives, ui.button("Другая реакция", BG, INK, () -> answer.accept(OTHER)), 5);
        ScrollView sheet = new ScrollView(ui);
        sheet.addView(box);
        answers.setVisibility(View.INVISIBLE);
        AlertDialog current = ui.show(new AlertDialog.Builder(ui)
                .setTitle(blind ? "Случайная проба" : "Сигнал «" + nameOf(cue) + "»")
                .setView(sheet).setNegativeButton("Отменить", null));
        trial = current;
        current.setOnDismissListener(d -> { if (trial == current) cancel(); });
        sound.play(audio, () -> {
            if (trial != current || !current.isShowing()) return;
            canAnswer = true;
            answers.setVisibility(View.VISIBLE);
            timer = new CountDownTimer(5000, 250) {
                @Override public void onTick(long ms) {
                    status.setText(ui.getString(R.string.observation_seconds, (ms + 999) / 1000));
                }
                @Override public void onFinish() { status.setText("Что произошло за первые 5 с?"); }
            }.start();
        }, this::failed);
    }
}
