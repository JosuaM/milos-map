package io.github.josuam.milosmap.mapscreen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.Messung;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapimage.MapTextures;
import io.github.josuam.milosmap.mapimage.MapTiles;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.capture.WorldGuard;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.panel.Tabs;
import io.github.josuam.milosmap.search.MapSearch;
import io.github.josuam.milosmap.share.CaveWatcher;
import io.github.josuam.milosmap.share.core.Worlds;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The overview map in the game, fullscreen. Drag with the left mouse button to move, scroll to zoom, drag with the right mouse
 * button to select a rectangle; a right click opens a small menu (rendering the rectangle starts there). Dimensions sit in
 * the dropdown at the top left, the height button and the search field at the bottom left, coordinates and time at the top right.
 * The column at the right edge opens drawing, mail, tasks, waypoints and the admin tools; everything else unfolds from the
 * small button in the corner. What is open stays open ({@link MapMemory}).
 *
 * <p>Der Schirm selbst hält nur zusammen: Lebenslauf, Reihenfolge des Zeichnens und wer eine Eingabe bekommt. Die Teile:
 * {@link MapViewport} (Ausschnitt), {@link MapTiles} und {@link MapTerrain} (Kartenbild), {@link MapOverlays} (Gebiete und
 * Alter), {@link PlayerMarks} (Köpfe), {@link MapSelection} und {@link MapContextMenu} (Rechtsklick), {@link LayerBar}
 * (Dimension und Höhe), {@link MapRail} (Spalte) und {@link MapInfoBar} (Koordinaten, Uhr, Meldungen).
 */
public final class MapScreen extends CompatScreen implements MapView, MapSearch.Surface {
    /** The numbers of the mouse buttons come from the game: since 26.3 the left one is 1, no longer 0. */
    private static final int LEFT = InputConstants.MOUSE_BUTTON_LEFT, MIDDLE = InputConstants.MOUSE_BUTTON_MIDDLE,
            RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
    private static final int DRAG_FROM = 4;
    /** So oft zeichnet das Spiel die Welt hinter der Karte trotzdem: dabei baut es neue Chunks, die beim Schließen dastehen sollen. */
    private static final long WORLD_EVERY_NANOS = 250_000_000L;
    private static long worldDrawn;

    private final SidePanel panel = new SidePanel(this, Tabs.create());
    private final MapSearch search = new MapSearch(this);
    private final MapViewport view = new MapViewport(this);
    private final MapTiles tiles = new MapTiles();
    private final MapTerrain terrain = new MapTerrain(this, view, tiles);
    private final MapOverlays overlays = new MapOverlays(this, view, tiles);
    private final PlayerMarks marks = new PlayerMarks(this, view, panel);
    private final MapSelection selection = new MapSelection(this, view);
    private final MapContextMenu menu = new MapContextMenu(this, view, selection);
    private final LayerBar layers = new LayerBar(this, view, tiles, overlays);
    private final ImportBadge importBadge = new ImportBadge(this);
    private final MapRail rail = new MapRail(this, panel);
    private final MapInfoBar info = new MapInfoBar(this, panel, terrain, overlays, marks);

    /** Der Reiter, der beim ersten Aufbau aufgeht; danach {@code null}. */
    private String first;
    /** Where closing leads back to (Mod Menu); {@code null}: into the game. */
    private Screen parent;
    /** Beim ersten Aufbau nach dem Öffnen geht die Karte bei dir auf; ein Neuaufbau (Ebene, Fenster) rührt nichts an. */
    private boolean opened;
    /** Leben samt Absorption beim letzten Takt: sinkt es, geht die Karte zu. */
    private float health;
    /** Die Taste, die die Suche öffnete, soll nicht im Feld landen. */
    private boolean swallowChar;

    private boolean draggingMap;
    /** Linke Taste auf einem Kopf: erst beim Loslassen ohne Ziehen wird gefolgt. */
    private PlayerMarks.Head pressedHead;
    private double pressedX, pressedY;
    /** Linke Taste auf der Karte, noch ohne zu ziehen: losgelassen wählt das die Auswahl ab. */
    private boolean plainClick;
    /** The part of the mod that took the mouse button. */
    private Feature held;
    private int heldButton;

    public MapScreen() { this(""); }

