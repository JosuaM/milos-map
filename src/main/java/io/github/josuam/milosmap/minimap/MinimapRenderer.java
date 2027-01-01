package io.github.josuam.milosmap.minimap;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.daynight.DayNightFeature;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import io.github.josuam.milosmap.core.HudLayout;
import io.github.josuam.milosmap.core.Names;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import io.github.josuam.milosmap.friends.FriendsFeature;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.level.LightLayer;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.radar.MobIcons;
import io.github.josuam.milosmap.radar.Radar;
import io.github.josuam.milosmap.radar.RadarSettings;
import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.waypoints.Marker;
import io.github.josuam.milosmap.waypoints.Marks;
import io.github.josuam.milosmap.waypoints.Points;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.resources.Identifier;

/** Zeichnet die Minimap: die Kartenbilder der großen Karte, um dich herum, in der gewählten Form. */
public final class MinimapRenderer {
    private static final int BACKGROUND = 0xFF1A2128;
    private static final int RIM_DARK = 0xFF101010, RIM_LIGHT = 0xFFC6C6C6;

    private static final DateTimeFormatter HOURS = DateTimeFormatter.ofPattern("HH:mm");

    private static boolean drawn;
    /** Die Zeilen darunter, wie sie zuletzt dastanden, und ihre fertige Schrift. */
    private static List<String> written = List.of();
    private static List<FormattedCharSequence> texts = List.of();

    /** Was gerade im Weg steht: die Köpfe von Simple Voice Chat, die Meldungen oben links und die angeheftete Aufgabenliste. */
    private static HudLayout.Heads heads;
    private static HudLayout.Box notices, list;

    private MinimapRenderer() {}

    /** Von der Anzeige im Spiel vor jedem Bild; jedes darf {@code null} sein. */
    public static void avoid(HudLayout.Heads voice, HudLayout.Box messages, HudLayout.Box tasks) {
        heads = voice;
        notices = messages;
        list = tasks;
    }

    /** Die Fläche auf dem Schirm, ohne die Koordinaten darunter: {x, y, Seitenlänge}. */
    public static int[] area(int width, int height) {
        int size = Math.min(MinimapSettings.size(), Math.min(width, height) - 8);
        int extra = extra();
        if (enlarged) {
            int big = Math.min(Math.max(size, MinimapSettings.size() * 5 / 2), Math.min(width, height - extra) - 24);
            return new int[] {(width - big) / 2, Math.max(4, (height - big - extra) / 2), big};
        }
        int x = 4 + (int) Math.round(MinimapSettings.x() * Math.max(0, width - size - 8));
        int y = 4 + (int) Math.round(MinimapSettings.y() * Math.max(0, height - size - extra - 8));
        // Oben rechts stehen die Wirkungssymbole des Spiels und auf Wunsch die Netzanzeige: darunter ausweichen.
        Minecraft mc = Minecraft.getInstance();
        if (x + size > width - 130) {
            int below = 0;
            if (mc.player != null && !mc.player.getActiveEffects().isEmpty() && mc.gui.screen() == null) below = 54;
            if (Settings.network) below = Math.max(below, 62);
            y = Math.max(y, Math.min(below, height - size - extra - 4));
        }
        // Im Spiel weicht sie aus, ohne ihren Platz zu vergessen; beim Einstellen steht sie genau dort.
        if (mc.gui.screen() == null || mc.gui.screen() instanceof ChatScreen) {
            var box = HudLayout.minimap(new HudLayout.Box(x, y, size, size + (extra > 0 ? extra + 1 : 0)), heads, notices, list, width, height);
            return new int[] {box.x(), box.y(), size};
        }
        return new int[] {x, y, size};
    }

    /** Solange die Taste zum Vergrößern gehalten wird: groß in der Mitte. */
    static boolean enlarged;

    /** Höhe der Zeilen unter der Minimap. */
    static int extra() {
        int lines = 0;
        if (MinimapSettings.coords()) lines++;
        if (MinimapSettings.biome()) lines++;
        if (MinimapSettings.light()) lines++;
        if (MinimapSettings.clock()) lines++;
        if (MinimapSettings.realTime()) lines++;
        return Math.round(lines * lineHeight());
    }

