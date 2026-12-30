package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapimage.HeightFollow;
import io.github.josuam.milosmap.mapimage.MapTiles;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.share.core.Caves;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static io.github.josuam.milosmap.mapscreen.GuiStyle.inside;
import static io.github.josuam.milosmap.mapscreen.GuiStyle.text;

/** Oben links: die Dimension zum Aufklappen und darunter der Höhenregler. */
final class LayerBar {
    static final int TOP = 6, LEFT = 6, BUTTON = 20;
    /** Die drei Dimensionen einer Welt gehören zusammen; alles andere (Lobbys, eigene Welten) steht mit Abstand dahinter. */
    private static final List<String> MAIN_DIMENSIONS = List.of("minecraft_overworld", "minecraft_the_nether", "minecraft_the_end");
    private static final int DIM_GAP = 2, DIM_APART = 8, HEIGHT_TOP = TOP + BUTTON + 2, HEIGHT_W = 46, TRACK_TOP = HEIGHT_TOP + BUTTON + 2,
            TRACK = 120;
    private static final int HEAD_X = LEFT + BUTTON + 2, HEAD = 10;

    private static volatile int topSeen = 128;
    private static volatile boolean topBusy;

    private record Chip(String dimension, int x, int width) {}

    private final MapScreen screen;
    private final MapViewport view;
    private final MapTiles tiles;
    private final MapOverlays overlays;
    private final Map<String, ItemStack> dimensionBlocks = new HashMap<>();
    private boolean layerOpen, heightOpen, draggingHeight;
    /** Während des Ziehens: die Höhe, die beim Loslassen gilt; {@code null}: die Oberfläche. */
    private Integer dragY;
    private long topAt;

    LayerBar(MapScreen screen, MapViewport view, MapTiles tiles, MapOverlays overlays) {
        this.screen = screen;
        this.view = view;
        this.tiles = tiles;
        this.overlays = overlays;
    }

    // ----- Welche Ebenen es gibt -----------------------------------------------------------------------------------------

    /** The layer on which a dimension of the server is shown. Without a recorded Nether the roof still exists as a view for the shared map. */
    static String layerFor(String dimension, List<String> layers) {
        String wanted = switch (dimension) {
            case "nether" -> "minecraft_the_nether";
            case "end" -> "minecraft_the_end";
            default -> "minecraft_overworld";
        };
        String viewed = MilosMapClient.viewedLayer();
        if (Names.dimensionOf(viewed).equals(wanted)) return viewed;
        String fallback = null;
        for (String layer : layers) {
            if (!Names.dimensionOf(layer).equals(wanted)) continue;
            if (fallback == null) fallback = layer;
            if (wanted.equals("minecraft_the_nether") && Names.isRoof(layer)) return layer;
            if (!wanted.equals("minecraft_the_nether") && Names.belowY(layer) == null) return layer;
        }
        if (fallback != null) return fallback;
        return switch (wanted) {
            case "minecraft_the_nether" -> "minecraft_the_nether_roof";
            case "minecraft_the_end" -> "minecraft_the_end";
            default -> "minecraft_overworld";
        };
    }

    /** Layers of your own map, plus the dimensions for which the server has live areas even if you have not been there yet. */
    private List<String> dropdownLayers() {
        List<String> own = MilosMapClient.layers(tiles.recordedLayers());
        List<String> layers = new ArrayList<>(own);
        Worlds.World world = overlays.liveWorld();
        if (world != null) {
            for (Worlds.Area area : world.areas()) {
                String layer = layerFor(area.dimension(), own);
                if (!layers.contains(layer)) layers.add(layer);
            }
        }
        return layers;
    }

    private List<String> dimensions() {
        List<String> found = new ArrayList<>(MAIN_DIMENSIONS);
        for (String layer : dropdownLayers()) {
            String dimension = Names.dimensionOf(layer);
            if (!found.contains(dimension)) found.add(dimension);
        }
        return found;
    }

    private static String dimensionName(String dimension) {
        return switch (dimension) {
            case "minecraft_overworld" -> "Overworld";
            case "minecraft_the_nether" -> "Nether";
            case "minecraft_the_end" -> "End";
            default -> Names.label(dimension);
        };
    }

    /** Die Ansicht einer Dimension ohne Höhe: im Nether die Decke, sonst die Oberfläche. */
    private String surfaceOf(String dimension) {
        boolean nether = dimension.equals("minecraft_the_nether");
        for (String layer : dropdownLayers()) {
            if (!Names.dimensionOf(layer).equals(dimension) || Names.isCave(layer) || Names.isCut(layer)) continue;
            if (nether ? Names.isRoof(layer) : Names.belowY(layer) == null) return layer;
        }
        return nether ? dimension + "_roof" : dimension;
    }