    /** {@code section}: the id of the tab that is open first ({@code picture}, {@code share}, {@code settings}, …); everything else opens only the map. */
    public MapScreen(String section) {
        super(Component.translatable("milos_map.title"));
        first = section;
        forSettings = section.equals("settings");
        MapViewport.loadZoom();
    }

    /** Als Einstellungen geöffnet: Die bleiben auch dort erreichbar, wo der Server „keine Karte“ sagt. */
    private final boolean forSettings;

    /** Der Server verbietet die Karte: Dann zeigt dieser Schirm nur noch die Einstellungen, nichts von der Karte. */
    static boolean noMap() { return ServerRules.blocked(ServerRules.Block.MAP); }

    /** Where closing leads back to. */
    public void parent(Screen screen) { parent = screen; }

    // ----- Von außen: Spieltest und andere Teile der Mod -----------------------------------------------------------------

    /** Sets the selection rectangle from outside (for automated tests). */
    public static void setSelection(int x1, int z1, int x2, int z2) {
        Settings.selection = new int[] {x1, z1, x2, z2};
        Settings.save();
    }

    /** Looks at a place of the current dimension from outside (for automated tests). */
    public static void lookAt(double x, double z, double pixelsPerBlock) {
        MapViewport.lookAt(x, z, pixelsPerBlock);
    }

    public static double[] center() { return MapViewport.center(); }

    /** Nur für den Spieltest: Gebiete ohne Kartenserver. */
    public static Worlds.World areasForTest;

    /** Die Rahmen der Gebiete („Insel Ozean“ …) sind aus, bis sie bei „Verbinden“ eingeschaltet werden. */
    public static boolean areaFrames() {
        return "on".equals(Settings.option("areas.frames", "off"));
    }

    /** What the floating panel shows, or {@code none} (for automated tests). */
    public String section() { return panel.section() == null ? "none" : panel.section().id(); }

    /** Whether this place of the screen is covered by the floating window. */
    public boolean covered(double x, double y) { return panel.contains(x, y); }

    /** The query of the search field (for automated tests). */
    public MapSearch search() { return search; }

    /** The tabs that can be opened, by id (for automated tests). */
    public List<String> tabs() { return panel.tabs().stream().map(PanelTab::id).toList(); }

    /** The entries of the open right-click menu (for automated tests). */
    public List<String> menu() { return menu.ids(); }

    /** Die Koordinatenzeile des offenen Rechtsklick-Menüs (Spieltest). */
    public String menuWords() { return menu.words(); }

    /** Die Beschriftung dieses Eintrags im offenen Rechtsklick-Menü (Spieltest). */
    public String menuLabel(String id) { return menu.label(id); }

    /** Opens the menu at this place of the screen. After dragging a rectangle only the parts of the mod add to it. */
    public void openMenu(double mouseX, double mouseY, boolean dragged) {
        menu.open(mouseX, mouseY, dragged);
    }

    /** Die Bestätigung, die zuletzt gezeigt wurde (Spieltest). */
    int noticeLeft() { return layers.noticeLeft(); }

    public String toasted() { return info.toasted(); }

    /** Mitte des geöffneten 3-Punkte-Eintrags in Bildschirm-x, oder -1, wenn der Eintrag fehlt (auch für den Spieltest). */
    public int moreX(String id) { return rail.moreX(id); }

    /** Presses something in the panel or the menu by its id; {@code at}: where, from 0 (left) to 1 (right), for sliders. For the game test. */
    public boolean press(String id, double at) {
        if (menu.press(id)) return true;
        if (id.equals("more")) {
            rail.toggleMore();
            return true;
        }
        if (id.startsWith("rail_")) return rail.press(id.substring(5));
        if (search.press(id)) return true;
        return panel.press(id, at);
    }

    /** Centres a place in the part of the map that the floating window leaves free. */
    public void centerBeside(double blockX, double blockZ) {
        centerOn(blockX + (panel.section() == null ? 0 : (panel.width() + SidePanel.RAIL + 8) / 2.0 / zoom()), blockZ);
    }

    public void selectVisibleArea() {
        setSelection((int) Math.floor(view.left()), (int) Math.floor(view.top()),
                (int) Math.floor(view.right()) - 1, (int) Math.floor(view.bottom()) - 1);
    }

