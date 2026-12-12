package ru.dogperevod.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Passive comparison. Only numerical results survive a configuration change. */
public final class BandActivity extends Ui {
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final int REQUEST = 20;
    private final Sound sound = new Sound();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private HighBands.Result[] readings = new HighBands.Result[2];
    private AlertDialog dialog;
    private boolean unprocessed, resumed;
    private String support, warning;
    private int generation, pending = -1;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (getLastNonConfigurationInstance() instanceof HighBands.Result[]) {
            readings = (HighBands.Result[]) getLastNonConfigurationInstance();
        }
        AudioManager manager = getSystemService(AudioManager.class);
        String declared = manager.getProperty(AudioManager.PROPERTY_SUPPORT_MIC_NEAR_ULTRASOUND);
        support = "true".equalsIgnoreCase(declared) ? "заявлена" :
                "false".equalsIgnoreCase(declared) ? "не заявлена" : "нет данных";
        unprocessed = Boolean.parseBoolean(manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        page = column();
        int margin = Math.max(18, (getResources().getConfiguration().screenWidthDp - 550) / 2);
        page.setPadding(dp(margin), dp(6), dp(margin), dp(24));
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override public Object onRetainNonConfigurationInstance() { return readings; }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (pending >= 0) start(pending);
        else render();
    }

    @Override protected void onPause() {
        resumed = false;
        cancel();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        sound.close();
        worker.shutdown();
        super.onDestroy();
    }

    private void cancel() {
        generation++;
        sound.cancel();
    }

    @Override void navigate(int destination) { finish(); }

    @Override void help() {
        dialog = new AlertDialog.Builder(this).setTitle("Как читать результаты")
                .setMessage("Уровни указаны в dBFS относительно цифрового максимума. Чем ближе к нулю, " +
                        "тем сильнее сигнал. Разница показывает изменение среднего уровня относительно фона. " +
                        "Знак «≤» отмечает нижний предел отображения.\n\n" +
                        "Держите телефон в одном положении и не меняйте микрофон. Результаты могут зависеть " +
                        "от фильтров, автоматического усиления и посторонних звуков. Уровень у уха собаки " +
                        "так измерить нельзя.").setPositiveButton("Понятно", null).show();
    }

    private void header(boolean measuring) {
        page.removeAllViews();
        scroll.scrollTo(0, 0);
        LinearLayout bar = add(page, row(), 0);
        add(bar, button("← Назад", BG, BLUE, this::finish), 0);
        flex(bar, label("", 14, INK, false));
        if (!measuring) add(bar, button("Как читать", BG, BLUE, this::help), 0);
        title("Высокие частоты");
    }

    private void render() {
        header(false);
        note(page, "Сначала запишите фон. Затем дождитесь естественного звука собаки, не меняя положение телефона.", 9);
        LinearLayout box = card(15);
        add(box, label("Микрофон  ·  48 кГц", 18, INK, true), 0);
        note(box, "Поддержка 18–21 кГц по данным Android — " + support + ". " +
                (unprocessed ? "Запрашиваем звук без обработки." : "Обычный режим записи."), 6);
        if (warning != null) add(box, label(warning, 15, RED, true), 10);
        for (int i = 0; i < readings.length; i++) {
            int slot = i;
            HighBands.Result r = readings[i];
            String name = i == 0 ? "фон" : "звук собаки";
            boolean next = i == (readings[0] == null ? 0 : 1);
            TextView action = add(box, button((r == null ? "Записать " : "Повторить · ") + name + " · 6 с",
                    next ? BLUE : LILAC, next ? WHITE : BLUE, () -> start(slot)), 12);
            if (i == 1 && readings[0] == null) {
                action.setEnabled(false);
                action.setAlpha(.55f);
            }
            if (r != null) {
                String detail = r.clipped ? "Перегрузка. Повторите замер." :
                        !r.usable ? "Нет пригодного сигнала. Повторите замер." : "Замер готов";
                add(box, label(String.format(RU, "%.1f с · %s", r.durationSeconds, detail),
                        14, r.usable && !r.clipped ? GREEN : RED, false), 6);
            }
        }
        if (readings[0] != null) {
            LinearLayout results = card(13);
            add(results, label("Уровни в dBFS", 19, INK, true), 0);
            band(results, "0,1–8 кГц", r -> r.lowDb);
            band(results, "18–20 кГц", r -> r.highDb);
            band(results, "20–22 кГц", r -> r.ultraDb);
        }
        note(page, "Телефон ничего не воспроизводит. Аудио удаляется после расчёта. " +
                "Микрофон не калиброван. По этим замерам нельзя определить источник звука " +
                "или установить, издаёт ли собака ультразвук.", 14);
    }

    private void band(LinearLayout box, String name, java.util.function.ToDoubleFunction<HighBands.Result> value) {
        double[] db = {Double.NaN, Double.NaN};
        String[] levels = {"—", "—"};
        for (int i = 0; i < readings.length; i++) {
            HighBands.Result r = readings[i];
            if (r == null || !r.usable || r.clipped) continue;
            double level = value.applyAsDouble(r);
            if (level <= HighBands.FLOOR_DB) levels[i] = "≤−120";
            else {
                db[i] = level;
                levels[i] = String.format(RU, "%.1f", level);
            }
        }
        double delta = db[1] - db[0];
        String change = Double.isFinite(delta) ? String.format(RU, "   ·   %+.1f дБ", delta) : "";
        add(box, label(name + change, 16, INK, true), 13);
        note(box, "Фон " + levels[0] + "   ·   Со звуком " + levels[1], 4);
    }

    private void start(int slot) {
        pending = -1;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST + slot);
            return;
        }
        warning = null;
        int epoch = ++generation;
        header(true);
        LinearLayout box = card(18);
        add(box, label(slot == 0 ? "Записываю фон" : "Записываю звук собаки", 19, RED, true), 0);
        TextView status = note(box, "До 6 секунд", 12);
        ProgressBar meter = add(box, new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal), 10);
        meter.setMax(HighBands.LIMIT);
        TextView stop = add(box, button("Завершить замер", BLUE, WHITE, sound::finishRecording), 15);
        add(box, button("Отменить", LILAC, BLUE, () -> { cancel(); render(); }), 8);
        sound.recordWide(unprocessed, n -> {
            meter.setProgress(n);
            status.setText(String.format(RU, "%.1f из 6 с", n / (double) HighBands.RATE));
        }, pcm -> {
            status.setText("Рассчитываю уровни…");
            stop.setEnabled(false);
            worker.execute(() -> {
                HighBands.Result result;
                try {
                    result = HighBands.analyze(pcm);
                } finally {
                    Arrays.fill(pcm, (short) 0);
                }
                runOnUiThread(() -> {
                    if (epoch != generation) return;
                    readings[slot] = result;
                    if (slot == 0) readings[1] = null;
                    render();
                });
            });
        }, () -> {
            warning = "Запись 48 кГц недоступна. Проверьте доступ к микрофону и закройте другие приложения записи.";
            render();
        });
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (isFinishing() || isDestroyed() || (request != REQUEST && request != REQUEST + 1)) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            pending = request - REQUEST;
            if (resumed) start(pending);
        } else {
            dialog = new AlertDialog.Builder(this).setTitle("Микрофон недоступен")
                    .setMessage("Для замеров разрешите запись звука в настройках приложения.")
                    .setPositiveButton("Настройки", (d, i) -> startActivity(new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Закрыть", null).show();
        }
    }
}
