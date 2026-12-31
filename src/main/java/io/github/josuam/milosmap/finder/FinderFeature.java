package io.github.josuam.milosmap.finder;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.commands.Cmd;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.search.MapSearch;
import io.github.josuam.milosmap.trail.BlockWatcher;
import io.github.josuam.milosmap.trail.TrailFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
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
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Der Finder: merkt sich, was der Spieler selbst hinstellt, mit Name und Inhalt, und zeigt es wieder („wo steht mein …“). Er
 * schaut nur zu. An den Kartenserver geht nur, was {@link FinderShare} erlaubt, an den Minecraft-Server nie etwas.
 */
public final class FinderFeature implements Feature, BlockWatcher {
    private static final String RECORD = "finder", FILE = "finder.jsonl", T = "milosmap_finder.";
    private static final int SAVE_TICKS = 600, SCAN_TICKS = 40;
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
    /** Der angeklickte Fund: {@code null}, wenn keiner. */
    static FindStore.Find chosen;
    private static long pointedAt;

    private Future<FindStore> loading;
    private int ticks;
    /** Stellen, an denen beim letzten Nachsehen nicht mehr das Gemerkte stand. */
    private final Set<String> suspects = new HashSet<>();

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

    static void save() {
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

    static FindStore store() {
        return store;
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
            suspects.clear();
            FinderShare.reset();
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
        MapSearch.finderMode = mc.gui.screen() instanceof MapScreen && FinderWindow.open()
                && !ServerRules.blocked(ServerRules.Block.MAP);
        if (store != null && mc.level != null && mc.player != null) {
            if (ticks % SCAN_TICKS == 0) {
                look(mc.level);
                FinderShare.scan(mc.player, dimension(mc.level));
            }
            FinderShare.apply(mc, store);
            FinderShare.send(mc);
        }
        if (ticks % SAVE_TICKS == 0) save();
    }

    /** Sieht in geladenen Chunks nach, ob die gemerkten Behälter noch stehen. */
    private void look(Level level) {
        String dimension = dimension(level);
        for (FindStore.Find f : store.standing(dimension)) {
            if (level.getChunkSource().getChunk(f.x() >> 4, f.z() >> 4, ChunkStatus.FULL, false) == null) continue;
            BlockPos pos = new BlockPos(f.x(), f.y(), f.z());
            String now = id(level.getBlockState(pos)), where = dimension + " " + pos.asLong();
            if (now.equals(f.block())) {
                suspects.remove(where);
            } else if (Containers.family(now).equals(Containers.family(f.block()))) {
                store.put(f.as(now, f.name(), f.half()));
                suspects.remove(where);
            } else if (!suspects.add(where)) {
                // Erst beim zweiten Mal: Eine einzelne Korrektur des Servers soll nichts wegwerfen.
                suspects.remove(where);
                store.remove(dimension, f.x(), f.y(), f.z(), System.currentTimeMillis(), null);
                single(dimension, pos, f.block());
                FinderShare.box(dimension, pos, f.block(), f.name(), null, true, false);
            }
        }
    }

    /** Beim ersten Start wird die vorhandene Spur übernommen (sie bleibt unverändert). */
    private static FindStore load(Path file) {
        if (Files.exists(file)) return FindStore.read(file);
        FindStore fresh = new FindStore();
        TrailFeature.replay(file.resolveSibling("trail.jsonl"), (placed, e) -> {
            if (placed) fresh.put(new FindStore.Find(e.dimension(), e.x(), e.y(), e.z(), e.block(), "", null, e.time()));
            else fresh.remove(e.dimension(), e.x(), e.y(), e.z(), e.time(), null);
        });
        fresh.changed();
        return fresh;
    }

    static void change(Consumer<FindStore> change) {
        if (store != null) change.accept(store);
        else if (waiting.size() < 1000) waiting.add(change);
    }

    // ----- Zuschauen --------------------------------------------------------------------------------------------------------

    @Override
    public boolean wants() {
        return Settings.enabled && file != null && (recording() || FinderShare.allowed());
    }

    static String dimension(Level level) {
        return MapStore.folderName(level.dimension().identifier().toString());
    }

    private static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    private static BlockPos partner(BlockState state, BlockPos pos) {
        return state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                ? ChestBlock.getConnectedBlockPos(pos, state) : null;
    }

    @Override
    public void placed(Level level, BlockPos pos, BlockState state, ItemStack held) {
        if (!wants()) return;
        String name = FinderStacks.name(held);
        ItemContainerContents inside = held.get(DataComponents.CONTAINER);
        List<ItemStack> contents = inside == null ? List.of() : inside.nonEmptyItemCopyStream().toList();
        Map<String, Integer> items = inside == null ? null : FinderStacks.count(contents);
        List<FindStore.Stack> slots = inside == null ? null : FinderStacks.slots(contents);
        String dimension = dimension(level), block = id(state);
        BlockPos other = partner(state, pos);
        FindStore.Find find = new FindStore.Find(dimension, pos.getX(), pos.getY(), pos.getZ(), block, name, items,
                System.currentTimeMillis(), slots, 0, null, false, false, null);
        if (recording()) {
            change(s -> {
                FindStore.Find first = other == null ? null : s.at(dimension, other.getX(), other.getY(), other.getZ());
                s.place(first == null ? find : find.as(block, name, true));
                // Die zweite Hälfte einer Doppelkiste darf ihr den Namen geben.
                if (first != null && !name.isEmpty() && first.name().isEmpty()) s.put(first.as(first.block(), name, false));
            });
        }
        if (Containers.is(block)) FinderShare.box(dimension, pos, block, name, slots, false, true);
        if (!name.isEmpty()) FinderShare.put(FinderStacks.id(held), name, dimension, pos, true);
        FinderStacks.shareNamed(contents, dimension, pos, true);
    }

    @Override
    public void broken(Level level, BlockPos pos, BlockState state) {
        if (!wants()) return;
        String dimension = dimension(level), block = id(state);
        FindStore.Find known = at(level, pos);
        // Auch fremde Behälter werden gemeldet; ohne Eintrag verwirft der Kartenserver das.
        if (Containers.is(block)) {
            FinderShare.box(dimension, pos, block, known == null ? "" : known.name(), null, true, false);
        }
        if (!recording()) return;
        List<BlockPos> gone = new ArrayList<>(List.of(pos));
        // Türen, Betten und hohe Pflanzen sind zwei Blöcke; gemerkt ist nur einer davon.
        if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof DoublePlantBlock) {
            gone.add(pos.above());
            gone.add(pos.below());
        } else if (state.getBlock() instanceof BedBlock) {
            for (Direction side : Direction.Plane.HORIZONTAL) gone.add(pos.relative(side));
        }
        long now = System.currentTimeMillis();
        change(s -> {
            for (BlockPos at : gone) {
                FindStore.Find find = s.at(dimension, at.getX(), at.getY(), at.getZ());
                if (find != null && (at.equals(pos) || find.block().equals(block))) {
                    s.remove(dimension, at.getX(), at.getY(), at.getZ(), now, null);
                }
            }
        });
        single(dimension, pos, block);
    }