    public ImageRenderer.Request request() {
        int[] s = Settings.selection;
        return new ImageRenderer.Request(s[0], s[1], s[2], s[3], Settings.pixelsPerBlock, Settings.shadowStrength, Settings.shadowLength,
                Settings.lightingOn());
    }

    // ----- Lebenslauf ----------------------------------------------------------------------------------------------------

    @Override
    protected void init() {
        // Nach einer anderen Oberflächengröße gelten andere Grenzen.
        view.clampZoom();
        if (!opened) {
            opened = true;
            view.centerOnSelf();
            restoreView();
        }
        io.github.josuam.milosmap.Hud.mapOpened();
        tiles.restore();
        info.reset();
        boolean wantSearch = false;
        if (first != null) {
            wantSearch = first.equals("search");
            panel.select(first);
            // Ohne eigenen Wunsch steht das Seitenfeld wieder da, das beim letzten Mal offen war.
            if ((first.isEmpty() || first.equals("menu")) && !noMap()) panel.select(MapMemory.panel());
            first = null;
        }
        panel.build(height);
        EditBox field = search.build(font);
        // Gezeichnet wird es in drawScreen, damit ein offenes Fenster darüber liegt.
        addWidget(field);
        if (wantSearch || field.isFocused()) setFocused(field);
    }

    @Override
    public void rebuild() {
        rebuildWidgets();
    }

    /** Die zuletzt angesehene Dimension und Höhe wieder zeigen; die Mitte bleibt bei dir, umgerechnet. */
    private void restoreView() {
        String layer = MapMemory.view();
        if (layer == null) return;
        if (Names.isCut(layer)) {
            String dimension = Names.dimensionOf(layer);
            if (ServerRules.caveBlocked(dimension.equals("minecraft_the_nether"))) return;
            int y = Names.cutAt(layer);
            MapStore.cutY(y);
            SharedMap.caveY(y);
            layer = Names.cutOf(dimension);
        }
        view.switchDimension(Names.dimensionOf(layer));
        MilosMapClient.pickLayer(layer);
    }

    private boolean interrupted;

