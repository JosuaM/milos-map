package io.github.josuam.milosmap;

import io.github.josuam.milosmap.core.ChunkTimes;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Was über den Kartenbildern auf dem Boden liegt: wie alt die gesehenen Chunks sind, das Gebiet, das du aufdecken willst, und
 * die Gebiete, aus denen der Kartenserver Blöcke nimmt.
 */
final class MapOverlays {
    /** So viel größer als das Bild darf ein Gebiet sein, damit sein Rahmen gezeigt wird. */
    private static final double AREA_FITS = 1.25;

    private final MapScreen screen;
    private final MapViewport view;
    private final MapTiles tiles;
    /** Areas the map server takes blocks from, refreshed in {@link #tick}. */
    private Worlds.World liveWorld;
    /** Tiles whose chunk times are being read in the background. */
    private final Set<String> loadingTimes = new HashSet<>();
    /** Die Gebiete mit eigenem Rahmen; neu bestimmt nur, wenn der Kartenserver andere Gebiete nennt. */
    private List<Worlds.Area> framed = List.of(), framedFrom;

    MapOverlays(MapScreen screen, MapViewport view, MapTiles tiles) {
        this.screen = screen;
        this.view = view;
        this.tiles = tiles;
    }

    void tick() {
        liveWorld = MapScreen.areasForTest != null ? MapScreen.areasForTest : ShareClient.currentMapWorld();
    }

    /** Die Welt des Kartenservers mit ihren Gebieten; {@code null}, solange keine bekannt ist. */
    Worlds.World liveWorld() {
        return liveWorld;
    }

    /** The times of a tile if they are in memory; otherwise they are read in the background and there on a later frame. */
    int[] loadedTimes(ChunkTimes times, String layer, int rx, int rz) {
        int[] tile = times.loaded(layer, rx, rz);
        if (tile == null && loadingTimes.add(layer + " " + rx + " " + rz)) Guide.WORKER.submit(() -> times.tile(layer, rx, rz));
        return tile;
    }

    /** Colours every seen chunk by how long ago that was. */
    void drawAges(GuiGraphicsExtractor g, String layer) {
        ChunkTimes times = MilosMapClient.times();
        if (times == null) return;
        long now = System.currentTimeMillis() / 1000;
        double left = view.left(), right = view.right(), top = view.top(), bottom = view.bottom();
        for (int[] r : tiles.regions()) {
            double x0 = r[0] * (double) Region.SIZE, z0 = r[1] * (double) Region.SIZE;
            if (x0 > right || x0 + Region.SIZE < left || z0 > bottom || z0 + Region.SIZE < top) continue;
            int[] tile = loadedTimes(times, layer, r[0], r[1]);
            if (tile == null) continue;
            for (int cz = 0; cz < ChunkTimes.SIDE; cz++) {
                int from = 0, color = 0;
                for (int cx = 0; cx <= ChunkTimes.SIDE; cx++) {
                    int at = cx < ChunkTimes.SIDE ? tile[cz * ChunkTimes.SIDE + cx] : 0;
                    long age = now - at;
                    int next = at == 0 ? 0 : age < 86_400 ? 0x6030D050 : age < 7 * 86_400 ? 0x60D0D030 : age < 30 * 86_400 ? 0x60E08030 : 0x60D03030;
                    if (next != color) {
                        if (color != 0) fillChunks(g, r[0] * ChunkTimes.SIDE + from, r[0] * ChunkTimes.SIDE + cx - 1, r[1] * ChunkTimes.SIDE + cz, color);
                        from = cx;
                        color = next;
                    }
                }
            }
        }
    }

    /** The area you want to uncover: its frame, and in red every chunk in it you have never seen. */
    void drawTarget(GuiGraphicsExtractor g, String layer) {
        Guide.Coverage c = Guide.coverage();
        if (c == null || !c.area().layer().equals(layer)) return;
        int left = Math.max(c.cx1(), (int) Math.floor(view.left()) >> 4), right = Math.min(c.cx1() + c.wide() - 1, (int) Math.floor(view.right()) >> 4);
        int top = Math.max(c.cz1(), (int) Math.floor(view.top()) >> 4), bottom = Math.min(c.cz1() + c.high() - 1, (int) Math.floor(view.bottom()) >> 4);
        // Zoomed far out, one row of the screen stands for several rows of chunks.
        double zoom = MapViewport.zoom();
        int step = (int) Math.max(1, 1 / (zoom * 16));
        for (int cz = top; cz <= bottom; cz += step) {
            int from = Integer.MIN_VALUE;
            for (int cx = left; cx <= right + 1; cx++) {
                boolean missing = cx <= right && c.isMissing(cx, cz);
                if (missing && from == Integer.MIN_VALUE) from = cx;
                if (!missing && from != Integer.MIN_VALUE) {
                    fillChunks(g, from, cx - 1, cz, 0xB0E02020);
                    from = Integer.MIN_VALUE;
                }
            }
        }
        screen.frame(g, c.area().x1(), c.area().z1(), c.area().x2(), c.area().z2(), 0xFFFFE040);
        if (c.nearest() != null) {
            // The next gap: a yellow frame that stays visible however far you zoom out.
            double[] at = screen.place(c.nearest()[0] * 16 + 8, c.nearest()[1] * 16 + 8);
            int x = (int) Math.round(at[0]), z = (int) Math.round(at[1]);
            int half = (int) Math.max(5, zoom * 8);
            g.outline(x - half, z - half, 2 * half, 2 * half, 0xFFFFE040);
            g.outline(x - half - 1, z - half - 1, 2 * half + 2, 2 * half + 2, 0xFFFFE040);
        }
    }

