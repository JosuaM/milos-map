package io.github.josuam.milosmap.core;

import io.github.josuam.milosmap.core.Pillars.Cut;
import io.github.josuam.milosmap.core.Pillars.Raw;
import io.github.josuam.milosmap.core.Pillars.Run;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Die Blocksäulen ({@link Pillars}) einer Welt, je Gegend aus 8 × 8 Chunks: die selbst gesehenen ({@code saeulen/eigene/…}), die vom
 * Kartenserver ({@code saeulen/<Karte>/…}) und alle Hohlräume dessen, was dein Spiel geladen hatte ({@code saeulen/alles/…}). Die letzten
 * bleiben immer auf diesem Rechner. Dimensionen heißen wie dort. Liest von der Platte: nie auf dem Spielthread aufrufen.
 */
public final class PillarStore {
    public static final int CHUNKS = 8, BLOCKS = CHUNKS * 16;
    private static final int MOST_AREAS = 96, MAGIC = 0x4D53_4131; // "MSA1"
    /** Merkmal in der eigenen Datei: Das hat der Kartenserver noch nicht. */
    private static final int UNSENT = 0x10;
    /** Merkmal: Darin steckt etwas aus Xaeros Karte. Bevor es hinausgeht, zählt erst, was der Kartenserver dort schon hat. */
    private static final int IMPORTED = 0x20;

    /** Eine Gegend: gepackte Chunks, Art 0 außen, 1 innen, Stelle {@code (cz & 7) * 8 + (cx & 7)}. */
    private static final class Area {
        final byte[][][] packed = new byte[2][64][];
        final boolean[][] unsent = new boolean[2][64];
        final boolean[] imported = new boolean[64];
        /** Beim Kartenserver: der Stand, für den sie gilt. */
        String version = "";
        boolean dirty;
    }

    private final Path root;
    private final MapStore store;
    private final Map<String, Area> areas = new LinkedHashMap<>(64, 0.75f, true);
    /** Ausgepackte Chunks, die am längsten unbenutzten zuerst; so viele, wie ein kleiner Rechner entbehren kann. */
    private final Map<String, Raw> raws = new LinkedHashMap<>(256, 0.75f, true);
    private static final long MOST_RAW = Math.max(8L << 20, Math.min(32L << 20, Runtime.getRuntime().maxMemory() / 100));
    private long rawBytes;
    /** Stände des Kartenservers je {@code Dimension/rx_rz}: "außen.innen". */
    private final Map<String, String> versions = new HashMap<>();
    /** Die Übersicht ist da, mit allem, was Mitglieder sehen: Erst dann heißt „nicht genannt“ auch „nicht da“. */
    private boolean known;
    /** Was in dieser Sitzung schon hinausging oder noch einmal hinausgeht: höchstens einmal nachschicken. */
    private final Set<String> told = new HashSet<>();
    private String tag = "";

    PillarStore(MapStore store) {
        this.store = store;
        this.root = store.root().resolve("saeulen");
    }

    /** Die Dimension der Säulen zu einer Ebene der Karte, oder {@code null}: Dort gibt es keine. */
    public static String dimensionOf(String layer) {
        String plain = layer.endsWith(MapStore.SHARED) ? layer.substring(0, layer.length() - MapStore.SHARED.length()) : layer;
        String dim = Names.dimensionOf(plain);
        // Im Nether zu jeder Ebene (Decke, Höhenbereich, Schnitt): Gezeichnet wird nur, was zur Höhe der Karte passt.
        if (dim.equals("minecraft_the_nether")) return "nether";
        if (Names.isCut(plain)) return Names.dimensionLabel(plain);
        return switch (plain) {
            case "minecraft_overworld" -> "overworld";
            case "minecraft_the_end" -> "end";
            default -> null;
        };
    }

    private static String key(boolean own, String dim, int rx, int rz) { return (own ? "eigene/" : "netz/") + dim + "/" + rx + "_" + rz; }

    private Path file(String key) {
        return key.startsWith("netz/") ? root.resolve("netz_" + MapStore.folderName(tag)).resolve(key.substring(5) + ".bin") : root.resolve(key + ".bin");
    }

