package io.github.josuam.milosmap;

import io.github.josuam.milosmap.mapscreen.MapTerrain;
import io.github.josuam.milosmap.mapimage.MapTextures;
import io.github.josuam.milosmap.mapimage.ReliefPainter;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PillarStore;
import io.github.josuam.milosmap.core.Camera3d;
import io.github.josuam.milosmap.share.PillarNet;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import io.github.josuam.milosmap.core.Tracks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;

/**
 * Die Daten der großen Karte für andere Teile der Mod (Minimap): dieselben Kartenbilder, dieselben Spieler. Es gibt keine
 * zweite Karte. Nur vom Spiel-Thread benutzen.
 */
public final class MapBridge {
    /** Ein Kartenbild samt seiner echten Seitenlänge in Bildpunkten. */
    public record Tile(Identifier id, int size) {}

    /** Ein anderer Spieler, der seinen Standort teilt; {@code y} ist nur in Sichtweite bekannt, sonst NaN. */
    public record Other(String name, double x, double y, double z, boolean afk) {}

    private static final Map<String, ResolvableProfile> PROFILES = new HashMap<>();

    private MapBridge() {}

    /** Die Ebene, auf der du stehst, so wie die große Karte sie zeigt (mit der Gemeinschaftskarte darauf). */
    public static String layer() {
        return SharedMap.shown(MilosMapClient.nearLayer());
    }

    /** Beginnt ein Bild: neue Kartenbilder werden angefordert, fertige hochgeladen. */
    public static void frame() {
        MapTextures.miniFrame();
        MapTextures.pump(300_000L);
    }

    /** Nichts davon ist mehr zu sehen. */
    public static void done() {
        MapTextures.closeView();
        CAMERA.reset();
        if (painter != null) painter.close();
    }

    /** Blöcke je Bildpunkt einer Kachel bei {@code pixels} Bildschirmpunkten je Block; wie auf der großen Karte. */
    public static int tileLod(double pixels) {
        return MapTerrain.tileLod(pixels);
    }

    /** Bildpunkte je Block der scharfen Stücke: die nächste Zweierpotenz über der Bildschirmdichte, höchstens 128. */
    public static int detailPx(double pixels) {
        int px = 2;
        while (px < pixels && px < 128) px <<= 1;
        return px;
    }

    public static int pieceBlocks(int px) {
        return MapTextures.pieceBlocks(px);
    }

    /** {@code covered}: Darüber liegen die scharfen Stücke. */
    public static Tile tile(MapStore store, String layer, int rx, int rz, int lod, boolean covered) {
        MapTextures.Tex tex = MapTextures.get(store, layer, rx, rz, lod, covered);
        return tex == null ? null : new Tile(tex.id(), tex.size());
    }

    /** Das Übersichtsbild der Gemeinschaftskarte unter einer Kachel, oder {@code null}. */
    public static Identifier overview(String layer, int rx, int rz, boolean needed) {
        return layer.endsWith(MapStore.SHARED) ? MapTextures.overview(layer, rx, rz, needed) : null;
    }

    public static int overviewSize() {
        return MapTextures.OVERVIEW;
    }

    public static Identifier detail(MapStore store, String layer, int bx, int bz, int px) {
        return MapTextures.detail(store, layer, bx, bz, px);
    }

    /** Ob die Karte bei so vielen Bildschirmpunkten je Block räumlich ist. */
    public static boolean raised(double pixels) {
        return Settings.reliefShown(pixels, Minecraft.getInstance().getWindow().getHeight());
    }

    private static final Camera3d CAMERA = new Camera3d();
    private static ReliefPainter painter;

