package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Der Nether unter der Decke als flache Ebene (Höhenbereich): je Säule der höchste Boden, den Xaeros Höhlenansichten dort kennen.
 * Nur Chunks, die die Ebene noch nicht hat.
 */
public final class XaeroBelow {
    private static final String DONE = "xaero-below-nether.txt";

    private XaeroBelow() {}

    /** Ob die Ebene unter der Netherdecke nach einem früheren Import noch nicht ganz gefüllt wurde. */
    public static boolean missing(MapStore store) {
        return XaeroImport.imported(store) && !XaeroDimension.complete(store, DONE);
    }

    /** {@code layer}: die Ebene mit den Höhen {@code from} bis {@code to}. Zurück: wie viele Chunks neu sind. Nicht auf dem Spielthread. */
    public static int run(MapStore store, ChunkTimes times, Path profiles, String layer, int from, int to, XaeroImport.Listener listener)
            throws IOException {
        XaeroDimension nether = XaeroDimension.NETHER;
        String worldKey = store.root().getFileName().toString();
        Map<String, List<Path>> regions = XaeroImport.caveFiles(store, nether, worldKey, profiles, "");
        if (regions.isEmpty()) {
            XaeroDimension.markComplete(store, DONE);
            return 0;
        }
        XaeroPick pick = XaeroImport.pick(store, nether, worldKey, profiles, "", listener);
        XaeroImport.Tables tables = new XaeroImport.Tables(store, new HashSet<>());
        Path doneFile = store.root().resolve(DONE);
        Set<String> done = new HashSet<>(Files.isRegularFile(doneFile) ? Files.readAllLines(doneFile, StandardCharsets.UTF_8) : List.of());
        Set<Long> claimed = new HashSet<>();
        int number = 0;
        for (var region : regions.entrySet()) {
            if (listener.cancelled()) break;
            listener.report(number++, regions.size(), claimed.size() + " chunks");
            String mark = layer + "\t" + region.getKey() + "\t" + XaeroImport.newest(region.getValue());
            if (done.contains(mark)) continue;
            String[] at = region.getKey().split("_");
            int rx = Integer.parseInt(at[0]), rz = Integer.parseInt(at[1]);
            XaeroImport.Column[] floors = floors(region.getValue(), rx, rz, pick, from, to);
            XaeroImport.fill(store, times, tables, layer, nether.ground, rx, rz, XaeroImport.newest(region.getValue()), sink -> {
                for (int i = 0; i < floors.length; i++) {
                    if (floors[i] != null) sink.column(rx * Region.SIZE + i % Region.SIZE, rz * Region.SIZE + i / Region.SIZE, floors[i]);
                }
            }, (cx, cz) -> true, claimed);
            times.save();
            Files.writeString(doneFile, mark + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        if (!listener.cancelled()) XaeroDimension.markComplete(store, DONE);
        return claimed.size();
    }

    /** Je Säule der höchste Boden im Bereich; die Hauptkarte zuerst, andere nur in Chunks, die sie nicht hat. */
    static XaeroImport.Column[] floors(List<Path> files, int rx, int rz, XaeroPick pick, int from, int to) {
        XaeroImport.Column[] floors = new XaeroImport.Column[Region.SIZE * Region.SIZE];
        Set<Long> fromMain = new HashSet<>();
        List<Path> ordered = new ArrayList<>(files);
        ordered.sort(Comparator.comparingInt(f -> XaeroPick.mapOf(f).equals(pick.main()) ? 0 : 1));
        for (Path file : ordered) {
            boolean main = XaeroPick.mapOf(file).equals(pick.main());
            Set<Long> here = new HashSet<>();
            try {
                XaeroImport.read(file, rx, rz, (x, z, c) -> {
                    if (c.block() == null || c.block().equals("minecraft:air") || c.height() < from || c.height() > to
                            || !pick.takesCave(file, x >> 4, z >> 4)) return;
                    long chunk = ImageRenderer.chunkKey(x >> 4, z >> 4);
                    if (!main && fromMain.contains(chunk)) return;
                    here.add(chunk);
                    int i = Math.floorMod(z, Region.SIZE) * Region.SIZE + Math.floorMod(x, Region.SIZE);
                    if (floors[i] == null || floors[i].height() < c.height()) {
                        floors[i] = new XaeroImport.Column(c.block(), c.height(), Math.min(c.top(), to), c.overlays(), c.biome());
                    }
                });
            } catch (IOException | RuntimeException e) {
                System.err.println("Skipped " + file + ": " + e);
                continue;
            }
            if (main) fromMain.addAll(here);
        }
        return floors;
    }
}
