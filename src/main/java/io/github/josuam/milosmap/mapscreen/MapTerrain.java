package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.Compat;
import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapimage.MapTextures;
import io.github.josuam.milosmap.mapimage.MapTiles;
import io.github.josuam.milosmap.mapimage.NightVeil;
import io.github.josuam.milosmap.mapimage.ReliefPainter;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.Camera3d;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.PillarStore;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.daynight.DayNightFeature;
import io.github.josuam.milosmap.share.PillarNet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.resources.Identifier;

/** Das Kartenbild selbst: Kacheln, scharfe Stücke, die räumliche Ansicht, Nacht und Licht, Biomgrenzen und -namen. */
public final class MapTerrain {
    /** Ein Bildpunkt einer Kachel darf höchstens so viele Bildschirmpunkte breit sein; darüber sieht die Karte grob aus. */
    private static final double COARSEST = 1.25;
    /** So viele Bildpunkte an scharfen Stücken liegen bei geschlossener Karte höchstens bereit. */
    private static final long WARM_PIXELS = 16L << 20;

    /** Was in diesem Bild noch fehlte: {@code blank} ganz leere Kacheln, {@code coarse} noch grob gezeigte Stellen. */
    record Missing(int blank, int coarse) {}

    private final MapScreen screen;
    private final MapViewport view;
    private final MapTiles tiles;
    private ReliefPainter painter;

    /** So viele Kacheln fehlen noch, und seit wann sich daran zuletzt etwas geändert hat. */
    private int loading;
    private long loadingSince, loadingMoved;

    /** Die sichtbaren Kacheln, die mittlere zuerst; neu sortiert nur, wenn sich Bestand oder Ausschnitt ändern. */
    private List<int[]> shown = List.of(), shownFrom;
    private double shownLeft, shownRight, shownTop, shownBottom;
    /** Ebenso die scharfen Stücke. */
    private List<int[]> pieces;
    private int piecesX1, piecesZ1, piecesX2, piecesZ2;
    private double piecesViewX, piecesViewZ;

    MapTerrain(MapScreen screen, MapViewport view, MapTiles tiles) {
        this.screen = screen;
        this.view = view;
        this.tiles = tiles;
    }

