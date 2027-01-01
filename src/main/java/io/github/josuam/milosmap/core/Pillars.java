package io.github.josuam.milosmap.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Blocksäulen: je Chunk die echten Blöcke mit freier Seite, also Wände, Fenster, Überhänge, Räume und Höhlen. Daraus zeichnet die Karte
 * nah herangezoomt die Welt, wie sie ist, statt den obersten Block nach unten zu verlängern ({@link Relief3d} bleibt für Orte, an denen
 * noch niemand mit Säulen war). Zwei Arten: außen (unter freiem Himmel zu sehen) und innen (Räume, Höhlen; nur für Mitglieder).
 * Dieselbe Form haben der Kartenserver ({@code server-karte/src/saeulen.js}) und die Webseite ({@code s26map/saeulen.js}).
 */
public final class Pillars {
    public static final int UP = 1, DOWN = 2, NORTH = 4, EAST = 8, SOUTH = 16, WEST = 32, SIDES = NORTH | EAST | SOUTH | WEST;
    private static final int VERSION = 1, MOST_RUNS = 120, MOST_ALL = 24_000, MOST_BLOCKS = 1024, MOST_TINTS = 4096;
    /** So tief unter einem Vorsprung ist noch außen; so weit reicht der Blick durch Türen und Fenster in einen Raum. */
    public static final int EAVES = 5, ROOM = 16;
    /**
     * Zusätze in {@link Kind#flags} neben denen aus {@code share/core/Tex}. {@code CROSS}: Kleinzeug ohne feste Form (Blumen, Saat, Fackeln),
     * gezeichnet als gekreuzte Flächen mit seinem Bild; sein Quader nennt nur Platz und Höhe. {@code FLAME}: Über den Quadern brennt ein Feuer.
     */
    public static final int LEAF = 4, CROSS = 8, FLAME = 16;
    /** Der Block steht voll Wasser (Korallen, Seegras, nasse Treppen): Um ihn wird das Wasser gezeichnet. */
    public static final int WET = 32;

    private Pillars() {}

    /**
     * Eine Blockart. {@code flags} wie {@code share/core/Tex} (1 deckt, 2 Wasser, 4 Laub). {@code boxes}: Quader zu je sechs Zahlen
     * (x0 y0 z0 x1 y1 z1 in Sechzehnteln); leer: ein ganzer Block.
     */
    public record Kind(String name, int flags, int color, byte[] boxes) {
        @Override public boolean equals(Object o) {
            return o instanceof Kind k && flags == k.flags && color == k.color && name.equals(k.name) && Arrays.equals(boxes, k.boxes);
        }

        @Override public int hashCode() { return 31 * (31 * name.hashCode() + flags) + Arrays.hashCode(boxes); }
    }

    /** {@code size} gleiche Blöcke übereinander ab {@code top} abwärts. Die Seiten gelten für alle, oben und unten nur für den obersten bzw. untersten. */
    public record Run(int top, int size, Kind kind, int faces, int tint) {
        public int bottom() { return top - size + 1; }
    }

    public static final int UNTINTED = -1;

    /** 256 Säulen in der Reihenfolge {@code (x & 15) << 4 | (z & 15)}, jede von oben nach unten. */
    public record Chunk(Run[][] columns) {
        public boolean empty() {
            for (Run[] c : columns) if (c.length > 0) return false;
            return true;
        }
    }

    static final Run[] NONE = {};

    /**
     * Womit ein Block gezeichnet wird. {@code id}: sein Paletteneintrag (von oben, und seine Seite); {@code face}: für Zäune, Stufen, Türen
     * die Textur, aus der sie bestehen (bei {@link #CROSS} das Bild der Flächen), sonst {@code null}; {@code flame}: die Flamme bei {@link #FLAME}.
     */
    public record Skin(int id, String face, String flame, Model model) {
        public Skin(int id, String face, String flame) { this(id, face, flame, null); }
    }

    /**
     * Eine Fläche des Blockmodells aus dem Spiel: vier Ecken ({@code at}: je x, y, z in Blöcken ab der Nordwestecke unten) in der Reihenfolge
     * oben links, unten links, unten rechts, oben rechts von vorn, das Bild ({@code uv}: je u, v von 0 bis 1) und die Helligkeit ihrer Richtung.
     */
    public record Face(float[] at, float[] uv, String sprite, boolean tinted, float light) {}

    /** Das Modell eines Blocks. {@code offset}: Er steht wie im Spiel je Stelle etwas versetzt ({@code sink}: auch in der Höhe). */
    public record Model(Face[] faces, boolean offset, boolean sink) {}