    /** Ob die Karte wegen Schaden zugeht: Angefangenes bleibt dann liegen. */
    public boolean interrupted() {
        return interrupted;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void removed() {
        panel.leave();
        MapViewport.saveZoom();
        MapMemory.keepView();
        MapTextures.closeView();
        terrain.close();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** Die Karte füllt das ganze Fenster: Welt und Weichzeichner des Spiels dahinter sähe niemand. */
    @Override
    public void extractBackground(GuiGraphicsExtractor g) { minecraft.gui.hud.extractDeferredSubtitles(); }

    /** Einmal je Bild gefragt: ob die Welt in diesem Bild wegbleibt, weil die Karte sie ganz verdeckt. */
    public static boolean hidesWorld() {
        if (!(Minecraft.getInstance().gui.screen() instanceof MapScreen)) return false;
        long now = System.nanoTime();
        if (now - worldDrawn < WORLD_EVERY_NANOS) return true;
        worldDrawn = now;
        return false;
    }

    @Override
    public void tick() {
        // „Keine Karte“ gilt auf jedem Weg hierher (Suche, Mod Menu, Inventar) und auch, wenn es bei offener Karte kommt.
        if (noMap() && !forSettings) {
            MilosMapClient.chat(MilosMapClient.prefixed(Component.translatable("milos_map.rules.no_map")));
            onClose();
            return;
        }
        // Wer Schaden bekommt, muss sofort wieder ins Spiel sehen.
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            float now = mc.player.getHealth() + mc.player.getAbsorptionAmount();
            boolean hurt = now < health;
            health = now;
            if (hurt) {
                interrupted = true;
                parent = null;
                onClose();
                return;
            }
        }
        if (noMap()) {
            // Kam das Verbot bei offenen Einstellungen: ein anderer Reiter geht zu.
            if (panel.section() != null && !panel.tabs().contains(panel.section())) dropPanel();
            panel.tick();
            return;
        }
        lookAtShared();
        panel.tick();
        search.tick();
        // A tab may appear or go while the map is open (a right that was given or taken).
        if (panel.section() != null && !panel.section().available()) dropPanel();
        overlays.tick();
        tiles.list();
    }

    /** Ein Reiter, den es gerade nicht mehr gibt, geht zu, bleibt aber gemerkt. */
    private void dropPanel() {
        panel.select("");
        rebuild();
    }

    /** Tells the shared map what is on screen: only that is fetched from the server, and only while this screen is open. */
    private void lookAtShared() {
        if (!SharedMap.active() || width == 0) return;
        SharedMap.look(MilosMapClient.viewedLayer(),
                Math.floorDiv((int) Math.floor(view.left()), Region.SIZE), Math.floorDiv((int) Math.floor(view.right()), Region.SIZE),
                Math.floorDiv((int) Math.floor(view.top()), Region.SIZE), Math.floorDiv((int) Math.floor(view.bottom()), Region.SIZE), true);
    }

    // ----- Zeichnen ------------------------------------------------------------------------------------------------------

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mx, int my) {
        MapStore store = MilosMapClient.store();
        GuiStyle.collectTooltips();
        g.fill(0, 0, width, height, 0xFF0E1216);
        if (store == null || noMap()) {
            drawWithoutWorld(g, mx, my);
            return;
        }
        marks.keepFollowed();
        String viewed = MilosMapClient.viewedLayer();
        String dimension = SharedMap.shown(viewed);
        tiles.listIfOther(dimension);

        long started = System.nanoTime();
        MapTextures.newFrame();
        MapTextures.pump(1_000_000L);
        double pixels = zoom() * Minecraft.getInstance().getWindow().getGuiScale();
        g.enableScissor(0, 0, width, height);
        // Ab hier liegt alles auf der Karte, bis zum popMatrix nach der Auswahl.
        view.shiftWorld(g);
        MapTerrain.Missing missing = terrain.draw(g, store, dimension, pixels);
        if (Settings.ageView) overlays.drawAges(g, viewed);
        overlays.drawTarget(g, viewed);
        overlays.drawLiveAreas(g, dimension);
        selection.draw(g);
        Features.each(feature -> feature.draw(g, this, mx, my));
        String creature = marks.draw(g, viewed, dimension, mx, my);
        selection.drawClose(g, mx, my);
        g.pose().popMatrix();
        boolean named = marks.drawHoverName(g, creature, mx, my);
        if (!named && !menu.isOpen() && !wideWindow() && (mx > 0 || my > 0) && !panel.contains(mx, my) && !search.contains(mx, my)) {
            double[] at = view.pointed(mx, my);
            BiomeLayer.drawPointed(g, font, dimension, at[0], at[1], mx, my, width, height);
        }
        g.disableScissor();
        if (!panel.contains(mx, my)) marks.findEdgeTooltip(mx, my);

        boolean wide = wideWindow();
        search.setVisible(!wide);
        if (!wide) {
            info.drawBottomLine(g, viewed, rail.left());
            info.drawInfo(g, mx, my);
            if (Settings.ageView) overlays.drawAgeLegend(g, width - 6, MapInfoBar.TOP + 20);
            layers.draw(g, mx, my);
            importBadge.draw(g, mx, my);
            search.drawBox(g, mx, my);
            drawWidget(g, search.field());
        }
        panel.draw(g, mx, my);
        drawWidgets(g);
        // Breite Fenster (Postfach) lassen die Spalte rechts frei: Der Zeichnen-Knopf gehört dazu und bleibt stehen.
        Features.each(feature -> {
            if (!wide || feature instanceof DrawingFeature) feature.drawOver(g, this, mx, my);
        });
        if (!wide) search.drawList(g, font, mx, my);
        rail.draw(g, mx, my);
        menu.draw(g, mx, my);
        info.drawToast(g);
        info.drawNotice(g);
        marks.drawEdgeTooltip(g, mx, my);
        GuiStyle.flushTooltips(g);
        Messung.karte(System.nanoTime() - started, missing.blank(), missing.coarse());
    }

    /** Without a world (from Mod Menu) there is only the window: sharing, settings and help. */
    private void drawWithoutWorld(GuiGraphicsExtractor g, int mx, int my) {
        String words = Minecraft.getInstance().level == null ? title.getString()
                : GuiStyle.text(noMap() ? "milos_map.rules.no_map" : WorldGuard.looking() ? "milos_map.screen.checking_world" : "milos_map.screen.no_world");
        int free = panel.section() == null ? width : width - panel.width() - SidePanel.RAIL - 16;
        if (font.width(words) < free) g.centeredText(font, words, free / 2, height / 2, 0xFFFFFFFF);
        panel.draw(g, mx, my);
        search.setVisible(false);
        drawWidgets(g);
        rail.draw(g, mx, my);
        info.drawNotice(g);
        GuiStyle.flushTooltips(g);
    }

