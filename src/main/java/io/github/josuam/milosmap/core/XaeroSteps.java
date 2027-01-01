package io.github.josuam.milosmap.core;

import java.util.List;
import java.util.Locale;

/** Die Schritte eines Laufs aus Xaero: welcher dran ist, wie weit er ist und wie lange er selbst noch braucht. */
public final class XaeroSteps {
    public enum Step {
        TABLES, COMPARE, OVERWORLD, OVERWORLD_CAVES, NETHER, NETHER_CAVES, END, END_CAVES, BIOMES, UPLOAD;

        /** Der Schlüssel seines Namens in den Texten. */
        public String key() { return "milos_map.xaero.step." + name().toLowerCase(Locale.ROOT); }
    }

    /** Erst ab hier lässt sich eine Restzeit schätzen. */
    private static final double ENOUGH = 0.02;
    private static final long LONG_ENOUGH = 1500;

    private final List<Step> steps;
    private Step step;
    private long started;
    private double done;

    public XaeroSteps(List<Step> steps) {
        this.steps = List.copyOf(steps);
        this.step = this.steps.getFirst();
    }

    /** Ein neuer Schritt beginnt: Fortschritt und Restzeit zählen von vorn. */
    public synchronized void begin(Step next, long now) {
        step = next;
        started = now;
        done = 0;
    }

    public synchronized void progress(long at, long of) {
        done = of <= 0 ? 0 : Math.min(1, at / (double) of);
    }

    public synchronized Step step() { return step; }

    /** Der wievielte Schritt, ab 1. */
    public synchronized int number() { return Math.max(0, steps.indexOf(step)) + 1; }

    public int total() { return steps.size(); }

    /** Alle Schritte in ihrer Reihenfolge. */
    public List<Step> all() { return steps; }

    public synchronized double done() { return done; }

    public int percent() { return (int) (done() * 100); }

    /** Sekunden, die dieser Schritt noch braucht, oder -1, solange sich das nicht sagen lässt. */
    public synchronized long left(long now) {
        long passed = now - started;
        if (done < ENOUGH || done >= 1 || passed < LONG_ENOUGH) return -1;
        return Math.max(1, Math.round(passed * (1 - done) / done / 1000));
    }
}
