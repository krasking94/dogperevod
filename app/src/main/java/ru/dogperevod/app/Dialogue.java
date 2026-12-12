package ru.dogperevod.app;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Random;

import static ru.dogperevod.app.Ui.*;
import static ru.dogperevod.app.PairChoice.*;

final class Dialogue {
    private final MainActivity ui;
    private final Journal db;
    private final SharedPreferences prefs;
    private final Random random = new Random();
    private PairChoice pair;
    private boolean swapped;

    Dialogue(MainActivity ui, Journal db) {
        this.ui = ui;
        this.db = db;
        prefs = ui.getPreferences(0);
    }

    void render() {
        pair = new PairChoice(prefs.getString("first", "Мяч"), prefs.getString("second", "Канат"));
        long last = -1;
        try (Cursor rows = db.choices(pair.first, pair.second)) {
            while (rows.moveToNext()) {
                if (last == -1) last = rows.getLong(0);
                pair.record(rows.getString(2).equals(pair.second), rows.getInt(4), rows.getInt(5));
            }
        }
        if (!prefs.contains("swap")) prefs.edit().putBoolean("swap", pair.swapForNext(random)).apply();
        swapped = prefs.getBoolean("swap", false);
        String left = swapped ? pair.second : pair.first;
        String right = swapped ? pair.first : pair.second;

        ui.hero("Диалог", ui.awaitingChoice() ? "После выбора можно подписать звук из «Разбора»." :
                "Дайте собаке выбрать между двумя вещами.", MINT);
        LinearLayout box = ui.card(14);
        ui.add(box, ui.label("Что выберет собака?", 20, INK, true), 0);
        ui.note(box, "Положите две знакомые вещи на равном расстоянии, как показано ниже. Стороны считайте от себя.", 8);
        LinearLayout toys = ui.add(box, ui.row(), 14);
        option(toys, "Слева", left, LEFT, left, right);
        option(toys, "Справа", right, RIGHT, left, right);
        ui.note(box, "Дайте подойти без подсказки. Отметьте первое касание носом или взятие предмета. Нажимаете вы.", 11);
        ui.add(box, ui.button("Не выбрала", BG, INK, () -> confirm(left, right, SKIPPED)), 12);
        ui.add(box, ui.button("Обе вещи или неясно", BG, INK, () -> confirm(left, right, UNCLEAR)), 6);
        ui.add(box, ui.button("Изменить предметы", WHITE, BLUE, this::edit), 4);

        LinearLayout panel = ui.card(12);
        ui.add(panel, ui.label("Наблюдения  ·  " + pair.total(), 19, INK, true), 0);
        ui.note(panel, pair.summary(), 9);
        if (pair.total() != 0) {
            ui.add(panel, ui.label(pair.first + " — " + pair.firstPicks + "     " + pair.second + " — " +
                    pair.secondPicks, 16, GREEN, true), 12);
            int games = pair.followed + pair.declined;
            ui.note(panel, "Слева " + pair.leftPicks + "   ·   Справа " + pair.rightPicks +
                    "\nБез выбора " + pair.skipped + "   ·   Неясно " + pair.unclear +
                    (games == 0 ? "\nПродолжение игры не проверяли" :
                            "\nПродолжила игру в " + pair.followed + " из " + games + " случаев"), 8);
            long id = last;
            ui.add(panel, ui.button("Отменить последнее наблюдение", WHITE, RED, () ->
                    ui.show(new AlertDialog.Builder(ui).setTitle("Убрать последнее наблюдение для этой пары?")
                            .setPositiveButton("Убрать", (d, i) -> { db.undoChoice(id); next(); })
                            .setNegativeButton("Оставить", null))), 8);
        }
        ui.note(ui.page, "Выбор относится к этой ситуации. Не заставляйте собаку отвечать. " +
                "Используйте безопасные игрушки, которые можно сразу предложить.", 12);
    }

    private void option(LinearLayout parent, String side, String item, int value, String left, String right) {
        TextView btn = ui.flex(parent, ui.button(side + "\n" + item, LILAC, BLUE,
                () -> confirm(left, right, value)));
        btn.setMinHeight(ui.dp(84));
        if (value == RIGHT) ((LinearLayout.LayoutParams) btn.getLayoutParams()).leftMargin = ui.dp(8);
    }

    private void confirm(String left, String right, int side) {
        boolean selected = side == LEFT || side == RIGHT;
        AlertDialog.Builder builder = new AlertDialog.Builder(ui).setNegativeButton("Отмена", null);
        if (selected) {
            String item = side == LEFT ? left : right;
            int[] outcomes = {YES, NO, NOT_CHECKED};
            builder.setTitle("Выбор — «" + item + "». Собака продолжила игру?")
                    .setItems(new String[]{"Да", "Нет", "Не проверяли"},
                            (d, i) -> save(left, right, side, outcomes[i]));
        } else {
            builder.setTitle(side == SKIPPED ? "Собака не выбрала?" : "Выбор неясен?")
                    .setMessage("Можно закончить и вернуться позже. Повторять пробу сразу не нужно.")
                    .setPositiveButton("Записать", (d, i) -> save(left, right, side, NOT_CHECKED));
        }
        ui.show(builder);
    }

    private void save(String left, String right, int side, int outcome) {
        db.choice(left, right, side, outcome);
        boolean offer = ui.awaitingChoice();
        if (offer) ui.offerChoiceLabel(PairChoice.observation(left, right, side, outcome));
        next();
        if (!offer) ui.toast("Наблюдение сохранено");
    }

    private void next() {
        prefs.edit().remove("swap").apply();
        ui.render();
    }

    private EditText field(LinearLayout box, String value) {
        EditText edit = ui.add(box, new EditText(ui), 6);
        edit.setSingleLine(true);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});
        edit.setText(value);
        return edit;
    }

    private void edit() {
        LinearLayout box = ui.column();
        ui.pad(box, 20, 10);
        ui.note(box, "Назовите две разные игрушки. Для каждой пары сохраняется отдельный счёт. Вернуть пару можно по прежним названиям.", 0);
        EditText first = field(box, pair.first), second = field(box, pair.second);
        AlertDialog editor = ui.show(new AlertDialog.Builder(ui).setTitle("Две знакомые вещи")
                .setView(box).setPositiveButton("Готово", null).setNegativeButton("Отмена", null));
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                PairChoice names = new PairChoice(first.getText().toString(), second.getText().toString());
                prefs.edit().putString("first", names.first).putString("second", names.second).apply();
                editor.dismiss();
                next();
            } catch (IllegalArgumentException e) {
                second.setError("Нужны два разных названия");
            }
        });
    }
}
