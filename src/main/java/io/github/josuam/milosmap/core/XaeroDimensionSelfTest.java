package io.github.josuam.milosmap.core;

import io.github.josuam.milosmap.core.Pillars.Cell;
import io.github.josuam.milosmap.core.Pillars.Chunk;
import io.github.josuam.milosmap.core.Pillars.Run;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Selbsttest: Nether und End aus Xaero (Decke, alle Böden darunter, Nachholen), ihre Schnitt-Ebenen und die Schritt-Anzeige. */
final class XaeroDimensionSelfTest {
    private XaeroDimensionSelfTest() {}

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    static void run(Path folder) throws Exception {
        names();
        steps();
        imports(folder);
        System.out.println("  ok     xaero nether and end: roof, floors below it, once, cut layers, steps");
    }

    private static void names() {
        String cut = Names.cutOf("minecraft:the_nether");
        require(cut.equals("minecraft_the_nether_schnitt") && Names.isCut(cut + "40") && Names.cutAt(cut + "40") == 40
                && Names.recorded(cut + "40").equals("minecraft_the_nether_roof") && Names.dimensionOf(cut).equals("minecraft_the_nether"),
                "a cut below the nether ceiling");
        require(Names.label(cut + "40").equals("nether-y40") && "nether".equals(PillarStore.dimensionOf(cut + "40"))
                && "end".equals(PillarStore.dimensionOf(Names.cutOf("minecraft:the_end"))), "pillars of every cut");
        require("nether".equals(PillarStore.dimensionOf("minecraft_the_nether_y70")) && PillarStore.dimensionOf("minecraft_overworld_y-64to62") == null,
                "pillars below the nether ceiling, none in a height view of the overworld");
        require(Names.surfaceLayer("minecraft:overworld").equals("minecraft_overworld") && Names.caveLayer("minecraft_overworld").equals(Names.CAVE),
                "surface and cave layer of the overworld");
    }

    private static void steps() {
        XaeroSteps steps = new XaeroSteps(List.of(XaeroSteps.Step.OVERWORLD, XaeroSteps.Step.NETHER, XaeroSteps.Step.UPLOAD));
        steps.begin(XaeroSteps.Step.NETHER, 10_000);
        require(steps.number() == 2 && steps.total() == 3 && steps.left(20_000) == -1, "step two of three, nothing to tell yet");
        steps.progress(1, 4);
        require(steps.percent() == 25 && steps.left(20_000) == 30, "the time this step still needs");
        steps.progress(4, 4);
        require(steps.percent() == 100 && steps.left(30_000) == -1, "nach dem Ende bleibt keine Restsekunde stehen");
        steps.begin(XaeroSteps.Step.UPLOAD, 50_000);
        require(steps.number() == 3 && steps.percent() == 0 && steps.left(90_000) == -1, "every step counts from its own start");
    }