    /** Ein Rahmen um die Blöcke, wahlweise mit Fläche ({@code inside} 0: ohne). */
    void frame(GuiGraphicsExtractor g, int x1, int z1, int x2, int z2, int color, int inside) {
        int left = Math.min(x1, x2), right = Math.max(x1, x2) + 1, top = Math.min(z1, z2), bottom = Math.max(z1, z2) + 1;
        if (MapViewport.CAMERA.tilt() > 0) {
            // Jede Ecke steht auf ihrem Boden; dazwischen gerade Linien, wie auf der Webseite.
            double[] a = place(left, top), b = place(left, bottom), c = place(right, bottom), d = place(right, top);
            Quads quads = new Quads(g);
            if (inside != 0) quads.area(a, b, c, d, inside);
            for (double[][] edge : new double[][][] {{a, b}, {b, c}, {c, d}, {d, a}}) DrawingFeature.segment(quads, this, edge[0], edge[1], 1, color);
            quads.draw(g);
            return;
        }
        int sx0 = (int) Math.round(screenX(left)), sx1 = (int) Math.round(screenX(right));
        int sz0 = (int) Math.round(screenZ(top)), sz1 = (int) Math.round(screenZ(bottom));
        if (inside != 0) g.fill(sx0, sz0, sx1, sz1, inside);
        g.outline(sx0, sz0, Math.max(1, sx1 - sx0), Math.max(1, sz1 - sz0), color);
    }

    // ----- What the parts of the mod see of the map ----------------------------------------------------------------------

    @Override
    public int width() { return width; }

    @Override
    public int height() { return height; }

    @Override
    public double zoom() { return MapViewport.zoom(); }

    public double centerX() { return view.centerX(); }

    public double centerZ() { return view.centerZ(); }

    @Override
    public double screenX(double blockX) { return view.screenX(blockX); }

    @Override
    public double screenZ(double blockZ) { return view.screenZ(blockZ); }

    @Override
    public double blockX(double screenX) { return view.blockX(screenX); }

    @Override
    public double blockZ(double screenZ) { return view.blockZ(screenZ); }

    @Override
    public double[] place(double blockX, double blockZ) { return view.place(blockX, Double.NaN, blockZ); }

    @Override
    public double[] place(double blockX, double y, double blockZ) { return view.place(blockX, y, blockZ); }

    @Override
    public double[] pointed(double mouseX, double mouseY) { return view.pointed(mouseX, mouseY); }

    @Override
    public void frame(GuiGraphicsExtractor g, int x1, int z1, int x2, int z2, int color) { frame(g, x1, z1, x2, z2, color, 0); }

    @Override
    public String layer() { return MilosMapClient.viewedLayer(); }

    @Override
    public String serverDimension() { return SharedMap.positionDimension(MilosMapClient.viewedLayer()); }

    @Override
    public void centerOn(double blockX, double blockZ) {
        view.centerOn(blockX, blockZ);
    }

    @Override
    public void open(String tab) {
        if (tab.equals("search")) {
            focusSearch();
            return;
        }
        panel.show(tab);
    }

    @Override
    public void closePanel() {
        if (panel.section() != null) panel.close();
    }

    @Override
    public Screen screen() { return this; }

    @Override
    public int[] middle() { return new int[] {(int) Math.floor(view.centerX()), (int) Math.floor(view.centerZ())}; }

    @Override
    public void jumpTo(String dimension, int x, int z) {
        if (!dimension.equals(Points.dimensionOf(MilosMapClient.viewedLayer()))) {
            showLayer(LayerBar.layerFor(dimension, MilosMapClient.layers(tiles.recordedLayers())));
        }
        centerBeside(x, z);
    }

    @Override
    public int[] rail(String id) { return rail.position(id); }

    @Override
    public Font font() { return font; }

    @Override
    public void toast(String words) { info.toast(words); }

    // ----- Für die Teile des Schirms -------------------------------------------------------------------------------------

    /** Ob gerade ein breites Fenster (Postfach) die Karte verdeckt. */
    boolean wideWindow() { return panel.section() != null && panel.section().wide(); }

