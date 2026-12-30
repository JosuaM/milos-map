package io.github.josuam.milosmap.core;

/** Wann gemeldet wird, dass keine Daten fließen: erst nach einer Weile, nicht ständig, und einmal, wenn es wieder geht. */
public final class LinkTrouble {
    public static final long AFTER_MS = 60_000, AGAIN_MS = 1_800_000, FINE_MS = 10_000;

    public enum Say { NOTHING, TROUBLE, BACK }

    private long since, fineSince, saidAt;
    private boolean open;

    public Say look(boolean trouble, long now) {
        if (trouble) {
            fineSince = 0;
            if (since == 0) since = now;
            if (open || now - since < AFTER_MS || saidAt != 0 && now - saidAt < AGAIN_MS) return Say.NOTHING;
            open = true;
            saidAt = now;
            return Say.TROUBLE;
        }
        since = 0;
        if (!open) return Say.NOTHING;
        if (fineSince == 0) fineSince = now;
        if (now - fineSince < FINE_MS) return Say.NOTHING;
        open = false;
        return Say.BACK;
    }

    public void forget() {
        since = fineSince = saidAt = 0;
        open = false;
    }
}
