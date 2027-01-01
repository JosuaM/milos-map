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
import io.github.josuam.milosmap.share.core.Caves;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static io.github.josuam.milosmap.mapscreen.GuiStyle.inside;
import static io.github.josuam.milosmap.mapscreen.GuiStyle.text;

/** Die Dimension und darunter der Höhenknopf. Der Regler erscheint in der Mitte der freien Karte. */
final class LayerBar {
    static final int TOP = 6, LEFT = 6, BUTTON = 20;
    /** Die drei Dimensionen einer Welt gehören zusammen; alles andere (Lobbys, eigene Welten) steht mit Abstand dahinter. */
    private static final List<String> MAIN_DIMENSIONS = List.of("minecraft_overworld", "minecraft_the_nether", "minecraft_the_end");
    private static final int DIM_GAP = 2, DIM_APART = 8, TRACK_MIN = 120, TRACK_MAX = 220;
    private static final int HEAD = 10;
    /** Der höchste Block der Oberwelt. Fest, damit die Skala beim Verschieben und Zoomen stehen bleibt. */
    private static final int HIGHEST = 319;
    private static final long SHOW_MS = 6500;
    private static final int BLUE = 0xFF66B8FF;
    private long showUntil;
    private final HeightMarks marks = new HeightMarks();

    private record Chip(String dimension, int x, int width) {}

    private final MapScreen screen;
    private final MapViewport view;
    private final MapTiles tiles;
    private final MapOverlays overlays;
    private final Map<String, ItemStack> dimensionBlocks = new HashMap<>();
    private boolean layerOpen, draggingHeight;
    /** Während des Ziehens: die Höhe, die beim Loslassen gilt; {@code null}: die Oberfläche. */
    private Integer dragY;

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
            case "minecraft_the_nether" -> new ItemStack(Items.NETHERRACK);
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

    private static boolean netherPlayers(String dimension) {
        return dimension.equals("minecraft_the_nether") && !ServerRules.blocked(ServerRules.Block.PLAYERS)
                && SharedMap.positionDimension("minecraft_overworld") != null;
    }

    private static int playersTop() { return heightTop() + BUTTON + DIM_GAP; }

