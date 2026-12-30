package io.github.josuam.milosmap.mapimage;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Die Rechenfäden der Kartenbilder und der eine langsame Vorwärm-Faden, mit der Reihenfolge ihrer Aufträge. */
public final class ImageThreads {
    /** Computing threads: the tiles of a view no longer wait for each other. */
    private static final int THREADS = threads(Runtime.getRuntime().availableProcessors());

    /** Bis vier Kerne nur einer: Zwei nähmen dem Spiel auf einem einfachen PC beim Zoomen die Hälfte der Bilder je Sekunde. */
    private static int threads(int cores) { return cores <= 4 ? 1 : cores <= 6 ? 2 : Math.min(6, cores / 2); }
    /**
     * Reihenfolge der wartenden Aufträge: erst abgelegte Bilder holen (Millisekunden, die Karte ist sofort da), dann zeichnen,
     * was noch gar nicht zu sehen ist, zuletzt das auffrischen, was schon mit altem Stand im Bild liegt.
     */
    public static final int PEEK = 0, DRAW = 1, REFRESH = 2;
    private static final AtomicLong JOB_NUMBER = new AtomicLong();

    private record Job(int rank, long number, Runnable work) implements Runnable, Comparable<Job> {
        @Override
        public void run() {
            work.run();
        }

        @Override
        public int compareTo(Job other) {
            return rank != other.rank ? Integer.compare(rank, other.rank) : Long.compare(number, other.number);
        }
    }

    private static ExecutorService pool, warmPool;

    private ImageThreads() {}

    /** Der nächste Platz in der Reihe. */
    static long nextNumber() {
        return JOB_NUMBER.incrementAndGet();
    }

    private static synchronized ExecutorService pool() {
        if (pool == null) {
            pool = new ThreadPoolExecutor(THREADS, THREADS, 0, TimeUnit.MILLISECONDS, new PriorityBlockingQueue<>(), r -> {
                Thread t = new Thread(r, "milosmap-images");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1); // auf einem PC mit zwei Kernen geht das Spiel vor
                return t;
            });
        }
        return pool;
    }

    public static void queue(int rank, Runnable run) {
        queue(rank, JOB_NUMBER.incrementAndGet(), run);
    }

    /** {@code number}: der Platz in der Reihe; ein Auftrag, der weitergereicht wird, behält seinen. */
    public static void queue(int rank, long number, Runnable run) {
        pool().execute(new Job(rank, number, run)); // execute: submit() würde die Reihenfolge verpacken
    }

    /** One slow thread for the tiles kept ready around the player: it never holds up what is on screen right now. */
    static synchronized ExecutorService warmPool() {
        if (warmPool == null) {
            warmPool = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "milosmap-images-warm");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
        }
        return warmPool;
    }

    /** Die Rechenfäden behalten Kacheln der alten Welt (je rund 40 MB): neue Fäden beginnen ohne sie. */
    static synchronized void releaseThreads() {
        if (pool != null) pool.shutdown(); // was noch wartet, sieht die neue Generation und endet sofort
        pool = null;
    }
}