    /** Kennt das Aussehen der Blöcke; im Spiel aus dessen Modellen. {@code null}: unbekannt, dann gilt die mittlere Farbe. */
    public interface Skins {
        Skin of(Kind kind);
    }

    // ----- Form ---------------------------------------------------------------------------------------------------------------

    /** Gepackt, wie es gespeichert und geschickt wird; {@code null}, wenn es mehr ist, als die Form trägt. */
    public static byte[] encode(Chunk chunk) {
        Map<Kind, Integer> kinds = new LinkedHashMap<>();
        Map<Integer, Integer> tints = new LinkedHashMap<>();
        int all = 0;
        for (Run[] column : chunk.columns) {
            if (column.length > MOST_RUNS) return null;
            all += column.length;
            for (Run r : column) {
                kinds.putIfAbsent(r.kind, kinds.size());
                if (r.tint != UNTINTED) tints.putIfAbsent(r.tint & 0xFFFFFF, tints.size() + 1);
            }
        }
        if (all > MOST_ALL || kinds.size() > MOST_BLOCKS || tints.size() > MOST_TINTS) return null;
        // Erst alles beisammen, dann packen: Byte für Byte in den Packer dauerte zehnmal so lange.
        ByteArrayOutputStream out = new ByteArrayOutputStream(4096 + all * 8), bytes = new ByteArrayOutputStream(2048);
        try {
            out.write(VERSION);
            two(out, kinds.size());
            for (Kind k : kinds.keySet()) {
                byte[] name = k.name.getBytes(StandardCharsets.UTF_8);
                out.write(name.length);
                out.write(name);
                out.write(k.flags);
                three(out, k.color);
                out.write(k.boxes.length / 6);
                out.write(k.boxes);
            }
            two(out, tints.size());
            for (int tint : tints.keySet()) three(out, tint);
            for (Run[] column : chunk.columns) {
                out.write(column.length);
                for (Run r : column) {
                    two(out, r.top);
                    out.write(r.size - 1);
                    two(out, kinds.get(r.kind));
                    out.write(r.faces);
                    two(out, r.tint == UNTINTED ? 0 : tints.get(r.tint & 0xFFFFFF));
                }
            }
            try (GZIPOutputStream packer = new GZIPOutputStream(bytes)) { out.writeTo(packer); }
        } catch (IOException e) {
            throw new IllegalStateException(e); // nur Speicher
        }
        return bytes.toByteArray();
    }

    private static void two(java.io.OutputStream out, int v) throws IOException {
        out.write(v);
        out.write(v >> 8);
    }

    private static void three(java.io.OutputStream out, int rgb) throws IOException {
        out.write(rgb >> 16);
        out.write(rgb >> 8);
        out.write(rgb);
    }

    public static Chunk decode(byte[] packed) throws IOException {
        Raw raw = Raw.read(packed);
        Run[][] columns = new Run[256][];
        for (int c = 0; c < 256; c++) columns[c] = raw.column(c);
        return new Chunk(columns);
    }

    /** Ein ausgepackter Chunk, dessen Säulen erst beim Gebrauch gelesen werden: So bleibt er klein im Speicher. */
    public static final class Raw {
        private final byte[] bytes;
        private final int[] at;
        private final Kind[] kinds;
        private final int[] tints;

        private Raw(byte[] bytes, int[] at, Kind[] kinds, int[] tints) {
            this.bytes = bytes;
            this.at = at;
            this.kinds = kinds;
            this.tints = tints;
        }

        public static Raw read(byte[] packed) throws IOException {
            byte[] raw;
            try (GZIPInputStream in = new GZIPInputStream(new java.io.ByteArrayInputStream(packed))) {
                raw = in.readNBytes(1 << 20);
            }
            try {
                ByteBuffer b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                if (b.get() != VERSION) throw new IOException("unknown pillar version");
                Kind[] kinds = new Kind[b.getShort() & 0xFFFF];
                for (int i = 0; i < kinds.length; i++) {
                    byte[] name = new byte[b.get() & 255];
                    b.get(name);
                    int flags = b.get() & 255, color = rgb(b);
                    byte[] boxes = new byte[(b.get() & 255) * 6];
                    b.get(boxes);
                    kinds[i] = new Kind(new String(name, StandardCharsets.UTF_8).intern(), flags, color, boxes);
                }
                int[] tints = new int[b.getShort() & 0xFFFF], at = new int[256];
                for (int i = 0; i < tints.length; i++) tints[i] = rgb(b);
                for (int c = 0; c < 256; c++) {
                    at[c] = b.position();
                    int n = b.get() & 255;
                    // Einmal prüfen: Danach kann keine Säule mehr ins Leere greifen.
                    for (int i = 0; i < n; i++) {
                        int o = b.position() + i * 8;
                        if (two(raw, o + 3) >= kinds.length || two(raw, o + 6) > tints.length) throw new IOException("damaged pillars");
                    }
                    b.position(b.position() + n * 8);
                }
                return new Raw(raw, at, kinds, tints);
            } catch (BufferUnderflowException | IndexOutOfBoundsException | IllegalArgumentException e) {
                throw new IOException("damaged pillars", e);
            }
        }