    /** Die Gegend; {@code null}, wenn es sie nicht gibt und {@code create} falsch ist oder die Datei gerade nicht lesbar ist. Nur unter der Sperre. */
    private Area area(String key, boolean create) {
        Area area = areas.get(key);
        if (area == null && !areas.containsKey(key)) {
            try {
                area = read(file(key));
            } catch (IOException e) {
                return null; // gerade nicht lesbar: nichts merken und nie neu beginnen, sonst wäre das Gesehene überschrieben
            }
            areas.put(key, area); // auch „gibt es nicht“ ist gemerkt
            if (areas.size() > MOST_AREAS) shrink();
        }
        if (area == null && create) areas.put(key, area = new Area());
        return area;
    }

    private void shrink() {
        for (var it = areas.entrySet().iterator(); it.hasNext() && areas.size() > MOST_AREAS * 3 / 4;) {
            var old = it.next();
            if (old.getValue() != null && old.getValue().dirty && !write(old.getKey(), old.getValue())) continue;
            it.remove();
        }
    }

    /** {@code null}: keine oder eine kaputte Datei (neu erfassen oder neu holen). Wirft, wenn sie sich nur gerade nicht lesen lässt. */
    private static Area read(Path file) throws IOException {
        if (!Files.exists(file)) return null;
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != MAGIC) return null;
            Area area = new Area();
            area.version = in.readUTF();
            for (int n = in.readUnsignedByte(); n > 0; n--) {
                int at = in.readUnsignedByte(), kind = in.readUnsignedByte(), size = in.readInt();
                if (at > 63 || (kind & 15) > 1 || size < 0 || size > 1 << 20) return null;
                area.packed[kind & 1][at] = in.readNBytes(size);
                area.unsent[kind & 1][at] = (kind & UNSENT) != 0;
                if ((kind & IMPORTED) != 0) area.imported[at] = true;
            }
            return area;
        } catch (java.io.EOFException | java.io.UTFDataFormatException damaged) {
            return null;
        }
    }

    private boolean write(String key, Area area) {
        Path file = file(key);
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(1 << 16);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(MAGIC);
            out.writeUTF(area.version);
            int n = 0;
            for (byte[][] kind : area.packed) for (byte[] p : kind) if (p != null) n++;
            out.writeByte(n);
            for (int kind = 0; kind < 2; kind++) {
                for (int at = 0; at < 64; at++) {
                    byte[] p = area.packed[kind][at];
                    if (p == null) continue;
                    out.writeByte(at);
                    out.writeByte(kind | (area.unsent[kind][at] ? UNSENT : 0) | (kind == 1 && area.imported[at] ? IMPORTED : 0));
                    out.writeInt(p.length);
                    out.write(p);
                }
            }
            Files.write(temp, bytes.toByteArray());
            SafeFile.replace(temp, file);
            area.dirty = false;
            return true;
        } catch (IOException e) {
            return false; // bleibt geändert, der nächste Durchgang versucht es wieder
        }
    }

    public synchronized void save() {
        for (var e : areas.entrySet()) if (e.getValue() != null && e.getValue().dirty) write(e.getKey(), e.getValue());
    }

    // ----- Eigene ---------------------------------------------------------------------------------------------------------------

    private static int place(int cx, int cz) { return (cz & 7) * 8 + (cx & 7); }

    /** Was von einem Chunk schon bekannt ist; {@code null}: nichts. */
    public synchronized byte[] packed(boolean own, String dim, int cx, int cz, boolean inside) {
        if (!own) follow();
        Area area = area(key(own, dim, cx >> 3, cz >> 3), false);
        return area == null ? null : area.packed[inside ? 1 : 0][place(cx, cz)];
    }

    /** Ein selbst gesehener Chunk. {@code true}: Er ist anders als bisher, oder der Kartenserver hat ihn noch nicht. */
    public boolean put(String dim, int cx, int cz, boolean inside, byte[] packed) {
        boolean changed;
        synchronized (this) {
            String key = key(true, dim, cx >> 3, cz >> 3);
            Area area = area(key, true);
            if (area == null) return false;
            int kind = inside ? 1 : 0, at = place(cx, cz);
            changed = !Arrays.equals(area.packed[kind][at], packed);
            if (!changed) {
                if (!area.unsent[kind][at] && missing(dim, cx, cz, kind) && told.add(chunk(dim, cx, cz, kind))) {
                    area.unsent[kind][at] = true;
                    area.dirty = true;
                }
                return area.unsent[kind][at];
            }
            area.packed[kind][at] = packed;
            area.unsent[kind][at] = true;
            if (inside) area.imported[at] = false; // selbst gesehen
            area.dirty = true;
            stale(key + "/" + kind + "/" + at);
        }
        store.pillarsChanged(dim, cx, cz);
        return true;
    }

    private static String allKey(String dim, int cx, int cz) { return "alles/" + dim + "/" + (cx >> 3) + "_" + (cz >> 3); }

    /** Alle Hohlräume eines geladenen Chunks, auch die, in denen du noch nicht warst. Nur für deine Karte: Das geht nie hinaus. */
    public void putAll(String dim, int cx, int cz, byte[] packed) {
        synchronized (this) {
            String key = allKey(dim, cx, cz);
            Area area = area(key, true);
            int at = place(cx, cz);
            if (area == null || Arrays.equals(area.packed[1][at], packed)) return;
            area.packed[1][at] = packed;
            area.dirty = true;
            stale(key + "/1/" + at);
        }
        store.cavesChanged(dim, cx, cz);
    }

    /** Die Hohlräume dieses Chunks aus {@link #putAll}; {@code null}: keine. */
    public synchronized byte[] all(String dim, int cx, int cz) {
        Area area = area(allKey(dim, cx, cz), false);
        return area == null ? null : area.packed[1][place(cx, cz)];
    }

    /** Ein Chunk mit Räumen und Höhlen aus Xaeros Karte. */
    void putImported(String dim, int cx, int cz, byte[] packed) {
        if (!put(dim, cx, cz, true, packed)) return;
        synchronized (this) {
            Area area = area(key(true, dim, cx >> 3, cz >> 3), false);
            if (area != null) area.imported[place(cx, cz)] = true;
        }
    }

    /**
     * Vor dem Senden: Steckt in diesem Chunk etwas aus Xaeros Karte, muss erst feststehen, was der Kartenserver dort hat; das geht vor.
     * {@code false}: Diese Gegend ist erst zu holen.
     */
    public synchronized boolean settled(String dim, int cx, int cz) {
        byte[] own, there;
        synchronized (this) {
            Area area = area(key(true, dim, cx >> 3, cz >> 3), false);
            int at = place(cx, cz);
            if (area == null || !area.imported[at] || !area.unsent[1][at]) return true;
            follow();
            if (!known) return false;
            String version = versions.get(dim + "/" + (cx >> 3) + "_" + (cz >> 3));
            if (version == null || version.endsWith(".0")) return true; // dort war innen noch niemand
            Area net = area(key(false, dim, cx >> 3, cz >> 3), false);
            if (net == null || !net.version.equals(version)) return false;
            own = area.packed[1][at];
            there = net.packed[1][at];
        }
        if (there == null || Arrays.equals(own, there)) return true;
        byte[] both;
        try {
            both = Pillars.encode(XaeroCaves.add(Pillars.decode(there), null, Pillars.decode(own)));
        } catch (IOException e) {
            both = null;
        }
        boolean nothingNew = both == null || Arrays.equals(both, there);
        putImported(dim, cx, cz, nothingNew ? there : both);
        if (nothingNew) arrived(dim, cx, cz, true, there);
        return true;
    }

    /** Nimmt einen Chunk, der dem Kartenserver noch fehlt. */
    public interface Missing {
        void at(String dim, int cx, int cz);
    }

    /**
     * Geht die eigene Ablage Gegend für Gegend durch: Was ohne Verbindung (oder von einer Fassung, die Räume und Höhlen für sich behielt)
     * aufgezeichnet wurde, trägt noch das Merkmal {@link #UNSENT}. {@code caves}: auch Räume und Höhlen. Einmal je Sitzung und Karte.
     */
    public Backlog backlog(boolean caves) { return new Backlog(caves); }

    public final class Backlog {
        /** So viele Gegenden höchstens je Durchgang: Eine Ablage kann aus Tausenden Dateien bestehen. */
        private static final int AT_ONCE = 8;
        private final boolean caves;
        private final String forTag = MapStore.sharedTag;
        private ArrayDeque<String> keys;
        private volatile boolean done;

        private Backlog(boolean caves) { this.caves = caves; }

        public boolean of(PillarStore store, String tag, boolean caves) { return store == PillarStore.this && tag.equals(forTag) && caves == this.caves; }
        public boolean done() { return done; }

        /** Die nächsten Gegenden, bis eine etwas hergibt. Liest von der Platte: nie auf dem Spielthread. */
        public void next(Missing missing) {
            if (keys == null) keys = list();
            boolean found = false;
            for (int n = 0; n < AT_ONCE && !found && !keys.isEmpty(); n++) found = look(keys.poll(), missing);
            if (keys.isEmpty()) done = true;
        }

        private ArrayDeque<String> list() {
            ArrayDeque<String> all = new ArrayDeque<>();
            for (String dim : new String[] {"overworld", "nether", "end"}) {
                Path folder = root.resolve("eigene").resolve(dim);
                if (!Files.isDirectory(folder)) continue;
                try (var files = Files.list(folder)) {
                    files.map(f -> f.getFileName().toString()).filter(f -> f.matches("-?\\d{1,6}_-?\\d{1,6}\\.bin"))
                            .forEach(f -> all.add("eigene/" + dim + "/" + f.substring(0, f.length() - 4)));
                } catch (IOException e) {
                    // gerade nicht lesbar: in der nächsten Sitzung
                }
            }
            return all;
        }

        private boolean look(String key, Missing missing) {
            boolean[] here = new boolean[64];
            synchronized (PillarStore.this) {
                Area area = areas.get(key);
                if (area == null) {
                    // Am Zwischenlager vorbei: Der Durchgang soll nichts hinausdrängen, was die Karte gerade zeigt.
                    try { area = read(file(key)); } catch (IOException e) { return false; }
                }
                if (area == null) return false;
                for (int kind = 0; kind < (caves ? 2 : 1); kind++) for (int at = 0; at < 64; at++) here[at] |= area.unsent[kind][at] && area.packed[kind][at] != null;
            }
            String[] part = key.split("/"), corner = part[2].split("_");
            int rx = Integer.parseInt(corner[0]), rz = Integer.parseInt(corner[1]);
            boolean any = false;
            for (int at = 0; at < 64; at++) {
                if (!here[at]) continue;
                any = true;
                missing.at(part[1], rx * CHUNKS + (at & 7), rz * CHUNKS + (at >> 3));
            }
            return any;
        }
    }

    /** Ein eigener Chunk, den der Kartenserver noch nicht hat, sonst {@code null}. */
    public synchronized byte[] unsent(String dim, int cx, int cz, boolean inside) {
        Area area = area(key(true, dim, cx >> 3, cz >> 3), false);
        int kind = inside ? 1 : 0, at = place(cx, cz);
        return area == null || !area.unsent[kind][at] ? null : area.packed[kind][at];
    }

    /** Der Kartenserver hat {@code packed} jetzt. Ist der Chunk seit dem Packen ein anderer, steht der neue Stand weiter aus. */
    public synchronized void arrived(String dim, int cx, int cz, boolean inside, byte[] packed) {
        if (!Arrays.equals(unsent(dim, cx, cz, inside), packed)) return;
        mark(dim, cx, cz, inside, false);
        told.add(chunk(dim, cx, cz, inside ? 1 : 0));
    }

    private static String chunk(String dim, int cx, int cz, int kind) { return dim + "/" + cx + "_" + cz + "/" + kind; }

    /**
     * Ob der Kartenserver diesen Chunk nachweislich nicht hat, obwohl er einmal hinausging: Sein Speicher war für den Tag voll, oder das
     * Gebiet war ausgeblendet und ist es nicht mehr. Nur unter der Sperre.
     */
    private boolean missing(String dim, int cx, int cz, int kind) {
        follow();
        if (!known) return false;
        String version = versions.get(dim + "/" + (cx >> 3) + "_" + (cz >> 3));
        if (version == null) return true;
        Area there = area(key(false, dim, cx >> 3, cz >> 3), false);
        return there != null && there.version.equals(version) && there.packed[kind][place(cx, cz)] == null;
    }

    /** Niemand weiß, ob er ankam: noch einmal schicken. */
    public synchronized void lost(String dim, int cx, int cz, boolean inside) { mark(dim, cx, cz, inside, true); }

    private void mark(String dim, int cx, int cz, boolean inside, boolean unsent) {
        Area area = area(key(true, dim, cx >> 3, cz >> 3), false);
        int kind = inside ? 1 : 0, at = place(cx, cz);
        if (area == null || area.packed[kind][at] == null || area.unsent[kind][at] == unsent) return;
        area.unsent[kind][at] = unsent;
        area.dirty = true;
    }

    /** Nimmt alle Räume und Höhlen heraus, die nur aus Xaeros Karte stammen (Reparatur eines Imports). */
    void dropImported() {
        Path folder = root.resolve("eigene").resolve("overworld");
        if (!Files.isDirectory(folder)) return;
        java.util.List<String> names;
        try (var files = Files.list(folder)) {
            names = files.map(f -> f.getFileName().toString()).filter(f -> f.matches("-?\\d+_-?\\d+\\.bin")).toList();
        } catch (IOException e) {
            return;
        }
        for (String name : names) {
            String key = "eigene/overworld/" + name.substring(0, name.length() - 4);
            String[] corner = name.substring(0, name.length() - 4).split("_");
            java.util.List<Integer> gone = new java.util.ArrayList<>();
            synchronized (this) {
                Area area = area(key, false);
                if (area == null) continue;
                for (int at = 0; at < 64; at++) {
                    if (!area.imported[at]) continue;
                    area.packed[1][at] = null;
                    area.unsent[1][at] = false;
                    area.imported[at] = false;
                    stale(key + "/1/" + at);
                    gone.add(at);
                }
                if (!gone.isEmpty()) write(key, area);
            }
            for (int at : gone) store.pillarsChanged("overworld", Integer.parseInt(corner[0]) * CHUNKS + (at & 7), Integer.parseInt(corner[1]) * CHUNKS + (at >> 3));
        }
    }

    // ----- Vom Kartenserver -----------------------------------------------------------------------------------------------------

    /** Eine andere Karte hat andere Säulen. Nur unter der Sperre. */
    private void follow() {
        String now = MapStore.sharedTag;
        if (now.equals(tag)) return;
        areas.keySet().removeIf(k -> k.startsWith("netz/"));
        for (String k : raws.keySet().stream().filter(k -> k.startsWith("netz/")).toList()) stale(k);
        versions.clear();
        known = false;
        told.clear();
        tag = now;
    }

    /** Neue Stände: je {@code Dimension/rx_rz} "außen.innen". {@code all}: die ganze Übersicht; {@code member}: mit Ausweis geholt. */
    public synchronized void versions(Map<String, String> news, boolean all, boolean member) {
        follow();
        if (all) {
            versions.clear();
            known = member;
        }
        versions.putAll(news);
    }

    /** Der Stand, der für diese Gegend zu holen ist, oder {@code null}: Sie ist da, oder es gibt dort nichts. */
    public synchronized String wanted(String dim, int rx, int rz) {
        follow();
        String version = versions.get(dim + "/" + rx + "_" + rz);
        if (version == null) return null;
        Area area = area(key(false, dim, rx, rz), false);
        return area != null && area.version.equals(version) ? null : version;
    }

    /** Eine Gegend, wie der Kartenserver sie schickt: je Chunk [Stelle][Art][Länge u32][gzip]; {@code null}: leer. */
    public void fetched(String forTag, String dim, int rx, int rz, String version, byte[] answer) {
        Area area = new Area();
        area.version = version;
        area.dirty = true;
        if (answer != null) {
            ByteBuffer b = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN);
            while (b.remaining() >= 6) {
                int at = b.get() & 63, kind = b.get() & 1, size = b.getInt();
                if (size < 0 || size > b.remaining()) return; // abgeschnitten: beim nächsten Mal noch einmal
                b.get(area.packed[kind][at] = new byte[size]);
            }
        }
        boolean[] news = new boolean[64];
        synchronized (this) {
            follow();
            if (!forTag.equals(tag)) return;
            String key = key(false, dim, rx, rz);
            Area before = area(key, false);
            for (int at = 0; at < 64; at++) {
                for (int kind = 0; kind < 2; kind++) {
                    if (Arrays.equals(before == null ? null : before.packed[kind][at], area.packed[kind][at])) continue;
                    stale(key + "/" + kind + "/" + at);
                    news[at] = true;
                }
            }
            areas.put(key, area);
            write(key, area);
        }
        for (int at = 0; at < 64; at++) if (news[at]) store.pillarsChanged(dim, rx * 8 + (at & 7), rz * 8 + (at >> 3));
    }

    // ----- Zum Zeichnen ---------------------------------------------------------------------------------------------------------

    private synchronized Raw raw(boolean own, String dim, int cx, int cz, int kind) {
        return unpacked(key(own, dim, cx >> 3, cz >> 3) + "/" + kind + "/" + place(cx, cz), () -> packed(own, dim, cx, cz, kind == 1));
    }

    private synchronized Raw rawAll(String dim, int cx, int cz) {
        return unpacked(allKey(dim, cx, cz) + "/1/" + place(cx, cz), () -> all(dim, cx, cz));
    }

    private Raw unpacked(String key, java.util.function.Supplier<byte[]> from) {
        Raw raw = raws.get(key);
        if (raw != null) return raw;
        byte[] packed = from.get();
        if (packed == null) return null;
        try {
            raw = Raw.read(packed);
        } catch (IOException e) {
            return null;
        }
        raws.put(key, raw);
        rawBytes += raw.weight();
        for (var it = raws.values().iterator(); rawBytes > MOST_RAW && it.hasNext();) {
            rawBytes -= it.next().weight();
            it.remove();
        }
        return raw;
    }

    /** Vergisst den ausgepackten Chunk. Nur unter der Sperre. */
    private void stale(String key) {
        Raw raw = raws.remove(key);
        if (raw != null) rawBytes -= raw.weight();
    }

    /** Die Säulen einer Dimension, wie eine Ebene der Karte sie zeigt. Für einen Faden. */
    public final class View {
        private final String dim;
        private final boolean shared;
        /** Nur die aufgeschnittene Karte braucht alle Höhlen; von oben wären sie unsichtbar und kosteten nur. */
        private final boolean cut;
        private long at = Long.MIN_VALUE;
        /** Je Chunk: das Bevorzugte zuerst, je außen und innen. */
        private final Raw[][] found = new Raw[2][2];

        private View(String dim, boolean shared, boolean cut) {
            this.cut = cut;
            this.dim = dim;
            this.shared = shared;
        }

        private void go(int x, int z) {
            int cx = x >> 4, cz = z >> 4;
            long key = (long) cx << 32 | cz & 0xFFFFFFFFL;
            if (key == at) return;
            at = key;
            for (int n = 0; n < 2; n++) {
                boolean own = shared == (n == 1);
                for (int kind = 0; kind < 2; kind++) found[n][kind] = !shared && !own ? null : raw(own, dim, cx, cz, kind);
            }
            // Die geteilte Karte zeigt, was die Webseite zeigt. Nur was du eben erst gesehen hast und noch hinausgeht, steht schon da.
            if (shared && found[1][1] != null && unsent(dim, cx, cz, true) != null) found[0][1] = found[1][1];
            // Was dein Spiel selbst geladen hatte, ist vollständig: Es zählt vor dem, was nur gesehen wurde.
            Raw full = cut ? rawAll(dim, cx, cz) : null;
            if (full == null) return;
            boolean any = false;
            for (int n = 0; n < 2; n++) {
                if (found[n][0] == null && found[n][1] == null) continue;
                found[n][1] = full;
                any = true;
            }
            if (!any) found[0][1] = full;
        }

        /** Räume und Höhlen, die zu der Seite {@code n} gehören, sonst die der anderen. */
        private Raw insideOf(int n) { return found[n][1] != null ? found[n][1] : found[1 - n][1]; }

        private Run[] column(int n, int c) {
            Raw outside = found[n][0], inside = insideOf(n);
            if (outside == null && found[n][1] == null) return null;
            Run[] a = outside == null ? Pillars.NONE : outside.column(c), b = inside == null ? Pillars.NONE : inside.column(c);
            return Pillars.merge(a, b);
        }

        /** Alles, was hier bekannt ist, ohne Blick auf die Karte darüber; {@code null}: nichts. */
        public Run[] all(int x, int z) {
            go(x, z);
            int c = (x & 15) << 4 | z & 15;
            Run[] first = column(0, c);
            return first != null ? first : column(1, c);
        }

        /** Wie {@link #all}, aufgeschnitten auf der Höhe {@code y}: was an der Kante steht, und {@code walk} geht von dort hinab. {@code null}: nichts bekannt. */
        Cut cut(int x, int z, int y, Pillars.Walk walk) {
            go(x, z);
            for (int n = 0; n < 2; n++) {
                Raw outside = found[n][0], inside = found[n][1];
                if (outside == null && inside == null) continue;
                return walk.start(outside, insideOf(n), (x & 15) << 4 | z & 15, y);
            }
            return null;
        }

        /** Ob hier jemand in Räume und Höhlen gesehen hat. */
        public boolean inside(int x, int z) {
            go(x, z);
            return found[0][1] != null || found[1][1] != null;
        }

        /**
         * Die Säule, wenn sie zur Karte passt: Ihr oberster fester Block muss auf der Höhe {@code here} stehen. Wurde dort seither gebaut, kommt
         * der neue Stand gleich nach, bis dahin gilt sie nicht ({@code null}). {@code cut}: aufgeschnitten auf dieser Höhe, sonst {@code null}.
         */
        public Run[] standing(int x, int z, int here, Integer cut) {
            go(x, z);
            int c = (x & 15) << 4 | z & 15;
            for (int n = 0; n < 2; n++) {
                Run[] whole = column(n, c);
                if (whole == null) continue;
                Run[] s = cut == null ? whole : from(Pillars.below(whole, cut), cut - CUT_DEPTH);
                boolean fits = cut != null && here == cut && Pillars.cut(whole, cut) == Cut.ROCK, over = false;
                for (Run r : s) {
                    over |= (r.kind().flags() & 1) != 0 && r.top() > here;
                    fits |= r.top() == here && (r.faces() & Pillars.UP) != 0;
                }
                if (fits && !over) return cut != null && floorOnly(s) ? null : s;
            }
            return null;
        }
    }

    /**
     * Aufgeschnitten reicht das Räumliche höchstens so weit unter den Schnitt: Tiefere Schächte zögen ihre Wände sonst als lange Striche quer
     * über das Bild (wie {@code SCHNITT_TIEF} der Webseite). Die Schattierung des flachen Bildes bleibt, wie sie ist.
     */
    static final int CUT_DEPTH = 24;

    /** Nur, was ab der Höhe {@code lowest} aufwärts liegt. */
    private static Run[] from(Run[] column, int lowest) {
        int n = 0;
        while (n < column.length && column[n].top() >= lowest) n++;
        Run[] out = java.util.Arrays.copyOf(column, n);
        if (n > 0 && out[n - 1].bottom() < lowest) {
            Run r = out[n - 1];
            out[n - 1] = new Run(r.top(), r.top() - lowest + 1, r.kind(), r.faces(), r.tint());
        }
        return out;
    }

    /**
     * Ein Boden, dessen Seiten niemand kennt: Als Säule stünde davon nur eine lose Fläche da. Aufgeschnitten zeichnet ihn darum das flache Bild,
     * mit Wänden hinab zu allem, was daneben tiefer liegt.
     */
    private static boolean floorOnly(Run[] s) {
        return s.length > 0 && s[0].faces() == Pillars.UP && (s[0].kind().flags() & 2) == 0 && Pillars.cube(s[0].kind());
    }

    /** {@code null}: Diese Ebene hat keine Säulen. */
    public View view(String layer) {
        String dim = dimensionOf(layer);
        if (dim == null) return null;
        boolean shared = layer.endsWith(MapStore.SHARED);
        return new View(dim, shared, Names.isCut(layer));
    }
}