    private static String viewedDimension() { return Names.dimensionOf(MilosMapClient.viewedLayer()); }

    // ----- Die Dimension -------------------------------------------------------------------------------------------------

    /** Das Symbol einer Dimension: der echte Block aus dem geladenen Texture-Pack, andere Welten das eigene Zeichen. */
    private void drawDimensionIcon(GuiGraphicsExtractor g, String dimension, int x, int y) {
        ItemStack stack = dimensionBlocks.computeIfAbsent(dimension, d -> switch (d) {
            case "minecraft_overworld" -> new ItemStack(Items.GRASS_BLOCK);
            case "minecraft_the_nether" -> new ItemStack(Items.NETHERITE_BLOCK);
            case "minecraft_the_end" -> new ItemStack(Items.END_STONE);
            default -> ItemStack.EMPTY;
        });
        if (stack.isEmpty()) Icons.draw(g, dimensionIcon(dimension), x, y);
        else g.item(stack, x - 2, y - 2);
    }

    private static String dimensionIcon(String dimension) {
        return switch (dimension) {
            case "minecraft_the_nether" -> "dim_nether";
            case "minecraft_the_end" -> "dim_end";
            default -> "dim_overworld";
        };
    }

    /** Die aufgeklappten Namen rechts neben dem Symbol. */
    private List<Chip> chips() {
        List<Chip> chips = new ArrayList<>();
        int x = LEFT + BUTTON + DIM_GAP;
        for (String dimension : dimensions()) {
            if (!MAIN_DIMENSIONS.contains(dimension) && (chips.isEmpty() || MAIN_DIMENSIONS.contains(chips.get(chips.size() - 1).dimension()))) x += DIM_APART;
            int w = screen.font().width(dimensionName(dimension)) + 24;
            chips.add(new Chip(dimension, x, w));
            x += w + DIM_GAP;
        }
        return chips;
    }

