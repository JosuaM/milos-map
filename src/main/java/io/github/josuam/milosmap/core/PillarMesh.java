package io.github.josuam.milosmap.core;

import io.github.josuam.milosmap.core.Pillars.Kind;
import io.github.josuam.milosmap.core.Pillars.Run;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/**
 * Das Netz aus den echten Blöcken ({@link Pillars}): Wände, Dächer, Räume, Pflanzen und Wasser, wie sie dastehen. Die Webseite rechnet
 * dasselbe, Ecke für Ecke ({@code s26map/saeulen.js}, {@code netz()}); {@code tools/karte/licht-abgleich.mjs} vergleicht beide. Wer hier
 * eine Zahl ändert, ändert sie dort auch.
 */
final class PillarMesh {
    /** Zahlen je Ecke, siehe {@link Relief3d.Mesh}. */
    static final int NUMBERS = 9;
    static final float FREE = 9, DRY = -1000;
    /** So hoch steht Wasser im Spiel unter Luft. */
    private static final float SURFACE = 0.89f;
    private static final float LIGHT_SOUTH = 0.84f, LIGHT_EAST = 0.72f;
    /** Boden unter einem Dach liegt im Schatten; vor einer Wand unter einem Dach wird es je Block weiter hinein dunkler. */
    private static final float SHADE = 0.80f, PER_SHADE = 0.04f, PER_ROOF = 0.09f;
    private static final int ROOF = 4;
    /** Ausladung der gekreuzten Flächen; so viel größer ist eine stehende Fackel von oben. */
    private static final float ARM = 0.45f, TORCH = 2.5f;
    private static final Kind WATER_AROUND = new Kind("minecraft:water", 2, 0x3F76E4, new byte[0]);
    private static final int[] FACES = {Pillars.NORTH, Pillars.EAST, Pillars.SOUTH, Pillars.WEST};
    private static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};

    /**
     * Sammelt Vierecke. Die Ecken stehen in der Reihenfolge oben links, oben rechts, unten links, unten rechts, von vorn gesehen.
     */
    static final class Sink {
        float[] at = new float[4096];
        int used;

        void corner(float x, float z, float height, float u, float v, float tile, float light, float foot, float level) {
            if (used + NUMBERS > at.length) at = Arrays.copyOf(at, at.length * 2);
            float[] a = at;
            int o = used;
            a[o] = x;
            a[o + 1] = z;
            a[o + 2] = height;
            a[o + 3] = u;
            a[o + 4] = v;
            a[o + 5] = tile;
            a[o + 6] = light;
            a[o + 7] = foot;
            a[o + 8] = level - height;
            used = o + NUMBERS;
        }

        void corner(float x, float z, float height, float u, float v, float tile, float light, float foot) {
            corner(x, z, height, u, v, tile, light, foot, DRY);
        }

        int quads() { return used / NUMBERS / 4; }
    }

    /** Ein Gewässer: Darin steht alles mit {@code bed < Y <= level}; {@code bed} ist die Oberkante des Festen darunter, {@code at} das oberste Stück. */
    record Water(float level, float bed, int at) {}

    private final int n;
    private final Relief3d.Blocks blocks;
    private final Sink solid, deep, clear, glass;
    private final Water[][] waters;
    /** Je ganzem Block mit eigenem Modell: ob es rundum dasselbe Bild trägt ({@link #parts}). */
    private final HashMap<Kind, Boolean> plain = new HashMap<>();
    private static final byte[] NO_BOXES = new byte[0];

    private PillarMesh(int n, Relief3d.Blocks blocks, Sink solid, Sink deep, Sink clear, Sink glass) {
        this.n = n;
        this.blocks = blocks;
        this.solid = solid;
        this.deep = deep;
        this.clear = clear;
        this.glass = glass;
        waters = new Water[(n + 2) * (n + 2)][];
    }

    /** {@code glass}: durchscheinende Blöcke außer Wasser; sie werden zuletzt gezeichnet. */
    static void build(int n, Relief3d.Blocks blocks, Sink solid, Sink deep, Sink clear, Sink glass) {
        new PillarMesh(n, blocks, solid, deep, clear, glass).build();
    }

    // ----- Was ein Block ist ----------------------------------------------------------------------------------------------------

    /** {@code oak_sign} aus {@code minecraft:oak_sign#…/v-…}. */
    private static String stem(Kind kind) { return Relief3d.plain(kind.name()).split("#", 2)[0]; }

    private static boolean wet(Run r) { return soaked(r) || Relief3d.plain(r.kind().name()).equals("water"); }

    /** Der Block selbst steht voll Wasser (Korallen, nasse Treppen). */
    private static boolean soaked(Run r) { return (r.kind().flags() & Pillars.WET) != 0; }

    private static boolean crossed(Kind kind) { return (kind.flags() & Pillars.CROSS) != 0; }

    /**
     * Die Quader, aus denen ein Block gebaut wird. Ganze Blöcke, deren Modell rundum dasselbe Bild trägt (Stein, Sand: gespiegelte
     * oder gedrehte Spielfassungen), sind ganze Blöcke wie alle anderen: Ihre Oberseite kommt aus dem flachen Bild, mit Schatten und
     * Stufenkanten, und sie brauchen weniger Flächen.
     */
    private byte[] parts(Kind kind) {
        byte[] q = kind.boxes();
        if (q.length != 12 || !Pillars.cube(kind)) return q;
        return plain.computeIfAbsent(kind, k -> onePicture(blocks.model(k))) ? NO_BOXES : q;
    }

    private static boolean onePicture(Pillars.Model model) {
        if (model == null || model.faces().length == 0) return false;
        for (Pillars.Face f : model.faces()) if (!f.sprite().equals(model.faces()[0].sprite())) return false;
        return true;
    }

    /** Liegt flach oder klebt an einer Fläche: Darunter gehört der Boden dazu. */
    private static boolean lies(String name) {
        return name.endsWith("_petals") || name.endsWith("wildflowers") || name.endsWith("leaf_litter") || name.endsWith("sculk_vein")
                || name.endsWith("glow_lichen") || name.endsWith("vine") || name.endsWith("resin_clump") || name.endsWith("redstone_wire");
    }

    /** Ob der Block frei steht; was an einer Wand hängt, bekommt dazu ein Bild von oben. */
    private static boolean upright(Kind kind) {
        String name = stem(kind);
        if (lies(name) || (kind.flags() & Pillars.WET) != 0) return false;
        if (name.endsWith("wall_torch") || name.endsWith("wall_sign") || name.endsWith("wall_banner") || name.endsWith("wall_hanging_sign")
                || name.endsWith("_pane") || name.endsWith("banner")) return false;
        if (crossed(kind)) return true;
        byte[] q = kind.boxes();
        if (q.length == 0) return false;
        if (name.endsWith("_fence") || name.endsWith("_wall") || name.endsWith("_sign")) return true;
        for (int i = 0; i < q.length; i += 6) if (q[i + 3] - q[i] > 8 || q[i + 5] - q[i + 2] > 8) return false;
        return true;
    }

    /** Ob die Form den ganzen Boden ihres Blocks deckt. */
    private static boolean covers(Kind kind) {
        byte[] q = kind.boxes();
        if (crossed(kind) || lies(stem(kind)) || LeafGraphics.cutout() && (kind.flags() & Pillars.LEAF) != 0) return false;
        if (q.length == 0) return true;
        for (int i = 0; i < q.length; i += 6) if (q[i] <= 1 && q[i + 2] <= 1 && q[i + 3] >= 15 && q[i + 5] >= 15) return true;
        return false;
    }

    /** Die Gewässer einer Säule von oben nach unten. Wasser ohne freie Seite fehlt in den Säulen: Eine Lücke darunter ist wieder Wasser. */
    static Water[] waters(Run[] s) {
        List<Water> out = null;
        for (int i = 0; i < s.length; i++) {
            if (!wet(s[i])) continue;
            Run r = s[i];
            byte[] q = r.kind().boxes();
            int j = i;
            while (j + 1 < s.length && wet(s[j + 1]) && !(ends(s[j]) && s[j].bottom() > s[j + 1].top() + 1)) j++;
            int below = s[j].bottom() - 1;
            if (out == null) out = new ArrayList<>(2);
            out.add(new Water(r.top() - 1 + (!soaked(r) && q.length > 0 ? q[4] / 16f : SURFACE), j + 1 == s.length || ends(s[j]) ? below : s[j + 1].top(), i));
            i = j;
        }
        return out == null ? NO_WATER : out.toArray(NO_WATER);
    }

    private static final Water[] NO_WATER = {};

    private static boolean ends(Run r) { return !soaked(r) && (r.faces() & Pillars.DOWN) != 0; }

    // ----- Nachbarn -------------------------------------------------------------------------------------------------------------

    private boolean outside(int x, int z) { return x < -1 || z < -1 || x > n || z > n; }

    private Run[] beside(int x, int z) { return outside(x, z) ? null : blocks.column(x, z); }

    /** {@code null}: unbekannt. */
    private Water[] waterIn(int x, int z) {
        if (outside(x, z)) return null;
        int i = (z + 1) * (n + 2) + x + 1;
        if (waters[i] == null) {
            Run[] s = blocks.column(x, z);
            if (s == null) return null;
            waters[i] = waters(s);
        }
        return waters[i];
    }

    /** Der Wasserspiegel über dem Raum zwischen {@code below} und {@code from}, {@link #DRY} ohne Wasser dort. */
    private float underWater(int x, int z, float from, float below) {
        Water[] w = waterIn(x, z);
        if (w != null) for (Water g : w) if (g.level > below && g.bed < from) return g.level;
        return DRY;
    }

    private boolean wetThere(int x, int z, int y) {
        Water[] w = waterIn(x, z);
        if (w == null) return true;
        for (Water g : w) if (g.level > y - 1 && g.bed < y) return true;
        return false;
    }

    /** Wie hell der Boden ist: 1 im Freien, unter einem Dach dunkler. */
    private float underRoof(int x, int z, float y) {
        if (!(blocks.roof(x, z) > y)) return 1;
        int far = ROOF;
        for (int s = 0; s < 4; s++) for (int d = 1; d < far; d++) if (!(blocks.roof(x + DX[s] * d, z + DZ[s] * d) > y)) { far = d; break; }
        return SHADE - PER_SHADE * far;
    }

    private float beforeRoof(int x, int z, int side, float y) {
        int d = 0;
        while (d < ROOF && blocks.roof(x + DX[side] * (d + 1), z + DZ[side] * (d + 1)) > y) d++;
        return 1 - PER_ROOF * d;
    }

    // ----- Flächen --------------------------------------------------------------------------------------------------------------

    private static void top(Sink to, float x0, float z0, float x1, float z1, float h, float tile, float light, float level) {
        to.corner(x0, z0, h, x0, z0, tile, light, FREE, level);
        to.corner(x1, z0, h, x1, z0, tile, light, FREE, level);
        to.corner(x0, z1, h, x0, z1, tile, light, FREE, level);
        to.corner(x1, z1, h, x1, z1, tile, light, FREE, level);
    }

    /** Eine Seite eines Quaders; {@code foot}: wo die Wand aufsteht. */
    private static void side(Sink to, int side, float x0, float z0, float x1, float z1, float from, float below, int tile, float light, float foot, float level) {
        // Von a nach b, von außen gesehen von links nach rechts.
        float ax = side == 2 || side == 3 ? x0 : x1, az = side == 2 || side == 1 ? z1 : z0;
        float bx = side == 2 || side == 1 ? x1 : x0, bz = side == 2 || side == 3 ? z1 : z0;
        float u0 = side == 2 ? ax : side == 0 ? -ax : side == 1 ? -az : az, u1 = side == 2 ? bx : side == 0 ? -bx : side == 1 ? -bz : bz;
        to.corner(ax, az, from, u0, -from, tile, light, from - foot, level);
        to.corner(bx, bz, from, u1, -from, tile, light, from - foot, level);
        to.corner(ax, az, below, u0, -below, tile, light, below - foot, level);
        to.corner(bx, bz, below, u1, -below, tile, light, below - foot, level);
    }

    private static float light(int side) { return (side & 1) == 1 ? LIGHT_EAST : LIGHT_SOUTH; }

    private int tile(Kind kind, int tint, int side) { return blocks.tile(kind, tint, (side & 1) == 0 ? 1 : 2); }

    /** Die Wand eines ganzen Blocks; hat er an jeder Stelle seine eigene Lage, je Höhe ein Viereck. */
    private void wall(Sink to, int d, int x, int z, int top, int under, Kind kind, int tint, float light, float foot, float level) {
        int tile = tile(kind, tint, d);
        if (tile < 0) return;
        if (blocks.turned(kind, x, top, z, d + 1) == null) {
            side(to, d, x, z, x + 1, z + 1, top, under, tile, light, foot, level);
            return;
        }
        for (int y = top; y > under; y--) {
            Turns.Face turn = blocks.turned(kind, x, y, z, d + 1);
            int here = turn.picture() == null ? tile : blocks.tile(kind, tint, (d & 1) == 0 ? 1 : 2, turn.picture());
            int from = to.used;
            side(to, d, x, z, x + 1, z + 1, y, y - 1, here < 0 ? tile : here, light, foot, level);
            float u = d == 0 ? -x - 1 : d == 1 ? -z - 1 : d == 2 ? x : z;
            turn(to, from, turn.code(), u, -y);
        }
    }

    /** Die Oberseite eines ganzen Blocks in {@code y}. */
    private void lid(Sink to, int x, int z, int y, Kind kind, int tint, float light, float level) {
        int tile = blocks.tile(kind, tint, 0);
        if (tile < 0) return;
        Turns.Face turn = blocks.turned(kind, x, y, z, Turns.TOP);
        if (turn != null && turn.picture() != null) {
            int other = blocks.tile(kind, tint, 0, turn.picture());
            if (other >= 0) tile = other;
        }
        int from = to.used;
        top(to, x, z, x + 1, z + 1, y, tile, light, level);
        if (turn != null) turn(to, from, turn.code(), x, z);
    }

    /** Legt das Bild der ab {@code from} gesammelten Ecken in die Lage {@code code}; {@code u, v}: wo die Kachel dort beginnt. */
    private static void turn(Sink to, int from, int code, float u, float v) {
        if (code == 0) return;
        for (int o = from; o < to.used; o += NUMBERS) {
            float a = to.at[o + 3] - u, b = to.at[o + 4] - v;
            to.at[o + 3] = u + Turns.u(code, a, b);
            to.at[o + 4] = v + Turns.v(code, a, b);
        }
    }

    /** Eine Fläche von a nach b, einen Block hoch ab {@code foot}, von beiden Seiten zu sehen. */
    private static void both(Sink to, float ax, float az, float bx, float bz, float foot, int tile, float light, float level) {
        sheet(to, ax, az, bx, bz, foot, tile, light, level);
        sheet(to, bx, bz, ax, az, foot, tile, light, level);
    }

    private static void sheet(Sink to, float ax, float az, float bx, float bz, float foot, int tile, float light, float level) {
        to.corner(ax, az, foot + 1, 0, 0, tile, light, FREE, level);
        to.corner(bx, bz, foot + 1, 1, 0, tile, light, FREE, level);
        to.corner(ax, az, foot, 0, 1, tile, light, FREE, level);
        to.corner(bx, bz, foot, 1, 1, tile, light, FREE, level);
    }

    private static void cross(Sink to, float cx, float cz, float foot, int tile, float light, float level) {
        both(to, cx - ARM, cz - ARM, cx + ARM, cz + ARM, foot, tile, light, level);
        both(to, cx - ARM, cz + ARM, cx + ARM, cz - ARM, foot, tile, light, level);
    }

    /** Was den ganzen Block füllt (Getreide, Feuer), steht wie im Spiel in Reihen längs und quer. */
    private static void rows(Sink to, int x, int z, float foot, int tile, float light, float level) {
        for (int i = 0; i < 2; i++) {
            float at = i == 0 ? 0.25f : 0.75f;
            both(to, x, z + at, x + 1, z + at, foot, tile, light, level);
            both(to, x + at, z + 1, x + at, z, foot, tile, light, level);
        }
    }

    /** Das ganze Bild eines Blocks um die Mitte; {@code how}: {@link Relief3d#FRONT} oder {@link Relief3d#FAR}. */
    private static void over(Sink to, float cx, float cz, float half, float h, int tile, float light, float level, int how) {
        float x0 = cx - half, x1 = cx + half, z0 = cz - half, z1 = cz + half;
        to.corner(x0, z0, h, 0, 0, tile + how, light, FREE, level);
        to.corner(x1, z0, h, 1, 0, tile + how, light, FREE, level);
        to.corner(x0, z1, h, 0, 1, tile + how, light, FREE, level);
        to.corner(x1, z1, h, 1, 1, tile + how, light, FREE, level);
    }

    /**
     * Pflanzen aus lauter senkrechten Flächen sind von oben nur Striche: Weiter herausgezoomt sähe jedes Feld leer aus. Darum liegt auf
     * halber Höhe ihr Bild der flachen Karte, das beim Heranzoomen verschwindet.
     */
    private void fromFar(int x, int z, Run[] s, int i, Pillars.Model model, float level) {
        Kind kind = s[i].kind();
        if (!crossed(kind) || i > 0 && s[i - 1].bottom() == s[i].top() + 1 && crossed(s[i - 1].kind())) return;
        if (model != null) for (Pillars.Face f : model.faces()) {
            float[] p = f.at();
            if (Math.abs(p[1] - p[7]) < 1 / 16f && Math.abs(p[1] - p[4]) < 1 / 16f) return; // hat selbst etwas Liegendes
        }
        int tile = blocks.tile(kind, soaked(s[i]) ? Pillars.UNTINTED : s[i].tint(), 0);
        byte[] q = kind.boxes();
        if (tile >= 0) over(level > DRY ? deep : clear, x + 0.5f, z + 0.5f, 0.5f, s[i].top() - 1 + (q.length > 0 ? q[4] : 16) / 32f, tile, 1, level, Relief3d.FAR);
    }

    // ----- Blockmodelle ---------------------------------------------------------------------------------------------------------

    private static boolean all(float[] v, float at) {
        for (float f : v) if (Math.abs(f - at) >= 0.00125f) return false;
        return true;
    }

    /** Vierteldrehungen einer Seerose, Seegurke oder von Eiern gegenüber dem gespeicherten Modell (Zufall 42): wie das Spiel aus der Stelle. */
    private static int turns(int x, int y, int z) {
        long seed = (long) x * 3129871L ^ (long) z * 116129781L ^ y;
        seed = (seed * seed * 42317861L + seed * 11L) >> 16;
        return new java.util.Random(seed).nextInt(4) - new java.util.Random(42).nextInt(4) & 3;
    }

    /** Wie hell das Spiel die Oberseite von Ackerboden zeigt: frei stehend ganz, im Feld etwas dunkler, einzeln im Boden kaum beleuchtet. */
    private float fieldLight(int x, int z, int y, int faces) {
        boolean field = false;
        for (int d = 0; d < 4; d++) {
            if ((faces & FACES[d]) == 0) continue;
            Run[] s = beside(x + DX[d], z + DZ[d]);
            boolean soil = false;
            if (s != null) for (Run r : s) {
                if (r.top() < y || r.bottom() > y) continue;
                String name = Relief3d.plain(r.kind().name());
                soil = name.equals("farmland") || name.equals("dirt_path");
                break;
            }
            if (!soil) return 1;
            field = true;
        }
        return field ? 0.75f : 0.45f;
    }

    private static final int[] ORDER = {0, 3, 1, 2};
    private final float[] xs = new float[4], ys = new float[4], zs = new float[4];

    /** Die Flächen des Blockmodells, je Block der Säule; was am Rand liegt und verdeckt ist, fällt weg. */
    private void model(Sink to, Pillars.Model model, int x, int z, Run r, int tint, int ground) {
        float offX = 0, offY = 0, offZ = 0;
        if (model.offset()) { // wie im Spiel aus der Stelle
            long seed = (long) (blocks.originX() + x) * 3129871L ^ (long) (blocks.originZ() + z) * 116129781L;
            seed = (seed * seed * 42317861L + seed * 11L) >> 16;
            offX = ((seed & 15) / 15f - 0.5f) * 0.5f;
            offZ = ((seed >> 8 & 15) / 15f - 0.5f) * 0.5f;
            if (model.sink()) offY = ((seed >> 4 & 15) / 15f - 1) * 0.2f;
        }
        String name = Relief3d.plain(r.kind().name());
        boolean turned = name.equals("lily_pad") || name.equals("sea_pickle") || name.equals("turtle_egg");
        int faces = r.faces();
        for (int y = r.bottom(); y <= r.top(); y++) {
            int turns = turned ? turns(blocks.originX() + x, y, blocks.originZ() + z) : 0;
            float roof = ground != NOWHERE && y >= ground ? 1 : underRoof(x, z, r.top());
            float own = Math.max(underWater(x, z, y, y - 1), underWater(x, z, y + 1, y));
            // Im Boden eingelassener Ackerboden bekommt im Spiel nur wenig Licht.
            float farm = name.equals("farmland") ? fieldLight(x, z, r.top(), faces) : 1;
            for (Pillars.Face f : model.faces()) {
                float[] p = f.at(), uv = f.uv();
                for (int i = 0; i < 4; i++) { xs[i] = p[3 * i]; ys[i] = p[3 * i + 1]; zs[i] = p[3 * i + 2]; }
                for (int t = 0; t < turns; t++) for (int i = 0; i < 4; i++) { float old = xs[i]; xs[i] = 1 - zs[i]; zs[i] = old; }
                // Nach außen zeigende Richtung: aus zwei Kanten.
                float ax = xs[1] - xs[0], ay = ys[1] - ys[0], az = zs[1] - zs[0], bx = xs[2] - xs[0], by = ys[2] - ys[0], bz = zs[2] - zs[0];
                float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (len < 1e-8f || ny / len < -0.7f) continue; // Unterseiten sieht von oben niemand
                if (ny > 0 && all(ys, 1) && !(y == r.top() && (faces & Pillars.UP) != 0)) continue;
                boolean west = all(xs, 0), east = all(xs, 1), north = all(zs, 0), south = all(zs, 1);
                if (west && nx < 0 && (faces & Pillars.WEST) == 0 || east && nx > 0 && (faces & Pillars.EAST) == 0
                        || north && nz < 0 && (faces & Pillars.NORTH) == 0 || south && nz > 0 && (faces & Pillars.SOUTH) == 0) continue;
                int tile = blocks.sprite(f.sprite(), f.tinted() ? tint : Pillars.UNTINTED);
                if (tile < 0) continue;
                float level = west ? underWater(x - 1, z, y, y - 1) : east ? underWater(x + 1, z, y, y - 1)
                        : north ? underWater(x, z - 1, y, y - 1) : south ? underWater(x, z + 1, y, y - 1) : own;
                float light = f.light() * roof * (ny > 0 && all(ys, 15 / 16f) ? farm : 1);
                for (int i : ORDER) to.corner(x + xs[i] + offX, z + zs[i] + offZ, y - 1 + offY + ys[i], inside(uv[2 * i]), inside(uv[2 * i + 1]), tile, light, FREE, level);
            }
        }
    }

    private static float inside(float share) { return Math.max(0.002f, Math.min(0.998f, share)); }

    // ----- Wasser und Lava ------------------------------------------------------------------------------------------------------

    /** Wo Wasser an Luft grenzt: seine Seiten. Jenseits des Bekannten gilt der Nachbar als nass. */
    private void waterSides(int x, int z, Run r) {
        int tint = r.tint() == Pillars.UNTINTED ? WATER_AROUND.color() : r.tint();
        float to = underWater(x, z, r.top(), r.top() - 1);
        for (int d = 0; d < 4; d++) {
            if ((r.faces() & FACES[d]) == 0) continue;
            for (int y = r.top(); y >= r.bottom(); y--) {
                if (wetThere(x + DX[d], z + DZ[d], y)) continue;
                int tile = tile(WATER_AROUND, tint, d);
                // Eine Spur weiter innen, wie im Spiel: Was vom Block selbst außen liegt, bleibt ungetrübt.
                if (tile >= 0) side(clear, d, x + 0.003f, z + 0.003f, x + 0.997f, z + 0.997f, Math.min(y, to), y - 1, tile, light(d), y - 2, DRY);
            }
        }
    }

    private static boolean flows(byte[] q) { return q.length == 6 && q[0] == 0 && q[2] == 0 && q[3] == 16 && q[5] == 16; }

    /** Lava an der Oberfläche und fließendes Wasser haben eine schräge Oberfläche wie im Spiel. */
    private static boolean fluid(Run[] s, int i) {
        Run r = s[i];
        String name = Relief3d.plain(r.kind().name());
        byte[] q = r.kind().boxes();
        if (name.equals("lava")) return q.length > 0 ? flows(q) : !(i > 0 && s[i - 1].bottom() == r.top() + 1 && Relief3d.plain(s[i - 1].kind().name()).equals(name));
        return name.equals("water") && flows(q);
    }

    /** So hoch steht die Flüssigkeit dieser Säule auf der Höhe {@code y} (0 bis 1); -1: dort ist etwas Festes. */
    private float level(int x, int z, int y, String name, boolean open) {
        Run[] s = beside(x, z);
        if (s != null) for (int i = 0; i < s.length; i++) {
            Run r = s[i];
            if (r.top() < y || r.bottom() > y) continue;
            byte[] q = r.kind().boxes();
            if (!Relief3d.plain(r.kind().name()).equals(name)) return parts(r.kind()).length > 0 ? 0 : -1;
            if (r.top() > y || i > 0 && s[i - 1].bottom() == y + 1 && Relief3d.plain(s[i - 1].kind().name()).equals(name)) return 1;
            return q.length > 0 ? q[4] / 16f : SURFACE;
        }
        return open ? 0 : -1;
    }

    /** Die Höhe einer Ecke: aus dem Block selbst und den drei an ihr, wie das Spiel sie mittelt. */
    private static float cornerLevel(float own, float a, float b, float diagonal) {
        if (a >= 1 || b >= 1) return 1;
        float sum = 0, weight = 0;
        if (a > 0 || b > 0) {
            if (diagonal >= 1) return 1;
            if (diagonal >= 0) { float w = diagonal >= 0.8f ? 10 : 1; sum += diagonal * w; weight += w; }
        }
        for (float v : new float[] {own, a, b}) if (v >= 0) { float w = v >= 0.8f ? 10 : 1; sum += v * w; weight += w; }
        return sum / weight;
    }

    private void pour(Sink to, int x, int z, Run[] s, int i) {
        Run r = s[i];
        String name = Relief3d.plain(r.kind().name());
        byte[] q = r.kind().boxes();
        int top = r.top(), faces = r.faces();
        boolean under = i > 0 && s[i - 1].bottom() == top + 1 && Relief3d.plain(s[i - 1].kind().name()).equals(name);
        float own = under ? 1 : q.length > 0 ? q[4] / 16f : SURFACE;
        float north = level(x, z - 1, top, name, (faces & Pillars.NORTH) != 0), south = level(x, z + 1, top, name, (faces & Pillars.SOUTH) != 0);
        float west = level(x - 1, z, top, name, (faces & Pillars.WEST) != 0), east = level(x + 1, z, top, name, (faces & Pillars.EAST) != 0);
        float nw = under ? 1 : cornerLevel(own, north, west, level(x - 1, z - 1, top, name, true));
        float ne = under ? 1 : cornerLevel(own, north, east, level(x + 1, z - 1, top, name, true));
        float sw = under ? 1 : cornerLevel(own, south, west, level(x - 1, z + 1, top, name, true));
        float se = under ? 1 : cornerLevel(own, south, east, level(x + 1, z + 1, top, name, true));
        float base = top - 1;
        for (int k = 0; k < 4; k++) {
            int d = k == 0 ? 2 : k == 1 ? 1 : k == 2 ? 0 : 3; // Süd, Ost, Nord, West
            if ((faces & FACES[d]) == 0) continue;
            int tile = tile(r.kind(), r.tint(), d);
            if (tile < 0) continue;
            float ax = d == 2 || d == 3 ? x : x + 1, az = d == 2 || d == 1 ? z + 1 : z, bx = d == 2 || d == 1 ? x + 1 : x, bz = d == 2 || d == 3 ? z + 1 : z;
            float first = d == 2 ? sw : d == 1 ? se : d == 0 ? ne : nw, second = d == 2 ? se : d == 1 ? ne : d == 0 ? nw : sw;
            falling(to, ax, az, bx, bz, base + first, base + second, base, tile, light(d));
            for (float o = base; o > top - r.size(); o--) falling(to, ax, az, bx, bz, o, o, o - 1, tile, light(d));
        }
        if (under) return;
        int tile = blocks.tile(r.kind(), r.tint(), 0);
        if (tile < 0) return;
        float light = underRoof(x, z, top);
        to.corner(x, z, base + nw, x, z, tile, light, FREE);
        to.corner(x + 1, z, base + ne, x + 1, z, tile, light, FREE);
        to.corner(x, z + 1, base + sw, x, z + 1, tile, light, FREE);
        to.corner(x + 1, z + 1, base + se, x + 1, z + 1, tile, light, FREE);
    }

    private static void falling(Sink to, float ax, float az, float bx, float bz, float first, float second, float below, int tile, float light) {
        to.corner(ax, az, first, 0, 0, tile, light, FREE);
        to.corner(bx, bz, second, 1, 0, tile, light, FREE);
        to.corner(ax, az, below, 0, 1, tile, light, FREE);
        to.corner(bx, bz, below, 1, 1, tile, light, FREE);
    }

    // ----- Säule für Säule --------------------------------------------------------------------------------------------------------

    private static final int NOWHERE = Integer.MIN_VALUE;

    /** Gleich hohe Oberseiten nebeneinander teilen sich ein Viereck. */
    private static final class Strip {
        final Sink to;
        int from = -1;
        float height;

        Strip(Sink to) { this.to = to; }

        void end(int x, int z) {
            if (from >= 0) top(to, from, z, x, z + 1, height, -1, 1, DRY);
            from = -1;
        }

        void go(int x, int z, float h) {
            if (from >= 0 && height != h) end(x, z);
            if (from < 0) { from = x; height = h; }
        }
    }

    private void build() {
        Strip ground = new Strip(solid), pond = new Strip(clear);
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; x++) {
                Run[] s = blocks.column(x, z);
                if (s == null) {
                    ground.end(x, z);
                    pond.end(x, z);
                    continue;
                }
                // Zeigt das flache Bild hier nur das Wasser, kommt alles andere aus den Blöcken.
                float shown = blocks.pond(x, z);
                boolean wetHere = shown == shown;
                float here = wetHere ? Float.NEGATIVE_INFINITY : blocks.seen(x, z);
                boolean flat = column(x, z, s, here), surface = false;
                // Die Oberfläche jedes Gewässers, durchscheinend über allem darin.
                for (Water w : waterIn(x, z)) {
                    Run r = s[w.at];
                    if ((r.faces() & Pillars.UP) == 0 || fluid(s, w.at)) continue;
                    if (wetHere && r.top() == shown) {
                        surface = true;
                        pond.go(x, z, w.level);
                    } else {
                        int tile = blocks.tile(WATER_AROUND, r.tint() == Pillars.UNTINTED ? WATER_AROUND.color() : r.tint(), 0);
                        if (tile >= 0) top(clear, x, z, x + 1, z + 1, w.level, tile, underRoof(x, z, r.top()), DRY);
                    }
                }
                if (!surface) pond.end(x, z);
                // Die Oberfläche selbst kommt aus dem flachen Bild.
                if (flat || wetHere) ground.end(x, z);
                else ground.go(x, z, here);
            }
            ground.end(n, z);
            pond.end(n, z);
        }
    }

    /** Eine Säule von unten nach oben: So ist der Fuß jeder Wand bekannt, wenn sie gezeichnet wird. {@code true}: Die Oberfläche ist schon gezeichnet. */
    private boolean column(int x, int z, Run[] s, float here) {
        Water[] water = waterIn(x, z);
        float[] foot = {FREE, FREE, FREE, FREE};
        // Steht obenauf eine Form, die den Boden nicht deckt, zeigt das flache Bild sie noch einmal als Fleck darunter: Dann kommt
        // der deckende Block darunter mit seiner Oberseite (Gras unter der Blume, Ackerboden unter dem Weizen).
        int stack = 0;
        while (stack < s.length && !covers(s[stack].kind()) && (stack == 0 || s[stack - 1].bottom() == s[stack].top() + 1)) stack++;
        int ground = stack < s.length && s[0].top() >= here && s[stack].top() <= here
                && (stack > 0 ? (s[stack].faces() & Pillars.UP) != 0 : parts(s[0].kind()).length > 0 && blocks.model(s[0].kind()) != null)
                ? s[stack].top() : NOWHERE;
        boolean flat = ground != NOWHERE;
        for (int i = s.length - 1; i >= 0; i--) {
            Run r = s[i];
            Kind kind = r.kind();
            int top = r.top(), under = top - r.size(), faces = r.faces();
            // Bei einem Block voll Wasser ist der Ton die Farbe seines Wassers: Er selbst bleibt ungefärbt.
            int tint = soaked(r) ? Pillars.UNTINTED : r.tint();
            boolean joined = i + 1 < s.length && s[i + 1].top() == under;
            Sink to = solid;
            if (blocks.clear(kind)) {
                // Glas, Eis und Schleim kommen nach Wasser und Pflanzenbildern aller Stücke: Sonst übermalen diese das Glas darüber.
                to = (kind.flags() & 2) != 0 ? clear : glass;
                for (Water w : water) if (w.level > top && w.bed <= top) { to = deep; break; }
            }
            byte[] boxes = parts(kind);
            if (fluid(s, i)) {
                pour(to, x, z, s, i);
                // Nur was selbst obenauf liegt, ersetzt das flache Bild: Sonst fehlte über Lava tief unten der Boden, und man sähe durch ihn.
                flat |= top == here;
                continue;
            }
            if (wet(r)) waterSides(x, z, r);
            if (wet(r) && !soaked(r)) continue; // die Oberfläche kommt am Ende
            Pillars.Model model = boxes.length > 0 ? blocks.model(kind) : null;
            float above = underWater(x, z, top + 1, top);
            fromFar(x, z, s, i, model, Math.max(above, underWater(x, z, top, top - 1)));
            if (model == null && crossed(kind) && boxes.length > 0) {
                small(to, x, z, r, tint);
                Arrays.fill(foot, FREE);
                continue;
            }
            for (int d = 0; d < 4; d++) {
                if ((faces & FACES[d]) == 0) { foot[d] = FREE; continue; }
                if (!joined || foot[d] == FREE) foot[d] = under;
                if (boxes.length == 0) wall(to, d, x, z, top, under, kind, tint, light(d) * beforeRoof(x, z, d, top), foot[d],
                        underWater(x + DX[d], z + DZ[d], top, under));
            }
            if (model != null) model(to, model, x, z, r, tint, ground);
            else if (boxes.length > 0) {
                flat |= boxes(to, x, z, r, tint, here, ground, above);
                if ((kind.flags() & Pillars.FLAME) != 0) {
                    int tile = blocks.tile(kind, Pillars.UNTINTED, 3);
                    if (tile >= 0) cross(to, x + 0.5f, z + 0.5f, top - 0.75f, tile, 1, DRY);
                }
            } else if ((faces & Pillars.UP) != 0 && (top != here || top == ground)) {
                lid(to, x, z, top, kind, tint, top == ground ? 1 : underRoof(x, z, top), above);
            }
        }
        return flat;
    }

    /** Kleinzeug ohne Modell: je Block gekreuzte Flächen mit seinem Bild. Hängt es an einer Wand, dazu eines von oben auf halber Höhe. */
    private void small(Sink to, int x, int z, Run r, int tint) {
        byte[] q = r.kind().boxes();
        float cx = x + (q[0] + q[3]) / 32f, cz = z + (q[2] + q[5]) / 32f, roof = underRoof(x, z, r.top());
        boolean rows = q[0] == 0 && q[3] == 16 && q[2] == 0 && q[5] == 16;
        float half = (q[3] - q[0] == 4 && q[4] - q[1] == 10 ? TORCH : 1) / 2;
        int tile = blocks.tile(r.kind(), tint, 1), over = upright(r.kind()) ? -1 : blocks.tile(r.kind(), tint, 0);
        for (int y = r.bottom(); y <= r.top(); y++) {
            float level = underWater(x, z, y, y - 1), foot = y - 1 + q[1] / 16f;
            if (tile >= 0) {
                if (rows) rows(to, x, z, foot, tile, roof, level);
                else cross(to, cx, cz, foot, tile, roof, level);
            }
            if (over >= 0) over(to, cx, cz, half, y - 1 + (q[1] + q[4]) / 32f, over, roof, level, Relief3d.FRONT);
        }
    }

    /** Zäune, Stufen, Treppen, Türen ohne Modell; {@code true}: Ihre Oberseite ist die Oberfläche der Karte. */
    private boolean boxes(Sink to, int x, int z, Run r, int tint, float here, int ground, float above) {
        byte[] q = r.kind().boxes();
        int top = r.top(), under = top - r.size();
        float roof = underRoof(x, z, top);
        boolean flat = false;
        for (int b = 0; b < q.length; b += 6) {
            float x0 = x + q[b] / 16f, z0 = z + q[b + 2] / 16f, x1 = x + q[b + 3] / 16f, z1 = z + q[b + 5] / 16f;
            boolean whole = q[b + 1] == 0 && q[b + 4] == 16;
            for (int y = top; y > under; y -= whole ? r.size() : 1) {
                float from = y - 1 + q[b + 4] / 16f, below = whole ? under : y - 1 + q[b + 1] / 16f;
                float own = Math.max(underWater(x, z, y, y - 1), y == top ? above : DRY);
                for (int d = 0; d < 4; d++) {
                    boolean edge = d == 0 ? q[b + 2] == 0 : d == 2 ? q[b + 5] == 16 : d == 3 ? q[b] == 0 : q[b + 3] == 16;
                    if (edge && (r.faces() & FACES[d]) == 0) continue;
                    int tile = tile(r.kind(), tint, d);
                    if (tile >= 0) side(to, d, x0, z0, x1, z1, from, below, tile, light(d) * (edge ? beforeRoof(x, z, d, top) : roof),
                            q[b + 1] == 0 ? under : below - FREE, edge ? underWater(x + DX[d], z + DZ[d], from, below) : own);
                }
                if (q[b + 4] == 16 && !(y == top && (r.faces() & Pillars.UP) != 0)) continue;
                if (y == here && top != ground) {
                    flat = true;
                    top(solid, x0, z0, x1, z1, from, -1, 1, DRY);
                } else {
                    int tile = blocks.tile(r.kind(), tint, 0);
                    if (tile >= 0) top(to, x0, z0, x1, z1, from, tile, top == ground ? 1 : roof, own);
                }
            }
        }
        return flat;
    }
}
