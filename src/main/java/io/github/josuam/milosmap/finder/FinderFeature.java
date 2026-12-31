package io.github.josuam.milosmap.finder;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.commands.Cmd;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.trail.BlockWatcher;
import io.github.josuam.milosmap.trail.TrailFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * Der Finder: merkt sich auf diesem PC, was der Spieler selbst hinstellt, mit Name und Inhalt, und zeigt es wieder („wo steht
 * mein …“). Er schaut nur zu; nichts davon verlässt den Rechner, außer man schickt einen Fund selbst per Postfach.
 */
public final class FinderFeature implements Feature, BlockWatcher {
    private static final String RECORD = "finder", FILE = "finder.jsonl", T = "milosmap_finder.";
    private static final int SAVE_TICKS = 600, MARKS = 200, GOLD = 0xFFFFC020;
    private static final long POINTED_MS = 60_000;

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "milosmap-finder");
        thread.setDaemon(true);
        return thread;
    });

    private static FindStore store;
    /** Die Datei dieser Welt, sobald sie bekannt ist. */
    private static Path file;
    /** Was passiert, während noch gelesen wird. */
    private static final List<Consumer<FindStore>> waiting = new ArrayList<>();
    /** Das Suchwort, dessen Treffer auf der Karte liegen ({@code null}: keine). */
    static String marking;
    /** Der angeklickte Fund. */
    static FindStore.Find chosen;
    private static long pointedAt;

    private Future<FindStore> loading;
    private int ticks;

    @Override
    public void init() {
        TrailFeature.watch(this);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            save();
            WRITER.shutdown();
            try {
                WRITER.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static boolean recording() {
        return "on".equals(Settings.option(RECORD, "on"));
    }

    private static void save() {
        if (store == null || file == null || WRITER.isShutdown()) return;
        Runnable work = store.save(file);
        if (work == null) return;
        WRITER.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                Features.failed(WRITER, e);
            }
        });
    }

    @Override
    public void tick(Minecraft mc) {
        ticks++;
        MapStore map = MilosMapClient.store(mc.level);
        Path wanted = map == null ? null : map.root().resolve(FILE);
        if (file != null && !file.equals(wanted)) {
            save();
            store = null;
            file = null;
            loading = null;
            chosen = null;
            waiting.clear();
        }
        if (file == null && wanted != null) {
            file = wanted;
            loading = WRITER.submit(() -> load(wanted));
        }
        if (loading != null && loading.isDone()) {
            try {
                store = loading.get();
                waiting.forEach(change -> change.accept(store));
                waiting.clear();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                // Unlesbar: lieber nichts anfassen als überschreiben.
                Features.failed(this, new IllegalStateException(e));
            }
            loading = null;
        }
        if (ticks % SAVE_TICKS == 0) save();
    }

    /** Beim ersten Start wird die vorhandene Spur übernommen (sie bleibt unverändert). */
    private static FindStore load(Path file) {
        if (Files.exists(file)) return FindStore.read(file);
        FindStore fresh = new FindStore();
        TrailFeature.replay(file.resolveSibling("trail.jsonl"), (placed, e) -> {
            if (placed) fresh.put(new FindStore.Find(e.dimension(), e.x(), e.y(), e.z(), e.block(), "", null, e.time()));
            else fresh.remove(e.dimension(), e.x(), e.y(), e.z());
        });
        fresh.changed();
        return fresh;
    }

    private static void change(Consumer<FindStore> change) {
        if (store != null) change.accept(store);
        else if (waiting.size() < 1000) waiting.add(change);
    }

    // ----- Zuschauen --------------------------------------------------------------------------------------------------------

    @Override
    public boolean wants() {
        return Settings.enabled && recording() && file != null;
    }

    private static String dimension(Level level) {
        return MapStore.folderName(level.dimension().identifier().toString());
    }

    private static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    @Override
    public void placed(Level level, BlockPos pos, BlockState state, ItemStack held) {
        if (!wants()) return;
        Component custom = held.getCustomName();
        ItemContainerContents inside = held.get(DataComponents.CONTAINER);
        Map<String, Integer> items = null;
        if (inside != null) {
            Map<String, Integer> found = new HashMap<>();
            inside.nonEmptyItemCopyStream().forEach(stack -> add(found, stack, 0));
            items = found;
        }
        FindStore.Find find = new FindStore.Find(dimension(level), pos.getX(), pos.getY(), pos.getZ(), id(state),
                custom == null ? "" : Text.plain(custom.getString(), 64), items, System.currentTimeMillis());
        change(s -> s.put(find));
    }

    @Override
    public void broken(Level level, BlockPos pos, BlockState state) {
        if (!wants()) return;
        List<BlockPos> gone = new ArrayList<>(List.of(pos));
        // Türen, Betten und hohe Pflanzen sind zwei Blöcke; gemerkt ist nur einer davon.
        if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof DoublePlantBlock) {
            gone.add(pos.above());
            gone.add(pos.below());
        } else if (state.getBlock() instanceof BedBlock) {
            for (Direction side : Direction.Plane.HORIZONTAL) gone.add(pos.relative(side));
        }
        String dimension = dimension(level), block = id(state);
        change(s -> {
            for (BlockPos at : gone) {
                FindStore.Find find = s.at(dimension, at.getX(), at.getY(), at.getZ());
                if (find != null && (at.equals(pos) || find.block().equals(block))) s.remove(dimension, at.getX(), at.getY(), at.getZ());
            }
        });
    }

    @Override
    public void box(Level level, BlockPos pos, List<ItemStack> contents) {
        if (!wants()) return;
        Map<String, Integer> items = new HashMap<>();
        contents.forEach(stack -> add(items, stack, 0));
        String dimension = dimension(level);
        BlockState state = level.getBlockState(pos);
        // Eine Doppelkiste zeigt beide Hälften in einem Fenster: der Inhalt steht dann nur einmal da.
        BlockPos other = state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                ? ChestBlock.getConnectedBlockPos(pos, state) : null;
        change(s -> {
            boolean here = s.contents(dimension, pos.getX(), pos.getY(), pos.getZ(), items);
            if (other != null) s.contents(dimension, other.getX(), other.getY(), other.getZ(), here ? Map.of() : items);
        });
    }

    /** Zählt den Gegenstand und, was er selbst enthält (Shulker in der Kiste). */
    private static void add(Map<String, Integer> items, ItemStack stack, int depth) {
        if (stack.isEmpty()) return;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        items.merge(id.startsWith("minecraft:") ? id.substring(10) : id, stack.getCount(), Integer::sum);
        ItemContainerContents inside = stack.get(DataComponents.CONTAINER);
        if (inside != null && depth < 2) inside.nonEmptyItemCopyStream().forEach(next -> add(items, next, depth + 1));
    }

    // ----- Suchen -----------------------------------------------------------------------------------------------------------

    private static final Cached<List<FindStore.Find>> PANEL = new Cached<>(), SEARCH = new Cached<>();

    static List<FindStore.Find> results(String query) {
        return results(PANEL, query);
    }

    private static List<FindStore.Find> results(Cached<List<FindStore.Find>> cache, String query) {
        var player = Minecraft.getInstance().player;
        if (store == null || player == null) return List.of();
        BlockPos at = player.blockPosition();
        String dimension = dimension(player.level());
        // Erst nach ein paar Schritten neu sortieren.
        return cache.get(() -> store.search(query, FinderFeature::blockName, FinderFeature::itemName, dimension, at.getX(), at.getY(),
                at.getZ()), store, store.revision(), query, dimension, at.getX() >> 3, at.getY() >> 3, at.getZ() >> 3,
                Minecraft.getInstance().options.languageCode);
    }

    private static String blockName(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.BLOCK.containsKey(key) ? BuiltInRegistries.BLOCK.getValue(key).getName().getString() : id;
    }

    private static String itemName(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key)
                ? Component.translatable(BuiltInRegistries.ITEM.getValue(key).getDescriptionId()).getString() : id;
    }

    /** „Shulkerkiste „Erze““ oder nur der Blockname. */
    static String title(FindStore.Find find) {
        String block = blockName(find.block());
        return find.name() == null || find.name().isEmpty() ? block : block + " „" + Text.plain(find.name(), 64) + "“";
    }

    /** „64 Diamant, 3 Gold“; was zur Suche passt, steht vorn. */
    static String content(FindStore.Find find, String query) {
        String word = query.strip().toLowerCase(Locale.ROOT).split("\\s+")[0];
        return find.content().entrySet().stream()
                .map(e -> Map.entry(itemName(e.getKey()), e.getValue()))
                .sorted((a, b) -> {
                    boolean first = !word.isEmpty() && a.getKey().toLowerCase(Locale.ROOT).contains(word);
                    boolean second = !word.isEmpty() && b.getKey().toLowerCase(Locale.ROOT).contains(word);
                    return first != second ? (first ? -1 : 1) : b.getValue() - a.getValue();
                })
                .limit(6).map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
    }

    /** Ein Treffer für die Suche unten links; {@code layer} ist die Ebene der Karte (Dimension). */
    public record Hit(String title, String layer, int x, int y, int z) {}

    /** Die nächsten Treffer für die Suche unten links. */
    public static List<Hit> hits(String query, int most) {
        if (query.strip().length() < 2) return List.of();
        return results(SEARCH, query.strip()).stream().limit(most).map(f -> new Hit(title(f) + "  " + f.x() + " " + f.y() + " " + f.z(),
                f.dimension(), f.x(), f.y(), f.z())).toList();
    }

    /** Die Suche ist zu diesem Treffer gesprungen: eine Weile markieren. */
    public static void point(Hit hit) {
        chosen = new FindStore.Find(hit.layer(), hit.x(), hit.y(), hit.z(), "", "", null, 0);
        pointedAt = System.currentTimeMillis();
    }

    // ----- Die Karte --------------------------------------------------------------------------------------------------------

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        if (chosen != null && marking == null && System.currentTimeMillis() - pointedAt > POINTED_MS) chosen = null;
        String layer = Names.dimensionOf(view.layer());
        if (marking != null) {
            int drawn = 0;
            for (FindStore.Find f : results(marking)) {
                if (!f.dimension().equals(layer)) continue;
                mark(g, view, f, 3);
                if (++drawn >= MARKS) break;
            }
        }
        if (chosen != null && chosen.dimension().equals(layer)) mark(g, view, chosen, 6);
    }

    private static void mark(GuiGraphicsExtractor g, MapView view, FindStore.Find f, int size) {
        double[] at = view.place(f.x() + 0.5, f.y(), f.z() + 0.5);
        int x = (int) Math.round(at[0]), y = (int) Math.round(at[1]);
        if (x < -size || y < -size || x > view.width() + size || y > view.height() + size) return;
        g.outline(x - size - 1, y - size - 1, 2 * size + 2, 2 * size + 2, 0xFF000000);
        g.outline(x - size, y - size, 2 * size, 2 * size, GOLD);
        g.fill(x - 1, y - 1, x + 1, y + 1, GOLD);
    }

    @Override
    public void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        if (marking == null || view instanceof MapScreen screen && screen.covered(mouseX, mouseY)) return;
        String layer = Names.dimensionOf(view.layer());
        int seen = 0;
        for (FindStore.Find f : results(marking)) {
            if (!f.dimension().equals(layer)) continue;
            double[] at = view.place(f.x() + 0.5, f.y(), f.z() + 0.5);
            if (Math.abs(at[0] - mouseX) <= 4 && Math.abs(at[1] - mouseY) <= 4) {
                GuiStyle.tooltip(g, view.font(), title(f), mouseX + 8, mouseY + 8, view.width(), view.height());
                return;
            }
            if (++seen >= MARKS) return;
        }
    }

    // ----- Befehle und Einstellungen ----------------------------------------------------------------------------------------

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(Cmd.quiet("find").executes(ctx -> open(""))
                .then(ClientCommands.argument("word", StringArgumentType.greedyString())
                        .executes(ctx -> open(StringArgumentType.getString(ctx, "word")))));
    }

    private static int open(String word) {
        FinderPanel.ask(word);
        MilosMapClient.requestMap("finder");
        return 1;
    }

    @Override
    public String settingsSection() { return "game"; }

    @Override
    public void settings(SidePanel panel) {
        panel.toggle("finder_record", T + "record", FinderFeature::recording,
                () -> Settings.setOption(RECORD, recording() ? "off" : "on"), SidePanel.text(T + "record.tip"));
        panel.confirmed("finder_clear", "delete", T + "clear", () -> change(FindStore::clear), SidePanel.text(T + "clear.tip"));
    }

    /** Für den Spieltest: der gemerkte Eintrag an dieser Stelle, oder {@code null}. */
    public static FindStore.Find at(Level level, BlockPos pos) {
        return store == null ? null : store.at(dimension(level), pos.getX(), pos.getY(), pos.getZ());
    }
}