    private static float lineHeight() {
        return 12 * MinimapSettings.text() / 100f;
    }

    /** Ob es gerade etwas zu zeigen gibt. */
    static boolean available() {
        return Settings.enabled && Settings.view && MilosMapClient.store() != null && Minecraft.getInstance().player != null
                && !ServerRules.blocked(ServerRules.Block.MINIMAP);
    }

    /** Ob die Minimap gerade im Spiel steht. Die Debug-Anzeige (F3) braucht den Platz selbst. */
    static boolean visible() {
        return MinimapSettings.on() && available() && !Minecraft.getInstance().debugEntries.isOverlayVisible();
    }

    /** Was sie im Spiel verdeckt, samt den Koordinaten: {x, y, Breite, Höhe}, oder {@code null}. */
    public static int[] covered(int width, int height) {
        if (!visible()) return null;
        int[] area = area(width, height);
        return new int[] {area[0], area[1], area[2], area[2] + (extra() > 0 ? extra() + 1 : 0)};
    }

    /** Beim Verschwinden: die Kartenbilder freigeben. */
    static void hidden() {
        if (drawn && !(Minecraft.getInstance().gui.screen() instanceof MapScreen)) MapBridge.done();
        drawn = false;
    }

    static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        MapStore store = MilosMapClient.store();
        if (store == null || mc.player == null) return;
        drawn = true;
        MapBridge.frame();
        int[] area = area(g.guiWidth(), g.guiHeight());
        float x = area[0], y = area[1], size = area[2];
        float radius = size / 2 * MinimapSettings.roundness() / 100f;
        double guiScale = mc.getWindow().getGuiScale();
        var target = io.github.josuam.milosmap.mapscreen.Follow.target();
        boolean remote = target != null && !mc.getUser().getName().equalsIgnoreCase(io.github.josuam.milosmap.mapscreen.Follow.name());
        String layer = remote ? io.github.josuam.milosmap.sharedmap.SharedMap.shown(target.layer()) : MapBridge.layer();
        double zoom = zoom(Names.isCut(layer));
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var here = mc.player.getPosition(partial);
        // Auf ganze Bildschirmpunkte: sonst flimmern die harten Bildpunkte beim Gehen.
        double centerX = Math.round((remote ? target.x() : here.x) * zoom * guiScale) / (zoom * guiScale);
        double centerZ = Math.round((remote ? target.z() : here.z) * zoom * guiScale) / (zoom * guiScale);
        boolean rotate = MinimapSettings.rotate();
        // So gedreht, dass die Blickrichtung nach oben zeigt.
        float turn = rotate && !remote ? (float) -Math.toRadians(mc.player.getViewYRot(partial) + 180) : 0;
        View view = new View(x + size / 2, y + size / 2, centerX, centerZ, zoom, turn);