        private static int two(byte[] b, int o) { return b[o] & 255 | (b[o + 1] & 255) << 8; }

        /** Was er im Speicher belegt, ungefähr. */
        int weight() { return bytes.length + 1200; }

        private int top(int o) { return (short) two(bytes, o); }
        private int bottom(int o) { return top(o) - (bytes[o + 2] & 255); }
        private int faces(int o) { return bytes[o + 5] & 255; }

        /** Die Säule {@code (x & 15) << 4 | (z & 15)}. */
        public Run[] column(int c) {
            int o = at[c], n = bytes[o++] & 255;
            if (n == 0) return NONE;
            Run[] runs = new Run[n];
            for (int i = 0; i < n; i++, o += 8) {
                int tint = two(bytes, o + 6);
                runs[i] = new Run((short) two(bytes, o), (bytes[o + 2] & 255) + 1, kinds[two(bytes, o + 3)], bytes[o + 5] & 255, tint == 0 ? UNTINTED : tints[tint - 1]);
            }
            return runs;
        }
    }

    private static int rgb(ByteBuffer b) { return (b.get() & 255) << 16 | (b.get() & 255) << 8 | b.get() & 255; }

    // ----- Aus der Welt -------------------------------------------------------------------------------------------------------

    /**
     * Was die Rechnung von einem Block wissen muss. {@code kind == null}: nichts zu sehen (Luft, Gras, Farn). {@code closed}: welche seiner sechs
     * Seiten er ganz schließt; alle: ein fester Block. So ist ein Dach aus Stufen oder Treppen dicht, ein Fenster oder eine Tür nicht.
     */
    public record Cell(Kind kind, int closed, boolean tinted) {
        public static final int ALL = 63;
        public static final Cell AIR = new Cell(null, 0, false);
        boolean solid() { return closed == ALL; }
    }

    private static final int[] BACK = {DOWN, UP, SOUTH, WEST, NORTH, EAST};

    /**
     * Ein Ausschnitt der Welt: {@code wide × wide} Säulen ab {@code x0, z0}, {@code high} Blöcke ab {@code y0}. {@code cells}: Nummern in
     * {@code palette}, Reihenfolge {@code (y·wide + z)·wide + x}. Säulen, die nicht geladen sind, stehen in {@code missing}.
     */
    public record Volume(int x0, int y0, int z0, int wide, int high, char[] cells, List<Cell> palette, boolean[] missing) {
        int at(int x, int y, int z) { return (y * wide + z) * wide + x; }
    }

    /** Ein Ort, von dem aus in alle Richtungen gesehen wird (der Spieler), {@code far} Schritte weit. */
    public record Eye(int x, int y, int z, int far) {}

    private static final byte OUTSIDE = 1, INSIDE = 2;