    void draw(GuiGraphicsExtractor g, int mx, int my) {
        String viewed = viewedDimension();
        box(g, LEFT, TOP, BUTTON, BUTTON, layerOpen || inside(mx, my, LEFT, TOP, BUTTON, BUTTON));
        drawDimensionIcon(g, viewed, LEFT + 4, TOP + 4);
        if (netherPlayers(viewed)) {
            int y = playersTop();
            boolean over = inside(mx, my, LEFT, y, BUTTON, BUTTON);
            box(g, LEFT, y, BUTTON, BUTTON, over || PlayerMarks.overworldPlayers());
            Icons.draw(g, "account", LEFT + 3, y + 3);
            Icons.draw(g, "dim_overworld", LEFT + 11, y + 11, 6, GuiStyle.ACCENT);
            if (over) GuiStyle.tooltip(g, screen.font(), text("milos_map.screen.overworld_players"), mx + 8, my + 8, screen.width, screen.height);
        }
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
        if (dimension.equals("minecraft_overworld") && MilosMapClient.cutAllowed()) return new int[] {Caves.LOWEST, HIGHEST};
        // Nether und End haben eigene Schnitte: auch dort jede Höhe, ohne dass du dort sein musst.
        if (dimension.equals("minecraft_the_nether")) return new int[] {5, 127};
        if (dimension.equals("minecraft_the_end") && MilosMapClient.cutAllowed()) return new int[] {0, 255};
        // Sonst wird die Schicht aus dem gelesen, was gerade um dich geladen ist.
        var level = Minecraft.getInstance().level;
        if (level == null || !dimension.equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        if (level.dimensionType().hasCeiling()) return new int[] {5, 127};
        return new int[] {level.getMinY() + 5, level.getMinY() + level.getHeight() - 1};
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

    int noticeLeft() {
        int right = LEFT + BUTTON;
        if (layerOpen) for (Chip chip : chips()) right = Math.max(right, chip.x() + chip.width());
        return right + 4;
    }

    private static int heightTop() { return TOP + BUTTON + DIM_GAP; }

    private int trackTop() { return (screen.height - track()) / 2; }

    private int track() { return Math.max(TRACK_MIN, Math.min(TRACK_MAX, screen.height - 96)); }

    private int trackX() { return 28; }

    private int headX() { return trackX() + BUTTON + 2; }

    private boolean open() {
        return draggingHeight || System.currentTimeMillis() < showUntil;
    }

    private void keep() { showUntil = System.currentTimeMillis() + SHOW_MS; }

    private boolean byTrack(double x, double y) {
        return inside(x, y, trackX() - 60, trackTop() - 8, 118, track() + 16);
    }

    private void drawHeight(GuiGraphicsExtractor g, int mx, int my) {
        int[] range = heightRange();
        if (range == null) return;
        follow();
        Integer y = draggingHeight ? dragY : shownY();
        int top = heightTop();
        boolean over = inside(mx, my, LEFT, top, BUTTON, BUTTON);
        if (open() && (draggingHeight || over || byTrack(mx, my))) keep();
        box(g, LEFT, top, BUTTON, BUTTON, open() || over);
        if (following()) head(g, LEFT + 5, top + 5);
        else Icons.draw(g, "height", LEFT + 4, top + 4);
        if (!open()) {
            if (over) GuiStyle.tooltip(g, screen.font(), heightLabel(y), mx + 8, my + 8, screen.width, screen.height);
            return;
        }
        int trackTop = trackTop(), x = trackX(), headX = headX();
        marks.layout(viewedDimension(), x, h -> knobAt(h, range));
        marks.draw(g, screen, mx, my);
        String surface = text("milos_map.screen.surface");
        int sw = screen.font().width(surface) + 8;
        GuiStyle.panel(g, x, trackTop - 16, sw, 14);
        g.text(screen.font(), surface, x + 4, trackTop - 13, y == null ? BLUE : GuiStyle.WHITE);
        // Schmaler als der Knopf darunter: nur ein dünner Streifen mit feinem Rand.
        g.fill(x + 4, trackTop, x + BUTTON - 4, trackTop + track(), 0x90101010);
        g.outline(x + 4, trackTop, BUTTON - 8, track(), 0x60505050);
        int mid = x + BUTTON / 2;
        g.fill(mid - 1, trackTop + 8, mid + 1, trackTop + track() - 6, 0xFF505050);
        // Ganz oben die Oberfläche, darunter die Höhen von oben nach unten.
        int knob = y == null ? trackTop + 8 : knobAt(y, range);
        g.fill(mid - 2, trackTop + 6, mid + 2, trackTop + 10, 0xFFA0A0A0);
        // Wo du stehst: ein Strich im Regler und daneben dein Kopf. Ein Klick darauf rastet den Regler dort ein.
        Integer mine = myHeight();
        int line = mine == null ? 0 : knobAt(mine, range);
        if (mine != null) g.fill(x + 1, line, headX, line + 1, GuiStyle.ACCENT);
        g.fill(mid - 6, knob - 2, mid + 6, knob + 2, GuiStyle.WHITE);
        boolean onHead = false;
        if (mine != null) {
            onHead = inside(mx, my, headX, line - HEAD / 2, HEAD, HEAD);
            if (following() || onHead) g.fill(headX - 1, line - HEAD / 2 - 1, headX + HEAD + 1, line + HEAD / 2 + 1, following() ? GuiStyle.ACCENT : GuiStyle.WHITE);
            head(g, headX, line - HEAD / 2);
        }
        if (y != null) {
            String note = heightLabel(y);
            int right = mine != null && Math.abs(line - knob) < HEAD + 2 ? headX + HEAD + 3 : x + BUTTON;
            GuiStyle.panel(g, right, knob - 7, screen.font().width(note) + 8, 14);
            g.text(screen.font(), note, right + 4, knob - 4, BLUE);
        }
        if (onHead) GuiStyle.tooltip(g, screen.font(), text(following() ? "milos_map.screen.follow_on" : "milos_map.screen.follow"),
                headX + HEAD + 2, line + 8, screen.width, screen.height);
    }

    private static void head(GuiGraphicsExtractor g, int x, int y) {
        MapBridge.head(g, Minecraft.getInstance().getUser().getName(), x, y, HEAD);
    }

    private int knobAt(int y, int[] range) {
        int clamped = Math.max(range[0], Math.min(range[1], y));
        return trackTop() + 20 + (range[1] - clamped) * (track() - 26) / Math.max(1, range[1] - range[0]);
    }

    /** Die Höhe, auf der du gerade stehst, in der gezeigten Dimension; {@code null}: Du bist woanders. */
    private static Integer myHeight() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !viewedDimension().equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        return (int) Math.floor(mc.player.getEyeY());
    }

    /** Wo der Schnitt liegt, der dich zeigt: in einem Raum unter dessen Decke, sonst knapp über deinem Kopf. */
    private static int cutAtMe() {
        Minecraft mc = Minecraft.getInstance();
        Integer room = HeightFollow.inOverworld(mc) ? MapLayers.roomCut(mc) : null;
        return room != null ? room : mc.player.getBlockY() + SharedMap.ABOVE_FEET;
    }

    private static boolean following() { return Settings.followHeight() && cutting() && myHeight() != null; }

    /** Ob sich die gezeigte Dimension frei aufschneiden lässt. */
    private static boolean cutting() {
        String dimension = viewedDimension();
        if (dimension.equals("minecraft_the_nether")) return !ServerRules.caveBlocked(true);
        return (dimension.equals("minecraft_overworld") || dimension.equals("minecraft_the_end")) && MilosMapClient.cutAllowed();
    }

    /** Eingerastet: Der Schnitt geht mit dir mit. */
    private void follow() {
        if (draggingHeight || !following()) return;
        int y = cutAtMe();
        if (!Names.isCut(MilosMapClient.viewedLayer()) || MapStore.cutY() != y) screen.cutAt(y);
    }

    private void dragTo(double mouseY) {
        int[] range = heightRange();
        if (range == null) return;
        Settings.followHeight(false);
        if (mouseY < trackTop() + 15) dragY = null;
        else {
            double part = Math.max(0, Math.min(1, (mouseY - trackTop() - 20) / (track() - 26)));
            dragY = (int) Math.round(range[1] - part * (range[1] - range[0]));
        }
        // Während schnellen Ziehens nur den Griff bewegen. Der Schnitt entsteht einmal beim Loslassen.
    }

    private void applyHeight(Integer y) {
        var level = Minecraft.getInstance().level;
        String dimension = viewedDimension();
        boolean ceiling = level != null && level.dimensionType().hasCeiling() && dimension.equals(Names.dimensionOf(MilosMapClient.currentLayer()));
        if (y == null) {
            Settings.followHeight(false);
            if (ceiling) screen.showLayer(Names.roofLayer(level.dimension().identifier().toString()));
            else {
                // Die Höhenansicht der Oberwelt bleibt, wenn du nur von dort eine andere Dimension ansiehst.
                if (Settings.slice && (dimension.equals("minecraft_overworld") || dimension.equals(Names.dimensionOf(MilosMapClient.currentLayer())))) {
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
        if (inside(x, y, LEFT, heightTop(), BUTTON, BUTTON)) {
            GuiStyle.clickSound();
            if (open()) showUntil = 0; else keep();
            layerOpen = false;
            return true;
        }
        if (!open()) return false;
        int sw = screen.font().width(text("milos_map.screen.surface")) + 8;
        Integer mark = marks.at(x, y);
        if (mark != null || inside(x, y, trackX(), trackTop() - 16, sw, 14)) {
            GuiStyle.clickSound();
            Settings.followHeight(false);
            applyHeight(mark);
            keep();
            return true;
        }
        Integer mine = myHeight();
        if (mine != null && inside(x, y, headX(), knobAt(mine, heightRange()) - HEAD / 2, HEAD, HEAD)) {
            GuiStyle.clickSound();
            // In Nether und End wird je Höhe aufgezeichnet: Dort springt der Regler einmal hin, ohne mitzugehen.
            if (cutting()) Settings.followHeight(!Settings.followHeight());
            else applyHeight(Math.max(heightRange()[0], Math.min(heightRange()[1], cutAtMe())));
            follow();
            return true;
        }
        if (inside(x, y, trackX(), trackTop(), BUTTON, track())) {
            draggingHeight = true;
            dragY = shownY();
            dragTo(y);
            return true;
        }
        showUntil = 0;
        return false;
    }

    // ----- Maus und Tasten -----------------------------------------------------------------------------------------------

    /** Ein Linksklick. Returns whether it belongs to the bar. */
    boolean click(double x, double y) {
        if (netherPlayers(viewedDimension()) && inside(x, y, LEFT, playersTop(), BUTTON, BUTTON)) {
            Settings.setOption("players.overworld_from_nether", PlayerMarks.overworldPlayers() ? null : "on");
            GuiStyle.clickSound();
            return true;
        }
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
        keep();
        applyHeight(dragY);
        return true;
    }

    /** Mausrad über dem Höhen-Knopf oder dem Regler: ein Block je Stufe. {@code false}: Die Maus ist woanders. */
    boolean scroll(double x, double y, double by) {
        int[] range = heightRange();
        if (range == null || !cutting() || !(inside(x, y, LEFT, heightTop(), BUTTON, BUTTON) || open() && byTrack(x, y))) return false;
        keep();
        Settings.followHeight(false);
        Integer now = shownY();
        int next = (now == null ? range[1] + 1 : now) + (by > 0 ? 1 : -1);
        if (next > range[1]) { if (now != null) applyHeight(null); }
        else screen.cutAt(Math.max(range[0], next));
        return true;
    }

    /** Klappt zuerst die Dimensionswahl, dann den Regler zu. */
    boolean close() {
        if (layerOpen) { layerOpen = false; return true; }
        if (!open()) return false;
        draggingHeight = false;
        showUntil = 0;
        return true;
    }
}