    /** Zeichnet die Karte in diesem Ausschnitt, in der schon verschobenen Karte; {@code pixels}: Bildschirmpunkte je Block. */
    Missing draw(GuiGraphicsExtractor g, MapStore store, String dimension, double pixels) {
        int blank = 0, coarse = 0, building = 0;
        double zoom = MapViewport.zoom();
        int lod = tileLod(pixels);
        double left = view.left(), right = view.right();
        double topEdge = view.top(), bottomEdge = view.bottom();
        List<int[]> shown = shownRegions(left, right, topEdge, bottomEdge);
        view.beginWorld(g);
        int anchorX = view.anchorX(), anchorZ = view.anchorZ();
        drawWebOverviews(g, dimension, shown, left, right, topEdge, bottomEdge);
        for (int[] r : shown) {
            int x0 = r[0] * Region.SIZE - anchorX, z0 = r[1] * Region.SIZE - anchorZ, size = Region.SIZE;
            MapTextures.Tex tex = MapTextures.get(store, dimension, r[0], r[1], lod);
            // The website's overview image underneath: no bare gray square while the tile itself is still being built.
            // Aufgeschnitten nie: Das Übersichtsbild zeigt die Oberfläche, die gerade weggeschnitten ist.
            Identifier over = tiles.shared(r[0], r[1]) && !Names.isCut(dimension) ? MapTextures.overview(dimension, r[0], r[1], pixels <= 2 || tex == null) : null;
            if (over != null) Compat.blit(g, over, x0, z0, size, size, MapTextures.OVERVIEW, MapTextures.OVERVIEW);
            if (tex == null) {
                coarse++;
                building++;
                if (over == null) {
                    blank++;
                    // Heller Rahmen: Hier kommt noch etwas, das ist kein schwarzes Loch.
                    g.fill(x0, z0, x0 + size, z0 + size, 0xFF232C36);
                    g.fill(x0 + 8, z0 + 8, x0 + size - 8, z0 + size - 8, 0xFF1A2128);
                }
                continue;
            }
            Compat.blit(g, tex.id(), x0, z0, size, size, tex.size(), tex.size());
            // Nur ein gröberes Ersatzbild da: das Bild der Webseite ist schärfer und kommt darüber, bis die Kachel fertig ist.
            if (over != null && lod < 4 && tex.size() < MapTextures.OVERVIEW) {
                Compat.blit(g, over, x0, z0, size, size, MapTextures.OVERVIEW, MapTextures.OVERVIEW);
            }
        }

        // Die Licht-Anzeige liegt flach auf den Blöcken: Solange sie an ist, bleibt die Karte flach.
        boolean raised = !Settings.spawnLight() && Settings.reliefShown(pixels, Minecraft.getInstance().getWindow().getHeight());
        if (!raised) {
            MapViewport.CAMERA.reset();
            coarse += drawPieces(g, store, dimension, left, right, topEdge, bottomEdge, pixels);
        }
        noteLoading(building);
        BiomeLayer.drawBorders(g, dimension, left, right, topEdge, bottomEdge, anchorX, anchorZ, zoom);
        // Nacht auf der Karte: nur die Kartenbilder werden dunkler, Marker und Köpfe kommen danach. Wo etwas leuchtet
        // (Fackeln, Laternen, Lava), bleibt die Karte hell. Weit herausgezoomt wären die Lichter kleiner als ein Bildpunkt.
        Long clock = DayNightFeature.ticks(screen);
        float dark = clock == null ? 0 : DayNightFeature.darkness(clock);
        int shade = Math.round(dark * 255), tone = 0xFF000000 | shade * 0x010101;
        boolean lamps = shade > 0 && pixels >= 0.25 && Settings.lightingOn();
        // Erst ab einem halben Bildpunkt je Block: Weiter draußen wären es hunderte Bilder und nur noch Rauschen.
        boolean spawns = Settings.spawnLight() && pixels >= 0.5 && !Names.dimensionOf(dimension).equals("minecraft_the_nether");
        if (lamps || spawns) NightVeil.newFrame();
        if (lamps) drawLamps(g, store, dimension, left, right, topEdge, bottomEdge, tone);
        if (spawns) {
            for (int[] r : shown) {
                Identifier mark = NightVeil.spawn(store, dimension, r[0], r[1]);
                if (mark != null) Compat.blit(g, mark, r[0] * Region.SIZE - anchorX, r[1] * Region.SIZE - anchorZ, Region.SIZE, Region.SIZE, Region.SIZE, Region.SIZE);
            }
        }
        g.pose().popMatrix();
        if (shade > 0 && !lamps) Compat.darken(g, NightVeil.plain(), 0, 0, screen.width, screen.height, 1, 1, tone);
        // Die räumliche Karte liegt über der flachen und dunkelt selbst: So bleibt das Licht einer Laterne an ihrem Platz.
        if (raised) coarse += drawRaised(g, store, dimension, pixels, dark);
        BiomeLayer.fetch(dimension, left, right, topEdge, bottomEdge);
        fetchPillars(store, dimension, left, right, topEdge, bottomEdge, pixels);
        BiomeLayer.drawFineBorders(g, screen, dimension, left, right, topEdge, bottomEdge, raised);
        BiomeLayer.drawNames(g, screen, dimension, left, right, topEdge, bottomEdge);
        return new Missing(blank, coarse);
    }

    private List<int[]> shownRegions(double left, double right, double top, double bottom) {
        List<int[]> regions = tiles.regions();
        if (regions == shownFrom && left == shownLeft && right == shownRight && top == shownTop && bottom == shownBottom) return shown;
        shownFrom = regions;
        shownLeft = left;
        shownRight = right;
        shownTop = top;
        shownBottom = bottom;
        shown = new ArrayList<>();
        for (int[] r : regions) {
            double x0 = r[0] * (double) Region.SIZE, z0 = r[1] * (double) Region.SIZE;
            if (x0 <= right && x0 + Region.SIZE >= left && z0 <= bottom && z0 + Region.SIZE >= top) shown.add(r);
        }
        double viewX = (left + right) / 2, viewZ = (top + bottom) / 2;
        shown.sort((a, b) -> {
            double da = distance((a[0] + 0.5) * Region.SIZE - viewX, (a[1] + 0.5) * Region.SIZE - viewZ);
            double db = distance((b[0] + 0.5) * Region.SIZE - viewX, (b[1] + 0.5) * Region.SIZE - viewZ);
            return Double.compare(da, db);
        });
        return shown;
    }