    /**
     * Welche freien Stellen zu sehen sind: außen (offen nach oben, oder höchstens {@link #EAVES} Schritte davon) und innen (höchstens
     * {@link #ROOM} Schritte durch Türen und Fenster, oder vom Spieler aus). Was davon nicht zu erreichen ist, bleibt unbekannt: Die Karte
     * verrät keine Höhle, in der noch niemand war. {@code inside} falsch: nur außen.
     */
    public static byte[] seen(Volume v, boolean inside, Eye eye) {
        int n = v.wide, layer = n * n, all = layer * v.high;
        byte[] seen = new byte[all];
        byte[] closed = new byte[v.palette.size()];
        for (int i = 0; i < closed.length; i++) closed[i] = (byte) v.palette.get(i).closed;
        int[] low = new int[layer]; // bis hierhin ist die Säule von oben offen
        for (int c = 0; c < layer; c++) {
            low[c] = v.high;
            if (v.missing[c]) continue;
            for (int i = all - layer + c; i >= 0; i -= layer) {
                int here = closed[v.cells[i]];
                if ((here & UP) != 0) break;
                seen[i] = OUTSIDE;
                low[c] = i / layer;
                if ((here & DOWN) != 0) break;
            }
        }
        Spread spread = new Spread(v, closed);
        // Nur der Rand der offenen Stellen kann weiterführen: Sein Nachbar ist frei und noch nicht erreicht. Über der höchsten Säule
        // ringsum ist alles offen, dort braucht niemand zu suchen.
        for (int c = 0; c < layer; c++) {
            if (low[c] == v.high) continue;
            int x = c % n, z = c / n, high = low[c] + 1;
            if (x > 0) high = Math.max(high, low[c - 1]);
            if (x < n - 1) high = Math.max(high, low[c + 1]);
            if (z > 0) high = Math.max(high, low[c - n]);
            if (z < n - 1) high = Math.max(high, low[c + n]);
            for (int y = low[c]; y < high; y++) if (spread.leads(seen, y * layer + c)) spread.add(y * layer + c);
        }
        spread.go(seen, 0, inside ? ROOM : EAVES);
        if (inside && eye != null) {
            int x = eye.x - v.x0, y = eye.y - v.y0, z = eye.z - v.z0;
            if (x >= 0 && z >= 0 && y >= 0 && x < n && z < n && y < v.high && !v.missing[z * n + x] && closed[v.cells[v.at(x, y, z)]] != Cell.ALL) {
                // Von hier aus zählt jede Stelle, auch eine schon gesehene: Sie kann weiter in den Berg führen.
                byte[] own = new byte[all];
                int i = v.at(x, y, z);
                own[i] = INSIDE;
                spread.add(i);
                spread.go(own, EAVES, EAVES + eye.far);
                look(v, closed, own, x, y, z);
                for (int k = 0; k < all; k++) if (seen[k] == 0) seen[k] = own[k];
            }
        }
        return seen;
    }