    private static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean active) {
        g.fill(x, y, x + w, y + h, active ? 0xF4101010 : 0x90101010);
        g.outline(x, y, w, h, active ? 0xFFA0A0A0 : 0x80808080);
    }

    void draw(GuiGraphicsExtractor g, int mx, int my) {
        String viewed = viewedDimension();
        box(g, LEFT, TOP, BUTTON, BUTTON, layerOpen || inside(mx, my, LEFT, TOP, BUTTON, BUTTON));
        drawDimensionIcon(g, viewed, LEFT + 4, TOP + 4);
        if (layerOpen) {
            for (Chip chip : chips()) {
                boolean chosen = chip.dimension().equals(viewed);
                box(g, chip.x(), TOP, chip.width(), BUTTON, chosen || inside(mx, my, chip.x(), TOP, chip.width(), BUTTON));
                drawDimensionIcon(g, chip.dimension(), chip.x() + 4, TOP + 4);
                g.text(screen.font(), dimensionName(chip.dimension()), chip.x() + 19, TOP + 6, chosen ? GuiStyle.ACCENT : GuiStyle.WHITE);
            }
        } else if (inside(mx, my, LEFT, TOP, BUTTON, BUTTON)) {
            GuiStyle.tooltip(g, screen.font(), dimensionName(viewed), mx + 8, my + 8, screen.width, screen.height);
        }
        drawHeight(g, mx, my);
    }

    /** Das Dimensions-Symbol und die aufgeklappten Namen. Returns whether the click belongs to it. */
    private boolean clickDimension(double x, double y) {
        if (MilosMapClient.store() == null || screen.wideWindow()) return false;
        if (inside(x, y, LEFT, TOP, BUTTON, BUTTON)) {
            GuiStyle.clickSound();
            layerOpen = !layerOpen;
            heightOpen = false;
            return true;
        }
        if (!layerOpen) return false;
        for (Chip chip : chips()) {
            if (!inside(x, y, chip.x(), TOP, chip.width(), BUTTON)) continue;
            GuiStyle.clickSound();
            if (!chip.dimension().equals(viewedDimension())) screen.showLayer(surfaceOf(chip.dimension()));
            break;
        }
        // Like the menus of the game: one click elsewhere only closes the open row.
        layerOpen = false;
        return true;
    }

    // ----- Die Höhe ------------------------------------------------------------------------------------------------------

    /** Die Höhen, die gewählt werden können (von, bis), oder {@code null}: in dieser Ansicht gibt es keine. */
    private int[] heightRange() {
        String dimension = viewedDimension();
        if (MilosMapClient.store() == null || ServerRules.caveBlocked(dimension.equals("minecraft_the_nether"))) return null;
        // Die Karte aufschneiden: jede Höhe, ohne dass du dort sein musst.
        if (dimension.equals("minecraft_overworld") && MilosMapClient.cutAllowed()) return new int[] {Caves.LOWEST, topInView()};
        // Sonst wird die Schicht aus dem gelesen, was gerade um dich geladen ist.
        var level = Minecraft.getInstance().level;
        if (level == null || !dimension.equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        if (level.dimensionType().hasCeiling()) return new int[] {5, 127};
        return new int[] {level.getMinY() + 5, level.getMinY() + level.getHeight() - 1};
    }

    /** Die höchste Stelle im Blick: Darüber gibt es nichts abzuschneiden. Gemessen nebenbei, solange der Regler offen ist und niemand zieht. */
    private int topInView() {
        long now = System.currentTimeMillis();
        MapStore store = MilosMapClient.store();
        if (!heightOpen || draggingHeight || topBusy || now - topAt < 1000 || store == null) return Math.max(topSeen, MapStore.cutY());
        topAt = now;
        topBusy = true;
        String layer = SharedMap.shown("minecraft_overworld");
        int x0 = (int) Math.floor(view.left()), x1 = (int) Math.floor(view.right());
        int z0 = (int) Math.floor(view.top()), z1 = (int) Math.floor(view.bottom());
        CompletableFuture.runAsync(() -> measureTop(store, layer, x0, x1, z0, z1));
        return Math.max(topSeen, MapStore.cutY());
    }

    /** Läuft im Hintergrund: die höchste Oberfläche in diesem Ausschnitt, höchstens zwei Kachelbreiten um seine Mitte. */
    private static void measureTop(MapStore store, String layer, int x0, int x1, int z0, int z1) {
        try {
            int high = Integer.MIN_VALUE, step = Math.max(1, Math.max(x1 - x0, z1 - z0) / 200);
            for (int rz = Math.floorDiv(z0, Region.SIZE); rz <= Math.floorDiv(z1, Region.SIZE); rz++) {
                for (int rx = Math.floorDiv(x0, Region.SIZE); rx <= Math.floorDiv(x1, Region.SIZE); rx++) {
                    if (Math.abs(rx * Region.SIZE + 256 - (x0 + x1) / 2) > 1024 || Math.abs(rz * Region.SIZE + 256 - (z0 + z1) / 2) > 1024) continue;
                    Region region = store.viewRegion(layer, rx, rz);
                    if (region == null) continue;
                    for (int z = Math.max(z0, rz * Region.SIZE); z <= Math.min(z1, rz * Region.SIZE + Region.SIZE - 1); z += step) {
                        for (int x = Math.max(x0, rx * Region.SIZE); x <= Math.min(x1, rx * Region.SIZE + Region.SIZE - 1); x += step) {
                            high = Math.max(high, region.surfaceHeight(Region.index(x, z), store.palette));
                        }
                    }
                }
            }
            if (high > Caves.LOWEST) topSeen = high;
        } finally {
            topBusy = false;
        }
    }

    /** Die gewählte Höhe; {@code null}: die Oberfläche (im Nether die Decke). */
    private static Integer shownY() {
        String viewed = MilosMapClient.viewedLayer();
        if (Names.isCut(viewed)) return MapStore.cutY();
        if (Names.isCave(viewed)) return SharedMap.caveY();
        return Names.belowY(viewed);
    }

    private static String heightLabel(Integer y) {
        return y == null ? text("milos_map.screen.surface") : "Y " + y;
    }

    /** Breite des Höhenfeldes: an der Oberfläche nur das Symbol, sonst daneben die Höhe. */
    private int heightWidth(Integer y) {
        return y == null ? BUTTON : Math.max(HEIGHT_W, screen.font().width(heightLabel(y)) + 24);
    }

    private void drawHeight(GuiGraphicsExtractor g, int mx, int my) {
        int[] range = heightRange();
        if (range == null) {
            heightOpen = false;
            return;
        }
        follow();
        Integer y = draggingHeight ? dragY : shownY();
        boolean over = inside(mx, my, LEFT, HEIGHT_TOP, heightWidth(y), BUTTON);
        box(g, LEFT, HEIGHT_TOP, heightWidth(y), BUTTON, heightOpen || over);
        if (following()) head(g, LEFT + 5, HEIGHT_TOP + 5);
        else Icons.draw(g, "height", LEFT + 4, HEIGHT_TOP + 4);
        if (y != null) g.text(screen.font(), heightLabel(y), LEFT + 19, HEIGHT_TOP + 6, GuiStyle.WHITE);
        if (!heightOpen) {
            if (over) GuiStyle.tooltip(g, screen.font(), heightLabel(y), mx + 8, my + 8, screen.width, screen.height);
            return;
        }
        // Schmaler als das Feld darüber: nur ein dünner Streifen mit feinem Rand.
        g.fill(LEFT + 4, TRACK_TOP, LEFT + BUTTON - 4, TRACK_TOP + TRACK, 0x90101010);
        g.outline(LEFT + 4, TRACK_TOP, BUTTON - 8, TRACK, 0x60505050);
        int mid = LEFT + BUTTON / 2;
        g.fill(mid - 1, TRACK_TOP + 8, mid + 1, TRACK_TOP + TRACK - 6, 0xFF505050);
        // Ganz oben die Oberfläche, darunter die Höhen von oben nach unten.
        int knob = y == null ? TRACK_TOP + 8 : knobAt(y, range);
        g.fill(mid - 2, TRACK_TOP + 6, mid + 2, TRACK_TOP + 10, 0xFFA0A0A0);
        // Wo du stehst: ein Strich im Regler und daneben dein Kopf. Ein Klick darauf rastet den Regler dort ein.
        Integer mine = myHeight();
        int line = mine == null ? 0 : knobAt(mine, range);
        if (mine != null) g.fill(LEFT + 1, line, HEAD_X, line + 1, GuiStyle.ACCENT);
        g.fill(mid - 6, knob - 2, mid + 6, knob + 2, GuiStyle.WHITE);
        boolean onHead = false;
        if (mine != null) {
            onHead = inside(mx, my, HEAD_X, line - HEAD / 2, HEAD, HEAD);
            if (following() || onHead) g.fill(HEAD_X - 1, line - HEAD / 2 - 1, HEAD_X + HEAD + 1, line + HEAD / 2 + 1, following() ? GuiStyle.ACCENT : GuiStyle.WHITE);
            head(g, HEAD_X, line - HEAD / 2);
        }
        String note = onHead ? text(following() ? "milos_map.screen.follow_on" : "milos_map.screen.follow") : heightLabel(y);
        GuiStyle.tooltip(g, screen.font(), note, HEAD_X + HEAD + 4, onHead ? line - 6 : knob - 6, screen.width, screen.height);
    }

    private static void head(GuiGraphicsExtractor g, int x, int y) {
        MapBridge.head(g, Minecraft.getInstance().getUser().getName(), x, y, HEAD);
    }

    private static int knobAt(int y, int[] range) {
        int clamped = Math.max(range[0], Math.min(range[1], y));
        return TRACK_TOP + 20 + (range[1] - clamped) * (TRACK - 26) / Math.max(1, range[1] - range[0]);
    }

    /** Die Höhe, auf der du gerade stehst, in der gezeigten Dimension; {@code null}: Du bist woanders. */
    private static Integer myHeight() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !viewedDimension().equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        Integer cut = null;
        if (cutting() && HeightFollow.inOverworld(mc)) {
            cut = MapLayers.roomCut(mc);
            if (cut == null) cut = mc.player.getBlockY() + SharedMap.ABOVE_FEET;
        }
        return cut != null ? cut : mc.player.getBlockY() + SharedMap.ABOVE_FEET;
    }

    private static boolean following() { return Settings.followHeight() && cutting() && myHeight() != null; }

    private static boolean cutting() { return viewedDimension().equals("minecraft_overworld") && MilosMapClient.cutAllowed(); }

    /** Eingerastet: Der Schnitt geht mit dir mit. */
    private void follow() {
        if (draggingHeight || !following()) return;
        int y = myHeight();
        if (!Names.isCut(MilosMapClient.viewedLayer()) || MapStore.cutY() != y) screen.cutAt(y);
    }

    private void dragTo(double mouseY) {
        int[] range = heightRange();
        if (range == null) return;
        Settings.followHeight(false);
        if (mouseY < TRACK_TOP + 15) dragY = null;
        else {
            double part = Math.max(0, Math.min(1, (mouseY - TRACK_TOP - 20) / (TRACK - 26)));
            dragY = (int) Math.round(range[1] - part * (range[1] - range[0]));
        }
        // Der Schnitt folgt schon beim Ziehen; die eigene Schicht erst beim Loslassen (sonst je Stufe eine Ebene).
        if (cutting()) screen.cutAt(dragY);
    }

    private void applyHeight(Integer y) {
        var level = Minecraft.getInstance().level;
        String dimension = viewedDimension();
        boolean ceiling = level != null && level.dimensionType().hasCeiling() && dimension.equals(Names.dimensionOf(MilosMapClient.currentLayer()));
        if (y == null) {
            Settings.followHeight(false);
            if (ceiling) screen.showLayer(Names.roofLayer(level.dimension().identifier().toString()));
            else {
                if (Settings.slice) {
                    Settings.slice = false;
                    Settings.save();
                }
                screen.showLayer(surfaceOf(dimension));
            }
            return;
        }
        int[] range = heightRange();
        if (range != null && cutting()) { screen.cutAt(y); return; }
        if (level == null) return;
        String id = level.dimension().identifier().toString();
        if (ceiling) {
            Settings.netherY = y;
            if (Settings.netherFrom >= y) Settings.netherFrom = 0;
            Settings.save();
            screen.showLayer(Names.rangeLayer(id, Settings.netherFrom <= 0 ? null : Settings.netherFrom, y));
        } else {
            Settings.slice = true;
            Settings.sliceTo = y;
            if (Settings.sliceFrom >= y) Settings.sliceFrom = level.getMinY();
            Settings.save();
            MilosMapClient.pickLayer(null);
            screen.showLayer(MilosMapClient.currentLayer());
        }
    }

    private boolean clickHeight(double x, double y) {
        if (heightRange() == null || screen.wideWindow()) return false;
        if (inside(x, y, LEFT, HEIGHT_TOP, heightWidth(draggingHeight ? dragY : shownY()), BUTTON)) {
            GuiStyle.clickSound();
            heightOpen = !heightOpen;
            layerOpen = false;
            return true;
        }
        if (!heightOpen) return false;
        Integer mine = myHeight();
        if (mine != null && inside(x, y, HEAD_X, knobAt(mine, heightRange()) - HEAD / 2, HEAD, HEAD)) {
            GuiStyle.clickSound();
            // In Nether und End wird je Höhe aufgezeichnet: Dort springt der Regler einmal hin, ohne mitzugehen.
            if (cutting()) Settings.followHeight(!Settings.followHeight());
            else applyHeight(Math.max(heightRange()[0], Math.min(heightRange()[1], mine)));
            follow();
            return true;
        }
        if (inside(x, y, LEFT, TRACK_TOP, BUTTON, TRACK)) {
            draggingHeight = true;
            dragY = shownY();
            dragTo(y);
            return true;
        }
        heightOpen = false;
        return false;
    }

    // ----- Maus und Tasten -----------------------------------------------------------------------------------------------

    /** Ein Linksklick. Returns whether it belongs to the bar. */
    boolean click(double x, double y) {
        return clickDimension(x, y) || clickHeight(x, y);
    }

    /** Zieht den Höhenregler, falls er gehalten wird. */
    boolean drag(double mouseY) {
        if (!draggingHeight) return false;
        dragTo(mouseY);
        return true;
    }

    /** Lässt den Höhenregler los, falls er gehalten wird: erst jetzt gilt die Höhe. */
    boolean release() {
        if (!draggingHeight) return false;
        draggingHeight = false;
        applyHeight(dragY);
        return true;
    }

    /** Mausrad über dem Höhenfeld oder dem Regler: ein Block je Stufe. {@code false}: Die Maus ist woanders. */
    boolean scroll(double x, double y, double by) {
        int[] range = heightRange();
        if (range == null || !cutting() || !(inside(x, y, LEFT, HEIGHT_TOP, heightWidth(shownY()), BUTTON) || heightOpen && inside(x, y, LEFT, TRACK_TOP, BUTTON, TRACK))) return false;
        Settings.followHeight(false);
        Integer now = shownY();
        int next = (now == null ? range[1] + 1 : now) + (by > 0 ? 1 : -1);
        if (next > range[1]) { if (now != null) applyHeight(null); }
        else screen.cutAt(Math.max(range[0], next));
        return true;
    }

    /** Klappt Namen und Regler zu. {@code false}: Es war nichts offen. */
    boolean close() {
        if (!layerOpen && !heightOpen) return false;
        layerOpen = heightOpen = false;
        return true;
    }
}
