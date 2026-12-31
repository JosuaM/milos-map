package io.github.josuam.milosmap.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Welche Fassung eines Blocks das Spiel an einer Stelle zeigt (gedreht, gespiegelt, anderes Bild) und wie ihr Bild gegenüber dem
 * gespeicherten liegt. Das Spiel würfelt das aus der Blockposition; hier steht dieselbe Rechnung, ohne Spiel.
 */
public final class Turns {
    /**
     * Die acht Lagen eines quadratischen Bildes. Der Bildpunkt an {@code (u, v)} ist der des gespeicherten Bildes an {@code (u, v)},
     * nachdem ggf. erst Spalte und Zeile getauscht ({@link #SWAP}) und dann die Richtungen gespiegelt wurden.
     */
    public static final int SWAP = 1, FLIP_U = 2, FLIP_V = 4;

    /** Die Seiten eines Blocks in {@link Table#faces}. */
    public static final int TOP = 0, NORTH = 1, EAST = 2, SOUTH = 3, WEST = 4;

    /** Eine Seite einer Fassung: die Lage, und ein anderes Bild, wenn es keine Lage des gespeicherten ist ({@code null}: das gespeicherte). */
    public record Face(int code, String picture) {
        public static final Face SAME = new Face(0, null);
    }

    /**
     * Die Fassungen eines Blocks. {@code looks}: je Wurfergebnis die Nummer in {@code faces}; {@code multi}: zusammengesetztes Modell,
     * das Spiel würfelt dafür zweimal. {@code faces[Fassung][Seite]}.
     */
    public record Table(boolean multi, int[] looks, Face[][] faces) {
        /** Was an der Stelle auf dieser Seite zu sehen ist. */
        public Face at(int x, int y, int z, int side) {
            return faces[looks.length == 1 ? looks[0] : looks[pick(x, y, z, looks.length, multi)]][side];
        }

        /** Ob sich gegenüber dem gespeicherten Bild irgendwo etwas ändert. */
        public boolean changes() {
            for (Face[] look : faces) for (Face f : look) if (f.code != 0 || f.picture != null) return true;
            return false;
        }
    }

    /** Je Bildname (Textur der Palette). Wird vom Spiel gefüllt und von den Zeichenfäden gelesen. */
    private static final Map<String, Table> tables = new ConcurrentHashMap<>();

    private Turns() {}

    public static Table of(String texture) { return tables.isEmpty() ? null : tables.get(texture); }

    /** Merkt die Fassungen zu einem Bild; {@code null} oder ohne Unterschied: keine. */
    public static void put(String texture, Table table) {
        if (table == null || !table.changes()) tables.remove(texture);
        else tables.put(texture, table);
    }

    /** Ein anderes Ressourcenpaket oder eine andere Welt. */
    public static void forget() { tables.clear(); }

    // ----- Der Würfel des Spiels -------------------------------------------------------------------------------------------------

    private static final long MULTIPLIER = 25214903917L, MASK = (1L << 48) - 1;

    /** Der Zufall einer Stelle, wie {@code Mth.getSeed}. */
    public static long seed(int x, int y, int z) {
        long l = (long) (x * 3129871) ^ (long) z * 116129781L ^ (long) y;
        l = l * l * 42317861L + l * 11L;
        return l >> 16;
    }

    private static long step(long state) { return state * MULTIPLIER + 11 & MASK; }

    /** Der erste Wurf {@code nextInt(bound)} nach {@code setSeed(seed)}, wie der Zufall des Spiels. */
    public static int draw(long seed, int bound) {
        long state = step((seed ^ MULTIPLIER) & MASK);
        int bits = (int) (state >> 17);
        if ((bound & bound - 1) == 0) return (int) ((long) bound * bits >> 31);
        int value = bits % bound;
        while (bits - value + (bound - 1) < 0) {
            state = step(state);
            bits = (int) (state >> 17);
            value = bits % bound;
        }
        return value;
    }

    /** Der erste Wurf {@code nextLong()} nach {@code setSeed(seed)}. */
    static long longDraw(long seed) {
        long first = step((seed ^ MULTIPLIER) & MASK), second = step(first);
        return ((long) (int) (first >> 16) << 32) + (int) (second >> 16);
    }

    /** Welcher Wurf von {@code total} an der Stelle fällt. */
    public static int pick(int x, int y, int z, int total, boolean multi) {
        long seed = seed(x, y, z);
        return draw(multi ? longDraw(seed) : seed, total);
    }

    // ----- Bilder legen ----------------------------------------------------------------------------------------------------------

    /** Die Stelle im gespeicherten Bild ({@code s × s}), deren Punkt bei {@code col, row} zu sehen ist. */
    public static int source(int code, int col, int row, int s) {
        if ((code & SWAP) != 0) { int t = col; col = row; row = t; }
        if ((code & FLIP_U) != 0) col = s - 1 - col;
        if ((code & FLIP_V) != 0) row = s - 1 - row;
        return row * s + col;
    }

    /** Dasselbe für Kachelkoordinaten innerhalb eines Blocks (0 bis 1): die Spalte. */
    public static float u(int code, float u, float v) {
        float a = (code & SWAP) != 0 ? v : u;
        return (code & FLIP_U) != 0 ? 1 - a : a;
    }

    /** Dasselbe: die Zeile. */
    public static float v(int code, float u, float v) {
        float a = (code & SWAP) != 0 ? u : v;
        return (code & FLIP_V) != 0 ? 1 - a : a;
    }

    /**
     * In welcher Lage das gespeicherte Bild {@code base} das Bild {@code look} ergibt; -1: in keiner. Verglichen werden die Farben,
     * durchsichtige Punkte sind alle gleich. Die Bilder dürfen verschieden groß sein (64 Punkte aus einem 128er-Paket).
     */
    public static int find(int[] base, int[] look) {
        int from = (int) Math.round(Math.sqrt(base.length)), s = (int) Math.round(Math.sqrt(look.length));
        if (s * s != look.length || from * from != base.length || s == 0 || from == 0) return -1;
        int[] same = base;
        if (from != s) {
            same = new int[s * s];
            for (int i = 0; i < same.length; i++) same[i] = base[(2 * (i / s) + 1) * from / (2 * s) * from + (2 * (i % s) + 1) * from / (2 * s)];
        }
        codes:
        for (int code = 0; code < 8; code++) {
            for (int i = 0; i < look.length; i++) {
                int a = same[source(code, i % s, i / s, s)], b = look[i];
                boolean hole = (a >>> 24) < 16;
                if (hole != (b >>> 24) < 16 || !hole && ((a ^ b) & 0xFFFFFF) != 0) continue codes;
            }
            return code;
        }
        return -1;
    }
}
