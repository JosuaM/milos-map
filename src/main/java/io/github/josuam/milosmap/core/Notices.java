package io.github.josuam.milosmap.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Die kurzen Meldungen oben links: jede bleibt ihre Zeit, gezählt erst, seit sie wirklich zu sehen ist (hinter einem offenen
 * Fenster läuft nichts ab). Dieselbe noch einmal steht nicht doppelt da, die älteste weicht, wenn es zu viele werden.
 */
public final class Notices<T> {
    private static final class Entry<T> {
        private final T text;
        private final long millis;
        private long since = -1;

        private Entry(T text, long millis) {
            this.text = text;
            this.millis = millis;
        }
    }

    private final List<Entry<T>> entries = new ArrayList<>();
    private final int most;

    public Notices(int most) { this.most = most; }

    public void add(T text, long millis) {
        entries.removeIf(e -> e.text.equals(text));
        entries.add(new Entry<>(text, millis));
        if (entries.size() > most) entries.remove(0);
    }

    /** Was jetzt dasteht, die neueste zuletzt. */
    public List<T> visible(long now) {
        if (entries.isEmpty()) return List.of();
        for (Entry<T> e : entries) if (e.since < 0) e.since = now;
        entries.removeIf(e -> now - e.since >= e.millis);
        return entries.stream().map(e -> e.text).toList();
    }

    /** Eine Meldung nach der anderen mit voller Anzeigezeit. */
    public T next(long now) {
        while (!entries.isEmpty()) {
            Entry<T> first = entries.getFirst();
            if (first.since < 0) first.since = now;
            if (now - first.since < first.millis) return first.text;
            entries.removeFirst();
        }
        return null;
    }

    public void clear() { entries.clear(); }
}