    private void fillChunks(GuiGraphicsExtractor g, int cx1, int cx2, int cz, int color) {
        if (MapViewport.CAMERA.tilt() > 0) {
            Quads quads = new Quads(g);
            for (int cx = Math.max(cx1, (int) Math.floor(view.left()) / 16 - 2); cx <= Math.min(cx2, (int) Math.floor(view.right()) / 16 + 2); cx++) {
                quads.area(screen.place(cx * 16, cz * 16), screen.place(cx * 16, cz * 16 + 16), screen.place(cx * 16 + 16, cz * 16 + 16),
                        screen.place(cx * 16 + 16, cz * 16), color);
            }
            quads.draw(g);
            return;
        }
        int sx0 = (int) Math.round(view.screenX(cx1 * 16.0)), sx1 = (int) Math.round(view.screenX((cx2 + 1) * 16.0));
        int sz0 = (int) Math.round(view.screenZ(cz * 16.0)), sz1 = (int) Math.round(view.screenZ((cz + 1) * 16.0));
        g.fill(sx0, sz0, Math.max(sx0 + 1, sx1), Math.max(sz0 + 1, sz1), color);
    }

    /**
     * The areas the server takes blocks from: a green frame and, when there is room, their name. Erst sichtbar, wenn so weit herausgezoomt
     * ist, dass das Gebiet ungefähr ins Bild passt; nah dran wären es nur eine einzelne Linie und ein Name, der am Rand klebt.
     */
    void drawLiveAreas(GuiGraphicsExtractor g, String layer) {
        Worlds.World world = liveWorld;
        if (world == null || !MapScreen.areaFrames()) return;
        double fine = Minecraft.getInstance().getWindow().getGuiScale(), zoom = MapViewport.zoom();
        for (Worlds.Area area : framed(world.areas())) {
            if (!areaOnLayer(area, layer)) continue;
            int left = Math.min(area.x1(), area.x2()), top = Math.min(area.z1(), area.z2());
            double wide = (Math.abs(area.x2() - area.x1()) + 1) * zoom, high = (Math.abs(area.z2() - area.z1()) + 1) * zoom;
            if (wide > screen.width * AREA_FITS || high > screen.height * AREA_FITS) continue;
            // Auf Bildschirmpunkte genau gerundet: Auf ganze Oberflächenpunkte gerundet zitterte der Rahmen beim Ziehen. Den
            // Bruchteil der Karte bringt die schon verschobene Karte mit (MapViewport#shiftWorld beim Aufrufer).
            g.pose().pushMatrix();
            if (MapViewport.CAMERA.tilt() > 0) {
                screen.frame(g, area.x1(), area.z1(), area.x2(), area.z2(), 0xFF40E090);
            } else {
                g.pose().translate((float) (Math.round(view.screenX(left) * fine) / fine), (float) (Math.round(view.screenZ(top) * fine) / fine));
                g.outline(0, 0, Math.max(1, (int) Math.round(wide)), Math.max(1, (int) Math.round(high)), 0xFF40E090);
            }
            g.pose().popMatrix();
            if (!area.name().isEmpty() && wide > screen.font().width(area.name()) + 8 && high > 14) {
                double[] corner = screen.place(left, top);
                g.pose().pushMatrix();
                g.pose().translate((float) (Math.round(corner[0] * fine) / fine), (float) (Math.round(corner[1] * fine) / fine));
                g.fill(2, 2, screen.font().width(area.name()) + 8, 13, 0xC0000000);
                g.text(screen.font(), area.name(), 5, 4, 0xFF80E090);
                g.pose().popMatrix();
            }
        }
    }

    private List<Worlds.Area> framed(List<Worlds.Area> all) {
        if (all != framedFrom) {
            framedFrom = all;
            framed = all.stream().filter(area -> !nested(area, all)).toList();
        }
        return framed;
    }

    /**
     * Ein Gebiet, das ganz in einem gleichnamigen derselben Dimension liegt (etwa mit eigener Höhe von der Verwaltungsseite),
     * zählt wie bisher, bekommt aber keinen eigenen Rahmen: sonst stünde derselbe Name zweimal ineinander da.
     */
    private static boolean nested(Worlds.Area area, List<Worlds.Area> all) {
        for (Worlds.Area other : all) {
            if (other == area || !other.dimension().equals(area.dimension()) || !baseName(other).equals(baseName(area))) continue;
            boolean inside = Math.min(other.x1(), other.x2()) <= Math.min(area.x1(), area.x2()) && Math.max(other.x1(), other.x2()) >= Math.max(area.x1(), area.x2())
                    && Math.min(other.z1(), other.z2()) <= Math.min(area.z1(), area.z2()) && Math.max(other.z1(), other.z2()) >= Math.max(area.z1(), area.z2());
            if (inside && (surface(other) > surface(area) || other.yMin() == null && area.yMin() != null)) return true;
        }
        return false;
    }

    private static String baseName(Worlds.Area area) {
        return area.name().replaceAll("\\s*\\(?Nether\\)?$", "").trim();
    }

    private static long surface(Worlds.Area a) {
        return (long) (Math.abs(a.x2() - a.x1()) + 1) * (Math.abs(a.z2() - a.z1()) + 1);
    }

    private static boolean areaOnLayer(Worlds.Area area, String layer) {
        String dimension = Names.dimensionOf(layer);
        return switch (area.dimension()) {
            case "nether" -> dimension.equals("minecraft_the_nether");
            case "end" -> dimension.equals("minecraft_the_end");
            default -> dimension.equals("minecraft_overworld");
        };
    }
}