    private static void imports(Path folder) throws Exception {
        Path world = folder.resolve("dim-" + System.nanoTime()).resolve("server_example.org"), profiles = folder.resolve("dim-profile-" + System.nanoTime());
        Path server = profiles.resolve("one/xaero/world-map/Multiplayer_example.org");
        MapStore store = new MapStore(world, 4);
        ChunkTimes times = new ChunkTimes(store);
        int stone = store.palette.idFor("minecraft/block/stone", 1, 0x7F7F7F, "minecraft:stone");
        Files.write(world.resolve(XaeroImport.BLOCKS), List.of("minecraft:stone\t" + stone + "\t1\t0\t-"));
        Files.write(world.resolve(XaeroImport.TINTS), List.of());
        XaeroImport.Listener quiet = (done, total, text) -> { };
        require(!XaeroImport.missing(store, XaeroDimension.NETHER), "without an import nothing is caught up");
        Files.writeString(world.resolve(XaeroImport.DONE), "");
        require(XaeroImport.missing(store, XaeroDimension.NETHER) && XaeroImport.missing(store, XaeroDimension.END), "an older import lacks nether and end");

        Files.createDirectories(server.resolve("DIM-1/mw$1"));
        require(!XaeroImport.has(profiles, "server_example.org", XaeroDimension.NETHER), "leere Ordner sind keine Karte");
        require(!XaeroImport.has(profiles, "lokal", XaeroDimension.NETHER), "lokale Welten sind keine gleichnamigen Server");
        // Die Decke (127) und im Höhlenbild darunter Böden auf 40 und 90; ein Boden auf 127 gehört zur Decke.
        PillarsSelfTest.layer(server.resolve("DIM-1/mw$1/0_0.zip"), 0, 1, 1, 127, 2, 2, 127);
        PillarsSelfTest.layer(server.resolve("DIM-1/mw$1/caves/0/0_0.zip"), 0, 1, 1, 90, 2, 2, 40, 3, 3, 127);
        PillarsSelfTest.layer(server.resolve("DIM-1/mw$1/caves/2/0_0.zip"), 0, 1, 1, 40);
        require(XaeroImport.has(profiles, "server_example.org", XaeroDimension.NETHER) && !XaeroImport.has(profiles, "server_example.org", XaeroDimension.END),
                "which dimensions xaero has");
        Path other = Files.createDirectories(profiles.resolve("two"));
        require(!XaeroImport.has(other, "server_example.org", XaeroDimension.NETHER), "nur die gewählte Instanz");
        require(XaeroImport.surfaces(store, times, profiles, XaeroDimension.NETHER, "", quiet) == 1, "the nether roof is imported");
        Region roof = store.readRegion(XaeroDimension.NETHER.layer, 0, 0);
        require(roof.isKnown(Region.index(1, 1)) && roof.height[Region.LAYERS - 1][Region.index(2, 2)] == 127, "the roof at its height");
        require(!XaeroImport.missing(store, XaeroDimension.NETHER), "the nether is complete");
        require(XaeroImport.surfaces(store, times, profiles, XaeroDimension.END, "", quiet) == 0 && !XaeroImport.missing(store, XaeroDimension.END),
                "nothing from the end is not an error and asked only once");

        Cell rock = new Cell(new Pillars.Kind("minecraft:stone", 1, 0x7F7F7F, new byte[0]), 0x3F, false);
        XaeroCaves.Blocks blocks = names -> {
            Map<String, Cell> cells = new java.util.HashMap<>();
            for (String n : names) cells.put(n, n.equals("minecraft:stone") ? rock : Cell.AIR);
            return cells;
        };
        MapStore.sharedTag = "";
        require(XaeroCaves.run(store, XaeroDimension.NETHER, profiles, "a chosen overworld map", blocks, quiet) == 1, "nether floors become pillars");
        Chunk got = Pillars.decode(store.pillars.packed(true, "nether", 0, 0, true));
        Run[] two = got.columns()[1 << 4 | 1];
        require(two.length == 2 && two[0].top() == 90 && two[1].top() == 40, "every floor below the ceiling, not only one height");
        require(got.columns()[3 << 4 | 3].length == 0, "the roof itself is no floor");
        require(!XaeroCaves.missing(store, XaeroDimension.NETHER) && XaeroCaves.missing(store, XaeroDimension.END), "each dimension has its own list");

        String below = "minecraft_the_nether_y70";
        require(XaeroBelow.missing(store), "the flat layer is still missing");
        require(XaeroBelow.run(store, times, profiles, below, 0, 70, quiet) == 1, "the flat layer below the ceiling");
        Region flat = store.readRegion(below, 0, 0);
        require(flat.height[Region.LAYERS - 1][Region.index(1, 1)] == 40 && flat.height[Region.LAYERS - 1][Region.index(2, 2)] == 40
                && !flat.isKnown(Region.index(3, 3)), "the highest floor within the heights");
        require(XaeroBelow.run(store, times, profiles, below, 0, 70, quiet) == 0 && !XaeroBelow.missing(store), "only once");
    }
}
