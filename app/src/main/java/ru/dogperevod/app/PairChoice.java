package ru.dogperevod.app;

import java.util.Random;

/** A choice is a reported approach to an object, not an inferred intention. */
final class PairChoice {
    static final int SKIPPED = 0, LEFT = 1, RIGHT = 2, UNCLEAR = 3;
    static final int NOT_CHECKED = 0, YES = 1, NO = 2;
    final String first, second;
    int firstPicks, secondPicks, leftPicks, rightPicks, skipped, unclear, followed, declined;
    int firstLeft, firstRight;
    private int firstShownLeft, firstShownRight;

    PairChoice(String first, String second) {
        if (first.trim().isEmpty() || second.trim().isEmpty() || first.trim().equalsIgnoreCase(second.trim()))
            throw new IllegalArgumentException();
        this.first = first.trim();
        this.second = second.trim();
    }

    void record(boolean swapped, int side, int outcome) {
        if (swapped) firstShownRight++;
        else firstShownLeft++;
        if (side == SKIPPED) { skipped++; return; }
        if (side == UNCLEAR) { unclear++; return; }
        if (side == LEFT) leftPicks++;
        else rightPicks++;
        if ((side == LEFT) != swapped) {
            firstPicks++;
            if (side == LEFT) firstLeft++;
            else firstRight++;
        } else secondPicks++;
        if (outcome == YES) followed++;
        if (outcome == NO) declined++;
    }

    boolean swapForNext(Random random) {
        if (firstShownLeft == firstShownRight) return random.nextBoolean();
        return firstShownLeft > firstShownRight;
    }

    int total() { return firstShownLeft + firstShownRight; }

    static String observation(String left, String right, int side, int outcome) {
        if (side == SKIPPED) return "После звука без выбора";
        if (side == UNCLEAR) return "После звука выбор неясен";
        String item = side == LEFT ? left : right;
        String play = outcome == YES ? " · играла" : outcome == NO ? " · без игры" : "";
        return "Выбрала «" + item + "»" + play;
    }

    String summary() {
        if (total() == 0) return "Пока нет наблюдений. Для следующей пробы приложение поменяет предметы местами.";
        if (leftPicks + rightPicks == 0) return "Ясного выбора пока нет. Дайте собаке отдохнуть.";
        if (firstShownLeft == 0 || firstShownRight == 0) return "Пока проверено одно расположение предметов.";
        if (leftPicks == 0 || rightPicks == 0)
            return "Каждый раз выбрана одна сторона. Это может быть привычка идти в одну сторону.";
        if (firstPicks > secondPicks && firstLeft > 0 && firstRight > 0)
            return "«" + first + "» выбирали чаще и с обеих сторон.";
        if (secondPicks > firstPicks && leftPicks > firstLeft && rightPicks > firstRight)
            return "«" + second + "» выбирали чаще и с обеих сторон.";
        return "Этих наблюдений пока мало, чтобы отделить выбор предмета от выбора стороны.";
    }
}
