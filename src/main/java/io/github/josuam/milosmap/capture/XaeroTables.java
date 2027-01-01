package io.github.josuam.milosmap.capture;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.SafeFile;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Palette;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.core.XaeroSteps;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Writes the two tables {@link XaeroImport} needs to work without the game: picture and colour of every block. Done once per
 * world, a little in every tick, and only once you ask for an import: joining a world never starts it.
 */
public final class XaeroTables {
    private static final long BUDGET = 2_000_000L; // Je Spieltick höchstens etwa 2 ms für die Vorbereitung.
    /** Raise only when the content of the tables changes; they take minutes to build. */
    private static final String FORMAT = "2";

    private static Path root;
    /** The map the tables are built for. The folder alone is not enough: a map opened again later is a new object with its own palette. */
    private static MapStore owner;
    private static Iterator<BlockState> states;
    /** What to do as soon as the tables are written. */
    private static Runnable then;
    /** Der Lauf, für den sie entstehen, und wie viele Blöcke schon drin sind. */
    private static XaeroSteps steps;
    private static int handled;
    private static PaletteBuilder palette;
    private static final List<String> blocks = new ArrayList<>();
    private static final List<String> tints = new ArrayList<>();
    private static final Set<String> tinted = new HashSet<>();

    private XaeroTables() {}

    /** Ob die Tabellen für einen Import gerade entstehen. */
    public static boolean preparing() { return states != null; }

    /** Die noch unfertigen Tabellen werden beim nächsten Start neu aufgebaut. */
    static void cancel() {
        states = null;
        then = null;
        steps = null;
        blocks.clear();
        tints.clear();
        tinted.clear();
        palette = null;
    }

    /** Ob es Tabellen gibt, gleich aus welcher Fassung: Für das Nachholen reichen sie. */
    static boolean exists(MapStore store) { return Files.isRegularFile(store.root().resolve(XaeroImport.BLOCKS)); }

    static boolean ready(MapStore store) { return Files.isRegularFile(store.root().resolve(XaeroImport.BLOCKS)) && (version(store.root()).equals(FORMAT) || version(store.root()).equals("0.8.0")); }

    private static String version(Path folder) {
        try {
            return Files.readString(folder.resolve("xaero-tables.txt"), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    public static void tick(Minecraft mc, ClientLevel level, MapStore store) {
        if (store != owner) {
            owner = store;
            root = store.root();
            states = null;
            then = null;
        }
        if (states == null) return;
        long end = System.nanoTime() + BUDGET;
        while (states.hasNext() && System.nanoTime() < end) {
            add(mc, level, store, states.next());
            handled++;
        }
        if (steps != null) {
            steps.progress(handled, Block.BLOCK_STATE_REGISTRY.size());
            XaeroStatus.show(steps);
        }
        if (!states.hasNext()) {
            states = null;
            write();
            Runnable next = then;
            then = null;
            if (next != null && ready(store)) next.run();
        }
    }

    /** Builds the tables of this map over the next minutes and calls {@code whenReady} afterwards. Leaving the world ends it. */
    static void prepare(MapStore store, XaeroSteps run, Runnable whenReady) {
        then = whenReady;
        if (store == owner && states != null) return;
        owner = store;
        root = store.root();
        blocks.clear();
        tints.clear();
        tinted.clear();
        palette = new PaletteBuilder(store);
        states = Block.BLOCK_STATE_REGISTRY.iterator();
        steps = run;
        handled = 0;
        if (run != null) XaeroStatus.begin(run, XaeroSteps.Step.TABLES);
    }

    /** All at once (for the test in the game). */
    public static void writeNow(Minecraft mc, ClientLevel level, MapStore store) {
        owner = store;
        then = null;
        root = store.root();
        blocks.clear();
        tints.clear();
        tinted.clear();
        palette = new PaletteBuilder(store);
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) add(mc, level, store, state);
        states = null;
        steps = null;
        write();
    }

    private static void add(Minecraft mc, ClientLevel level, MapStore store, BlockState state) {
        PaletteBuilder.Info info = palette.info(mc, state);
        if (info == null) return;
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        String tint = "-";
        if (info.tint() != null) {
            tint = block;
            if (tinted.add(block)) colors(mc, level, state, info, block);
        }
        Palette.Entry entry = store.palette.get(info.paletteId());
        blocks.add(name(block, state) + "\t" + info.paletteId() + "\t" + (info.opaque() ? 1 : 0) + "\t" + (entry != null && entry.isWater() ? 1 : 0) + "\t" + tint);
    }

    /** The colour of this block in every biome of the server. */
    private static void colors(Minecraft mc, ClientLevel level, BlockState state, PaletteBuilder.Info info, String block) {
        BlockPos pos = mc.player == null ? BlockPos.ZERO : mc.player.blockPosition();
        level.registryAccess().lookupOrThrow(Registries.BIOME).listElements().forEach(biome -> {
            try {
                int color = info.tint().colorInWorld(state, in(level, biome.value()), pos) & 0xFFFFFF;
                tints.add(block + "\t" + biome.key().identifier() + "\t" + color);
            } catch (RuntimeException e) {
                // This biome stays without a colour: the plains colour is used.
            }
        });
    }

    private static BlockAndTintGetter in(ClientLevel level, Biome biome) {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getName().equals("getBlockTint")) {
                BlockPos pos = (BlockPos) args[0];
                return ((ColorResolver) args[1]).getColor(biome, pos.getX(), pos.getZ());
            }
            try {
                return method.invoke(level, args);
            } catch (InvocationTargetException e) {
                throw e.getCause(); // the real error, not the wrapper
            }
        };
        return (BlockAndTintGetter) Proxy.newProxyInstance(BlockAndTintGetter.class.getClassLoader(), new Class<?>[] {BlockAndTintGetter.class}, handler);
    }

    /** {@code name[property=value,…]} with sorted properties, as {@link XaeroImport} reads it. */
    private static String name(String block, BlockState state) {
        TreeMap<String, String> properties = new TreeMap<>();
        for (Property<?> property : state.getProperties()) properties.put(property.getName(), value(state, property));
        if (properties.isEmpty()) return block;
        StringBuilder b = new StringBuilder(block).append('[');
        properties.forEach((k, v) -> b.append(k).append('=').append(v).append(','));
        b.setCharAt(b.length() - 1, ']');
        return b.toString();
    }

    private static <T extends Comparable<T>> String value(BlockState state, Property<T> property) { return property.getName(state.getValue(property)); }

    private static void write() {
        try {
            replace(XaeroImport.BLOCKS, blocks);
            replace(XaeroImport.TINTS, tints);
            Files.writeString(root.resolve("xaero-tables.txt"), FORMAT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not write the tables for the Xaero import", e);
        }
        blocks.clear();
        tints.clear();
        tinted.clear();
    }

    private static void replace(String file, List<String> lines) throws IOException {
        Path temp = root.resolve(file + ".tmp");
        Files.write(temp, lines, StandardCharsets.UTF_8);
        SafeFile.replace(temp, root.resolve(file));
    }
}
