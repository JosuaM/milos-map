package io.github.josuam.milosmap.core;

import io.github.josuam.milosmap.core.Pillars.Cell;
import io.github.josuam.milosmap.core.Pillars.Chunk;
import io.github.josuam.milosmap.core.Pillars.Cut;
import io.github.josuam.milosmap.core.Pillars.Eye;
import io.github.josuam.milosmap.core.Pillars.Kind;
import io.github.josuam.milosmap.core.Pillars.Run;
import io.github.josuam.milosmap.core.Pillars.Volume;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Blocksäulen ohne Spiel: ein Haus mit Dach, Fenster und Tür, eine Klippe, ein Raum und eine verschlossene Höhle. */
public final class PillarsSelfTest {
    private static final byte[] FULL = {};
    private static final byte[] SLAB = {0, 0, 0, 16, 8, 16};
    private static final Pillars.Tints NO_TINT = (x, y, z, kind) -> 0x55AA33;
    private static final List<Cell> PALETTE = List.of(Cell.AIR,
            new Cell(new Kind("minecraft:stone", 1, 0x7D7D7D, FULL), Cell.ALL, false),
            new Cell(new Kind("minecraft:grass_block", 1, 0x7CBD6B, FULL), Cell.ALL, true),
            new Cell(new Kind("minecraft:oak_planks", 1, 0xA2834F, FULL), Cell.ALL, false),
            new Cell(new Kind("minecraft:glass", 0, 0xC0D8DC, FULL), 0, false),
            new Cell(new Kind("minecraft:dark_oak_slab/v-0a1b2c3d", 1, 0x432B14, SLAB), Pillars.DOWN, false),
            new Cell(new Kind("minecraft:water", 2, 0x3F76E4, FULL), 0, true));
    static final int STONE = 1, GRASS = 2, PLANKS = 3, GLASS = 4, SLABS = 5, WATER = 6;