        int segments = Math.max(1, Math.min(16, (int) Math.ceil(radius * guiScale / 6)));
        float[] shape = Shape.outline(x, y, size, radius, 0, segments);
        ScreenRectangle bounds = Geometry.bounds(x - 1, y - 1, size + 2, size + 2);
        Geometry.fill(g, shape, BACKGROUND, bounds);
        Geometry.turn(turn, view.middleX(), view.middleY());
        float reach = rotate ? size * 1.42f : size;
        try {
            tiles(g, store, layer, view, shape, bounds, size, reach, zoom * guiScale);
            chunks(g, view, layer, shape, bounds, reach, (float) (1 / guiScale));
        } finally {
            Geometry.straight();
        }
        if (MinimapSettings.border()) border(g, x, y, size, radius, segments, (float) (1 / guiScale), bounds);
        marks(g, view, layer, x, y, size, radius);
        if (!remote) creatures(g, view, layer, x, y, size, radius);
        players(g, view, layer, x, y, size, radius);
        if (remote) MapBridge.head(g, io.github.josuam.milosmap.mapscreen.Follow.name(), (int) (x + size / 2) - 4, (int) (y + size / 2) - 4, 8);
        else arrow(g, view, mc.player.getViewYRot(partial), here.x, mc.player.level().dimensionType().hasCeiling() ? Double.NaN : here.y, here.z, bounds);
        if (MinimapSettings.compass()) compass(g, mc.font, view, x, y, size, radius);
        lines(g, mc, x, y, size);
        if (io.github.josuam.milosmap.Hud.unread()) {
            int nx = (int) x + 4, ny = (int) (y + size) - 13;
            g.fill(nx - 2, ny - 1, nx + 7, ny + 10, 0xD0222022);
            g.text(mc.font, "!", nx + 1, ny, 0xFFFF5B5B);
        }
    }

    /** So viel näher als eingestellt ist die Karte gerade (drinnen); gleitet weich hin und zurück. */
    private static double closer = 1;
    private static long easedAt;

    /** Der Zoom dieses Bilds: drinnen mindestens der gewählte Raum-Zoom. */
    static double zoom(boolean inside) {
        double chosen = MinimapSettings.zoom();
        double wanted = inside && MinimapSettings.roomZoom() > chosen ? MinimapSettings.roomZoom() / chosen : 1;
        long now = Util.getMillis();
        double step = Math.min(1, (now - easedAt) / 150.0);
        easedAt = now;
        closer = Math.abs(wanted - closer) < 0.02 ? wanted : closer * Math.pow(wanted / closer, step);
        return Math.min(MinimapSettings.ZOOM_MOST, chosen * closer);
    }

    /** Chunk-Gitter und Schleim-Chunks auf der Karte. */
    private static void chunks(GuiGraphicsExtractor g, View view, String layer, float[] shape, ScreenRectangle bounds, float reach, float pixel) {
        boolean grid = MinimapSettings.grid() && view.zoom() * 16 >= 6;
        Long seed = MinimapSettings.slime() && view.zoom() * 16 >= 4 ? Chunks.slimeSeed(layer) : null;
        if (!grid && seed == null) return;
        double half = reach / 2 / view.zoom();
        int fromX = (int) Math.floor((view.centerX() - half) / 16), toX = (int) Math.floor((view.centerX() + half) / 16);
        int fromZ = (int) Math.floor((view.centerZ() - half) / 16), toZ = (int) Math.floor((view.centerZ() + half) / 16);
        for (int cx = fromX; cx <= toX && seed != null; cx++) {
            for (int cz = fromZ; cz <= toZ; cz++) {
                if (Chunks.slime(seed, cx, cz)) {
                    Geometry.rect(g, view.x(cx * 16.0), view.z(cz * 16.0), view.x(cx * 16.0 + 16), view.z(cz * 16.0 + 16), Chunks.SLIME, shape, bounds);
                }
            }
        }
        if (!grid) return;
        float left = view.x(fromX * 16.0), right = view.x(toX * 16.0 + 16), top = view.z(fromZ * 16.0), bottom = view.z(toZ * 16.0 + 16);
        for (int cx = fromX; cx <= toX + 1; cx++) Geometry.rect(g, view.x(cx * 16.0), top, view.x(cx * 16.0) + pixel, bottom, Chunks.GRID, shape, bounds);
        for (int cz = fromZ; cz <= toZ + 1; cz++) Geometry.rect(g, left, view.z(cz * 16.0), right, view.z(cz * 16.0) + pixel, Chunks.GRID, shape, bounds);
    }

    /** Die Himmelsrichtungen am Rand; dreht sich die Karte, wandern sie mit. */
    private static void compass(GuiGraphicsExtractor g, Font font, View view, float x, float y, float size, float radius) {
        String letters = Component.translatable("milosmap_minimap.compass_letters").getString();
        for (int i = 0; i < Math.min(4, letters.length()); i++) {
            float[] far = view.at(view.centerX() + (i == 1 ? 100000 : i == 3 ? -100000 : 0), view.centerZ() + (i == 2 ? 100000 : i == 0 ? -100000 : 0));
            double[] at = Shape.edge(far[0], far[1], x, y, size, radius, (MinimapSettings.border() ? MinimapSettings.thickness() : 0) + 5);
            int nx = (int) Math.round(at[0]), ny = (int) Math.round(at[1]);
            String letter = letters.substring(i, i + 1);
            g.fill(nx - 5, ny - 5, nx + 5, ny + 6, 0xC0101820);
            g.text(font, letter, nx - font.width(letter) / 2, ny - 3, i == 0 ? 0xFFFFFFFF : 0xFFC0C8D0);
        }
    }

    /** Umrechnung von Blöcken in Oberflächen-Punkte. */
    private record View(float middleX, float middleY, double centerX, double centerZ, double zoom, float turn) {
        /** Ungedreht; für Karte und Gitter, die als Ganzes gedreht werden. */
        float x(double blockX) { return (float) (middleX + (blockX - centerX) * zoom); }
        float z(double blockZ) { return (float) (middleY + (blockZ - centerZ) * zoom); }

        /** Auf dem Schirm, mit Drehung; für Marken und Köpfe, die aufrecht bleiben. */
        float[] at(double blockX, double blockZ) {
            float dx = x(blockX) - middleX, dy = z(blockZ) - middleY;
            float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
            return new float[] {middleX + dx * cos - dy * sin, middleY + dx * sin + dy * cos};
        }

        /** Dasselbe für etwas in der Höhe {@code y} (NaN: auf dem Boden), wenn die Karte räumlich ist. */
        float[] at(double blockX, double y, double blockZ) {
            double[] placed = MapBridge.placed(blockX, blockZ, y);
            return at(placed[0], placed[1]);
        }
    }

    private static void tiles(GuiGraphicsExtractor g, MapStore store, String layer, View view, float[] shape, ScreenRectangle bounds,
            float size, float reach, double pixels) {
        double half = reach / 2 / view.zoom();
        double left = view.centerX() - half, right = view.centerX() + half, top = view.centerZ() - half, bottom = view.centerZ() + half;
        int lod = MapBridge.tileLod(pixels);
        float side = (float) (Region.SIZE * view.zoom());
        for (int rz = Math.floorDiv((int) Math.floor(top), Region.SIZE); rz <= Math.floorDiv((int) Math.floor(bottom), Region.SIZE); rz++) {
            for (int rx = Math.floorDiv((int) Math.floor(left), Region.SIZE); rx <= Math.floorDiv((int) Math.floor(right), Region.SIZE); rx++) {
                float tx = view.x(rx * (double) Region.SIZE), ty = view.z(rz * (double) Region.SIZE);
                MapBridge.Tile tile = MapBridge.tile(store, layer, rx, rz, lod, pixels >= 1.5);
                Identifier over = MapBridge.overview(layer, rx, rz, pixels <= 2 || tile == null);
                if (over != null) Geometry.image(g, over, tx, ty, side, side, shape, bounds);
                if (tile == null) continue;
                Geometry.image(g, tile.id(), tx, ty, side, side, shape, bounds);
                if (over != null && lod < 4 && tile.size() < MapBridge.overviewSize()) Geometry.image(g, over, tx, ty, side, side, shape, bounds);
            }
        }
        boolean raised = MapBridge.raised(pixels);
        if (!raised) MapBridge.flat();
        if (pixels < 1.5) return;
        // Nah genug herangezoomt: räumlich wie die große Karte. Darunter bleibt das flache Bild, bis die Stücke da sind.
        if (raised) {
            MapBridge.relief(g, store, layer, view.centerX(), view.centerZ(), half, pixels, view.turn(), shape, view.middleX() - size / 2,
                    view.middleY() - size / 2, size, bounds);
            return;
        }
        int px = MapBridge.detailPx(pixels), blocks = MapBridge.pieceBlocks(px);
        float piece = (float) (blocks * view.zoom());
        for (int bz = Math.floorDiv((int) Math.floor(top), blocks); bz <= Math.floorDiv((int) Math.floor(bottom), blocks); bz++) {
            for (int bx = Math.floorDiv((int) Math.floor(left), blocks); bx <= Math.floorDiv((int) Math.floor(right), blocks); bx++) {
                Identifier id = MapBridge.detail(store, layer, bx, bz, px);
                if (id != null) Geometry.image(g, id, view.x(bx * (double) blocks), view.z(bz * (double) blocks), piece, piece, shape, bounds);
            }
        }
    }

    /** Außen dunkel, mittig hell, innen dunkel, wie die Ränder des Spiels; außen ein weicher Bildschirmpunkt gegen Treppchen. */
    private static void border(GuiGraphicsExtractor g, float x, float y, float size, float radius, int segments, float pixel, ScreenRectangle bounds) {
        float t = MinimapSettings.thickness();
        float rim = Math.min(1, t / 3);
        float[] soft = Shape.outline(x, y, size, radius, -pixel, segments);
        float[] outer = Shape.outline(x, y, size, radius, 0, segments);
        float[] light = Shape.outline(x, y, size, radius, rim, segments);
        float[] inner = Shape.outline(x, y, size, radius, t - rim, segments);
        float[] edge = Shape.outline(x, y, size, radius, t, segments);
        Geometry.ring(g, soft, outer, 0x00101010, RIM_DARK, bounds);
        Geometry.ring(g, outer, light, RIM_DARK, RIM_DARK, bounds);
        if (t - 2 * rim > 0) Geometry.ring(g, light, inner, RIM_LIGHT, RIM_LIGHT, bounds);
        Geometry.ring(g, inner, edge, RIM_DARK, RIM_DARK, bounds);
    }

    /** Wo eine Marke hinkommt; {@code null}: sie wird nicht gezeigt. */
    private static float[] spot(float[] point, MinimapSettings.Marks mode, float x, float y, float size, float radius) {
        float sx = point[0], sy = point[1];
        double inset = (MinimapSettings.border() ? MinimapSettings.thickness() : 0) + 1;
        if (mode == MinimapSettings.Marks.OFF) return null;
        if (Shape.inside(sx, sy, x, y, size, radius, inset)) return new float[] {sx, sy, 0};
        if (mode != MinimapSettings.Marks.EDGE) return null;
        double[] at = Shape.edge(sx, sy, x, y, size, radius, inset / 2);
        return new float[] {(float) at[0], (float) at[1], 1};
    }

    private static void at(GuiGraphicsExtractor g, float[] spot, Runnable draw) {
        g.pose().pushMatrix();
        // Auf ganze Bildschirmpunkte: Sonst fallen die Bildpunkte eines Kopfes beim Gehen bei jedem Bild anders.
        float fine = (float) Minecraft.getInstance().getWindow().getGuiScale();
        g.pose().translate(Math.round(spot[0] * fine) / fine, Math.round(spot[1] * fine) / fine);
        if (spot[2] == 1) g.pose().scale(0.8f, 0.8f);
        draw.run();
        g.pose().popMatrix();
    }

    private static void marks(GuiGraphicsExtractor g, View view, String layer, float x, float y, float size, float radius) {
        var mode = MinimapSettings.points();
        if (mode == MinimapSettings.Marks.OFF) return;
        for (Marks.Mark mark : Marks.in(Points.dimensionOf(layer))) {
            float[] spot = spot(view.at(mark.x() + 0.5, Double.NaN, mark.z() + 0.5), mode, x, y, size, radius);
            if (spot == null) continue;
            at(g, spot, () -> {
                if (mark.death()) {
                    Marker.dot(g, 0, 0, 4, 0xFF202020, mark.color());
                    g.pose().scale(0.6f, 0.6f);
                    Icons.draw(g, "grave", -6, -6);
                } else {
                    Marker.draw(g, 0, 0, 2, mark.color(), mark.icon(), false);
                }
            });
        }
    }

    /** Kreaturen nur auf der Ebene, auf der du stehst. */
    private static void creatures(GuiGraphicsExtractor g, View view, String layer, float x, float y, float size, float radius) {
        var mode = MinimapSettings.creatures();
        if (mode == MinimapSettings.Marks.OFF) return;
        int head = RadarSettings.size();
        for (Radar.Spot creature : Radar.around()) {
            float[] spot = spot(view.at(creature.x(), creature.entity().getY(), creature.z()), mode, x, y, size, radius);
            if (spot != null) {
                at(g, spot, () -> {
                    MobIcons.draw(g, creature, head);
                    MobIcons.level(g, creature, head);
                });
            }
        }
    }

    private static void players(GuiGraphicsExtractor g, View view, String layer, float x, float y, float size, float radius) {
        var mode = MinimapSettings.players();
        if (mode == MinimapSettings.Marks.OFF) return;
        Set<String> shown = new HashSet<>();
        for (MapBridge.Other other : MapBridge.others(layer)) {
            shown.add(other.name().toLowerCase(Locale.ROOT));
            float[] spot = spot(view.at(other.x(), other.y(), other.z()), mode, x, y, size, radius);
            if (spot == null) continue;
            at(g, spot, () -> {
                g.fill(-5, -5, 5, 5, 0xFF000000);
                g.fill(-4, -4, 4, 4, other.afk() ? 0xFF808080 : 0xFF55FF55);
                MapBridge.head(g, other.name(), -3, -3, 6);
            });
        }
        // Xaeros Freunde: auf der großen Karte sind sie zu sehen, also auch hier.
        for (FriendsFeature.Seen friend : FriendsFeature.visible(layer, shown)) {
            float[] spot = spot(view.at(friend.x(), Double.NaN, friend.z()), mode, x, y, size, radius);
            if (spot != null) at(g, spot, () -> FriendsFeature.head(g, friend, 0, 0));
        }
    }

    /** Du selbst: ein Pfeil in Blickrichtung (Norden ist oben). */
    private static void arrow(GuiGraphicsExtractor g, View view, float yaw, double blockX, double y0, double blockZ, ScreenRectangle bounds) {
        // Dreht sich die Karte, zeigt der Pfeil immer nach oben.
        double angle = view.turn() == 0 ? Math.toRadians(yaw) : Math.PI;
        float dx = (float) -Math.sin(angle), dy = (float) Math.cos(angle);
        float[] here = view.at(blockX, y0, blockZ);
        float x = here[0], y = here[1];
        triangle(g, x, y, dx, dy, 4.5f, 3.2f, 0xFF101010, bounds);
        triangle(g, x, y, dx, dy, 3.4f, 2.1f, 0xFFFFFFFF, bounds);
    }

    private static void triangle(GuiGraphicsExtractor g, float x, float y, float dx, float dy, float length, float wide, int color,
            ScreenRectangle bounds) {
        float backX = x - dx * length * 0.6f, backY = y - dy * length * 0.6f;
        Geometry.triangle(g, x + dx * length, y + dy * length, backX - dy * wide, backY + dx * wide, backX + dy * wide, backY - dx * wide,
                color, bounds);
    }

    /** Unter der Minimap: Koordinaten, Biom, Licht und Uhrzeit, je nach Wahl. Passt es unten nicht, stehen sie darüber. */
    private static void lines(GuiGraphicsExtractor g, Minecraft mc, float x, float y, float size) {
        List<String> words = new ArrayList<>();
        var pos = mc.player.blockPosition();
        if (MinimapSettings.coords()) words.add(pos.getX() + " " + pos.getY() + " " + pos.getZ());
        if (MinimapSettings.biome() && mc.level != null) {
            mc.level.getBiome(pos).unwrapKey().ifPresent(key -> words.add(Component.translatable(Util.makeDescriptionId("biome", key.identifier())).getString()));
        }
        if (MinimapSettings.light() && mc.level != null) {
            words.add(Component.translatable("milosmap_minimap.light_line", mc.level.getBrightness(LightLayer.BLOCK, pos),
                    mc.level.getBrightness(LightLayer.SKY, pos)).getString());
        }
        if (MinimapSettings.clock() && mc.level != null) words.add(DayNightFeature.clock(mc.level.getOverworldClockTime()));
        if (MinimapSettings.realTime()) {
            words.add(Component.translatable("milosmap_minimap.time_line", LocalTime.now().format(HOURS)).getString());
        }
        if (words.isEmpty()) return;
        float scale = MinimapSettings.text() / 100f, height = lineHeight();
        float top = Math.round(y + size) + 2;
        if (top + words.size() * height > g.guiHeight()) top = Math.round(y - words.size() * height);
        Font font = mc.font;
        if (!words.equals(written)) {
            written = words;
            texts = words.stream().map(line -> Component.literal(line).getVisualOrderText()).toList();
        }
        for (FormattedCharSequence line : texts) {
            int w = font.width(line) + 6;
            float left = Math.max(2, Math.min(g.guiWidth() - w * scale - 2, x + size / 2 - w * scale / 2));
            g.pose().pushMatrix();
            g.pose().translate(Math.round(left), Math.round(top));
            g.pose().scale(scale, scale);
            if (MinimapSettings.box()) g.fill(0, 0, w, 11, 0xA0101820);
            g.text(font, line, 3, 2, 0xFFFFFFFF);
            g.pose().popMatrix();
            top += height;
        }
    }
}