    /** Die Nacht über jeder Kachel im Bild, ausgespart, wo etwas leuchtet. */
    private void drawLamps(GuiGraphicsExtractor g, MapStore store, String dimension, double left, double right, double topEdge,
            double bottomEdge, int tone) {
        for (int rz = (int) Math.floor(topEdge / Region.SIZE); rz * (double) Region.SIZE <= bottomEdge; rz++) {
            for (int rx = (int) Math.floor(left / Region.SIZE); rx * (double) Region.SIZE <= right; rx++) {
                int x0 = rx * Region.SIZE - view.anchorX(), z0 = rz * Region.SIZE - view.anchorZ();
                Identifier veil = NightVeil.get(store, dimension, rx, rz);
                if (veil != null) Compat.darken(g, veil, x0, z0, Region.SIZE, Region.SIZE, NightVeil.SIDE, NightVeil.SIDE, tone);
                else Compat.darken(g, NightVeil.plain(), x0, z0, Region.SIZE, Region.SIZE, 1, 1, tone);
            }
        }
    }

    /** Kartenstücke, die noch nicht gebaut sind: das Übersichtsbild der Webseite steht schon da. */
    private void drawWebOverviews(GuiGraphicsExtractor g, String dimension, List<int[]> built, double left, double right, double top, double bottom) {
        if (!SharedMap.active() || !dimension.endsWith(MapStore.SHARED) || Names.isCut(dimension)) return;
        int fromX = Math.floorDiv((int) Math.floor(left), Region.SIZE), toX = Math.floorDiv((int) Math.floor(right), Region.SIZE);
        int fromZ = Math.floorDiv((int) Math.floor(top), Region.SIZE), toZ = Math.floorDiv((int) Math.floor(bottom), Region.SIZE);
        if ((long) (toX - fromX + 1) * (toZ - fromZ + 1) > SharedMap.MOST_OVERVIEWS_IN_VIEW) return;
        Set<Long> have = new HashSet<>();
        for (int[] r : built) have.add((long) r[0] << 32 | r[1] & 0xFFFFFFFFL);
        for (int rz = fromZ; rz <= toZ; rz++) {
            for (int rx = fromX; rx <= toX; rx++) {
                if (have.contains((long) rx << 32 | rz & 0xFFFFFFFFL) || SharedMap.overview(dimension, rx, rz) == null) continue;
                Identifier over = MapTextures.overview(dimension, rx, rz, true);
                if (over != null) Compat.blit(g, over, rx * Region.SIZE - view.anchorX(), rz * Region.SIZE - view.anchorZ(), Region.SIZE, Region.SIZE,
                        MapTextures.OVERVIEW, MapTextures.OVERVIEW);
            }
        }
    }

    /**
     * Zoomed in close: the blocks with their textures, relief and shadows, as on the website and in exported pictures.
     * The resolution follows the screen pixels per block up to 128, so high-resolution resource packs stay sharp.
     * Liefert, wie viele sichtbare Stücke noch fehlen.
     */
    private int drawPieces(GuiGraphicsExtractor g, MapStore store, String layer, double left, double right, double topEdge, double bottomEdge, double pixels) {
        if (pixels <= COARSEST) return 0;
        int px = MapBridge.detailPx(pixels), side = MapTextures.pieceBlocks(px);
        int x1 = Math.floorDiv((int) Math.floor(left), side), x2 = Math.floorDiv((int) Math.floor(right), side);
        int z1 = Math.floorDiv((int) Math.floor(topEdge), side), z2 = Math.floorDiv((int) Math.floor(bottomEdge), side);
        // Far out the one-pixel tiles are the right picture already; thousands of small textures would only cost the game.
        if ((long) (x2 - x1 + 1) * (z2 - z1 + 1) > 1024) return 0;
        int missing = 0;
        for (int[] piece : inwards(x1, z1, x2, z2, (left + right) / 2 / side, (topEdge + bottomEdge) / 2 / side)) {
            int bx = piece[0], bz = piece[1];
            Identifier id = MapTextures.detail(store, layer, bx, bz, px);
            if (id == null) {
                missing++;
                continue;
            }
            Compat.blit(g, id, bx * side - view.anchorX(), bz * side - view.anchorZ(), side, side, side * px, side * px);
        }
        return missing;
    }

