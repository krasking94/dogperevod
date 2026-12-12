package ru.dogperevod.app;

import java.util.Random;

/** IDs, unlike ordinals, are part of the on-device journal and must never be reused. */
enum Cue {
    VOICE(0, 0, "Голос", "Подала голос", "Один лай", R.raw.cue_voice, R.drawable.ic_voice),
    COME(1, 1, "Ко мне", "Подошла ко мне", "Два с паузой", R.raw.cue_come, R.drawable.ic_walk),
    PLACE(2, 2, "Место", "Пошла на место", "Короткая серия", R.raw.cue_place, R.drawable.ic_home),
    // v1 already stores cue 3 for silence, responses 3 and 4 for other and none.
    SIT(4, 5, "Сидеть", "Села", "Два подряд", R.raw.cue_sit, R.drawable.ic_sit),
    DOWN(5, 6, "Лежать", "Легла", "Три и один", R.raw.cue_down, R.drawable.ic_down),
    STAND(6, 7, "Стоять", "Встала", "Четыре ровных", R.raw.cue_stand, R.drawable.ic_stand),
    HEEL(7, 8, "Рядом", "Пошла рядом", "Один и два", R.raw.cue_heel, R.drawable.ic_heel),
    PAW(8, 9, "Дай лапу", "Дала лапу", "Один короткий", R.raw.cue_paw, R.drawable.ic_paw),
    FETCH(9, 10, "Апорт", "Принесла предмет", "Затихающая серия", R.raw.cue_fetch, R.drawable.ic_ball);

    static final int SILENT = 3, OTHER = 3, NONE = 4;
    final int id, reaction, raw, icon;
    final String title, response, detail;

    Cue(int id, int reaction, String title, String response, String detail, int raw, int icon) {
        this.id = id;
        this.reaction = reaction;
        this.title = title;
        this.response = response;
        this.detail = detail;
        this.raw = raw;
        this.icon = icon;
    }

    static Cue find(int id) {
        for (Cue item : values()) if (item.id == id) return item;
        return null;
    }

    static String nameOf(int id) {
        if (id == SILENT) return "Тишина";
        Cue cue = find(id);
        return cue == null ? "Сигнал №" + id : cue.title;
    }

    static String reactionOf(int id) {
        if (id == OTHER) return "Другая реакция";
        if (id == NONE) return "Без реакции";
        for (Cue item : values()) if (item.reaction == id) return item.response;
        return "Реакция №" + id;
    }

    static boolean matched(int id, int reaction) {
        Cue cue = find(id);
        return cue != null && cue.reaction == reaction;
    }

    static int draw(Random random, int[] selected) {
        if (selected.length == 0) throw new IllegalArgumentException();
        int index = random.nextInt(selected.length + 1);
        return index == selected.length ? SILENT : selected[index];
    }
}
