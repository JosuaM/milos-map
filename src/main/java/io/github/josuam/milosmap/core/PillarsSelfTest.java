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
import java.util.Map;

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

    /** Spawn-Licht: Oben ganz eben (obere und doppelte Stufe, umgedrehte Treppe) wird rot, unten liegende Formen nicht. */
    private static void spawn(Path folder) throws Exception {
        MapStore store = new MapStore(folder.resolve("spawn-" + System.nanoTime()), 4);
        byte[] upper = {0, 8, 0, 16, 16, 16}, lower = {0, 0, 0, 16, 8, 16};
        byte[] turned = {0, 8, 0, 16, 16, 16, 0, 0, 8, 16, 8, 16}, stairs = {0, 0, 0, 16, 8, 16, 0, 8, 8, 16, 16, 16};
        String[] names = {"oak_slab", "oak_slab", "oak_slab", "oak_stairs", "oak_stairs", "stone", "oak_slab"};
        byte[][] shapes = {upper, lower, {}, turned, stairs, null, null};
        Region top = store.region("minecraft_overworld", 0, 0, true);
        Run[][] columns = new Run[256][];
        java.util.Arrays.fill(columns, Pillars.NONE);
        for (int x = 0; x < names.length; x++) {
            int id = store.palette.idFor("minecraft/block/" + names[x], 1, 0x7F7F7F, "minecraft:" + names[x]);
            top.set(Region.index(x, 0), new short[] {0, 0, (short) id}, new short[] {0, 0, 10}, new int[] {0xFFFFFF, 0xFFFFFF, 0xFFFFFF});
            if (shapes[x] != null) columns[x << 4] = new Run[] {new Run(10, 1, new Kind("minecraft:" + names[x], 1, 0x7F7F7F, shapes[x]), Pillars.UP, Pillars.UNTINTED)};
        }
        store.keep("minecraft_overworld", top);
        store.pillars.put("overworld", 0, 0, false, Pillars.encode(new Chunk(columns)));
        int[] red = Glow.spawn(store, "minecraft_overworld", 0, 0);
        boolean[] want = {true, false, true, true, false, true, false};
        for (int x = 0; x < want.length; x++) require((red != null && red[Region.index(x, 0)] != 0) == want[x], "spawn light on " + names[x] + " " + x);
    }

    public static void run(Path folder) throws Exception {
        TurnsSelfTest.run();
        spawn(folder);
        Volume v = world();
        byte[] seen = Pillars.seen(v, true, null);
        Chunk out = Pillars.chunk(v, seen, 0, 0, false, null, NO_TINT), in = Pillars.chunk(v, seen, 0, 0, true, null, NO_TINT);

        // Die eigene Karte hält auch die Höhle ohne Zugang fest; was der Kartenserver bekäme, kennt sie weiter nicht.
        byte[] every = seen.clone();
        Pillars.everywhere(v, every);
        Chunk complete = Pillars.chunk(v, every, 0, 0, true, null, NO_TINT);
        require(column(in, 6, 6).length == 0 || column(in, 6, 6)[column(in, 6, 6).length - 1].top() > 48, "a closed cave is not shared");
        require(java.util.Arrays.stream(column(complete, 6, 6)).anyMatch(r -> r.top() == 44 && (r.faces() & Pillars.UP) != 0), "the floor of a closed cave is kept");
        MapStore own = new MapStore(folder.resolve("all-" + System.nanoTime()), 4);
        own.pillars.putAll("overworld", 0, 0, Pillars.encode(complete));
        require(own.pillars.view(Names.CUT + "46").all(6, 6) != null, "the cut map shows it");
        require(own.pillars.view("minecraft_overworld").all(6, 6) == null, "the map from above does not need it");
        require(own.pillars.unsent("overworld", 0, 0, true) == null && own.pillars.packed(true, "overworld", 0, 0, true) == null, "it never leaves this computer");
        own.pillars.save();
        require(new MapStore(own.root(), 4).pillars.all("overworld", 0, 0) != null, "kept after a restart");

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
        xaero(folder.resolve("xaero-hoehlen"));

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

        // Ein oben offener Vulkan: In den tiefen Schlot sieht jeder bis zum Grund, in den Gang unten nur die ersten Blöcke, dann nur Mitglieder.
        Volume mountain = new Volume(-16, 40, -16, 48, 50, new char[48 * 48 * 50], PALETTE, new boolean[48 * 48]);
        fill(mountain, -16, 40, -16, 31, 85, 31, STONE);
        fill(mountain, 1, 45, 6, 3, 85, 8, 0);
        fill(mountain, 4, 45, 7, 15, 46, 7, 0);
        byte[] into = Pillars.seen(mountain, true, null);
        Chunk crater = Pillars.chunk(mountain, into, 0, 0, false, null, NO_TINT), tunnel = Pillars.chunk(mountain, into, 0, 0, true, null, NO_TINT);
        require(column(crater, 2, 7)[0].top() == 44 && column(crater, 0, 7).length == 1 && column(crater, 0, 7)[0].size() == 41, "everyone sees the floor and the walls of an open crater");
        require(column(crater, 14, 7).length == 1 && column(tunnel, 14, 7).length > 0, "the tunnel at its bottom is only known inside");

        // Große Halle: In gerader Linie zählt auch, was weiter als die Schritte weg ist; um die Ecke nicht.
        int wide = 80, up = 8;
        Volume hall = new Volume(0, 0, 0, wide, up, new char[wide * wide * up], PALETTE, new boolean[wide * wide]);
        fill(hall, 0, 0, 0, wide - 1, up - 1, wide - 1, 1);
        fill(hall, 1, 1, 1, 70, 5, 3, 0);
        fill(hall, 68, 1, 4, 70, 5, 60, 0);
        byte[] looked = Pillars.seen(hall, true, new Eye(2, 2, 2, 32));
        require(looked[hall.at(55, 2, 2)] != 0, "a straight look reaches farther than the steps");
        require(looked[hall.at(69, 2, 50)] == 0, "but not around a corner");
    }

    /** Eine Höhlenschicht von Xaero mit dem ersten Chunk des Feldes {@code part} (x << 4 | z, zu je 64 Blöcken): Luft, dazu {@code floors} als {x, z, Höhe} aus Stein. */
    public static void layer(Path file, int part, int... floors) throws Exception {
        Files.createDirectories(file.getParent());
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("region.xaero"));
            var out = new java.io.DataOutputStream(zip);
            out.writeByte(255);
            out.writeInt((7 << 16) | 8);
            out.writeByte(part);
            java.util.Set<String> named = new java.util.LinkedHashSet<>();
            for (int tile = 0; tile < 16; tile++) {
                if (tile != 0) { out.writeInt(-1); continue; }
                for (int i = 0; i < 256; i++) {
                    int height = Integer.MIN_VALUE;
                    for (int f = 0; f < floors.length; f += 3) if (floors[f] == i >> 4 && floors[f + 1] == (i & 15)) height = floors[f + 2];
                    String name = height == Integer.MIN_VALUE ? "minecraft:air" : "minecraft:stone";
                    if (height == Integer.MIN_VALUE) height = 0;
                    boolean fresh = named.add(name);
                    out.writeInt(1 | (fresh ? 0x200000 : 0) | (height & 255) << 12 | (height >> 8 & 15) << 25);
                    if (!fresh) { out.writeInt(List.copyOf(named).indexOf(name)); continue; }
                    out.writeByte(10);
                    out.writeUTF("");
                    out.writeByte(8);
                    out.writeUTF("Name");
                    out.writeUTF(name);
                    out.writeByte(0);
                }
                out.writeByte(0);
                out.writeInt(40);
                out.writeByte(30);
            }
            out.flush();
            zip.closeEntry();
        }
    }

    /** Xaeros Höhlenschichten: richtige Höhe, nichts von der Oberfläche, Gesehenes geht vor, und vor dem Senden zählt der Kartenserver. */
    private static void xaero(Path folder) throws Exception {
        Path world = folder.resolve("welt-" + System.nanoTime()).resolve("server_example.org"), profiles = folder.resolve("profile-" + System.nanoTime());
        Path map = profiles.resolve("one/xaero/world-map/Multiplayer_example.org/null/mw$1");
        MapStore store = new MapStore(world, 4);
        Files.write(world.resolve(XaeroImport.TINTS), List.of());
        // Oberfläche auf 70. Schicht 2: Boden auf -5, daneben auf -6, und einer an der Oberfläche. Schicht 3: derselbe Boden, dazu einer auf 30.
        Region top = store.region("minecraft_overworld", 0, 0, true);
        int id = store.palette.idFor("minecraft/block/stone", 1, 0x7F7F7F, "minecraft:stone");
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            top.set(Region.index(x, z), new short[] {0, 0, (short) id}, new short[] {0, 0, 70}, new int[] {0xFFFFFF, 0xFFFFFF, 0xFFFFFF});
        }
        store.keep("minecraft_overworld", top);
        layer(map.resolve("caves/2/0_0.zip"), 0, 5, 5, -5, 6, 5, -6, 9, 9, 70);
        layer(map.resolve("caves/3/0_0.zip"), 0, 5, 5, -5, 1, 1, 30);
        layer(map.resolve("caves/egal/0_0.zip"), 0, 2, 2, 20);
        Cell stone = PALETTE.get(STONE);
        XaeroCaves.Blocks blocks = names -> {
            Map<String, Cell> cells = new java.util.HashMap<>();
            for (String n : names) cells.put(n, n.equals("minecraft:stone") ? stone : Cell.AIR);
            return cells;
        };
        XaeroImport.Listener quiet = (done, total, text) -> { };
        MapStore.sharedTag = "";
        require(XaeroCaves.run(store, profiles, "mw$1", blocks, quiet) == 1, "xaero caves add one chunk");
        require(XaeroCaves.run(store, profiles, "mw$1", blocks, quiet) == 0, "xaero caves are taken once");
        Chunk got = Pillars.decode(store.pillars.packed(true, "overworld", 0, 0, true));
        Run[] deep = column(got, 5, 5);
        require(deep.length == 1 && deep[0].top() == -5 && deep[0].faces() == (Pillars.UP | Pillars.EAST), "xaero floor with the side that is certain");
        require(column(got, 6, 5)[0].faces() == Pillars.UP && column(got, 1, 1)[0].top() == 30, "xaero floors of two layers");
        require(column(got, 9, 9).length == 0 && column(got, 2, 2).length == 0, "nothing of the surface, nothing of other folders");
        require(store.pillars.packed(true, "overworld", 0, 0, false) == null, "xaero caves are only inside");

        // Über dem Boden ist frei, in jeder Höhe: So findet ihn der Höhenregler auch ohne bekannte Decke.
        Run[] both = Pillars.merge(new Run[] {new Run(70, 1, stone.kind(), Pillars.UP, Pillars.UNTINTED)}, deep);
        require(Pillars.cut(both, 5) == Cut.OPEN && Pillars.cut(both, -5) == Cut.BLOCK && Pillars.cut(both, 40) == Cut.OPEN && Pillars.cut(both, -9) == Cut.ROCK, "cut above a xaero floor");

        // Ein gesehener Raum (mit Decke) bleibt, wie er ist; in den Säulen daneben kommt Xaeros Boden dazu.
        Run[][] seen = new Run[256][];
        java.util.Arrays.fill(seen, Pillars.NONE);
        seen[0] = new Run[] {new Run(4, 1, stone.kind(), Pillars.DOWN, Pillars.UNTINTED), new Run(-3, 1, stone.kind(), Pillars.UP, Pillars.UNTINTED)};
        Chunk room = new Chunk(seen), with = XaeroCaves.add(room, null, got);
        require(column(with, 5, 5)[0].top() == -5 && column(with, 0, 0).length == 2 && column(with, 1, 1)[0].top() == 30, "what was seen goes first, column by column");
        Run[][] stale = new Run[256][];
        java.util.Arrays.fill(stale, Pillars.NONE);
        stale[0] = new Run[] {new Run(1, 1, stone.kind(), Pillars.UP, Pillars.UNTINTED)};
        require(XaeroCaves.add(room, null, new Chunk(stale)) == room, "nothing in the air of a seen room");
        // Ein Dach drei Blöcke über dem Boden ist nicht derselbe Boden.
        stale[0] = new Run[] {new Run(30, 1, stone.kind(), Pillars.UP, Pillars.UNTINTED)};
        Run[][] roof = new Run[256][];
        java.util.Arrays.fill(roof, Pillars.NONE);
        roof[0] = new Run[] {new Run(34, 1, stone.kind(), Pillars.UP, Pillars.UNTINTED)};
        require(column(XaeroCaves.add(null, new Chunk(roof), new Chunk(stale)), 0, 0).length == 1, "a floor below a roof");
        require(XaeroCaves.add(got, null, got) == got, "nothing new");

        // Der Kartenserver kennt dort den Raum: Erst holen, dann geht nur zusammen hinaus, was ihm fehlt.
        PillarStore pillars = store.pillars;
        require(!pillars.settled("overworld", 0, 0), "wait for the list of the map server");
        pillars.versions(Map.of("overworld/0_0", "3.7"), true, true);
        require(!pillars.settled("overworld", 0, 0), "wait for the area");
        byte[] packed = Pillars.encode(room);
        java.nio.ByteBuffer answer = java.nio.ByteBuffer.allocate(6 + packed.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        answer.put((byte) 0).put((byte) 1).putInt(packed.length).put(packed);
        pillars.fetched("", "overworld", 0, 0, "3.7", answer.array());
        require(pillars.settled("overworld", 0, 0), "the area is there");
        Chunk sent = Pillars.decode(pillars.unsent("overworld", 0, 0, true));
        require(java.util.Arrays.equals(column(sent, 0, 0), seen[0]) && column(sent, 5, 5)[0].top() == -5 && column(sent, 1, 1)[0].top() == 30, "nobody's view is overwritten");
        // Ohne etwas von innen dort geht es gleich hinaus; selbst Gesehenes wartet nie.
        pillars.putImported("overworld", 9, 9, Pillars.encode(got));
        pillars.versions(Map.of("overworld/1_1", "4.0"), false, true);
        require(pillars.settled("overworld", 9, 9), "nobody was inside there");
        pillars.putImported("overworld", 17, 17, Pillars.encode(got));
        pillars.versions(Map.of("overworld/2_2", "4.9"), false, true);
        require(!pillars.settled("overworld", 17, 17), "wait again");
        pillars.save();
        require(!new MapStore(world, 4).pillars.settled("overworld", 17, 17), "the mark survives a restart");
        pillars.put("overworld", 17, 17, true, packed);
        require(pillars.settled("overworld", 17, 17), "your own view does not wait");
        during(folder.resolve("welt2-" + System.nanoTime()).resolve("server_example.org"), profiles, blocks, quiet, stone);
        System.out.println("  ok     xaero caves: heights, order, what was seen goes first");
    }

    /** Während der Übernahme zeichnet die Mod denselben Chunk auf (lesen, zusammenführen, schreiben wie PillarWatcher). */
    private static void during(Path world, Path profiles, XaeroCaves.Blocks blocks, XaeroImport.Listener quiet, Cell stone) throws Exception {
        MapStore store = new MapStore(world, 4);
        Files.write(world.resolve(XaeroImport.TINTS), List.of());
        Run[][] live = new Run[256][];
        java.util.Arrays.fill(live, Pillars.NONE);
        live[(12 << 4) | 12] = new Run[] {new Run(12, 1, stone.kind(), Pillars.UP, Pillars.UNTINTED)};
        Thread[] recording = new Thread[1];
        XaeroCaves.between = () -> {
            XaeroCaves.between = () -> {};
            recording[0] = new Thread(() -> {
                synchronized (store.pillars) {
                    try {
                        byte[] there = store.pillars.packed(true, "overworld", 0, 0, true);
                        Chunk now = Pillars.merge(there == null ? null : Pillars.decode(there), new Chunk(live));
                        store.pillars.put("overworld", 0, 0, true, Pillars.encode(now));
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
            });
            recording[0].start();
            try {
                recording[0].join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        XaeroCaves.run(store, profiles, "mw$1", blocks, quiet);
        recording[0].join();
        Chunk both = Pillars.decode(store.pillars.packed(true, "overworld", 0, 0, true));
        require(column(both, 12, 12).length == 1 && column(both, 5, 5).length > 0, "recorded during the xaero import stays, and the import too");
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

        // Der Rückstand: was aufgezeichnet, aber nie angekommen ist, auch über einen Neustart; Räume und Höhlen nur, wenn sie hinaus dürfen.
        MapStore restMap = new MapStore(Files.createTempDirectory("saeulen-rueckstand"), 4);
        for (int cx : new int[] {-9, 3, 40}) restMap.pillars.put("overworld", cx, 5, false, first);
        restMap.pillars.put("end", 7, -1, true, second);
        restMap.pillars.arrived("overworld", 3, 5, false, first);
        restMap.pillars.save();
        for (boolean caves : new boolean[] {false, true}) {
            PillarStore rest = new MapStore(restMap.root(), 4).pillars;
            java.util.Set<String> found = new java.util.TreeSet<>();
            PillarStore.Backlog backlog = rest.backlog(caves);
            for (int i = 0; i < 10 && !backlog.done(); i++) backlog.next((dim, cx, cz) -> found.add(dim + " " + cx + " " + cz));
            require(backlog.done() && found.equals(caves ? java.util.Set.of("overworld -9 5", "overworld 40 5", "end 7 -1") : java.util.Set.of("overworld -9 5", "overworld 40 5")), "the backlog " + found);
        }

        // Die geteilte Ebene zeigt den Kartenserver wie die Webseite, das eigene Innere nur, solange es noch hinausgeht.
        MapStore bothMap = new MapStore(Files.createTempDirectory("saeulen-beide"), 4);
        PillarStore both = bothMap.pillars;
        both.put("overworld", 1, 2, true, first);
        both.arrived("overworld", 1, 2, true, first);
        java.nio.ByteBuffer answer = java.nio.ByteBuffer.allocate(6 + second.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        answer.put((byte) (2 * 8 + 1)).put((byte) 1).putInt(second.length).put(second);
        both.fetched(MapStore.sharedTag, "overworld", 0, 0, "0.1", answer.array());
        String shared = "minecraft_overworld" + MapStore.SHARED;
        Run[] theirs = Pillars.decode(second).columns()[0], mine = Pillars.decode(first).columns()[0];
        require(java.util.Arrays.equals(both.view(shared).all(16, 32), theirs), "the shared layer shows what the map server has");
        both.lost("overworld", 1, 2, true);
        require(java.util.Arrays.equals(both.view(shared).all(16, 32), mine), "what is still on its way out shows already");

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

        // Nachgelieferte Blockbilder ändern eine aufgeschnittene Ebene: Sonst blieben die Platzhalter ohne Textur im Bild stehen.
        MapStore skinned = new MapStore(Files.createTempDirectory("saeulen-bilder"), 4);
        String cut = Names.CUT + "5";
        long cutBefore = skinned.changes(cut, 0, 0, 511, 511), wholeBefore = skinned.changes("minecraft_overworld", 0, 0, 511, 511);
        skinned.skinsChanged(3);
        require(skinned.changes(cut, 0, 0, 511, 511) != cutBefore && skinned.changes("minecraft_overworld", 0, 0, 511, 511) == wholeBefore,
                "new block pictures redraw the cut layer");
    }

    private static void each(Run[] column, int[] faces) {
        for (Run r : column) for (int y = r.top(); y >= r.bottom(); y--) {
            faces[y] |= r.faces() & Pillars.SIDES | (y == r.top() ? r.faces() & Pillars.UP : 0) | (y == r.bottom() ? r.faces() & Pillars.DOWN : 0) | 64;
        }
    }

    public static void main(String[] args) throws Exception { run(Path.of(args[0])); }
}
