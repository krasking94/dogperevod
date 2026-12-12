package ru.dogperevod.app;

import java.util.HashMap;
import java.util.Map;

/** Compares like-for-like unassisted responses with the same action in silent trials. */
final class TrialStats {
    private final Map<Integer, Integer> trials = new HashMap<>();
    private final Map<Integer, Integer> hits = new HashMap<>();
    private final Map<Integer, Integer> controls = new HashMap<>();
    int assisted, silentReactions;

    void record(int cue, int reaction, boolean prompted) {
        if (prompted) { assisted++; return; }
        trials.merge(cue, 1, Integer::sum);
        if (cue == Cue.SILENT) {
            if (reaction != Cue.NONE) silentReactions++;
            controls.merge(reaction, 1, Integer::sum);
        } else if (Cue.matched(cue, reaction)) {
            hits.merge(cue, 1, Integer::sum);
        }
    }

    int count(int cue) { return trials.getOrDefault(cue, 0); }
    int matches(Cue cue) { return hits.getOrDefault(cue.id, 0); }
    int inSilence(Cue cue) { return controls.getOrDefault(cue.reaction, 0); }
}
