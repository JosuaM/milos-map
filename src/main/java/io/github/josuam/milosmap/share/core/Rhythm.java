package io.github.josuam.milosmap.share.core;

/**
 * When to send. Each message to the map server counts against its free daily quota, so what can ride together does:
 * a message about where you are waits a moment for the next part, and while the map server brakes ({@code sendeTakt}) the
 * changes are collected and go out as fewer, bigger parts. Sender thread only, one per connection.
 */
final class Rhythm {
    /** A part while collecting: still well below what the map server takes, however badly it packs. */
    static final int BIG_PART = 12_000;
    /** So long at most a position waits for a part to ride with. */
    static final long RIDE_MS = 700;
    private static final long MOST_MS = 300_000;

    private long every, next, rideUntil;

    /** The map server's {@code sendeTakt}: at most one message this often; 0 lifts it. */
    void every(long ms) {
        every = Math.max(0, Math.min(MOST_MS, ms));
        if (every == 0) next = 0;
    }

    /** Whether to keep collecting; a full big part goes all the same, so that nothing piles up while exploring. */
    boolean held(long now, int waiting) {
        return every > 0 && now < next && waiting < BIG_PART;
    }

    /** So many columns at most in one part. */
    int most() {
        return every > 0 ? BIG_PART : Part.MAX_COLUMNS;
    }

    /** A position is in the list; {@code coming}: a part may well go in a moment. Returns whether to send right away. */
    boolean place(long now, boolean coming) {
        if (every > 0 || coming) {
            if (rideUntil == 0) rideUntil = now + RIDE_MS;
            return false;
        }
        return true;
    }

    /** The position has waited long enough for company. */
    boolean waitedEnough(long now) {
        return rideUntil != 0 && now >= rideUntil;
    }

    void sent(long now) {
        rideUntil = 0;
        if (every > 0) next = now + every;
    }

    /** What cannot wait went on its own: it takes the position along, but does not put off the collected changes. */
    void hurried() {
        rideUntil = 0;
    }
}