    void add(EditBox box) {
        addRenderableWidget(box);
    }

    /** Ein Feld, das Eingaben bekommt, aber von Hand gezeichnet wird. */
    void addField(EditBox box) {
        addWidget(box);
    }

    void removeField(EditBox box) {
        removeWidget(box);
    }

    /** Das Seitenfeld zu und den Cursor ins Suchfeld (auch für den Item-Finder). */
    public void focusSearch() {
        if (panel.section() != null) panel.close();
        if (search.field() != null) setFocused(search.field());
    }

    // ----- Ebenen und Gebiete --------------------------------------------------------------------------------------------

    /** Zeigt diese Ebene der Karte. Messläufe rufen das beim Namen auf. */
    public void showLayer(String layer) {
        String dimension = Names.dimensionOf(layer);
        // Die Kacheln der alten Dimension liegen hier woanders.
        if (view.switchDimension(dimension)) tiles.forget();
        MilosMapClient.pickedLayer = layer.equals(MilosMapClient.currentLayer()) ? null : layer;
        // Unter der Erde beginnt der Regler auf deiner Höhe.
        Minecraft mc = Minecraft.getInstance();
        if (Names.isCave(layer) && CaveWatcher.underground(mc)) SharedMap.caveY(mc.player.getBlockY() + SharedMap.ABOVE_FEET);
        tiles.invalidate();
        rebuildWidgets();
    }

    /** Schneidet die Karte auf dieser Höhe auf; {@code null}: die ganze Oberfläche. Der Vergleichslauf ruft das beim Namen auf. */
    public void cutAt(Integer y) {
        if (y == null) return;
        boolean fresh = !Names.isCut(MilosMapClient.viewedLayer());
        MapStore.cutY(y);
        SharedMap.caveY(y);
        if (fresh) showLayer(Names.cutOf(Names.dimensionOf(MilosMapClient.viewedLayer())));
    }

    /** Jumps to one of your areas and selects it. */
    public void usePreset(Settings.Preset preset) {
        Settings.name = preset.name();
        Settings.pixelsPerBlock = preset.px();
        Settings.selection = new int[] {preset.x1(), preset.z1(), preset.x2(), preset.z2()};
        Settings.save();
        if (Names.isCut(preset.layer())) {
            showLayer(Names.cutOf(Names.dimensionOf(preset.layer())));
            cutAt(Names.cutAt(preset.layer()));
        } else showLayer(preset.layer());
        centerBetween(preset.layer(), preset.x1(), preset.z1(), preset.x2(), preset.z2());
    }

    /** Jumps to a live area of the map server. Its coordinates already belong to the dimension the server names. */
    public void useLiveArea(Worlds.Area area) {
        String layer = LayerBar.layerFor(area.dimension(), MilosMapClient.layers(tiles.recordedLayers()));
        showLayer(layer);
        centerBetween(layer, area.x1(), area.z1(), area.x2(), area.z2());
        double wide = Math.abs(area.x2() - area.x1()) + 1, high = Math.abs(area.z2() - area.z1()) + 1;
        view.zoomTo(Math.min(Math.max(20, width - 80) / wide, Math.max(20, height - 80) / high));
    }

    private void centerBetween(String layer, int x1, int z1, int x2, int z2) {
        view.centerOn((x1 + (double) x2) / 2, (z1 + (double) z2) / 2);
        view.dimension(Names.dimensionOf(layer));
    }