    /** Die Stücke dieses Bereichs, das mittlere zuerst. */
    private List<int[]> inwards(int x1, int z1, int x2, int z2, double viewX, double viewZ) {
        if (pieces != null && x1 == piecesX1 && z1 == piecesZ1 && x2 == piecesX2 && z2 == piecesZ2
                && viewX == piecesViewX && viewZ == piecesViewZ) return pieces;
        piecesX1 = x1;
        piecesZ1 = z1;
        piecesX2 = x2;
        piecesZ2 = z2;
        piecesViewX = viewX;
        piecesViewZ = viewZ;
        pieces = new ArrayList<>();
        for (int bz = z1; bz <= z2; bz++) for (int bx = x1; bx <= x2; bx++) pieces.add(new int[] {bx, bz});
        pieces.sort((a, b) -> Double.compare(distance(a[0] + 0.5 - viewX, a[1] + 0.5 - viewZ), distance(b[0] + 0.5 - viewX, b[1] + 0.5 - viewZ)));
        return pieces;
    }

    /** Noch näher: die Blöcke räumlich, wie auf der Webseite. Liefert, wie viele sichtbare Stücke noch fehlen. */
    private int drawRaised(GuiGraphicsExtractor g, MapStore store, String layer, double pixels, float dark) {
        var window = Minecraft.getInstance().getWindow();
        Camera3d camera = MapViewport.CAMERA;
        double scale = MapViewport.windowScale(), zoom = MapViewport.zoom();
        double midX = view.blockX(view.middleX()), midZ = view.blockZ(view.middleZ());
        // Tieferes als die Ebene der Kamera rückt vom Rand herein: Ringsum gehört so viel mehr dazu.
        double farX = screen.width / 2.0 / zoom * camera.reach(), farZ = screen.height / 2.0 / zoom * camera.reach();
        int px = MapBridge.detailPx(pixels), side = MapTextures.pieceBlocks(px), missing = 0;
        List<ReliefPainter.Placed> placed = new ArrayList<>();
        List<Camera3d.Field> fields = new ArrayList<>();
        for (int[] at : inwards(Math.floorDiv((int) Math.floor(midX - farX), side), Math.floorDiv((int) Math.floor(midZ - farZ), side),
                Math.floorDiv((int) Math.floor(midX + farX), side), Math.floorDiv((int) Math.floor(midZ + farZ), side), midX / side, midZ / side)) {
            ReliefPainter.Piece piece = MapTextures.raised(store, layer, at[0], at[1], px);
            if (piece == null) {
                missing++;
                continue;
            }
            placed.add(new ReliefPainter.Placed(piece, at[0] * side, at[1] * side));
            fields.add(new Camera3d.Field(at[0] * side, at[1] * side, piece.mesh));
        }
        int wide = window.getWidth(), high = window.getHeight();
        camera.fields(fields);
        camera.follow(midX, midZ, pixels, wide, high, wide, high, dark, System.nanoTime() / 1_000_000);
        if (painter == null) painter = new ReliefPainter();
        float right = (float) (wide / scale), bottom = (float) (high / scale);
        painter.draw(g, placed, camera, new ReliefPainter.View(midX, midZ, pixels, 0, wide, high, view.middleX() * scale, view.middleZ() * scale, Camera3d.plants(pixels, high), Camera3d.steps(layer, pixels, high)),
                new float[] {0, 0, 0, bottom, right, bottom, right, 0}, 0, 0, right, bottom, new ScreenRectangle(0, 0, screen.width, screen.height));
        return missing;
    }

