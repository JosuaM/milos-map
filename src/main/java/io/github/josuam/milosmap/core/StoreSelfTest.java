package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.SelfTest.*;
import static io.github.josuam.milosmap.core.LightSelfTest.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

/** Selbsttest für Speichern, abgelegte Kachelbilder und die gemeinsame Karte. */
final class StoreSelfTest {
    private StoreSelfTest() {}

    /** Abgelegte Kartenbilder gelten nur für genau den Stand der Dateien; zum Zeichnen gelesene Kacheln werden geteilt. */
    static void keptImagesAndShownTiles(Path folder) throws Exception {
        if (Files.isDirectory(folder.resolve("kept"))) { // Reste eines früheren Laufs
            try (var old = Files.walk(folder.resolve("kept"))) {
                for (Path p : old.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        MapStore store = new MapStore(folder.resolve("kept"), 8);
        String dim = "minecraft_overworld", both = dim + MapStore.SHARED;
        short stone = (short) store.palette.idFor("minecraft/block/stone", Palette.OPAQUE, 0xFF808080, "stone");
        Region region = new Region(0, 0);
        region.set(0, new short[] {0, 0, stone}, new short[] {0, 0, 64}, new int[] {0, 0, 0xFFFFFF});
        store.keep(dim, region);
        MapStore fresh = new MapStore(folder.resolve("kept"), 8);
        long stamp = fresh.fileStamp(dim, 0, 0);
        if (stamp == 0 || fresh.fileStamp(dim, 5, 5) != 0 || fresh.fileStamp(both, 0, 0) == 0 || fresh.fileStamp(both, 0, 0) == stamp) {
            throw new IllegalStateException("File stamps wrong");
        }
        Path image = fresh.imageFile(dim, 0, 0, 4);
        int[] pixels = new int[128 * 128];
        for (int i = 0; i < pixels.length; i++) pixels[i] = 0xFF000000 | i;
        ImageCache.write(image, stamp, 128, pixels);
        if (!java.util.Arrays.equals(ImageCache.read(image, stamp, 128), pixels)) throw new IllegalStateException("Kept image differs");
        if (ImageCache.read(image, stamp + 1, 128) != null || ImageCache.read(image, stamp, 256) != null) {
            throw new IllegalStateException("An outdated kept image was used");
        }
        Files.write(image, new byte[] {1, 2, 3});
        if (ImageCache.read(image, stamp, 128) != null) throw new IllegalStateException("A damaged kept image was used");
        // Zum Zeichnen: dieselbe Kachel nur einmal, eine geänderte Datei neu, für „+shared“ zusammengelegt.
        Region shown = fresh.viewRegion(dim, 0, 0);
        if (shown != fresh.viewRegion(dim, 0, 0)) throw new IllegalStateException("The shown tile was read twice");
        Region combined = fresh.viewRegion(both, 0, 0);
        if (combined != fresh.viewRegion(both, 0, 0)) throw new IllegalStateException("The combined tile was built twice");
        Region other = new Region(0, 0);
        other.set(1, new short[] {0, 0, stone}, new short[] {0, 0, 70}, new int[] {0, 0, 0xFFFFFF});
        other.write(folder.resolve("kept").resolve(MapStore.sharedLayer(dim)).resolve("r.0.0.hrm"));
        Region after = fresh.viewRegion(both, 0, 0);
        if (after == combined || !after.isKnown(1) || !after.isKnown(0)) throw new IllegalStateException("A new shared tile did not show");
        // Ein eben gesehener Chunk zeigt den eigenen Stand, auch wo die Gemeinschaftskarte etwas anderes weiß; sonst gilt sie.
        Region mine = fresh.region(dim, 0, 0, false);
        mine.set(1, new short[] {0, 0, stone}, new short[] {0, 0, 90}, new int[] {0, 0, 0xFFFFFF});
        if (fresh.viewRegion(both, 0, 0).height[2][1] != 70) throw new IllegalStateException("The shared map must win outside seen chunks");
        fresh.live.set(dim, 0, 0, true);
        if (fresh.viewRegion(both, 0, 0).height[2][1] != 90) throw new IllegalStateException("An own change did not show at once");
        if (fresh.fileStamp(both, 0, 0) != 0) throw new IllegalStateException("A tile with seen chunks must not be kept as an image");
        fresh.live.clear();
        if (fresh.viewRegion(both, 0, 0).height[2][1] != 70) throw new IllegalStateException("The shared map does not return");
        fresh.keep(dim, mine); // gesichert: die folgenden Stände der Datei gelten wieder
        // Sieht ein Eintrag der Farbtabelle anders aus, gelten alte Bilder nicht mehr, auch nach einem Neustart.
        long before = fresh.fileStamp(dim, 0, 0);
        fresh.palette.replace(stone, "minecraft/block/stone", Palette.OPAQUE, 0xFF808080);
        if (fresh.fileStamp(dim, 0, 0) != before) throw new IllegalStateException("An unchanged colour dropped the images");
        fresh.palette.replace(stone, "minecraft/block/stone", Palette.OPAQUE, 0xFF707070);
        if (fresh.fileStamp(dim, 0, 0) == before) throw new IllegalStateException("A changed colour keeps the old images");
        if (new MapStore(folder.resolve("kept"), 8).fileStamp(dim, 0, 0) != fresh.fileStamp(dim, 0, 0)) {
            throw new IllegalStateException("The colour revision is not kept");
        }
        // Ungeschriebene Änderungen im Speicher: kein abgelegtes Bild darf gelten.
        Region held = fresh.region(dim, 0, 0, false);
        held.set(2, new short[] {0, 0, stone}, new short[] {0, 0, 65}, new int[] {0, 0, 0xFFFFFF});
        if (fresh.fileStamp(dim, 0, 0) != 0 || fresh.fileStamp(both, 0, 0) != 0) throw new IllegalStateException("Unsaved changes are ignored");
        if (!fresh.viewRegion(both, 0, 0).isKnown(2)) throw new IllegalStateException("A recorded column does not show");
    }

    /** Die Zahlen der Messanzeige sind, was ihre Namen sagen: je Minute heißt über die letzte Minute gezählt. */
    static void measures() {
        for (int i = 0; i < 120; i++) io.github.josuam.milosmap.Messung.scanChunk(1_000_000L);
        for (int i = 0; i < 30; i++) io.github.josuam.milosmap.Messung.upload();
        io.github.josuam.milosmap.Messung.sync(500, 10);
        io.github.josuam.milosmap.Messung.sync(300, 10);
        var report = io.github.josuam.milosmap.Messung.bericht();
        expect("chunks " + report.get("scan_chunks_min").getAsInt(), "chunks 120");
        expect("uploads " + report.get("uploads_min").getAsInt(), "uploads 30");
        expect("columns " + report.get("sync_spalten_min").getAsInt(), "columns 800");
    }

    /**
     * Writing a tile takes a tenth of a second. The game thread asks the store every frame what is in memory and must not
     * wait for that.
     */
    static void savingDoesNotBlock(Path folder) throws Exception {
        MapStore store = new MapStore(folder.resolve("busy"), 8);
        Region region = new Region(0, 0);
        Random random = new Random(1);
        for (int i = 0; i < Region.CELLS; i++) {
            region.set(i, new short[] {0, 0, (short) (1 + random.nextInt(40))}, new short[] {0, 0, (short) (60 + random.nextInt(12))},
                    new int[] {0, 0, random.nextInt(8)});
        }
        long[] writing = new long[1];
        Throwable[] failed = new Throwable[1];
        Thread writer = new Thread(() -> {
            long from = System.nanoTime();
            try {
                for (int i = 0; i < 5; i++) {
                    region.set(0, new short[] {0, 0, 1}, new short[] {0, 0, (short) (100 + i)}, new int[3]); // Unverändertes schreibt keep nicht
                    store.keep("minecraft_overworld", region);
                }
            } catch (Exception e) {
                failed[0] = e;
            }
            writing[0] = (System.nanoTime() - from) / 5;
        });
        writer.start();
        long worst = 0;
        while (writer.isAlive()) {
            long from = System.nanoTime();
            store.cachedVersion("minecraft_overworld", 0, 0);
            worst = Math.max(worst, System.nanoTime() - from);
            Thread.sleep(1);
        }
        writer.join();
        if (failed[0] != null) throw new IllegalStateException("Saving failed", failed[0]);
        System.out.println("writing a tile " + writing[0] / 1_000_000 + " ms, longest wait of the game thread " + worst / 1_000_000 + " ms");
        if (worst > writing[0] / 2) throw new IllegalStateException("The game thread waits while a tile is written: " + worst / 1_000_000 + " ms");
        Region loaded = new MapStore(folder.resolve("busy"), 8).region("minecraft_overworld", 0, 0, false);
        if (loaded == null || !Arrays.equals(loaded.paletteId[2], region.paletteId[2])) throw new IllegalStateException("The kept tile was not saved");
    }

    /** Zähler je Fläche, Sichern und kaputte Dateien des Kachelspeichers. */
    static void storeKeepsTrack() throws Exception {
        Path folder = Files.createTempDirectory("milosmap-store");
        String dim = "minecraft_overworld";
        short[] stone = {0, 0, 4}, heights = new short[3];
        MapStore store = new MapStore(folder, 4);
        Region region = store.region(dim, 0, 0, true);
        long near = store.changes(dim, 0, 0, 31, 31), far = store.changes(dim, 64, 64, 95, 95), across = store.changes(dim, -40, 0, 10, 10), all = Region.changes();
        region.set(Region.index(5, 5), stone, heights, new int[3]);
        if (store.changes(dim, 0, 0, 31, 31) == near || store.changes(dim, -40, 0, 10, 10) == across || Region.changes() == all) throw new IllegalStateException("A change is not counted");
        if (store.changes(dim, 64, 64, 95, 95) != far) throw new IllegalStateException("A change counts for the whole tile");
        if (store.changes(dim + MapStore.SHARED, 0, 0, 511, 511) != store.changes(dim, 0, 0, 511, 511)) throw new IllegalStateException("The shared layer counts differently");
        // Verdrängen und wieder lesen ist keine Änderung; danach zählt sie weiter.
        near = store.changes(dim, 0, 0, 31, 31);
        for (int rx = 1; rx < 6; rx++) store.region(dim, rx, 0, true).set(0, stone, heights, new int[3]);
        expect("held " + (store.cachedVersion(dim, 0, 0) >= 0), "held false");
        Region again = store.region(dim, 0, 0, false);
        if (again == region || !again.isKnown(Region.index(5, 5))) throw new IllegalStateException("The dropped tile was not saved");
        if (store.changes(dim, 0, 0, 31, 31) != near) throw new IllegalStateException("Reading again counts as a change");
        again.set(Region.index(6, 5), stone, heights, new int[3]);
        if (store.changes(dim, 0, 0, 31, 31) == near) throw new IllegalStateException("The counter was lost with the tile");
        // Geändert, bis die Datei wirklich da ist; ein gescheitertes Schreiben ändert daran nichts.
        expect("dirty " + again.dirty(), "dirty true");
        Path blocked = Files.write(folder.resolve("file"), new byte[] {1});
        try {
            again.write(blocked.resolve("r.0.0.hrm"));
            throw new IllegalStateException("Writing below a file worked");
        } catch (java.io.IOException expected) {
            expect("dirty " + again.dirty(), "dirty true");
        }
        store.saveAll();
        expect("dirty " + again.dirty(), "dirty false");
        // Kaputte Dateien bleiben alle liegen, eine zweite überschreibt die erste nicht.
        for (int n = 0; n < 2; n++) {
            Files.write(folder.resolve(dim).resolve("r.9.9.hrm"), new byte[] {1, 2, 3});
            if (new MapStore(folder, 4).region(dim, 9, 9, false) != null) throw new IllegalStateException("A damaged tile was read");
        }
        byte[] whole = Files.readAllBytes(folder.resolve(dim).resolve("r.0.0.hrm"));
        Files.write(folder.resolve(dim).resolve("r.0.0.hrm"), Arrays.copyOf(whole, whole.length / 2));
        if (new MapStore(folder, 4).region(dim, 0, 0, false) != null) throw new IllegalStateException("A cut off tile was read");
        for (String name : new String[] {"r.9.9.hrm.broken", "r.9.9.hrm.broken2", "r.0.0.hrm.broken"}) {
            if (!Files.isRegularFile(folder.resolve(dim).resolve(name))) throw new IllegalStateException("Not set aside: " + name);
        }
        // Nur gerade nicht lesbar (hier: ein Ordner an der Stelle der Datei): nie beiseitelegen, nie leer neu beginnen.
        Path odd = Files.createDirectories(folder.resolve(dim).resolve("r.8.8.hrm"));
        try {
            store.region(dim, 8, 8, true);
            throw new IllegalStateException("An unreadable tile was started over");
        } catch (java.io.UncheckedIOException expected) {
            if (!Files.isDirectory(odd)) throw new IllegalStateException("An unreadable tile was moved");
        }
    }

    /** The files of the shared map: a base tile, a built-in tile on top, a change, and both laid over the own map. */
    static void sharedMap(Path folder) throws Exception {
        int n = 3 * SharedFormat.CELLS;
        java.nio.ByteBuffer base = little(8 * n);
        base.putChar(2 * (2 * SharedFormat.CELLS + 5), (char) 7);                       // ground block 7 in column 5
        base.putShort(2 * n + 2 * (2 * SharedFormat.CELLS + 5), (short) 64);
        SharedFormat.Tile tile = SharedFormat.base(packed(base.array()));
        expect((int) tile.id()[2 * SharedFormat.CELLS + 5] + " " + tile.height()[2 * SharedFormat.CELLS + 5], "7 64");

        // Two columns built in: one over what the base map still shows, one over something that has changed since.
        byte[] head = "{\"tex\":[[50000,1,\"#112233\",\"mod:block\"]],\"k\":2}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.ByteBuffer kachel = little(8 + head.length + 2 * 30);
        kachel.putInt(4, head.length);
        kachel.put(8, head);
        int q = 8 + head.length;
        kachel.putChar(q, (char) 5);
        kachel.putChar(q + 2, (char) 6);
        kachel.putInt(q + 4, SharedFormat.groundNumber(tile, 5));
        kachel.putInt(q + 8, 12345);
        kachel.putChar(q + 12 + 2 * 4, (char) 50000);
        kachel.putChar(q + 12 + 2 * 5, (char) 50000);
        byte[] member = packed(kachel.array());
        java.nio.ByteBuffer file = little(4 + member.length);
        file.putInt(0, member.length);
        file.put(4, member);
        SharedFormat.Tile out = tile.copy();
        java.util.List<SharedFormat.Named> named = SharedFormat.built(tile, out, file.array());
        expect(named.get(0).number() + " " + named.get(0).name(), "50000 mod:block");
        expect((int) out.id()[2 * SharedFormat.CELLS + 5] + " " + (int) out.id()[2 * SharedFormat.CELLS + 6], "50000 0");

        byte[] partHead = "{\"tex\":[],\"n\":{\"overworld\":1}}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.ByteBuffer part = little(8 + partHead.length + 8 + 24);
        part.putInt(4, partHead.length);
        part.put(8, partHead);
        int o = 8 + partHead.length;
        part.putInt(o, -3);
        part.putInt(o + 4, 700);
        part.putChar(o + 8 + 2 * 2, (char) 20001);
        SharedFormat.Changes change = SharedFormat.part(packed(part.array()), 0, packed(part.array()).length).changes().get(0);
        expect(change.dimension() + " " + change.x()[0] + " " + change.z()[0] + " " + (int) change.id()[2], "overworld -3 700 20001");

        // The number in front of a part, on the public line and on the members' one (behind the layer).
        expect(SharedFormat.number(new byte[] {1, 2, 0, 0, 9}, 0) + " " + SharedFormat.number(new byte[] {2, 1, 2, 0, 0, 9}, 1), "513 513");

        // The shared map lies on top of the own one, column by column.
        MapStore store = new MapStore(folder.resolve("shared"), 8);
        String layer = "minecraft_overworld";
        store.region(layer, 0, 0, true).set(1, new short[] {0, 0, 4}, new short[3], new int[3]);
        store.region(layer, 0, 0, true).set(2, new short[] {0, 0, 4}, new short[3], new int[3]);
        store.region(MapStore.sharedLayer(layer), 0, 0, true).set(2, new short[] {0, 0, 9}, new short[3], new int[3]);
        Region both = store.readRegion(layer + MapStore.SHARED, 0, 0);
        expect(both.paletteId[2][1] + " " + both.paletteId[2][2], "4 9");
        expect(String.valueOf(store.cachedVersion(layer + MapStore.SHARED, 0, 0)), String.valueOf(both.version));
        expect(Names.label("minecraft_the_nether_roof" + MapStore.SHARED), "nether-roof");

        // The tile just asked for stays in memory, even when all others are unsaved: it is about to be written into.
        MapStore full = new MapStore(folder.resolve("full"), 4);
        for (int rx = 0; rx < 5; rx++) {
            full.region(layer, rx, 0, true).set(0, new short[] {0, 0, 4}, new short[3], new int[3]);
            expect(String.valueOf(full.cachedVersion(layer, rx, 0) >= 0), "true");
        }
        // The tiles of a layer are its own only, not those of other layers that happen to be in memory.
        expect("tiles " + full.regions(layer).size() + " " + full.regions("minecraft_the_end").size(), "tiles 5 0");
    }

    static java.nio.ByteBuffer little(int size) {
        return java.nio.ByteBuffer.allocate(size).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    }

    static byte[] packed(byte[] raw) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream out = new java.util.zip.GZIPOutputStream(bytes)) {
            out.write(raw);
        }
        return bytes.toByteArray();
    }

    static void expect(String actual, String expected) {
        if (!actual.equals(expected)) throw new IllegalStateException("Expected " + expected + " but got " + actual);
    }
}