    // ----- Mouse and keys ------------------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (menu.isOpen()) {
            boolean left = e.button() == LEFT;
            if (left) menu.click(e.x(), e.y(), doubleClick);
            else menu.close();
            if (left) return true;
        }
        if (noMap()) {
            // Nur die Spalte und das Fenster; alles Kartige ist weder zu sehen noch anklickbar.
            if (e.button() == LEFT && (rail.click(e.x(), e.y()) || panel.contains(e.x(), e.y()) && panel.click(e.x(), e.y()))) return true;
            if (super.mouseClicked(e, doubleClick)) return true;
            setFocused(null);
            return true;
        }
        // The menu comes first: whatever else is laid over the screen (another mod, for example) must not swallow its clicks.
        if (e.button() == LEFT && !wideWindow() && info.unlock(e.x(), e.y())) return true;
        if (e.button() == LEFT && !wideWindow() && !panel.contains(e.x(), e.y()) && importBadge.click(e.x(), e.y())) return true;
        if (e.button() == LEFT && rail.click(e.x(), e.y())) {
            setFocused(null);
            return true;
        }
        if (e.button() == LEFT && !panel.contains(e.x(), e.y()) && info.clickClock(e.x(), e.y())) {
            setFocused(null);
            return true;
        }
        if (search.contains(e.x(), e.y())) {
            if (e.button() != LEFT) return true;
            if (!search.click(e.x(), e.y())) setFocused(search.field());
            return true;
        }
        // Nach der Suche: Ihre Trefferliste liegt über dem Höhenregler.
        if (e.button() == LEFT && !panel.contains(e.x(), e.y()) && layers.click(e.x(), e.y())) {
            setFocused(null);
            return true;
        }
        if (e.button() == LEFT && !panel.contains(e.x(), e.y()) && info.clickCoords(e.x(), e.y())) return true;
        boolean inPanel = panel.contains(e.x(), e.y());
        if (inPanel && e.button() == RIGHT && panel.back()) return true;
        if (inPanel && e.button() == MIDDLE && panel.forward()) return true;
        if (e.button() == LEFT && inPanel && panel.click(e.x(), e.y())) {
            if (!(getFocused() instanceof EditBox box && box.isMouseOver(e.x(), e.y()))) setFocused(null);
            return true;
        }
        if (e.button() == LEFT && !inPanel && selection.overClose(e.x(), e.y())) {
            GuiStyle.clickSound();
            MapSelection.clear();
            return true;
        }
        if (super.mouseClicked(e, doubleClick)) return true;
        setFocused(null); // a click elsewhere leaves a text field
        if (inPanel) return true;
        if (MilosMapClient.store() == null) return false;
        return pressMap(e);
    }

    /** Eine Taste auf der Karte selbst: Kopf, Werkzeug eines Teils der Mod, Schieben oder Aufziehen. */
    private boolean pressMap(MouseButtonEvent e) {
        boolean button = Settings.enabled && Features.all().stream().anyMatch(f -> f.overButton(this, e.x(), e.y()));
        if (e.button() == LEFT && !button && (pressedHead = marks.headAt(e.x(), e.y())) != null) {
            pressedX = e.x();
            pressedY = e.y();
            draggingMap = true;
            return true;
        }
        // Wer hier einen eigenen Knopf oder ein Fenster hat, bekommt den Klick vor den Werkzeugen der anderen.
        List<Feature> first = new ArrayList<>(Features.all());
        if (button) first.sort(Comparator.comparingInt(f -> f.overButton(this, e.x(), e.y()) ? 0 : 1));
        for (Feature feature : first) {
            if (Settings.enabled && feature.mousePressed(this, e)) {
                held = feature;
                heldButton = e.button();
                return true;
            }
        }
        if (e.button() == LEFT || e.button() == MIDDLE) {
            draggingMap = true;
            plainClick = e.button() == LEFT;
            pressedX = e.x();
            pressedY = e.y();
            return true;
        }
        if (e.button() == RIGHT) {
            selection.start(e.x(), e.y());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (e.button() == LEFT && layers.drag(e.y())) return true;
        if (e.button() == LEFT && panel.drag(e.x())) return true;
        if (held != null) {
            held.mouseDragged(this, e);
            return true;
        }
        if (draggingMap && (e.button() == LEFT || e.button() == MIDDLE)) {
            // Auf einem Kopf zählt eine zitternde Hand noch als Klick.
            if (pressedHead != null && Math.abs(e.x() - pressedX) < DRAG_FROM && Math.abs(e.y() - pressedY) < DRAG_FROM) return true;
            pressedHead = null;
            if (Math.abs(e.x() - pressedX) >= DRAG_FROM || Math.abs(e.y() - pressedY) >= DRAG_FROM) plainClick = false;
            if (marks.following() == null) view.pan(dx, dy);
            return true;
        }
        if (selection.dragging() && e.button() == RIGHT) {
            selection.dragTo(e.x(), e.y(), DRAG_FROM);
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (e.button() == LEFT && layers.release()) return true;
        if (held != null) {
            if (e.button() != heldButton) return true; // die andere Taste: das Werkzeug zieht weiter
            held.mouseReleased(this, e);
            held = null;
            return true;
        }
        boolean wasDragging = panel.release() || draggingMap || selection.dragging();
        // Die andere Taste losgelassen, während rechts noch gezogen wird: das Rechteck geht weiter.
        if (selection.dragging() && e.button() == RIGHT) selection.finish(e.x(), e.y(), menu);
        if (pressedHead != null && e.button() == LEFT) {
            GuiStyle.clickSound();
            marks.follow(pressedHead.name());
        }
        boolean taken = false;
        if (plainClick && e.button() == LEFT && Settings.enabled) {
            for (Feature feature : Features.all()) {
                if (feature.clicked(this, e.x(), e.y())) {
                    taken = true;
                    break;
                }
            }
        }
        if (!taken && plainClick && e.button() == LEFT && !selection.contains(e.x(), e.y()) && Settings.selection != null) MapSelection.clear();
        plainClick = false;
        pressedHead = null;
        draggingMap = false;
        return wasDragging || super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (scrollY == 0) return super.mouseScrolled(x, y, scrollX, scrollY);
        if (menu.isOpen()) return true;
        if (panel.contains(x, y)) { panel.scroll(scrollY); return true; }
        if (noMap()) return true;
        if (search.contains(x, y) || layers.scroll(x, y, scrollY)) return true;
        if (Settings.enabled && Features.all().stream().anyMatch(f -> f.overButton(this, x, y))) return true;
        view.zoomAt(x, y, Math.pow(1.32, scrollY));
        return true;
    }

    /** Die Fingergeste des Touchpads: {@code factor} über 1 holt näher heran, um die Stelle unter der Maus. */
    public void pinch(float factor) {
        if (!(factor > 0) || Float.isInfinite(factor)) return;
        var mc = Minecraft.getInstance();
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow()), y = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (panel.contains(x, y) || search.contains(x, y)) return;
        if (menu.isOpen()) return;
        view.zoomAt(x, y, factor);
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if (swallowChar) {
            swallowChar = false;
            return true;
        }
        return super.charTyped(e);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        swallowChar = false;
        if (noMap()) {
            if (getFocused() instanceof EditBox && e.key() == InputConstants.KEY_ESCAPE) setFocused(null);
            else if (e.key() == InputConstants.KEY_ESCAPE && panel.section() != null) panel.close();
            else if (!(getFocused() instanceof EditBox) && MilosMapClient.openKey != null && MilosMapClient.openKey.matches(e)) onClose();
            else return super.keyPressed(e);
            return true;
        }
        if (info.keyPressed(e)) return true;
        EditBox field = search.field();
        if (field != null && getFocused() == field) {
            if (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_NUMPADENTER) {
                search.enter();
                return true;
            }
            if (e.key() == InputConstants.KEY_ESCAPE) {
                search.clear();
                setFocused(null);
                return true;
            }
        }
        // In jedem anderen Textfeld heißt Esc: Feld verlassen, nicht die ganze Karte schließen.
        if (getFocused() instanceof EditBox && e.key() == InputConstants.KEY_ESCAPE) {
            setFocused(null);
            return true;
        }
        if (!(getFocused() instanceof EditBox) && MilosMapClient.searchKey != null && MilosMapClient.searchKey.matches(e)) {
            focusSearch();
            swallowChar = true;
            return true;
        }
        if (!(getFocused() instanceof EditBox)) {
            for (Feature feature : Features.all()) if (Settings.enabled && feature.keyPressed(this, e)) return true;
        }
        if (!(getFocused() instanceof EditBox) && e.key() == InputConstants.KEY_ESCAPE && closeTopmost()) return true;
        if (!(getFocused() instanceof EditBox) && MilosMapClient.openKey != null && MilosMapClient.openKey.matches(e)) { onClose(); return true; }
        return super.keyPressed(e);
    }

    /** Esc schließt zuerst, was offen über der Karte liegt. {@code false}: nichts, dann schließt es die Karte. */
    private boolean closeTopmost() {
        if (menu.isOpen()) {
            menu.close();
            if (menu.ofDrag()) MapSelection.clear();
            return true;
        }
        if (layers.close()) return true;
        if (search.open()) { search.clear(); return true; }
        if (panel.section() != null) { panel.close(); return true; }
        if (Settings.selection != null) { MapSelection.clear(); return true; }
        return false;
    }
}
