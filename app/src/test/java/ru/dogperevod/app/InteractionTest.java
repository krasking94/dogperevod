package ru.dogperevod.app;

import org.junit.Test;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import static org.junit.Assert.*;

public class InteractionTest {
    @Test public void legacyJournalKeysAreStable() {
        assertEquals("Голос", Cue.nameOf(0));
        assertEquals("Ко мне", Cue.nameOf(1));
        assertEquals("Место", Cue.nameOf(2));
        assertEquals("Тишина", Cue.nameOf(3));
        assertEquals("Подала голос", Cue.reactionOf(0));
        assertEquals("Подошла ко мне", Cue.reactionOf(1));
        assertEquals("Пошла на место", Cue.reactionOf(2));
        assertEquals("Другая реакция", Cue.reactionOf(3));
        assertEquals("Без реакции", Cue.reactionOf(4));
    }

    @Test public void eachCommandHasOneCorrectResponse() {
        Set<Integer> cues = new HashSet<>(), responses = new HashSet<>();
        cues.add(3);
        responses.add(3);
        responses.add(4);
        assertEquals(9, Cue.values().length);
        for (Cue cue : Cue.values()) {
            assertTrue(cues.add(cue.id));
            assertTrue(responses.add(cue.reaction));
            for (Cue item : Cue.values())
                assertEquals(cue == item, Cue.matched(cue.id, item.reaction));
        }
    }

    @Test public void aControlIsAvailableEvenWithSingleSelectedCommand() {
        Random random = new Random(5);
        Set<Integer> drawn = new HashSet<>();
        for (int i = 0; i < 100; i++) drawn.add(Cue.draw(random, new int[]{Cue.PAW.id}));
        assertEquals(2, drawn.size());
        assertTrue(drawn.contains(Cue.SILENT));
        assertTrue(drawn.contains(Cue.PAW.id));
        assertThrows(IllegalArgumentException.class, () -> Cue.draw(random, new int[0]));
    }

    @Test public void compareWithSameActionInSilenceNotJustAnyReaction() {
        TrialStats stats = new TrialStats();
        stats.record(Cue.SIT.id, Cue.SIT.reaction, false);
        stats.record(Cue.SIT.id, Cue.NONE, false);
        stats.record(Cue.SIT.id, Cue.SIT.reaction, true);
        stats.record(Cue.SILENT, Cue.SIT.reaction, false);
        stats.record(Cue.SILENT, Cue.OTHER, false);
        stats.record(Cue.SILENT, Cue.NONE, false);
        assertEquals(2, stats.count(Cue.SIT.id));
        assertEquals(1, stats.matches(Cue.SIT));
        assertEquals(1, stats.assisted);
        assertEquals(3, stats.count(Cue.SILENT));
        assertEquals(2, stats.silentReactions);
        assertEquals(1, stats.inSilence(Cue.SIT));
        assertEquals(0, stats.inSilence(Cue.FETCH));
    }

    @Test public void choiceSwapsSidesAndSeparatesRefusals() {
        PairChoice test = new PairChoice("Мяч", "Канат");
        test.record(false, PairChoice.LEFT, PairChoice.YES);
        assertTrue(test.swapForNext(new Random()));
        test.record(true, PairChoice.RIGHT, PairChoice.NO);
        test.record(false, PairChoice.SKIPPED, 0);
        test.record(true, PairChoice.UNCLEAR, 0);
        assertEquals(4, test.total());
        assertEquals(2, test.firstPicks);
        assertEquals(1, test.firstRight);
        assertEquals(1, test.firstLeft);
        assertEquals(1, test.skipped);
        assertEquals(1, test.unclear);
        assertEquals(1, test.followed);
        assertEquals(1, test.declined);
        assertTrue(test.summary().contains("Мяч"));
    }

    @Test public void unknownFollowupCountsAsChoiceOnlyAndLabelUsesObservedSide() {
        PairChoice test = new PairChoice("Мяч", "Канат");
        test.record(true, PairChoice.RIGHT, PairChoice.NOT_CHECKED);
        assertEquals(1, test.firstPicks);
        assertEquals(0, test.declined + test.followed);
        assertEquals("Выбрала «Мяч»", PairChoice.observation("Канат", "Мяч", PairChoice.RIGHT, 0));
        assertEquals("Выбрала «Канат» · играла", PairChoice.observation("Канат", "Мяч", PairChoice.LEFT, PairChoice.YES));
        assertFalse(PairChoice.observation("Мяч", "Канат", PairChoice.UNCLEAR, 0).contains("Канат"));
    }

    @Test public void sideBiasIsNotReportedAsAnObjectChoice() {
        PairChoice test = new PairChoice("Мяч", "Канат");
        test.record(true, PairChoice.LEFT, PairChoice.YES);
        assertFalse(test.swapForNext(new Random()));
        test.record(false, PairChoice.LEFT, PairChoice.YES);
        assertTrue(test.summary().contains("сторона"));
        assertEquals(1, test.firstPicks);
        assertEquals(1, test.secondPicks);
        assertThrows(IllegalArgumentException.class, () -> new PairChoice("  МЯЧ", "мяч "));
        assertThrows(IllegalArgumentException.class, () -> new PairChoice(" ", "мяч"));
    }
}
