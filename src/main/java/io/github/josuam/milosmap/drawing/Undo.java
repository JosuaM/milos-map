package io.github.josuam.milosmap.drawing;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * Was „Rückgängig“ zurückholt, beim Malen wie beim Planen: das Jüngste zuerst. Gelöschtes wird erst später wirklich gelöscht
 * ({@link #commit}), damit man es bis dahin unversehrt zurückbekommt.
 */
public final class Undo {
    private static final int MOST = 60;

    private record Step(Runnable back, Runnable commit) {}

    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static long deletedAt;

    private Undo() {}

    /** {@code back} macht es rückgängig; {@code commit} (oder {@code null}) führt das Aufgeschobene aus. */
    public static void push(Runnable back, Runnable commit) {
        STEPS.push(new Step(back, commit));
        if (commit != null) deletedAt = System.currentTimeMillis();
        while (STEPS.size() > MOST) {
            Step oldest = STEPS.removeLast();
            if (oldest.commit != null) oldest.commit.run();
        }
    }

    public static boolean empty() {
        return STEPS.isEmpty();
    }

    static void back() {
        Step step = STEPS.poll();
        if (step != null) step.back.run();
    }

    /** Ab jetzt gilt das Gelöschte, wenn das letzte Löschen {@code age} Millisekunden her ist. */
    static void commit(long age) {
        if (System.currentTimeMillis() - deletedAt < age) return;
        for (Iterator<Step> it = STEPS.descendingIterator(); it.hasNext();) {
            Step step = it.next();
            if (step.commit == null) continue;
            it.remove();
            step.commit.run();
        }
    }

    static void clear() {
        STEPS.clear();
    }
}
