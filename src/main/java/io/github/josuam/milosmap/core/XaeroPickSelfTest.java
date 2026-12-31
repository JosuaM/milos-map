package io.github.josuam.milosmap.core;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Welche Chunks aus welcher Xaero-Karte zählen ({@link XaeroPick}), an kleinen erfundenen Karten. */
final class XaeroPickSelfTest {
    private XaeroPickSelfTest() {}

    /** Ein Feld aus Chunks ({@code cx, cz} von 0 bis 3 in der Gegend) mit einem Block in einer Höhe. */
    private record Patch(String block, int height, int... chunks) {}

    private static void write(Path file, Patch... patches) throws IOException {
        Files.createDirectories(file.getParent());
        Patch[] at = new Patch[16];
        for (Patch p : patches) for (int i = 0; i < p.chunks.length; i += 2) at[p.chunks[i] * 4 + p.chunks[i + 1]] = p;
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("region.xaero"));
            var out = new DataOutputStream(zip);
            out.writeByte(255);
            out.writeInt((8 << 16) | 8);
            out.writeByte(0); // das Feld oben links: 4 x 4 Chunks
            for (Patch patch : at) {
                if (patch == null) {
                    out.writeInt(-1);
                    continue;
                }
                for (int i = 0; i < 256; i++) {
                    // Die erste Spalte nennt den Block, die anderen verweisen darauf.
                    out.writeInt(1 | (patch.height << 12) | (i == 0 ? 0x200000 : 0));
                    if (i == 0) {
                        out.writeByte(10);
                        out.writeUTF("");
                        out.writeByte(8);
                        out.writeUTF("Name");
                        out.writeUTF(patch.block);
                        out.writeByte(0);
                    } else {
                        out.writeInt(0);
                    }
                }
                out.writeByte(0);
                out.writeInt(0);
                out.writeByte(0);
            }
            out.flush();
            zip.closeEntry();
        }
    }

    static void run(Path folder) throws Exception {
        Path root = folder.resolve("pick-" + System.nanoTime());
        Map<String, List<Path>> maps = new LinkedHashMap<>();
        for (String id : new String[] {"mw$1", "mw$2", "mw$3", "mw$4", "mw$5"}) maps.put(id, new ArrayList<>(List.of(root.resolve(id))));
        // Die Hauptkarte: Stein auf 70 in den Chunks 0..1.
        write(root.resolve("mw$1/0_0.zip"), new Patch("minecraft:stone", 70, 0, 0, 1, 0, 0, 1, 1, 1));
        // Eine fremde Welt: widerspricht dort und hängt daneben weiter; dazu ein einzelner Chunk ganz für sich.
        write(root.resolve("mw$2/0_0.zip"), new Patch("minecraft:sand", 70, 0, 0, 1, 0, 0, 1, 1, 1, 2, 0, 2, 1, 3, 3));
        // Dieselbe Welt: passt und geht weiter, auch in einer Gegend, die die Hauptkarte nicht kennt.
        write(root.resolve("mw$3/0_0.zip"), new Patch("minecraft:stone", 70, 0, 0, 1, 0, 0, 1, 1, 1, 2, 0, 2, 1));
        write(root.resolve("mw$3/1_0.zip"), new Patch("minecraft:dirt", 64, 0, 0));
        // Ohne Überschneidung: einmal nahtlos daneben, einmal mit einer Stufe von 30 Blöcken.
        write(root.resolve("mw$4/0_0.zip"), new Patch("minecraft:grass_block", 70, 2, 0, 2, 1));
        write(root.resolve("mw$5/0_0.zip"), new Patch("minecraft:grass_block", 100, 2, 0, 2, 1));

        XaeroPick pick = XaeroPick.of(null, XaeroDimension.OVERWORLD, maps, "mw$1", Set.of(), null);
        require(pick.takes("mw$1", 0, 0) && pick.takes("mw$1", 90, 90), "the main map counts entirely");
        require(!pick.takes("mw$2", 0, 0) && !pick.takes("mw$2", 2, 0) && !pick.takes("mw$2", 2, 1), "a map that contradicts is left out, also next to it");
        require(!pick.takes("mw$2", 3, 3), "a lone chunk of an unreliable map is left out");
        require(pick.takes("mw$3", 0, 0) && pick.takes("mw$3", 2, 0), "a map that fits is taken, also beyond the main map");
        require(pick.takes("mw$3", 32, 0), "and where nothing can be compared");
        require(pick.takes("mw$4", 2, 0) && pick.takes("mw$4", 2, 1), "a seamless continuation is taken");
        require(!pick.takes("mw$5", 2, 0) && !pick.takes("mw$5", 2, 1), "a break at the edge is left out");
        require(pick.takesCave(root.resolve("mw$3/caves/2/0_0.zip"), 9, 9) && !pick.takesCave(root.resolve("mw$2/caves/2/0_0.zip"), 9, 9),
                "caves without a surface only from a reliable map");
        require(XaeroPick.ALL.takes("mw$2", 0, 0), "a chosen map counts entirely");
        cleanup(folder);
    }

    /** Ein früherer Import hatte Chunks einer fremden Welt übernommen: Genau die gehen wieder heraus. */
    private static void cleanup(Path folder) throws Exception {
        Path root = folder.resolve("cleanup-" + System.nanoTime()), world = root.resolve("server_pick.org");
        Path maps = root.resolve("profiles/one/xaero/world-map/Multiplayer_pick.org/null");
        Files.createDirectories(world);
        Path main = maps.resolve("mw$1/0_0.zip"), foreign = maps.resolve("mw$2/0_0.zip");
        write(main, new Patch("minecraft:stone", 70, 0, 0, 1, 0, 2, 0, 3, 0, 0, 1, 1, 1, 2, 1, 3, 1));
        write(foreign, new Patch("minecraft:sand", 70, 0, 0, 1, 0, 0, 1, 1, 1, 0, 2, 1, 2));
        Files.setLastModifiedTime(main, FileTime.from(1_000_000, TimeUnit.SECONDS));
        Files.setLastModifiedTime(foreign, FileTime.from(2_000_000, TimeUnit.SECONDS));

        MapStore store = new MapStore(world, 4);
        ChunkTimes times = new ChunkTimes(store);
        Region region = store.region("minecraft_overworld", 0, 0, true);
        int stone = store.palette.idFor("minecraft/block/stone", Palette.OPAQUE, 0x7d7d7d, "minecraft:stone");
        int sand = store.palette.idFor("minecraft/block/sand", Palette.OPAQUE, 0xdccb8a, "minecraft:sand");
        // Selbst gesehen (3 000 000), aus der Hauptkarte (Chunk 3/1) und aus der fremden Karte (die unteren zwei).
        for (int cx = 0; cx < 4; cx++) for (int cz = 0; cz < 2; cz++) chunk(region, times, cx, cz, stone, cx == 3 && cz == 1 ? 1_000_000 : 3_000_000);
        chunk(region, times, 0, 2, sand, 2_000_000);
        chunk(region, times, 1, 2, sand, 2_000_000);
        chunk(region, times, 2, 2, sand, 3_000_000);
        store.keep("minecraft_overworld", region);
        times.save();
        Files.writeString(world.resolve(XaeroImport.DONE), main + "\t1000000\n" + foreign + "\t2000000\n");

        require(XaeroCleanup.needed(store, "") && !XaeroCleanup.needed(store, "Main"), "cleanup is due once, not with a chosen map");
        XaeroImport.forgetPick();
        List<Long> dry = XaeroCleanup.run(store, times, root.resolve("profiles"), true, null);
        require(dry.size() == 2 && dry.contains(ImageRenderer.chunkKey(0, 2)) && dry.contains(ImageRenderer.chunkKey(1, 2)), "dry run names the foreign chunks: " + dry.size());
        require(times.seconds("minecraft_overworld", 0, 2) == 2_000_000 && XaeroCleanup.needed(store, ""), "and changes nothing");
        require(XaeroCleanup.run(store, times, root.resolve("profiles"), false, null).size() == 2, "cleanup takes them out");
        require(times.seconds("minecraft_overworld", 0, 2) == 0 && !region.isKnown(Region.index(0, 32)), "they are gone");
        require(times.seconds("minecraft_overworld", 2, 2) == 3_000_000 && times.seconds("minecraft_overworld", 3, 1) == 1_000_000
                && region.isKnown(Region.index(32, 32)), "what was seen and what the main map brought stays");
        require(!XaeroCleanup.needed(store, "") && XaeroImport.reimportNeeded(store), "afterwards everything is imported again");
        XaeroImport.forgetPick();
    }

    private static void chunk(Region region, ChunkTimes times, int cx, int cz, int id, int seconds) {
        short[] ids = new short[Region.LAYERS], heights = new short[Region.LAYERS];
        int[] colors = new int[Region.LAYERS];
        ids[Region.LAYERS - 1] = (short) id;
        heights[Region.LAYERS - 1] = 70;
        colors[Region.LAYERS - 1] = 0xff808080;
        for (int i = 0; i < 256; i++) region.set(Region.index((cx << 4) + (i & 15), (cz << 4) + (i >> 4)), ids, heights, colors);
        times.mark("minecraft_overworld", region, cx, cz, seconds);
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalStateException("Xaero pick wrong: " + what);
    }
}
