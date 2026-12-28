package io.github.josuam.milosmap.optik;

import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Overview;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.core.Textures;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.Callable;

/**
 * Wie lange das Zeichnen der aufgezeichneten Welt dauert, je Art von Kartenbild, und eine Prüfsumme aller Bildpunkte: Gleiche
 * Summen vor und nach einem Umbau heißen gleiche Optik. Ohne Spiel, etwa 20 Sekunden: {@code ./gradlew zeichentempo}.
 */
public final class Tempo {
    private static final String LAYER = "minecraft_overworld";
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();

    private record Place(int x, int z) {}

    public static void main(String[] args) throws Exception {
        Path world = Path.of(args[0]);
        MapStore store = new MapStore(world, 64);
        Textures textures = new Textures(store);
        Place[] places = Files.readAllLines(world.resolve("orte.txt")).stream().map(l -> l.split(" "))
                .map(p -> new Place(Integer.parseInt(p[1]), Integer.parseInt(p[2]))).toArray(Place[]::new);
        ImageRenderer.Piece piece = new ImageRenderer.Piece(store, textures);
        for (int px : new int[] {2, 4, 8, 16, 32, 64}) {
            int blocks = px >= 64 ? 16 : px >= 8 ? 32 : px >= 4 ? 64 : 128;
            time("Stück " + px + " px/Block, " + blocks + " Blöcke", places.length * 4, () -> {
                int sum = 1;
                for (Place p : places) {
                    for (int i = 0; i < 4; i++) {
                        int x = Math.floorDiv(p.x, blocks) * blocks + (i % 2 - 1) * blocks, z = Math.floorDiv(p.z, blocks) * blocks + (i / 2 - 1) * blocks;
                        sum = sum * 31 + Arrays.hashCode(piece.draw(LAYER, x, z, blocks, px, 40, 100, true, () -> false));
                    }
                }
                return sum;
            });
        }
        for (int px : new int[] {8, 16, 32}) {
            int blocks = 32;
            time("Räumlich " + px + " px/Block", places.length, () -> {
                int sum = 1;
                for (Place p : places) {
                    var image = piece.raised(LAYER, Math.floorDiv(p.x, blocks) * blocks, Math.floorDiv(p.z, blocks) * blocks, blocks, px, 40, 100, true, () -> false);
                    var mesh = image.mesh();
                    sum = sum * 31 + Arrays.hashCode(Arrays.copyOf(image.argb(), image.width() * image.height()));
                    sum = sum * 31 + Arrays.hashCode(Arrays.copyOf(mesh.quads(), mesh.units()[mesh.unitCount() * 4] * io.github.josuam.milosmap.core.Relief3d.Mesh.NUMBERS));
                }
                return sum;
            });
        }
        for (int lod : new int[] {1, 2, 4, 8, 16}) {
            time("Kachel 1:" + lod, 4, () -> {
                int sum = 1;
                for (int i = 0; i < 4; i++) {
                    int rx = i % 2, rz = i / 2;
                    Region region = store.viewRegion(LAYER, rx, rz);
                    sum = sum * 31 + Arrays.hashCode(Overview.colors(region, textures, lod, new Overview.Shading(40, 100, (dx, dz) -> store.heights(LAYER, rx + dx, rz + dz))));
                }
                return sum;
            });
        }
        Path file = world.resolve(LAYER).resolve("r.0.0.hrm"), copy = Files.createTempFile("kachel", ".hrm");
        time("Kachel lesen", 1, () -> Arrays.hashCode(read(file).height[2]));
        Region region = read(file);
        time("Kachel schreiben", 1, () -> { region.write(copy); return Arrays.hashCode(Files.readAllBytes(copy)); });
        Files.deleteIfExists(copy);
    }

    private static Region read(Path file) throws IOException { return Region.read(file, 0, 0); }

    /** Aufwärmen, dann das Schnellste aus mehreren Runden: am wenigsten gestört von anderem auf dem Rechner. */
    private static void time(String name, int count, Callable<Integer> work) throws Exception {
        long end = System.nanoTime() + 1_200_000_000L, best = Long.MAX_VALUE, bytes = 0;
        int sum = 0;
        for (int round = 0; round < 5 || System.nanoTime() < end; round++) {
            long allocated = THREADS.getCurrentThreadAllocatedBytes(), start = THREADS.getCurrentThreadCpuTime();
            sum = work.call();
            best = Math.min(best, THREADS.getCurrentThreadCpuTime() - start);
            bytes = THREADS.getCurrentThreadAllocatedBytes() - allocated;
        }
        System.out.printf("[Zeichnen] %-32s %8.2f ms, %8.1f MB, Summe %08x%n", name, best / 1e6 / count, bytes / 1048576.0 / count, sum);
    }
}
