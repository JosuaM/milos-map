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
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Die Blocksäulen ({@link Pillars}) einer Welt, je Gegend aus 8 × 8 Chunks: die selbst gesehenen ({@code saeulen/eigene/…}) und die vom
 * Kartenserver ({@code saeulen/<Karte>/…}). Dimensionen heißen wie dort. Liest von der Platte: nie auf dem Spielthread aufrufen.
 */
public final class PillarStore {
    public static final int CHUNKS = 8, BLOCKS = CHUNKS * 16;
    private static final int MOST_AREAS = 96, MAGIC = 0x4D53_4131; // "MSA1"
    /** Merkmal in der eigenen Datei: Das hat der Kartenserver noch nicht. */
    private static final int UNSENT = 0x10;

    /** Eine Gegend: gepackte Chunks, Art 0 außen, 1 innen, Stelle {@code (cz & 7) * 8 + (cx & 7)}. */
    private static final class Area {
        final byte[][][] packed = new byte[2][64][];
        final boolean[][] unsent = new boolean[2][64];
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
        if (Names.isCut(plain)) return "overworld";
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
                    out.writeByte(kind | (area.unsent[kind][at] ? UNSENT : 0));
                    out.writeInt(p.length);
                    out.write(p);
                }
            }
            Files.write(temp, bytes.toByteArray());
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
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
            area.dirty = true;
            stale(key + "/" + kind + "/" + at);
        }
        store.pillarsChanged(dim, cx, cz);
        return true;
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
        String area = key(own, dim, cx >> 3, cz >> 3), key = area + "/" + kind + "/" + place(cx, cz);
        Raw raw = raws.get(key);
        if (raw != null) return raw;
        byte[] packed = packed(own, dim, cx, cz, kind == 1);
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
        private long at = Long.MIN_VALUE;
        /** Je Chunk: das Bevorzugte zuerst, je außen und innen. */
        private final Raw[][] found = new Raw[2][2];

        private View(String dim, boolean shared) {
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
        }

        /** Räume und Höhlen: was du selbst gesehen hast, sonst was der Kartenserver noch kennt. */
        private Raw ownInside(int n) {
            Raw mine = found[shared ? 1 : 0][1];
            return mine != null ? mine : found[n][1] != null ? found[n][1] : found[1 - n][1];
        }

        private Run[] column(int n, int c) {
            Raw outside = found[n][0], inside = ownInside(n);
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
                return walk.start(outside, ownInside(n), (x & 15) << 4 | z & 15, y);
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
                Run[] s = cut == null ? whole : Pillars.below(whole, cut);
                boolean fits = cut != null && here == cut && Pillars.cut(whole, cut) == Cut.ROCK, over = false;
                for (Run r : s) {
                    over |= (r.kind().flags() & 1) != 0 && r.top() > here;
                    fits |= r.top() == here && (r.faces() & Pillars.UP) != 0;
                }
                if (fits && !over) return s;
            }
            return null;
        }
    }

    /** {@code null}: Diese Ebene hat keine Säulen. */
    public View view(String layer) {
        String dim = dimensionOf(layer);
        return dim == null ? null : new View(dim, layer.endsWith(MapStore.SHARED));
    }
}