    /** Jede freie Stelle, die nicht außen liegt, zählt als innen: für die eigene Karte mit allen Höhlen. */
    public static void everywhere(Volume v, byte[] seen) {
        boolean[] full = new boolean[v.palette.size()];
        for (int i = 0; i < full.length; i++) full[i] = v.palette.get(i).closed == Cell.ALL;
        int layer = v.wide * v.wide;
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] == 0 && !full[v.cells[i]] && !v.missing[i % layer]) seen[i] = INSIDE;
        }
    }

    /** So weit reicht der Blick in gerader Linie: In großen Hohlräumen (Vulkan, Halle) sieht man weiter, als die Schritte reichen. */
    public static final int VIEW = 64;
    private static final int RAYS = 24_000;

    /**
     * Strahlen vom Auge in alle Richtungen: Was sie durchqueren, bevor ein voller Block im Weg ist, hat man wirklich vor sich. Anders als
     * die Schritte gehen sie um keine Ecke, verraten also nichts, was man nicht sehen kann.
     */
    private static void look(Volume v, byte[] closed, byte[] seen, int ex, int ey, int ez) {
        int n = v.wide, layer = n * n;
        for (int r = 0; r < RAYS; r++) {
            double dy = 1 - (r + 0.5) * 2 / RAYS, flat = Math.sqrt(1 - dy * dy), turn = r * 2.399963229728653;
            double dx = flat * Math.cos(turn), dz = flat * Math.sin(turn);
            for (double t = 0.5; t <= VIEW; t += 0.5) {
                int x = (int) Math.floor(ex + 0.5 + dx * t), y = (int) Math.floor(ey + 0.5 + dy * t), z = (int) Math.floor(ez + 0.5 + dz * t);
                if (x < 0 || z < 0 || y < 0 || x >= n || z >= n || y >= v.high || v.missing[z * n + x]) break;
                int i = y * layer + z * n + x;
                if (closed[v.cells[i]] == Cell.ALL) break;
                if (seen[i] == 0) seen[i] = INSIDE;
            }
        }
    }

    /** Schritt für Schritt weiter, durch jede Seite, die keiner der beiden Blöcke schließt. */
    private static final class Spread {
        private final Volume v;
        private final byte[] closed;
        private final int n, layer, all;
        private int[] now = new int[4096], next = new int[4096];
        private int count, found;

        Spread(Volume v, byte[] closed) {
            this.v = v;
            this.closed = closed;
            n = v.wide;
            layer = n * n;
            all = layer * v.high;
        }

        void add(int i) {
            if (count == now.length) now = Arrays.copyOf(now, count * 2);
            now[count++] = i;
        }

        private boolean open(byte[] seen, int to, int c, int back) {
            return seen[to] == 0 && (closed[v.cells[to]] & back) == 0 && !v.missing[c];
        }

        boolean leads(byte[] seen, int i) {
            int here = closed[v.cells[i]], c = i % layer, x = c % n, z = c / n;
            return x > 0 && (here & WEST) == 0 && open(seen, i - 1, c - 1, EAST) || x < n - 1 && (here & EAST) == 0 && open(seen, i + 1, c + 1, WEST)
                    || z > 0 && (here & NORTH) == 0 && open(seen, i - n, c - n, SOUTH) || z < n - 1 && (here & SOUTH) == 0 && open(seen, i + n, c + n, NORTH)
                    || i >= layer && (here & DOWN) == 0 && open(seen, i - layer, c, UP) || i + layer < all && (here & UP) == 0 && open(seen, i + layer, c, DOWN);
        }

        private void mark(byte[] seen, int i, byte mark) {
            seen[i] = mark;
            next[found++] = i;
        }

        /** Die ersten {@link #EAVES} Schritte sind außen, danach ist es innen. */
        void go(byte[] seen, int from, int to) {
            for (int step = from + 1; step <= to && count > 0; step++) {
                byte mark = step > EAVES ? INSIDE : OUTSIDE;
                found = 0;
                if (next.length < count * 6) next = new int[count * 6];
                for (int k = 0; k < count; k++) {
                    int i = now[k], here = closed[v.cells[i]], c = i % layer, x = c % n, z = c / n;
                    if (x > 0 && (here & WEST) == 0 && open(seen, i - 1, c - 1, EAST)) mark(seen, i - 1, mark);
                    if (x < n - 1 && (here & EAST) == 0 && open(seen, i + 1, c + 1, WEST)) mark(seen, i + 1, mark);
                    if (z > 0 && (here & NORTH) == 0 && open(seen, i - n, c - n, SOUTH)) mark(seen, i - n, mark);
                    if (z < n - 1 && (here & SOUTH) == 0 && open(seen, i + n, c + n, NORTH)) mark(seen, i + n, mark);
                    if (i >= layer && (here & DOWN) == 0 && open(seen, i - layer, c, UP)) mark(seen, i - layer, mark);
                    if (i + layer < all && (here & UP) == 0 && open(seen, i + layer, c, DOWN)) mark(seen, i + layer, mark);
                }
                int[] swap = now;
                now = next;
                next = swap;
                count = found;
            }
            count = 0;
        }
    }

    /** Wer die Biomfarbe eines Blocks kennt; sonst {@link #UNTINTED}. */
    public interface Tints {
        int tint(int x, int y, int z, Kind kind);
    }

    /**
     * Die Säulen eines Chunks aus dem Ausschnitt: jeder Block mit einer Seite zu einer gesehenen Stelle dieser Art.
     *
     * @param known was von diesem Chunk schon bekannt war (oder {@code null}): Es bleibt, solange der Block noch dort steht und die Seite noch
     *              frei ist. So geht beim Weitergehen nichts verloren, was man vorhin gesehen hat.
     */
    public static Chunk chunk(Volume v, byte[] seen, int cx, int cz, boolean inside, Chunk known, Tints tints) {
        byte want = inside ? INSIDE : OUTSIDE;
        int n = v.wide, layer = n * n, all = layer * v.high;
        Run[][] columns = new Run[256][];
        List<Run> runs = new ArrayList<>();
        int[] step = {layer, -layer, -n, 1, n, -1};
        byte[] before = known == null ? null : new byte[v.high];
        Cell[] palette = v.palette.toArray(Cell[]::new);
        boolean[] full = new boolean[palette.length];
        for (int i = 0; i < full.length; i++) full[i] = palette[i].solid();
        for (int c = 0; c < 256; c++) {
            int x = (cx << 4 | c >> 4) - v.x0, z = (cz << 4 | c & 15) - v.z0, column = z * n + x;
            runs.clear();
            if (before != null) remember(before, known.columns[c], v.y0);
            Kind kind = null;
            int top = 0, size = 0, faces = 0, tint = UNTINTED;
            boolean middle = x > 0 && z > 0 && x < n - 1 && z < n - 1;
            for (int y = v.high - 1; y >= 0; y--) {
                int i = y * layer + column;
                // Die allermeisten Blöcke stecken mitten im Boden: Ringsum hat niemand hingesehen.
                if (middle && size == 0 && y > 0 && y < v.high - 1 && full[v.cells[i]] && (before == null || before[y] == 0)
                        && (seen[i - 1] | seen[i + 1] | seen[i - n] | seen[i + n] | seen[i - layer] | seen[i + layer]) == 0) continue;
                Cell cell = palette[v.cells[i]];
                int free = 0;
                if (cell.kind != null) {
                    int old = before == null ? 0 : before[y];
                    for (int f = 0; f < 6; f++) {
                        int bit = 1 << f;
                        if (f == 0 && y == v.high - 1) { if (!inside) free |= bit; continue; }
                        if (f == 1 && y == 0) { free |= old & bit; continue; } // was darunter liegt, zeigt dieser Ausschnitt nicht
                        if (f == 2 && z == 0 || f == 3 && x == n - 1 || f == 4 && z == n - 1 || f == 5 && x == 0) continue;
                        int j = i + step[f];
                        Cell beside = palette[v.cells[j]];
                        if ((beside.closed & BACK[f]) != 0) continue;
                        // Zwischen gleichen durchsichtigen Blöcken (Wasser, Glas) ist keine Seite zu sehen.
                        if (!cell.solid() && beside.kind != null && beside.kind.name.equals(cell.kind.name) && cell.kind.boxes.length == 0) continue;
                        // Neben einem Block voll Wasser hat Wasser keine Seite: Der zeichnet sein Wasser selbst.
                        if (beside.kind != null && (beside.kind.flags & WET) != 0 && cell.kind.name.equals("minecraft:water")) continue;
                        // Eine ganz geschlossene Seite sieht man von nebenan, die eines Zauns oder einer Stufe auch von der Stelle selbst.
                        byte place = (cell.closed & bit) != 0 ? seen[j] : seen[i];
                        if (place == want || place == 0 && (old & bit) != 0) free |= bit;
                    }
                }
                // Auch das Innere einer Krone: Aufgeschnitten ist sie sonst hohl.
                boolean leaves = cell.kind != null && (cell.kind.flags & 4) != 0 && seen[i] == want;
                if (free == 0 && !leaves) {
                    if (size > 0) runs.add(new Run(top, size, kind, faces, tint));
                    size = 0;
                    continue;
                }
                int color = cell.tinted ? tints.tint(x + v.x0, y + v.y0, z + v.z0, cell.kind) : UNTINTED;
                if (size > 0 && size < 256 && kind.equals(cell.kind) && tint == color && (faces & SIDES) == (free & SIDES) && (faces & DOWN) == 0 && (free & UP) == 0) {
                    size++;
                    faces |= free;
                    continue;
                }
                if (size > 0) runs.add(new Run(top, size, kind, faces, tint));
                kind = cell.kind;
                top = y + v.y0;
                size = 1;
                faces = free;
                tint = color;
            }
            if (size > 0) runs.add(new Run(top, size, kind, faces, tint));
            // Sehr verschachtelte Säulen: Das Oberste zählt.
            columns[c] = runs.isEmpty() ? NONE : runs.subList(0, Math.min(MOST_RUNS, runs.size())).toArray(Run[]::new);
        }
        return new Chunk(columns);
    }

    private static void remember(byte[] before, Run[] column, int y0) {
        Arrays.fill(before, (byte) 0);
        for (Run r : column) {
            for (int y = r.top; y >= r.bottom(); y--) {
                int i = y - y0;
                if (i < 0 || i >= before.length) continue;
                before[i] = (byte) (r.faces & SIDES | (y == r.top ? r.faces & UP : 0) | (y == r.bottom() ? r.faces & DOWN : 0));
            }
        }
    }

    // ----- Für die Karte ------------------------------------------------------------------------------------------------------

    /** Außen und innen zusammen: Ein Block kann in beiden stehen, mit verschiedenen freien Seiten. */
    public static Chunk merge(Chunk a, Chunk b) {
        if (a == null) return b;
        if (b == null) return a;
        Run[][] columns = new Run[256][];
        for (int c = 0; c < 256; c++) columns[c] = merge(a.columns[c], b.columns[c]);
        return new Chunk(columns);
    }

    /** {@code now} und dazu, was {@code before} unter der Höhe {@code y0} kannte. */
    public static Chunk keepBelow(Chunk now, Chunk before, int y0) {
        if (before == null) return now;
        Run[][] columns = new Run[256][];
        for (int c = 0; c < 256; c++) {
            List<Run> all = new ArrayList<>(Arrays.asList(now.columns[c]));
            for (Run r : before.columns[c]) {
                if (r.bottom() >= y0) continue;
                int top = Math.min(r.top, y0 - 1);
                all.add(top == r.top ? r : new Run(top, top - r.bottom() + 1, r.kind, r.faces & ~UP, r.tint));
            }
            columns[c] = all.subList(0, Math.min(MOST_RUNS, all.size())).toArray(Run[]::new);
        }
        return new Chunk(columns);
    }

    static Run[] merge(Run[] a, Run[] b) {
        if (a.length == 0) return b;
        if (b.length == 0) return a;
        List<Run> out = new ArrayList<>(a.length + b.length);
        int i = 0, j = 0, y = Integer.MAX_VALUE;
        while (i < a.length || j < b.length) {
            Run p = i < a.length ? a[i] : null, q = j < b.length ? b[j] : null;
            int pt = p == null ? Integer.MIN_VALUE : Math.min(p.top, y), qt = q == null ? Integer.MIN_VALUE : Math.min(q.top, y);
            int from = Math.max(pt, qt);
            boolean inP = p != null && pt == from, inQ = q != null && qt == from;
            // Bis hierher ändert sich nichts: das Ende eines der beiden, der Anfang des anderen, oder ein einzelner Block mit eigener Ober- oder Unterseite.
            int to = Integer.MIN_VALUE;
            if (inP) to = Math.max(to, p.bottom()); else if (p != null) to = Math.max(to, p.top + 1);
            if (inQ) to = Math.max(to, q.bottom()); else if (q != null) to = Math.max(to, q.top + 1);
            int faces = 0;
            if (inP) faces |= p.faces & SIDES | (from == p.top ? p.faces & UP : 0) | (to == p.bottom() ? p.faces & DOWN : 0);
            if (inQ) faces |= q.faces & SIDES | (from == q.top ? q.faces & UP : 0) | (to == q.bottom() ? q.faces & DOWN : 0);
            Run main = inP ? p : q;
            Run last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.bottom() == from + 1 && last.kind.equals(main.kind) && last.tint == main.tint && last.size + from - to + 1 <= 256
                    && (last.faces & SIDES) == (faces & SIDES) && (last.faces & DOWN) == 0 && (faces & UP) == 0) {
                out.set(out.size() - 1, new Run(last.top, last.size + from - to + 1, last.kind, last.faces | faces, last.tint));
            } else {
                out.add(new Run(from, from - to + 1, main.kind, faces, main.tint));
            }
            y = to - 1;
            if (p != null && p.bottom() > y) i++;
            if (q != null && q.bottom() > y) j++;
        }
        return out.toArray(Run[]::new);
    }

    /** Was an der Schnittkante einer Säule steht. */
    public enum Cut { OPEN, BLOCK, ROCK }

    /** Ein voller Würfel: ohne eigene Quader, oder einer, dem nur ein Merkzeichen für sein Aussehen beiliegt. */
    static boolean cube(Kind kind) {
        byte[] q = kind.boxes();
        return q.length == 0 || q.length == 12 && q[0] == 0 && q[1] == 0 && q[2] == 0 && q[3] == 16 && q[4] == 16 && q[5] == 16;
    }

    /**
     * Ob die Säule auf der Höhe {@code y} frei ist, dort ein bekannter Block steht oder Fels, in den niemand gesehen hat. Ein Block mit freier
     * Oberseite ist ein Boden: Darüber war Luft. Er zeigt sich in jeder Tiefe, auch wenn seine Decke niemand kennt (Xaeros Höhlenschichten
     * haben nur Böden), sonst bliebe von einer Höhle nur, was dicht unter dem Schnitt liegt (wie {@code schnitt} der Webseite).
     */
    public static Cut cut(Run[] column, int y) {
        Run above = null;
        for (Run r : column) {
            if (r.bottom() > y) { above = r; continue; }
            if (r.top >= y) return Cut.BLOCK;
            if ((r.faces & UP) != 0) return Cut.OPEN;
            break;
        }
        return above == null || (above.faces & DOWN) != 0 || (above.kind.flags & 1) == 0 ? Cut.OPEN : Cut.ROCK;
    }

    /**
     * Von einer Höhe aus eine Säule hinab, außen und innen zusammen: dasselbe wie {@link #merge}, {@link #cut(Run[], int)} und {@link #below},
     * aber ohne ein einziges Objekt je Säule. Beim Aufschneiden sind es hunderttausende je Stufe des Reglers.
     */
    static final class Walk {
        private Raw a, b;
        /** Je Teil das nächste Stück und wie viele noch kommen. */
        private int ao, an, bo, bn, last, c;
        private boolean first;
        /** Das Stück, auf dem {@link #next} steht. */
        int top, tint;
        Kind kind;

        /** {@code a} geht vor, wo beide denselben Block kennen; einer von beiden darf {@code null} sein. */
        Cut start(Raw a, Raw b, int c, int y) {
            this.a = a;
            this.b = b;
            this.c = c;
            ao = bo = an = bn = 0;
            int above = 0, below = 0; // die letzten Stücke, die ganz über der Höhe liegen
            if (a != null) {
                an = a.bytes[ao = a.at[c]] & 255;
                for (ao++; an > 0 && a.bottom(ao) > y; an--, ao += 8) above = ao;
            }
            if (b != null) {
                bn = b.bytes[bo = b.at[c]] & 255;
                for (bo++; bn > 0 && b.bottom(bo) > y; bn--, bo += 8) below = bo;
            }
            last = y + 1;
            first = an > 0 && a.top(ao) >= y || bn > 0 && b.top(bo) >= y;
            if (first) return Cut.BLOCK;
            if (above == 0 && below == 0) return Cut.OPEN;
            int low = Math.min(above == 0 ? Integer.MAX_VALUE : a.bottom(above), below == 0 ? Integer.MAX_VALUE : b.bottom(below));
            boolean inA = above != 0 && a.bottom(above) == low, inB = below != 0 && b.bottom(below) == low;
            if (inA && (a.faces(above) & DOWN) != 0 || inB && (b.faces(below) & DOWN) != 0) return Cut.OPEN;
            int next = Math.max(an > 0 ? a.top(ao) : Integer.MIN_VALUE, bn > 0 ? b.top(bo) : Integer.MIN_VALUE);
            if (next != Integer.MIN_VALUE
                    && (an > 0 && a.top(ao) == next && (a.faces(ao) & UP) != 0 || bn > 0 && b.top(bo) == next && (b.faces(bo) & UP) != 0)) return Cut.OPEN;
            Kind over = inA ? a.kinds[Raw.two(a.bytes, above + 3)] : b.kinds[Raw.two(b.bytes, below + 3)];
            return (over.flags & 1) == 0 ? Cut.OPEN : Cut.ROCK;
        }

        /** Weiter zur nächsten Oberseite darunter; die Schnittfläche selbst zählt als eine. {@code false}: Es kommt keine mehr. */
        boolean next() {
            int at;
            if (first) at = last - 1;
            else {
                while (an > 0 && (a.top(ao) >= last || (a.faces(ao) & UP) == 0)) { an--; ao += 8; }
                while (bn > 0 && (b.top(bo) >= last || (b.faces(bo) & UP) == 0)) { bn--; bo += 8; }
                if (an == 0 && bn == 0) return false;
                at = Math.max(an == 0 ? Integer.MIN_VALUE : a.top(ao), bn == 0 ? Integer.MIN_VALUE : b.top(bo));
            }
            first = false;
            last = at;
            int o = a == null ? 0 : holding(a, at);
            Raw from = o == 0 ? b : a;
            if (o == 0) o = holding(b, at);
            int t = Raw.two(from.bytes, o + 6);
            top = at;
            kind = from.kinds[Raw.two(from.bytes, o + 3)];
            tint = t == 0 ? UNTINTED : from.tints[t - 1];
            return true;
        }

        /** Das Stück mit dem Block auf dieser Höhe, oder 0. */
        private int holding(Raw r, int y) {
            int o = r.at[c], n = r.bytes[o++] & 255;
            for (; n > 0; n--, o += 8) if (r.bottom(o) <= y) return r.top(o) >= y ? o : 0;
            return 0;
        }
    }

    /** Die Säule bis zur Höhe {@code y}; ein durchgeschnittener Block zeigt seine Schnittfläche. */
    public static Run[] below(Run[] column, int y) {
        int first = 0;
        while (first < column.length && column[first].bottom() > y) first++;
        if (first == column.length) return NONE;
        Run[] out = Arrays.copyOfRange(column, first, column.length);
        Run r = out[0];
        if (r.top >= y) out[0] = new Run(y, y - r.bottom() + 1, r.kind, r.faces | UP, r.tint);
        return out;
    }

    /** Der Boden, auf den man von der Höhe {@code y} aus sieht: das oberste Stück mit freier Oberseite, das deckt; {@code null}: keiner bekannt. */
    public static Run floor(Run[] column, int y) {
        for (Run r : below(column, y)) if ((r.faces & UP) != 0 && (r.kind.flags & 1) != 0) return r;
        return null;
    }
}