    /** Holt nebenbei die echten Blöcke, die andere gesehen haben: wo die Karte räumlich ist, und unter einem Schnitt. */
    private static void fetchPillars(MapStore store, String layer, double left, double right, double top, double bottom, double pixels) {
        if (!layer.endsWith(MapStore.SHARED) || !Names.isCut(layer) && !Settings.reliefShown(pixels, Minecraft.getInstance().getWindow().getHeight())) return;
        String dim = PillarStore.dimensionOf(layer), web[] = SharedMap.webSources();
        if (dim != null) PillarNet.look(store, dim, web == null ? "" : web[2], left, right, top, bottom);
    }

    /** Die Karte geht zu: gibt die räumliche Ansicht frei. */
    void close() {
        MapViewport.CAMERA.reset();
        if (painter != null) painter.close();
    }

    private void noteLoading(int missing) {
        long now = System.currentTimeMillis();
        if (missing != loading) loadingMoved = now;
        if (loading == 0) loadingSince = now;
        loading = missing;
    }

    /** Wie viele Kacheln gerade nachgeladen werden und es wert sind, das zu sagen; sonst 0. */
    int loadingShown() {
        long now = System.currentTimeMillis();
        // Kurzes Nachladen beim Schieben sagt nichts; was sich nicht mehr bewegt, kommt auch nicht.
        return loading > 0 && now - loadingSince > 700 && now - loadingMoved < 5000 ? loading : 0;
    }

    /**
     * Blöcke je Bildpunkt einer Kachel (1, 2, 4, 8 oder 16) bei {@code pixels} Bildschirmpunkten je Block. Gemessen am
     * Bildschirm, nicht an der Oberflächengröße des Spiels: sonst ist das Bild bei großer Oberfläche viel gröber als nötig.
     */
    public static int tileLod(double pixels) {
        int lod = 1;
        while (lod < 16 && pixels * lod * 2 <= COARSEST) lod <<= 1;
        return lod;
    }

    /**
     * Die Stücke, die die Karte beim Öffnen rund um dich zeigen würde, beim zuletzt genutzten Zoom. Nah herangezoomt
     * nicht: dort sind es große Bilder, deren Hochladen beim Spielen ruckeln könnte, und wenige, die schnell gezeichnet sind.
     */
    public static void warmPieces(MapStore store, String layer, double x, double z) {
        MapViewport.loadZoom();
        double zoom = MapViewport.zoom();
        var window = Minecraft.getInstance().getWindow();
        double pixels = zoom * window.getGuiScale();
        if (pixels < 1.5) return;
        int px = MapBridge.detailPx(pixels), side = MapTextures.pieceBlocks(px);
        if (px > 16) return;
        boolean raised = Settings.reliefShown(pixels, window.getHeight());
        double halfWidth = window.getGuiScaledWidth() / zoom / 2, halfHeight = window.getGuiScaledHeight() / zoom / 2;
        int x1 = Math.floorDiv((int) Math.floor(x - halfWidth), side), x2 = Math.floorDiv((int) Math.floor(x + halfWidth), side);
        int z1 = Math.floorDiv((int) Math.floor(z - halfHeight), side), z2 = Math.floorDiv((int) Math.floor(z + halfHeight), side);
        // Nicht mehr, als neben den Kacheln Platz hat: sonst zeichnet das Vorbereiten im Kreis, was gleich wieder weichen muss.
        long most = Math.min(200, WARM_PIXELS / ((long) side * px * side * px));
        while ((long) (x2 - x1 + 1) * (z2 - z1 + 1) > most) {
            if (x2 - x1 > z2 - z1) { x1++; x2--; } else { z1++; z2--; }
        }
        for (int bz = z1; bz <= z2; bz++) for (int bx = x1; bx <= x2; bx++) MapTextures.warmPiece(store, layer, bx, bz, px, raised);
    }

    private static double distance(double dx, double dz) {
        return dx * dx + dz * dz;
    }
}