    /**
     * Die räumlichen Stücke um {@code centerX, centerZ} auf der Minimap, um {@code turn} gedreht, in der Form {@code shape} auf dem Schirm;
     * {@code left, top} und {@code size} sind das Quadrat darum. Darunter bleibt das flache Bild, bis die Stücke da sind.
     */
    public static void relief(GuiGraphicsExtractor g, MapStore store, String layer, double centerX, double centerZ, double half, double pixels,
            double turn, float[] shape, float left, float top, float size, ScreenRectangle within) {
        var window = Minecraft.getInstance().getWindow();
        int px = detailPx(pixels), side = MapTextures.pieceBlocks(px);
        double far = half * CAMERA.reach(), x1 = centerX - far, x2 = centerX + far, z1 = centerZ - far, z2 = centerZ + far;
        String dim = PillarStore.dimensionOf(layer), web[] = SharedMap.webSources();
        if (dim != null && layer.endsWith(MapStore.SHARED)) PillarNet.look(store, dim, web == null ? "" : web[2], x1, x2, z1, z2);
        List<ReliefPainter.Placed> pieces = new ArrayList<>();
        for (int bz = Math.floorDiv((int) Math.floor(z1), side); bz <= Math.floorDiv((int) Math.floor(z2), side); bz++) {
            for (int bx = Math.floorDiv((int) Math.floor(x1), side); bx <= Math.floorDiv((int) Math.floor(x2), side); bx++) {
                ReliefPainter.Piece piece = MapTextures.raised(store, layer, bx, bz, px);
                if (piece != null) pieces.add(new ReliefPainter.Placed(piece, bx * side, bz * side));
            }
        }
        List<Camera3d.Field> fields = new ArrayList<>();
        for (ReliefPainter.Placed p : pieces) fields.add(new Camera3d.Field(p.x(), p.z(), p.piece().mesh));
        CAMERA.fields(fields);
        int wide = Math.max(1, (int) Math.round(size * window.getGuiScale()));
        // Die Kamera steht so hoch wie über der großen Karte: So nah wie das kleine Bild kippte alles viel zu stark.
        CAMERA.follow(centerX, centerZ, pixels, wide, wide, window.getWidth(), window.getHeight(), 0, System.nanoTime() / 1_000_000);
        if (painter == null) painter = new ReliefPainter();
        painter.draw(g, pieces, CAMERA, new ReliefPainter.View(centerX, centerZ, pixels, turn, wide, wide, wide / 2.0, wide / 2.0,
                Camera3d.plants(pixels, window.getHeight()), Camera3d.steps(layer, pixels, window.getHeight())), shape, left, top, size, size, within);
    }

    /** Wohin eine Stelle auf der Minimap rückt, wenn sie räumlich ist, in Blöcken; {@code y}: ihre Höhe, NaN: was man dort von oben sieht. */
    public static double[] placed(double x, double z, double y) { return CAMERA.placed(x, z, y); }

    /** Die Minimap ist flach. */
    public static void flat() { CAMERA.reset(); }

    /** Die anderen Spieler dieser Ebene, an der Stelle, an der sie jetzt sind. */
    public static List<Other> others(String layer) {
        Minecraft mc = Minecraft.getInstance();
        String dimension = SharedMap.positionDimension(layer);
        List<SharedMap.Player> shared = SharedMap.players();
        if (dimension == null || shared.isEmpty() || mc.level == null || ServerRules.blocked(ServerRules.Block.PLAYERS)) return List.of();
        // Wen der Client selbst sieht, der steht genau dort; sonst wird zwischen den Meldungen gerechnet.
        Map<String, Vec3> near = inSight(dimension);
        List<Other> others = new ArrayList<>();
        for (SharedMap.Player player : shared) {
            if (!player.dimension().equals(dimension) || player.name().equalsIgnoreCase(mc.getUser().getName())) continue;
            Vec3 seen = near.get(player.name().toLowerCase(Locale.ROOT));
            Tracks.Point at = seen != null ? new Tracks.Point(seen.x, seen.z) : SharedMap.position(player);
            others.add(new Other(player.name(), at.x(), seen != null ? seen.y : Double.NaN, at.z(), player.afk()));
        }
        return others;
    }

    /**
     * Die Spieler, die dieser Client gerade selbst sieht (nach Name), wenn {@code dimension} seine eigene ist. Genutzt nur für
     * Spieler, die ihren Standort ohnehin teilen: wer das nicht tut, erscheint auch in Sichtweite nicht.
     */
    public static Map<String, Vec3> inSight(String dimension) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !dimension.equals(SharedMap.serverDimension(MapStore.folderName(mc.level.dimension().identifier().toString())))) return Map.of();
        Map<String, Vec3> near = new HashMap<>();
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        for (var player : mc.level.players()) near.put(player.getScoreboardName().toLowerCase(Locale.ROOT), player.getPosition(partial));
        return near;
    }

    /** Kopf eines Spielers: online aus der Spielerliste, sonst einmal je Name über das Profil nachgesehen. */
    public static void head(GuiGraphicsExtractor g, String name, int x, int y, int size) {
        var connection = Minecraft.getInstance().getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(name);
        if (info != null) PlayerFaceExtractor.extractRenderState(g, info.getSkin(), x, y, size);
        else PlayerFaceExtractor.extractRenderState(g, PROFILES.computeIfAbsent(name, ResolvableProfile::createUnresolved), x, y, size);
    }
}
