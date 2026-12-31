package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.capture.PaletteBuilder;
import io.github.josuam.milosmap.core.Hidden;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Palette;
import io.github.josuam.milosmap.core.PngWriter;
import io.github.josuam.milosmap.core.Textures;
import io.github.josuam.milosmap.share.PillarCells;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Die Karte zeigt jeden Block so, wie dein Ressourcenpaket ihn zeigt, auch das eines Servers. Wechselt die Auswahl, werden die Bilder aller
 * bekannten Blöcke neu aus dem Spiel geholt und in {@code textures/pack/} abgelegt; sie gehen vor. Die abgelegten Originale (auch die der
 * Gemeinschaftskarte) bleiben, wie sie sind, und nichts davon verlässt den Rechner.
 */
public final class PackLooks {
    /** Je Tick so viel Zeit: Der Wechsel fällt nicht auf. */
    private static final long BUDGET = 3_000_000;
    private static final String NOTE = "textures.pack";

    private static MapStore store;
    private static String applied = "", pending;
    private static final ArrayDeque<Runnable> work = new ArrayDeque<>();
    private static int ticks;

    private PackLooks() {}

    /** Die Welt ist verlassen: nichts von ihrer Karte festhalten. */
    public static void forget() {
        store = null;
        work.clear();
        pending = null;
        TurnLooks.forget();
    }

    /** Spielthread, jeden Tick. */
    public static void tick(Minecraft mc, MapStore now) {
        if (now != store) {
            store = now;
            work.clear();
            pending = null;
            applied = read(now.root().resolve(NOTE));
            salt(applied);
            ticks = 0;
            hosts(mc, now);
        }
        if (!work.isEmpty()) {
            long start = System.nanoTime();
            while (!work.isEmpty() && System.nanoTime() - start < BUDGET) work.poll().run();
            if (work.isEmpty()) finish();
            return;
        }
        TurnLooks.tick(mc, now);
        // Während die Ressourcen laden, gibt es die neuen Bilder noch nicht.
        if (ticks++ % 40 != 0 || mc.gui.overlay() != null) return;
        String current = String.join("\n", mc.getResourceManager().listPacks().map(pack -> pack.packId()).toList());
        if (!current.equals(applied)) begin(mc, current);
    }

    /** Womit versteckte Erze und Fässer gezeichnet werden ({@link Hidden}): auch da, wenn es so einen Block hier noch nie gab. */
    private static void hosts(Minecraft mc, MapStore map) {
        for (String name : new String[] {"stone", "deepslate", "netherrack", "oak_planks"}) {
            if (!Files.isRegularFile(map.textureFile("minecraft/block/" + name))) copy(mc, map, "minecraft", "block/" + name, "");
        }
    }

    private static void begin(Minecraft mc, String current) {
        pending = current;
        MapStore map = store;
        PaletteBuilder palette = new PaletteBuilder(map);
        Path textures = map.root().resolve("textures"), pack = textures.resolve("pack");
        try {
            delete(pack);
            if (Files.isDirectory(textures)) {
                try (Stream<Path> files = Files.walk(textures)) {
                    // Bilder, die nach der Textur des Spiels heißen (auch die der Teile wie Zaunpfosten).
                    for (Path file : (Iterable<Path>) files::iterator) {
                        String name = textures.relativize(file).toString().replace('\\', '/');
                        int slash = name.indexOf('/');
                        if (!name.endsWith(".png") || slash < 0) continue;
                        String space = name.substring(0, slash);
                        if (space.equals("web") || space.equals("generated") || space.equals("side") || space.equals("saeulen")) continue;
                        work.add(() -> copy(mc, map, space, name.substring(slash + 1, name.length() - 4), "pack/"));
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            MilosMapClient.LOG.warn("Could not refresh the pictures", e);
        }
        for (int id = 1; id < map.palette.size(); id++) {
            Palette.Entry entry = map.palette.get(id);
            if (entry != null && !entry.texture().startsWith("saeulen/") && !entry.texture().startsWith("web/c")) work.add(() -> redraw(mc, map, palette, entry));
        }
        if (work.isEmpty()) finish();
    }

    private static void copy(Minecraft mc, MapStore map, String space, String path, String under) {
        var resource = mc.getResourceManager().getResource(Identifier.fromNamespaceAndPath(space, "textures/" + path + ".png"));
        if (resource.isEmpty()) return;
        Path target = map.textureFile(under + space + "/" + path);
        try (InputStream in = resource.get().open()) {
            Files.createDirectories(target.getParent());
            Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            // dann bleibt das alte Bild
        }
    }

    private static void redraw(Minecraft mc, MapStore map, PaletteBuilder palette, Palette.Entry entry) {
        try {
            String texture = entry.texture();
            boolean web = texture.startsWith("web/"), generated = texture.startsWith("generated/");
            BlockState state = state(mc, map, entry);
            if (state == null || state.isAir()) return;
            PaletteBuilder.PackLook look = palette.packLook(mc, state);
            // Was aus der Gemeinschaftskarte kommt, bleibt ohne eigenes Paket, wie es ist (dort stimmen auch die Zustände).
            if (look == null || web && !look.foreign()) return;
            if ((web || generated) && look.top() != null) write(map.textureFile("pack/" + texture), look.top());
            if (look.side() != null && entry.isOpaque() && !entry.isLeaves()) write(map.textureFile("pack/" + Textures.SIDE + texture), look.side());
        } catch (IOException | RuntimeException e) {
            MilosMapClient.LOG.warn("Could not redraw {}", entry.blockName(), e);
        }
    }

    /** Der Zustand, von dem das Bild stammt: gemerkt, am Namen der Gemeinschaftskarte erkannt, sonst der übliche. */
    static BlockState state(Minecraft mc, MapStore map, Palette.Entry entry) {
        String name = entry.blockName();
        int variant = name.indexOf('#');
        Block block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(variant < 0 ? name : name.substring(0, variant))).orElse(null);
        if (block == null) return null;
        var states = block.getStateDefinition().getPossibleStates();
        Path note = map.textureFile(entry.texture()).resolveSibling(map.textureFile(entry.texture()).getFileName() + ".state");
        String known = entry.texture().startsWith("generated/") ? read(note) : "";
        if (!known.isEmpty()) for (BlockState state : states) if (state.toString().equals(known)) return state;
        if (variant >= 0 && states.size() <= 64) for (BlockState state : states) if (PillarCells.name(mc, state).equals(name)) return state;
        return block.defaultBlockState();
    }

    private static void write(Path file, int[] argb) throws IOException {
        int size = (int) Math.round(Math.sqrt(argb.length));
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file); PngWriter png = new PngWriter(out, size, size)) {
            for (int y = 0; y < size; y++) png.writeRow(argb, y * size);
        }
    }

    private static void finish() {
        applied = pending;
        pending = null;
        try {
            Files.writeString(store.root().resolve(NOTE), applied, StandardCharsets.UTF_8);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not note the resource packs", e);
        }
        salt(applied);
        TurnLooks.forget();
        MapTextures.discardAll();
    }

    private static void salt(String packs) { Hidden.pack(packs.hashCode()); }

    private static String read(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private static void delete(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return;
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
        }
    }
}