    private PillarsSelfTest() {}

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalStateException("Failed: pillars: " + what);
    }

    /** 48 × 48 Säulen ab -16, Höhen 40 bis 89: der Chunk 0, 0 mit seinen Nachbarn. Boden auf 63. */
    static Volume world() {
        int n = 48, high = 50;
        Volume v = new Volume(-16, 40, -16, n, high, new char[n * n * high], PALETTE, new boolean[n * n]);
        fill(v, -16, 40, -16, 31, 62, 31, STONE);
        fill(v, -16, 63, -16, 31, 63, 31, GRASS);
        // Das Haus: Wände 2..10, Höhe 64 bis 67, Fenster nach Süden, Tür nach Osten, Stufendach mit einem Block Überstand.
        fill(v, 2, 64, 2, 10, 67, 10, PLANKS);
        fill(v, 3, 64, 3, 9, 67, 9, 0);
        fill(v, 5, 65, 10, 6, 65, 10, GLASS);
        fill(v, 10, 64, 5, 10, 65, 5, 0);
        fill(v, 1, 68, 1, 11, 68, 11, SLABS);
        // Eine Klippe, ein Teich, und tief unten eine Höhle ohne Zugang.
        fill(v, 14, 64, 0, 15, 70, 15, STONE);
        fill(v, 12, 60, 13, 13, 63, 14, WATER);
        fill(v, 4, 45, 4, 8, 48, 8, 0);
        return v;
    }

    private static void fill(Volume v, int x0, int y0, int z0, int x1, int y1, int z1, int block) {
        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) v.cells()[v.at(x - v.x0(), y - v.y0(), z - v.z0())] = (char) block;
    }

    private static Run[] column(Chunk c, int x, int z) { return c.columns()[x << 4 | z]; }

    private static String name(Run r) { return r.kind().name().substring(10); }

    public static void run(Path folder) throws Exception {
        Volume v = world();
        byte[] seen = Pillars.seen(v, true, null);
        Chunk out = Pillars.chunk(v, seen, 0, 0, false, null, NO_TINT), in = Pillars.chunk(v, seen, 0, 0, true, null, NO_TINT);

        // Freies Feld: nur der Grasblock mit seiner Oberseite.
        Run[] field = column(out, 0, 14);
        require(field.length == 1 && field[0].top() == 63 && field[0].size() == 1 && field[0].faces() == Pillars.UP && field[0].tint() == 0x55AA33, "field");
        // Die Westwand des Hauses unter dem Dachüberstand: vier Bretter, eine glatte Wand, darüber die Stufe.
        Run[] wall = column(out, 2, 6);
        require(wall.length == 2 && name(wall[0]).startsWith("dark_oak_slab") && name(wall[1]).equals("oak_planks") && wall[1].size() == 4 && (wall[1].faces() & ~Pillars.EAST) == Pillars.WEST, "wall");
        // Das Fenster in der Südwand unterbricht sie.
        Run[] window = column(out, 5, 10);
        require(window.length == 4 && name(window[2]).equals("glass") && window[2].top() == 65 && (window[2].faces() & Pillars.SOUTH) != 0, "window");
        // Die Klippe: sieben Steine nach Westen offen, der Grasboden davor reicht nicht darunter.
        Run[] cliff = column(out, 14, 3);
        require(cliff.length == 1 && cliff[0].top() == 70 && cliff[0].size() == 7 && cliff[0].faces() == (Pillars.UP | Pillars.WEST), "cliff");
        // Vom Wasser ist nur die Oberfläche eine Seite, der Grund darunter ist zu sehen.
        Run[] pond = column(out, 12, 13);
        require(name(pond[0]).equals("water") && pond[0].size() == 1 && name(pond[1]).equals("stone") && pond[1].top() == 59, "pond");
        // Das Dach aus Stufen ist dicht: Weit weg von Tür und Fenster ist der Boden des Raums nur innen bekannt.
        require(column(out, 3, 3).length == 1 && column(in, 3, 3).length > 0, "a roof of slabs is closed");
        // Der Raum: außen steht nur, was nahe an Tür und Fenster liegt; innen der Rest. Die Höhle verrät sich nicht.
        require(column(in, 4, 8).length > 0 || column(out, 4, 8).length > 0, "room");
        for (Run[] c : in.columns()) for (Run r : c) require(r.top() > 55, "sealed cave stays unknown");
        for (Run[] c : out.columns()) for (Run r : c) require(r.top() > 55, "sealed cave stays unknown outside");
        Chunk closed = Pillars.chunk(v, Pillars.seen(v, false, null), 0, 0, false, null, NO_TINT);
        require(java.util.Arrays.equals(Pillars.encode(closed), Pillars.encode(out)), "outside does not depend on inside");

        // Wer selbst in der Höhle steht, sieht sie; danach bleibt sie bekannt.
        Chunk cave = Pillars.chunk(v, Pillars.seen(v, true, new Eye(6, 46, 6, 32)), 0, 0, true, in, NO_TINT);
        Run[] floor = column(cave, 6, 6);
        require(floor[floor.length - 1].top() == 44 && floor[floor.length - 1].faces() == Pillars.UP && floor[floor.length - 2].top() == 49 && floor[floor.length - 2].faces() == Pillars.DOWN, "cave floor and ceiling");
        Chunk later = Pillars.chunk(v, seen, 0, 0, true, cave, NO_TINT);
        require(java.util.Arrays.equals(Pillars.encode(later), Pillars.encode(cave)), "what was seen stays");
        fill(v, 4, 45, 4, 8, 48, 8, STONE);
        for (Run[] c : Pillars.chunk(v, seen, 0, 0, true, cave, NO_TINT).columns()) for (Run r : c) require(r.top() > 55, "a filled cave is gone");

        // Endet der Ausschnitt unten genau an der Höhlendecke, bleibt deren bekannte Unterseite.
        Volume flat = new Volume(-16, 49, -16, 48, 41, java.util.Arrays.copyOfRange(world().cells(), 48 * 48 * 9, 48 * 48 * 50), PALETTE, new boolean[48 * 48]);
        Run[] ceiling = column(Pillars.chunk(flat, Pillars.seen(flat, true, null), 0, 0, true, cave, NO_TINT), 6, 6);
        require(ceiling.length > 0 && ceiling[ceiling.length - 1].top() == 49 && (ceiling[ceiling.length - 1].faces() & Pillars.DOWN) != 0, "the face below the section stays known");

        store(folder.resolve("ablage"), Pillars.encode(out), Pillars.encode(cave));

        // Zusammen, gepackt und wieder ausgepackt.
        Chunk all = Pillars.merge(out, cave), again = Pillars.decode(Pillars.encode(all));
        for (int c = 0; c < 256; c++) require(java.util.Arrays.equals(all.columns()[c], again.columns()[c]), "encode and decode");
        for (int c = 0; c < 256; c++) {
            int[] want = new int[90], got = new int[90];
            for (Chunk part : List.of(out, cave)) each(part.columns()[c], want);
            each(all.columns()[c], got);
            require(java.util.Arrays.equals(want, got), "merge keeps every face");
            for (int i = 1; i < all.columns()[c].length; i++) require(all.columns()[c][i - 1].bottom() > all.columns()[c][i].top(), "merge keeps the order");
        }

        // Der Schnitt auf Y 66: Wand, Raum, Boden, Wiese; auf Y 60 ist unter dem Haus Fels, auf 46 die Höhle offen.
        require(Pillars.cut(column(all, 2, 6), 66) == Cut.BLOCK && Pillars.cut(column(all, 5, 5), 66) == Cut.OPEN && Pillars.cut(column(all, 0, 14), 66) == Cut.OPEN, "cut through the house");
        require(Pillars.cut(column(all, 5, 5), 60) == Cut.ROCK && Pillars.cut(column(all, 6, 6), 46) == Cut.OPEN, "cut below ground");
        Run[] open = Pillars.below(column(all, 2, 6), 66);
        require(open[0].top() == 66 && open[0].size() == 3 && (open[0].faces() & Pillars.UP) != 0, "cut wall shows its top");
        require(Pillars.floor(column(all, 5, 5), 66).top() == 63 && Pillars.floor(column(all, 6, 6), 60).top() == 44, "floors below the cut");

        // Der schnelle Gang hinab sagt auf jeder Höhe dasselbe, auch wenn eine der beiden Arten fehlt.
        Pillars.Raw outRaw = Pillars.Raw.read(Pillars.encode(out)), caveRaw = Pillars.Raw.read(Pillars.encode(cave));
        Pillars.Walk walk = new Pillars.Walk();
        for (int c = 0; c < 256; c++) for (int y = 38; y < 92; y++) for (int parts = 1; parts < 4; parts++) {
            Run[] whole = Pillars.merge((parts & 1) == 0 ? Pillars.NONE : out.columns()[c], (parts & 2) == 0 ? Pillars.NONE : cave.columns()[c]);
            require(walk.start((parts & 1) == 0 ? null : outRaw, (parts & 2) == 0 ? null : caveRaw, c, y) == Pillars.cut(whole, y), "walk finds the edge");
            for (Run r : Pillars.below(whole, y)) if ((r.faces() & Pillars.UP) != 0) require(walk.next() && walk.top == r.top() && walk.kind.equals(r.kind()) && walk.tint == r.tint(), "walk goes down");
            require(!walk.next(), "walk ends");
        }

        // Für den Abgleich mit der Webseite (tools/karte/saeulen-abgleich.mjs).
        Files.createDirectories(folder);
        Files.write(folder.resolve("aussen.bin"), Pillars.encode(out));
        Files.write(folder.resolve("innen.bin"), Pillars.encode(cave));
        StringBuilder text = new StringBuilder();
        for (Run[] c : all.columns()) {
            for (Run r : c) text.append(r.top()).append(' ').append(r.size()).append(' ').append(r.kind().name()).append(' ').append(r.faces()).append(' ').append(r.tint()).append(';');
            text.append('\n');
        }
        Files.writeString(folder.resolve("zusammen.txt"), text);

        // Tempo: 4 × 4 Chunks mit einem Chunk Rand, 200 Blöcke hoch.
        int n = 96, high = 200;
        Volume big = new Volume(0, 0, 0, n, high, new char[n * n * high], PALETTE, new boolean[n * n]);
        java.util.Random random = new java.util.Random(5);
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int top = 90 + (int) (12 * Math.sin(x / 9.0) + 9 * Math.cos(z / 7.0)) + random.nextInt(2);
            for (int y = 0; y <= top; y++) big.cells()[big.at(x, y, z)] = (char) (y == top ? GRASS : STONE);
        }
        long best = Long.MAX_VALUE;
        int bytes = 0;
        for (int round = 0; round < 6; round++) {
            long start = System.nanoTime();
            byte[] s = Pillars.seen(big, true, null);
            bytes = 0;
            for (int cz = 1; cz <= 4; cz++) for (int cx = 1; cx <= 4; cx++) bytes += Pillars.encode(Pillars.chunk(big, s, cx, cz, false, null, NO_TINT)).length;
            best = Math.min(best, System.nanoTime() - start);
        }
        System.out.printf("  ok     pillars: walls, windows, rooms, caves, cuts; 16 chunks in %.1f ms, %d bytes each%n", best / 1e6, bytes / 16);
    }

    /** Was der Kartenserver schon hat: Ändert sich ein Chunk zwischen Packen und Senden, steht der neue Stand weiter aus. */
    private static void store(Path folder, byte[] first, byte[] second) throws Exception {
        MapStore map = new MapStore(folder, 4);
        PillarStore p = map.pillars;
        require(p.put("overworld", 1, 2, false, first) && p.unsent("overworld", 1, 2, false) == first, "a new chunk is unsent");
        require(p.put("overworld", 1, 2, false, second), "a changed chunk");
        p.arrived("overworld", 1, 2, false, first);
        require(p.unsent("overworld", 1, 2, false) == second, "a newer state counted as sent");
        p.arrived("overworld", 1, 2, false, second);
        require(p.unsent("overworld", 1, 2, false) == null && !p.put("overworld", 1, 2, false, second), "a sent chunk");
        p.lost("overworld", 1, 2, false);
        p.lost("overworld", 1, 2, true);
        map.saveAll();
        PillarStore again = new MapStore(folder, 4).pillars;
        require(java.util.Arrays.equals(again.unsent("overworld", 1, 2, false), second) && again.unsent("overworld", 1, 2, true) == null, "a lost message is sent again");

        // Der Kartenserver hat einen gesendeten Chunk nicht (mehr): einmal je Sitzung noch einmal schicken, sonst nie.
        MapStore lateMap = new MapStore(Files.createTempDirectory("saeulen-nachsenden"), 4);
        PillarStore late = lateMap.pillars;
        late.put("overworld", 1, 2, false, first);
        late.arrived("overworld", 1, 2, false, first);
        late.versions(java.util.Map.of(), true, true);
        require(!late.put("overworld", 1, 2, false, first), "just sent, not again");
        late.save();
        PillarStore next = new MapStore(lateMap.root(), 4).pillars;
        require(!next.put("overworld", 1, 2, false, first), "without the overview nothing is missing");
        next.versions(java.util.Map.of(), true, false);
        require(!next.put("overworld", 1, 2, false, first), "the public overview does not name everything");
        next.versions(java.util.Map.of("overworld/0_0", "5.0"), true, true);
        require(!next.put("overworld", 1, 2, false, first), "an area that is not loaded says nothing");
        next.fetched(MapStore.sharedTag, "overworld", 0, 0, "5.0", null);
        require(next.put("overworld", 1, 2, false, first), "a chunk the map server lost is sent again");
        next.arrived("overworld", 1, 2, false, first);
        require(!next.put("overworld", 1, 2, false, first), "but only once");

        // Nur gerade nicht lesbar (hier: ein Ordner an der Stelle der Datei): nie leer neu beginnen und überschreiben.
        Path lockedRoot = Files.createTempDirectory("saeulen-gesperrt");
        Path odd = Files.createDirectories(lockedRoot.resolve("saeulen/eigene/overworld/0_0.bin"));
        PillarStore locked = new MapStore(lockedRoot, 4).pillars;
        require(!locked.put("overworld", 1, 2, false, first) && locked.unsent("overworld", 1, 2, false) == null, "an unreadable area is not started over");
        Files.delete(odd);
        require(locked.put("overworld", 1, 2, false, first), "and works again once it can be read");

        // Eine aufgeschnittene Ebene mit fester Höhe folgt dem Regler nicht.
        int before = MapStore.cutY();
        MapStore.cutY(-12);
        String fixed = Names.fixed(Names.CUT + MapStore.SHARED);
        MapStore.cutY(70);
        require(fixed.equals(Names.CUT + "-12" + MapStore.SHARED) && Names.isCut(fixed) && Names.cutAt(fixed) == -12 && Names.cutAt(Names.CUT) == 70
                && Names.fixed(fixed).equals(fixed) && Names.label(fixed).equals("overworld-y-12") && Names.dimensionOf(fixed).equals("minecraft_overworld")
                && "overworld".equals(PillarStore.dimensionOf(fixed)) && Names.recorded(Names.CUT + "5").equals("minecraft_overworld")
                && !Names.isCut("minecraft_overworld") && Names.fixed("minecraft_the_end").equals("minecraft_the_end"), "a cut with a fixed height");
        MapStore.cutY(before);
    }

    private static void each(Run[] column, int[] faces) {
        for (Run r : column) for (int y = r.top(); y >= r.bottom(); y--) {
            faces[y] |= r.faces() & Pillars.SIDES | (y == r.top() ? r.faces() & Pillars.UP : 0) | (y == r.bottom() ? r.faces() & Pillars.DOWN : 0) | 64;
        }
    }

    public static void main(String[] args) throws Exception { run(Path.of(args[0])); }
}