    /** Aus einer Doppelkiste wird eine einzelne: Die übrige Hälfte steht wieder in der Liste. */
    private static void single(String dimension, BlockPos pos, String block) {
        if (!block.endsWith("chest")) return;
        change(s -> {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos at = pos.relative(side);
                FindStore.Find next = s.at(dimension, at.getX(), at.getY(), at.getZ());
                // Was in der übrigen Hälfte liegt, weiß man erst nach dem nächsten Reinschauen.
                if (next != null && next.half() && next.block().equals(block)) {
                    s.put(next.filled(null, null, null).as(block, next.name(), false));
                }
            }
        });
    }

    @Override
    public void box(Level level, BlockPos pos, List<ItemStack> contents) {
        if (!wants()) return;
        Map<String, Integer> items = FinderStacks.count(contents);
        List<FindStore.Stack> slots = FinderStacks.slots(contents);
        String dimension = dimension(level);
        BlockState state = level.getBlockState(pos);
        // Eine Doppelkiste zeigt beide Hälften in einem Fenster: der Inhalt steht dann nur einmal da.
        BlockPos other = partner(state, pos);
        FindStore.Find here = at(level, pos);
        BlockPos main = other != null && (here == null || here.half()) && at(level, other) != null ? other : pos;
        BlockPos second = main == pos ? other : pos;
        if (recording()) {
            change(s -> {
                s.contents(dimension, main.getX(), main.getY(), main.getZ(), items, slots);
                if (second == null || s.at(dimension, main.getX(), main.getY(), main.getZ()) == null) return;
                FindStore.Find extra = s.at(dimension, second.getX(), second.getY(), second.getZ());
                if (extra != null) s.put(extra.filled(Map.of(), List.of(), null).as(extra.block(), extra.name(), true));
            });
        }
        FindStore.Find known = at(level, main);
        if (Containers.is(id(state))) {
            FinderShare.box(dimension, main, id(state), known == null ? "" : known.name(), slots, false, false);
        }
        FinderStacks.shareNamed(contents, dimension, main, known != null);
    }

    // ----- Suchen -----------------------------------------------------------------------------------------------------------

    private static final Cached<List<FindStore.Find>> LIST = new Cached<>(), SEARCH = new Cached<>();

    /** Die Behälter für das Fenster. */
    static List<FindStore.Find> boxes(String query, boolean history) {
        var player = Minecraft.getInstance().player;
        if (store == null || player == null) return List.of();
        BlockPos at = player.blockPosition();
        String dimension = dimension(player.level());
        // Erst nach ein paar Schritten neu sortieren.
        return LIST.get(() -> store.boxes(query, history, FinderFeature::blockName, FinderFeature::itemName, dimension, at.getX(),
                at.getY(), at.getZ()), store, store.revision(), query, history, dimension, at.getX() >> 3, at.getY() >> 3,
                at.getZ() >> 3, Minecraft.getInstance().options.languageCode);
    }

    private static List<FindStore.Find> results(String query) {
        var player = Minecraft.getInstance().player;
        if (store == null || player == null) return List.of();
        BlockPos at = player.blockPosition();
        String dimension = dimension(player.level());
        return SEARCH.get(() -> store.search(query, FinderFeature::blockName, FinderFeature::itemName, dimension, at.getX(),
                at.getY(), at.getZ()), store, store.revision(), query, dimension, at.getX() >> 3, at.getY() >> 3, at.getZ() >> 3,
                Minecraft.getInstance().options.languageCode);
    }

    static String blockName(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.BLOCK.containsKey(key) ? BuiltInRegistries.BLOCK.getValue(key).getName().getString() : id;
    }

    static String itemName(String id) {
        Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key)
                ? Component.translatable(BuiltInRegistries.ITEM.getValue(key).getDescriptionId()).getString() : id;
    }

    /** Der eigene Name, sonst der Blockname (bei Shulkern mit der Farbe). */
    static String name(FindStore.Find find) {
        return find.name() == null || find.name().isEmpty() ? blockName(find.block()) : Text.plain(find.name(), 64);
    }

    /** „Shulkerkiste „Erze““ oder nur der Blockname. */
    static String title(FindStore.Find find) {
        String block = blockName(find.block());
        return find.name() == null || find.name().isEmpty() ? block : block + " „" + Text.plain(find.name(), 64) + "“";
    }

    /** Ein Treffer für die Suche unten links; {@code layer} ist die Ebene der Karte (Dimension). */
    public record Hit(String title, String layer, int x, int y, int z) {}

    /** Die nächsten Treffer für die Suche unten links. */
    public static List<Hit> hits(String query, int most) {
        if (query.strip().length() < 2) return List.of();
        return results(query.strip()).stream().limit(most).map(f -> new Hit(title(f) + "  " + f.x() + " " + f.y() + " " + f.z(),
                f.dimension(), f.x(), f.y(), f.z())).toList();
    }

    /** Die Suche ist zu diesem Treffer gesprungen: eine Weile markieren. */
    public static void point(Hit hit) {
        choose(new FindStore.Find(hit.layer(), hit.x(), hit.y(), hit.z(), "", "", null, 0));
    }

    static void choose(FindStore.Find find) {
        chosen = find;
        pointedAt = System.currentTimeMillis();
    }

    // ----- Karte, Fenster und Welt --------------------------------------------------------------------------------------------

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        if (chosen != null && !FinderWindow.open() && System.currentTimeMillis() - pointedAt > POINTED_MS) chosen = null;
        FinderMarks.map(g, view);
    }

    @Override
    public void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        if (view instanceof MapScreen screen) FinderWindow.draw(g, screen, mouseX, mouseY);
    }

    @Override
    public boolean overButton(MapView view, double x, double y) {
        return view instanceof MapScreen screen && FinderWindow.over(screen, x, y);
    }

    @Override
    public boolean mousePressed(MapView view, MouseButtonEvent event) {
        return view instanceof MapScreen screen && FinderWindow.press(screen, event);
    }

    @Override
    public void hud(GuiGraphicsExtractor g) {
        FinderMarks.world(g);
    }

    /** Öffnet oder schließt das Fenster (auch für den Spieltest). */
    public static void show(boolean open) {
        Settings.setOption(FinderWindow.OPEN, open ? "on" : "off");
    }

    // ----- Befehle und Einstellungen ----------------------------------------------------------------------------------------

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(Cmd.quiet("find").executes(ctx -> open(""))
                .then(ClientCommands.argument("word", StringArgumentType.greedyString())
                        .executes(ctx -> open(StringArgumentType.getString(ctx, "word")))));
    }

    private static int open(String word) {
        show(true);
        FinderWindow.focusNext();
        MapSearch.ask(word);
        MilosMapClient.requestMap("finder");
        return 1;
    }

    @Override
    public String settingsSection() { return "game"; }

    @Override
    public void settings(SidePanel panel) {
        panel.toggle("finder_record", T + "record", FinderFeature::recording,
                () -> Settings.setOption(RECORD, recording() ? "off" : "on"), SidePanel.text(T + "record.tip"));
        panel.toggle("finder_share", T + "share", FinderShare::wanted,
                () -> FinderShare.choose(!FinderShare.wanted()), SidePanel.text(T + "share.tip"));
        panel.confirmed("finder_clear", "delete", T + "clear", () -> change(FindStore::clear), SidePanel.text(T + "clear.tip"));
    }

    /** Für den Spieltest: der gemerkte Eintrag an dieser Stelle, oder {@code null}. */
    public static FindStore.Find at(Level level, BlockPos pos) {
        return store == null ? null : store.at(dimension(level), pos.getX(), pos.getY(), pos.getZ());
    }
}
