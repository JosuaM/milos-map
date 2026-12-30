package io.github.josuam.milosmap;

import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.core.Tracks;
import io.github.josuam.milosmap.daynight.DayNightFeature;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.search.MapSearch;
import io.github.josuam.milosmap.share.ShareScreen;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.Discovery;
import io.github.josuam.milosmap.panel.PicturePanel;
import io.github.josuam.milosmap.stats.StatsFeature;
import io.github.josuam.milosmap.waypoints.Points;
import net.minecraft.client.input.CharacterEvent;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.core.ChunkTimes;
import io.github.josuam.milosmap.core.EdgeMarks;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PillarStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.core.Camera3d;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.MapMenu;
import io.github.josuam.milosmap.feature.MapPoint;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.inbox.InboxPanel;
import io.github.josuam.milosmap.panel.Tabs;
import io.github.josuam.milosmap.share.CaveWatcher;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.PillarNet;
import io.github.josuam.milosmap.share.core.Caves;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import io.github.josuam.milosmap.radar.MobIcons;
import io.github.josuam.milosmap.radar.Radar;
import io.github.josuam.milosmap.radar.RadarSettings;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The overview map in the game, fullscreen. Drag with the left mouse button to move, scroll to zoom, drag with the right mouse
 * button to select a rectangle; a right click opens a small menu (rendering the rectangle starts there). Dimensions and
 * layers sit in the dropdown at the top left, the search field at the bottom left, coordinates and time at the top right.
 * The column at the right edge opens waypoints, tasks, drawing, mail and the admin tools; everything else is behind the
 * small button in the corner.
 */
public final class MapScreen extends CompatScreen implements MapView, MapSearch.Surface {
    /** The numbers of the mouse buttons come from the game: since 26.3 the left one is 1, no longer 0. */
    private static final int LEFT = InputConstants.MOUSE_BUTTON_LEFT, MIDDLE = InputConstants.MOUSE_BUTTON_MIDDLE,
            RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
    private static final int UI_TOP = 6, ICON = 20, ICON_GAP = 4, DROP_X = 6;
    /** Die Spalte rechts von unten nach oben; die Ecke darunter gehört dem kleinen Knopf für den Rest. */
    private static final List<String> RAIL = List.of("waypoints", "tasks", "draw", "inbox", "admin");
    private static final List<String> MORE = List.of("share", "help", "gallery", "stats", "settings");
    /** Die unterste Stelle der Spalte liegt so viel höher als die Ecke. */
    private static final int RAIL_LIFT = 32;
    private static final int MENU_ROW = 16, DRAG_FROM = 4;
    /** Innerer Rand für projizierte Spieler; oben und unten bleiben samt Kopfgröße und Pfeil die Bedienzeilen frei. */
    private static final int EDGE = 28, EDGE_TOP = 48, EDGE_BOTTOM = 34;
    /** Randmarken, die näher beieinander lägen, werden eine: sonst überdecken sie sich. */
    private static final int EDGE_APART = 38;
    private static final int PLAYER_ONLINE = 0xFF5AD18A, PLAYER_AFK = 0xFFD9A23A;

    /** Centre and zoom (screen pixels per block) are kept when the screen is opened again; the zoom also over a restart. */
    private static double centerX = Double.NaN, centerZ, zoom = 1.0;
    private static boolean zoomLoaded;
    /** Dimension the centre belongs to (nether coordinates are an eighth of overworld coordinates). */
    private static String centerDimension = "";
    /** Welt, zu der die Kartenmitte gehört: in einer anderen geht die Karte bei dir auf. */
    private static String centerWorld = "";

    /** Die zuletzt gefundenen Kacheln: beim nächsten Öffnen ist die Karte schon im ersten Bild da, nicht erst nach dem Suchen. */
    private static String keptFor = "";
    private static List<int[]> keptRegions = List.of();
    private static Set<String> keptShared = Set.of();
    private static List<String> keptLayers = List.of();

    /** Wem die Karte folgt (Spielername), oder {@code null}. Ziehen an der Karte beendet das. */
    private String following;
    /** Die Köpfe des letzten Bildes: zum Anklicken und für den Namen unter der Maus. */
    private final List<Head> heads = new ArrayList<>();
    private String hoveredName;
    /** Linke Taste auf einem Kopf: erst beim Loslassen ohne Ziehen wird gefolgt. */
    private Head pressedHead;
    private double pressedX, pressedY;
    /** Beim ersten Aufbau nach dem Öffnen geht die Karte bei dir auf; ein Neuaufbau (Ebene, Fenster) rührt nichts an. */
    private boolean opened;
    /** Leben samt Absorption beim letzten Takt: sinkt es, geht die Karte zu. */
    private float health;
    /** Von außen gesetzte Ansicht (Spieltest): beim nächsten Öffnen nicht auf den Spieler springen. */
    private static boolean keepView;

    private record Head(String name, int x, int z, int reach) {}

    private boolean draggingMap, draggingSelection;
    private List<int[]> regions = List.of();
    /** Map tiles that hold shared-map data ("rx/rz"): only they get the website's overview image underneath. */
    private Set<String> sharedRegions = Set.of();
    private String listedLayer = "";
    private long lastListing;
    private int listedBuilds;
    /** A folder search for the tiles is already running in the background. */
    private boolean listingRunning;
    /** Die Ebenen mit Kacheln, aus derselben Suche: je Bild nachzusehen las in jedem Bild alle Ordner. */
    private List<String> recordedLayers = List.of();
    /** Die Randmarken des Bildes und die Namen unter der Maus, am Ende über allem gezeichnet. */
    private List<List<EdgeHit>> edgeGroups = List.of();
    private String edgeTooltip;
    private final SidePanel panel = new SidePanel(this, Tabs.create());
    private final MapSearch search = new MapSearch(this);
    /** Ob der Knopf in der Ecke seine Reihe zeigt. */
    private boolean moreOpen;
    /** Die Taste, die die Suche öffnete, soll nicht im Feld landen. */
    private boolean swallowChar;
    /** Where closing leads back to (Mod Menu); {@code null}: into the game. */
    private Screen parent;
    /** The menu of a right click while it is open, and where it stands. */
    private List<MapMenu.Entry> menu = List.of();
    private int menuX, menuY, menuW;
    private MapMenu.Kind menuKind = MapMenu.Kind.FREE;
    /** Die kurze Bestätigung oben („Koordinaten kopiert“) und bis wann sie steht. */
    private String toast;
    private long toastUntil;
    /** Where the right button went down, and the selection it may replace; a short press opens the menu instead. */
    private double rightX, rightY;
    private int[] rightBefore;
    private boolean rightMoved;
    /** Das offene Menü gehört zu einem gerade gezogenen Rechteck. */
    private boolean menuOfDrag;
    /** Linke Taste auf der Karte, noch ohne zu ziehen: losgelassen wählt das die Auswahl ab. */
    private boolean plainClick;
    /** The part of the mod that took the mouse button. */
    private Feature held;
    /** Tiles whose chunk times are being read in the background. */
    private final Set<String> loadingTimes = new HashSet<>();
    /** Areas the map server takes blocks from, refreshed in {@link #tick}. */
    private Worlds.World liveWorld;
    private boolean layerOpen;

    /** Ein außerhalb liegender Spieler: seine Stelle auf dem inneren Kartenrand und seine Richtung (Länge 1). */
    private record EdgeHit(SharedMap.Player player, double x, double z, double dx, double dz) {}

    /** Sets the selection rectangle from outside (for automated tests). */
    public static void setSelection(int x1, int z1, int x2, int z2) {
        Settings.selection = new int[] {x1, z1, x2, z2};
        Settings.save();
    }

    /** Looks at a place of the current dimension from outside (for automated tests). */
    public static void lookAt(double x, double z, double pixelsPerBlock) {
        centerX = x;
        centerZ = z;
        zoom = pixelsPerBlock;
        centerDimension = Names.dimensionOf(MilosMapClient.currentLayer());
        centerWorld = MilosMapClient.worldKey();
        keepView = true;
        zoomLoaded = true;
    }

    private static void loadZoom() {
        if (zoomLoaded) return;
        zoomLoaded = true;
        try {
            double saved = Double.parseDouble(Settings.option("map.zoom", "1.0"));
            if (saved > 0 && Double.isFinite(saved)) zoom = withinZoom(saved);
        } catch (NumberFormatException e) {
            // Unlesbar: es bleibt beim Üblichen.
        }
    }

    /** As on the website: from the whole island (64 blocks per screen pixel) to 128 screen pixels per block, in the same steps. */
    private static double withinZoom(double zoom) {
        return Math.max(1 / 64.0 / windowScale(), Math.min(128.0 / windowScale(), zoom));
    }

    /** What the floating panel shows, or {@code none} (for automated tests). */
    public String section() { return panel.section() == null ? "none" : panel.section().id(); }

    /** Whether this place of the screen is covered by the floating window. */
    public boolean covered(double x, double y) { return panel.contains(x, y); }

    /** Centres a place in the part of the map that the floating window leaves free. */
    public void centerBeside(double blockX, double blockZ) {
        centerOn(blockX + (panel.section() == null ? 0 : (panel.width() + SidePanel.RAIL + 8) / 2.0 / zoom), blockZ);
    }

    /** The query of the search field (for automated tests). */
    public MapSearch search() { return search; }

    /** The tabs that can be opened, by id (for automated tests). */
    public List<String> tabs() { return panel.tabs().stream().map(PanelTab::id).toList(); }

    /** The entries of the open right-click menu (for automated tests). */
    public List<String> menu() { return menu.stream().map(MapMenu.Entry::id).toList(); }

    public static double[] center() { return new double[] {centerX, centerZ}; }

    public MapScreen() { this(""); }

    /** {@code section}: the id of the tab that is open first ({@code picture}, {@code share}, {@code settings}, …); everything else opens only the map. */
    public MapScreen(String section) {
        super(Component.translatable("milos_map.title"));
        first = section;
        loadZoom();
    }

    private String first;

    /** Where closing leads back to. */
    public void parent(Screen screen) { parent = screen; }

    /** Presses something in the panel or the menu by its id; {@code at}: where, from 0 (left) to 1 (right), for sliders. For the game test. */
    public boolean press(String id, double at) {
        for (MapMenu.Entry entry : menu) {
            if (!entry.id().equals(id)) continue;
            closeMenu();
            entry.action().run();
            return true;
        }
        if (id.equals("more")) {
            moreOpen = !moreOpen;
            return true;
        }
        if (id.startsWith("rail_")) return pressRail(id.substring(5));
        if (search.press(id)) return true;
        return panel.press(id, at);
    }

    @Override
    protected void init() {
        // Nach einer anderen Oberflächengröße gelten andere Grenzen.
        zoom = withinZoom(zoom);
        if (!opened) {
            opened = true;
            centerOnSelf();
        }
        if (regions.isEmpty() && keptFor.equals(listKey(SharedMap.shown(MilosMapClient.viewedLayer())))) {
            regions = keptRegions;
            sharedRegions = keptShared;
            recordedLayers = keptLayers;
        }
        closeMenu();
        jump = null;
        boolean wantSearch = false;
        if (first != null) {
            wantSearch = first.equals("search");
            panel.select(first);
            first = null;
        }
        panel.build(height);
        EditBox field = search.build(font);
        // Gezeichnet wird es in drawScreen, damit ein offenes Fenster darüber liegt.
        addWidget(field);
        if (wantSearch || field.isFocused()) setFocused(field);
    }

    /** Jedes Öffnen zeigt dich in der Mitte; eine angesehene andere Dimension wird dabei verlassen. */
    private void centerOnSelf() {
        Minecraft mc = Minecraft.getInstance();
        boolean sameWorld = centerWorld.equals(MilosMapClient.worldKey());
        if (keepView && sameWorld) { keepView = false; return; }
        keepView = false;
        centerWorld = MilosMapClient.worldKey();
        String current = Names.dimensionOf(MilosMapClient.currentLayer());
        if (!Names.dimensionOf(MilosMapClient.viewedLayer()).equals(current)) MilosMapClient.pickLayer(null);
        centerDimension = current;
        if (mc.player != null) {
            centerX = mc.player.getX();
            centerZ = mc.player.getZ();
        } else if (!sameWorld) centerX = Double.NaN;
    }

    @Override
    public void rebuild() {
        rebuildWidgets();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    // ----- What the parts of the mod see of the map ----------------------------------------------------------------------

    @Override
    public int width() { return width; }

    @Override
    public int height() { return height; }

    @Override
    public double zoom() { return zoom; }
    public double centerX() { return centerX; }
    public double centerZ() { return centerZ; }

    @Override
    public double screenX(double blockX) { return blockToScreenX(blockX); }

    @Override
    public double screenZ(double blockZ) { return blockToScreenZ(blockZ); }

    @Override
    public double blockX(double screenX) { return screenToBlockX(screenX); }

    @Override
    public double blockZ(double screenZ) { return screenToBlockZ(screenZ); }

    @Override
    public double[] place(double blockX, double blockZ) { return place(blockX, Double.NaN, blockZ); }

    @Override
    public double[] place(double blockX, double y, double blockZ) {
        double[] at = CAMERA.placed(blockX, blockZ, y);
        return new double[] {blockToScreenX(at[0]), blockToScreenZ(at[1])};
    }

    /** Auf welchen Block diese Stelle des Schirms zeigt; nah herangezoomt neigt sich, was hoch ist, über seine Nachbarn. */
    @Override
    public double[] pointed(double mouseX, double mouseY) { return CAMERA.pointed(screenToBlockX(mouseX), screenToBlockZ(mouseY)); }

    @Override
    public String layer() { return MilosMapClient.viewedLayer(); }

    @Override
    public String serverDimension() { return SharedMap.positionDimension(MilosMapClient.viewedLayer()); }

    @Override
    public void centerOn(double blockX, double blockZ) {
        centerX = blockX;
        centerZ = blockZ;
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
    public int[] middle() { return new int[] {(int) Math.floor(centerX), (int) Math.floor(centerZ)}; }

    @Override
    public void jumpTo(String dimension, int x, int z) {
        if (!dimension.equals(Points.dimensionOf(MilosMapClient.viewedLayer()))) {
            showLayer(layerFor(dimension, MilosMapClient.layers(recordedLayers)));
        }
        following = null;
        centerBeside(x, z);
    }

    private void focusSearch() {
        if (panel.section() != null) panel.close();
        if (search.field() != null) setFocused(search.field());
    }

    @Override
    public int[] rail(String id) {
        int slot = 0;
        for (String item : RAIL) {
            if (!railAvailable(item)) continue;
            if (item.equals(id)) return new int[] {width - SidePanel.RAIL + 2, height - 6 - ICON - RAIL_LIFT - slot * (ICON + ICON_GAP)};
            slot++;
        }
        return null;
    }

    private boolean railAvailable(String id) {
        if (id.equals("draw")) return Settings.enabled && MilosMapClient.store() != null;
        if (id.equals("stats")) return Settings.enabled && StatsFeature.offered();
        return panel.tabs().stream().anyMatch(t -> t.id().equals(id));
    }

    @Override
    public Font font() { return font; }

    void add(EditBox box) {
        addRenderableWidget(box);
    }

    void showLayer(String layer) {
        String dimension = Names.dimensionOf(layer);
        if (!dimension.equals(centerDimension)) {
            // Keep looking at the same place of the world.
            double factor = dimension.equals("minecraft_the_nether") ? 0.125 : centerDimension.equals("minecraft_the_nether") ? 8 : 1;
            centerX *= factor;
            centerZ *= factor;
            centerDimension = dimension;
            // Die Kacheln der alten Dimension liegen hier woanders.
            regions = List.of();
            sharedRegions = Set.of();
        }
        MilosMapClient.pickedLayer = layer.equals(MilosMapClient.currentLayer()) ? null : layer;
        // Unter der Erde beginnt der Regler auf deiner Höhe.
        Minecraft mc = Minecraft.getInstance();
        if (Names.isCave(layer) && CaveWatcher.underground(mc)) SharedMap.caveY(mc.player.getBlockY() + SharedMap.ABOVE_FEET);
        lastListing = 0;
        rebuildWidgets();
    }

    /** Jumps to one of your areas and selects it. */
    public void usePreset(Settings.Preset preset) {
        Settings.name = preset.name();
        Settings.pixelsPerBlock = preset.px();
        Settings.selection = new int[] {preset.x1(), preset.z1(), preset.x2(), preset.z2()};
        Settings.save();
        if (Names.isCut(preset.layer())) cutAt(Names.cutAt(preset.layer()));
        else showLayer(preset.layer());
        centerX = (preset.x1() + (double) preset.x2()) / 2;
        centerZ = (preset.z1() + (double) preset.z2()) / 2;
        centerDimension = Names.dimensionOf(preset.layer());
    }

    /** Jumps to a live area of the map server. Its coordinates already belong to the dimension the server names. */
    public void useLiveArea(Worlds.Area area) {
        String layer = layerFor(area.dimension(), MilosMapClient.layers(recordedLayers));
        showLayer(layer);
        centerX = (area.x1() + (double) area.x2()) / 2;
        centerZ = (area.z1() + (double) area.z2()) / 2;
        centerDimension = Names.dimensionOf(layer);
        double wide = Math.abs(area.x2() - area.x1()) + 1, high = Math.abs(area.z2() - area.z1()) + 1;
        double fit = Math.min(Math.max(20, width - 80) / wide, Math.max(20, height - 80) / high);
        zoom = withinZoom(fit);
    }

    /** The layer on which a dimension of the server is shown. Without a recorded Nether the roof still exists as a view for the shared map. */
    private static String layerFor(String dimension, List<String> layers) {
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

    public void selectVisibleArea() {
        setSelection((int) Math.floor(screenToBlockX(0)), (int) Math.floor(screenToBlockZ(0)),
                (int) Math.floor(screenToBlockX(width)) - 1, (int) Math.floor(screenToBlockZ(height)) - 1);
    }

    public ImageRenderer.Request request() {
        int[] s = Settings.selection;
        return new ImageRenderer.Request(s[0], s[1], s[2], s[3], Settings.pixelsPerBlock, Settings.shadowStrength, Settings.shadowLength,
                Settings.lightingOn());
    }

    private double middleX() { return width / 2.0; }

    private double middleZ() { return height / 2.0; }

    // Die Verschiebung der Karte liegt auf ganzen Bildschirmpunkten. Gerechnet wird ab einem ganzen Oberflächenpunkt, damit
    // Kacheln, Marker und Gebiete gleich runden; den Rest (unter einem Oberflächenpunkt) verschiebt {@link #shiftWorld} alles
    // gemeinsam. So rückt beim Schieben nichts gegeneinander, und jeder Block sieht immer gleich aus.

    private static double windowScale() { return Minecraft.getInstance().getWindow().getGuiScale(); }

    /** Lage des Blocks 0 in Oberflächenpunkten, auf ganze Bildschirmpunkte gerundet. */
    private double origin(double middle, double center) {
        double scale = windowScale();
        return Math.round((middle - center * zoom) * scale) / scale;
    }

    private double blockToScreenX(double b) { return Math.floor(origin(middleX(), centerX)) + b * zoom; }

    private double blockToScreenZ(double b) { return Math.floor(origin(middleZ(), centerZ)) + b * zoom; }

    private double screenToBlockX(double s) { return (s - origin(middleX(), centerX)) / zoom; }

    private double screenToBlockZ(double s) { return (s - origin(middleZ(), centerZ)) / zoom; }

    private float shiftX() { double o = origin(middleX(), centerX); return (float) (o - Math.floor(o)); }

    private float shiftZ() { double o = origin(middleZ(), centerZ); return (float) (o - Math.floor(o)); }

    /** Ab hier liegt alles auf der Karte; endet mit {@code popMatrix}. */
    private void shiftWorld(GuiGraphicsExtractor g) {
        g.pose().pushMatrix();
        g.pose().translate(shiftX(), shiftZ());
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** Die Karte füllt das ganze Fenster: Welt und Weichzeichner des Spiels dahinter sähe niemand. */
    @Override
    public void extractBackground(GuiGraphicsExtractor g) { minecraft.gui.hud.extractDeferredSubtitles(); }

    /** So oft zeichnet das Spiel die Welt hinter der Karte trotzdem: dabei baut es neue Chunks, die beim Schließen dastehen sollen. */
    private static final long WORLD_EVERY_NANOS = 250_000_000L;
    private static long worldDrawn;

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
        // Wer Schaden bekommt, muss sofort wieder ins Spiel sehen.
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            float now = mc.player.getHealth() + mc.player.getAbsorptionAmount();
            boolean hurt = now < health;
            health = now;
            if (hurt) {
                parent = null;
                onClose();
                return;
            }
        }
        lookAtShared();
        panel.tick();
        search.tick();
        // A tab may appear or go while the map is open (a right that was given or taken).
        if (panel.section() != null && !panel.section().available()) panel.close();
        liveWorld = ShareClient.currentMapWorld();
        listTiles();
    }

    /** Sucht die Kacheln der gezeigten Ebene, alle zwei Sekunden und nach jeder Änderung gleich. */
    private void listTiles() {
        long now = System.currentTimeMillis();
        String layer = SharedMap.shown(MilosMapClient.viewedLayer());
        if ((now - lastListing > 2000 || listedBuilds != SharedMap.builds() || !layer.equals(listedLayer)) && !listingRunning) {
            listedBuilds = SharedMap.builds();
            lastListing = now;
            listedLayer = layer;
            MapStore store = MilosMapClient.store();
            if (store != null) {
                // The folder search reads the disk and no longer belongs on the game thread: it stuttered the open map.
                listingRunning = true;
                String own = MilosMapClient.viewedLayer();
                // Der Schlüssel gleich jetzt: nach einem Weltwechsel während der Suche gehörte er sonst zur neuen Welt.
                String key = listKey(layer);
                Guide.WORKER.submit(() -> {
                    try {
                        List<int[]> list = store.regions(layer);
                        Set<String> shared = new HashSet<>();
                        if (layer.endsWith(MapStore.SHARED)) {
                            for (int[] r : store.regions(MapStore.sharedLayer(own))) shared.add(r[0] + "/" + r[1]);
                        }
                        List<String> recorded = store.layers();
                        Minecraft.getInstance().execute(() -> {
                            listingRunning = false;
                            recordedLayers = recorded;
                            // Inzwischen eine andere Ebene gewählt: deren Suche folgt gleich.
                            if (layer.equals(SharedMap.shown(MilosMapClient.viewedLayer()))) {
                                regions = list;
                                sharedRegions = shared;
                            }
                            keptFor = key;
                            keptRegions = list;
                            keptShared = shared;
                            keptLayers = recorded;
                        });
                    } catch (RuntimeException e) {
                        // Ein beim Lesen geänderter Ordner: die nächste Suche beginnt neu, statt nie mehr.
                        MilosMapClient.LOG.warn("Could not list the map tiles", e);
                        Minecraft.getInstance().execute(() -> listingRunning = false);
                    }
                });
            }
        }
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseXNow, int mouseYNow) {
        int mx = mouseXNow, my = mouseYNow;
        MapStore store = MilosMapClient.store();
        GuiStyle.collectTooltips();
        g.fill(0, 0, width, height, 0xFF0E1216);
        if (store == null) {
            // Without a world (from Mod Menu) there is only the window: sharing, settings and help.
            String words = Minecraft.getInstance().level == null ? title.getString() : text(WorldGuard.looking() ? "milos_map.screen.checking_world" : "milos_map.screen.no_world");
            int free = panel.section() == null ? width : width - panel.width() - SidePanel.RAIL - 16;
            if (font.width(words) < free) g.centeredText(font, words, free / 2, height / 2, 0xFFFFFFFF);
            panel.draw(g, mx, my);
            search.setVisible(false);
            drawWidgets(g);
            drawRail(g, mx, my);
            GuiStyle.flushTooltips(g);
            return;
        }
        String viewed = MilosMapClient.viewedLayer();
        String dimension = SharedMap.shown(viewed);
        if (!dimension.equals(listedLayer)) listTiles();
        followPlayer(viewed);

        long started = System.nanoTime();
        int blank = 0, coarse = 0, building = 0;
        MapTextures.newFrame();
        MapTextures.pump(1_000_000L);
        double pixels = zoom * Minecraft.getInstance().getWindow().getGuiScale();
        g.enableScissor(0, 0, width, height);
        int lod = tileLod(pixels);
        double left = screenToBlockX(0), right = screenToBlockX(width);
        double topEdge = screenToBlockZ(0), bottomEdge = screenToBlockZ(height);
        List<int[]> shown = new ArrayList<>();
        for (int[] r : regions) {
            double x0 = r[0] * (double) Region.SIZE, z0 = r[1] * (double) Region.SIZE;
            if (x0 <= right && x0 + Region.SIZE >= left && z0 <= bottomEdge && z0 + Region.SIZE >= topEdge) shown.add(r);
        }
        double viewX = (left + right) / 2, viewZ = (topEdge + bottomEdge) / 2;
        shown.sort((a, b) -> {
            double da = distance((a[0] + 0.5) * Region.SIZE - viewX, (a[1] + 0.5) * Region.SIZE - viewZ);
            double db = distance((b[0] + 0.5) * Region.SIZE - viewX, (b[1] + 0.5) * Region.SIZE - viewZ);
            return Double.compare(da, db);
        });
        shiftWorld(g);
        beginWorld(g);
        drawWebOverviews(g, dimension, shown, left, right, topEdge, bottomEdge);
        for (int[] r : shown) {
            int x0 = r[0] * Region.SIZE - anchorX, z0 = r[1] * Region.SIZE - anchorZ, size = Region.SIZE;
            MapTextures.Tex tex = MapTextures.get(store, dimension, r[0], r[1], lod);
            // The website's overview image underneath: no bare gray square while the tile itself is still being built.
            Identifier over = sharedRegions.contains(r[0] + "/" + r[1])
                    ? MapTextures.overview(dimension, r[0], r[1], pixels <= 2 || tex == null) : null;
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
            CAMERA.reset();
            coarse += drawPieces(g, store, dimension, left, right, topEdge, bottomEdge, pixels);
        }
        noteLoading(building);
        BiomeLayer.drawBorders(g, dimension, left, right, topEdge, bottomEdge, anchorX, anchorZ, zoom);
        // Nacht auf der Karte: nur die Kartenbilder werden dunkler, Marker und Köpfe kommen danach. Wo etwas leuchtet
        // (Fackeln, Laternen, Lava), bleibt die Karte hell. Weit herausgezoomt wären die Lichter kleiner als ein Bildpunkt.
        Long clock = DayNightFeature.ticks(this);
        float dark = clock == null ? 0 : DayNightFeature.darkness(clock);
        int shade = Math.round(dark * 255), tone = 0xFF000000 | shade * 0x010101;
        boolean lamps = shade > 0 && pixels >= 0.25 && Settings.lightingOn();
        // Erst ab einem halben Bildpunkt je Block: Weiter draußen wären es hunderte Bilder und nur noch Rauschen.
        boolean spawns = Settings.spawnLight() && pixels >= 0.5 && !Names.dimensionOf(dimension).equals("minecraft_the_nether");
        if (lamps || spawns) NightVeil.newFrame();
        if (lamps) {
            for (int rz = (int) Math.floor(topEdge / Region.SIZE); rz * (double) Region.SIZE <= bottomEdge; rz++) {
                for (int rx = (int) Math.floor(left / Region.SIZE); rx * (double) Region.SIZE <= right; rx++) {
                    int x0 = rx * Region.SIZE - anchorX, z0 = rz * Region.SIZE - anchorZ;
                    Identifier veil = NightVeil.get(store, dimension, rx, rz);
                    if (veil != null) Compat.darken(g, veil, x0, z0, Region.SIZE, Region.SIZE, NightVeil.SIDE, NightVeil.SIDE, tone);
                    else Compat.darken(g, NightVeil.plain(), x0, z0, Region.SIZE, Region.SIZE, 1, 1, tone);
                }
            }
        }
        if (spawns) {
            for (int[] r : shown) {
                Identifier mark = NightVeil.spawn(store, dimension, r[0], r[1]);
                if (mark != null) Compat.blit(g, mark, r[0] * Region.SIZE - anchorX, r[1] * Region.SIZE - anchorZ, Region.SIZE, Region.SIZE, Region.SIZE, Region.SIZE);
            }
        }
        g.pose().popMatrix();
        if (shade > 0 && !lamps) Compat.darken(g, NightVeil.plain(), 0, 0, width, height, 1, 1, tone);
        // Die räumliche Karte liegt über der flachen und dunkelt selbst: So bleibt das Licht einer Laterne an ihrem Platz.
        if (raised) coarse += drawRaised(g, store, dimension, pixels, dark);
        BiomeLayer.fetch(dimension, left, right, topEdge, bottomEdge);
        fetchPillars(store, dimension, left, right, topEdge, bottomEdge, pixels);
        BiomeLayer.drawFineBorders(g, this, dimension, left, right, topEdge, bottomEdge, raised);
        BiomeLayer.drawNames(g, this, dimension, left, right, topEdge, bottomEdge);
        if (Settings.ageView) drawAges(g, viewed);
        drawTarget(g, viewed);
        drawLiveAreas(g, dimension);

        // Selection rectangle
        int[] sel = Settings.selection;
        if (sel != null) {
            frame(g, sel[0], sel[1], sel[2], sel[3], 0xFF40A0FF, 0x3340A0FF);
        }

        Features.each(feature -> feature.draw(g, this, mx, my));
        edgeTooltip = null;
        heads.clear();
        hoveredName = null;
        String creature = drawCreatures(g, viewed, mx, my);
        drawOthers(g, viewed);

        // You, with your own head
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && Names.dimensionOf(dimension).equals(Names.dimensionOf(MilosMapClient.currentLayer()))) {
            Vec3 here = mc.player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            // Unter einem Dach oder in der Luft zählt deine Höhe, nicht die des obersten Blocks. Unter der Netherdecke sagt sie nichts.
            double[] seenAt = mc.level != null && mc.level.dimensionType().hasCeiling() ? place(here.x, here.z) : place(here.x, here.y, here.z);
            double hx = seenAt[0], hz = seenAt[1];
            int px = (int) Math.round(hx), pz = (int) Math.round(hz);
            g.pose().pushMatrix();
            g.pose().translate((float) (hx - px), (float) (hz - pz));
            rim(g, px, pz, 0xFFFFFFFF);
            PlayerFaceExtractor.extractRenderState(g, mc.player.getSkin(), px - 3, pz - 3, 6);
            g.pose().popMatrix();
            heads.add(new Head(mc.getUser().getName(), px, pz, 6));
        }
        drawSelectionClose(g, mx, my);
        g.pose().popMatrix();
        for (Head head : heads) if (Math.abs(mx - head.x()) <= head.reach() && Math.abs(my - head.z()) <= head.reach()) hoveredName = head.name();
        if (hoveredName != null && !panel.contains(mx, my)) drawName(g, hoveredName);
        else if (creature != null && !panel.contains(mx, my)) GuiStyle.tooltip(g, font, creature, mx + 8, my + 8, width, height);
        g.disableScissor();
        if (!panel.contains(mx, my)) findEdgeTooltip(mx, my);

        boolean wide = panel.section() != null && panel.section().wide();
        search.setVisible(!wide);
        if (!wide) {
            drawBottomLine(g, mx, my, viewed);
            drawInfo(g, mx, my);
            drawLayerDropdown(g, mx, my);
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
        drawRail(g, mx, my);
        drawMenu(g, mx, my);
        drawToast(g);
        if (edgeTooltip != null) GuiStyle.tooltip(g, font, edgeTooltip, mx + 8, my + 8, width, height);
        GuiStyle.flushTooltips(g);
        Messung.karte(System.nanoTime() - started, blank, coarse);
    }

    @Override
    public void toast(String words) {
        toast = words;
        toastUntil = System.currentTimeMillis() + 2500;
    }

    /** Die Bestätigung, die zuletzt gezeigt wurde (Spieltest). */
    public String toasted() { return toast; }

    private void drawToast(GuiGraphicsExtractor g) {
        if (toast == null || System.currentTimeMillis() > toastUntil) return;
        // Neben einem offenen Fenster, nicht darauf.
        int free = panel.section() == null ? width : width - panel.width() - SidePanel.RAIL - 8;
        int w = font.width(toast) + 12, x = Math.max(2, (free - w) / 2);
        GuiStyle.panel(g, x, 46, w, 16);
        g.text(font, toast, x + 6, 50, GuiStyle.GOOD);
    }

    /** So viele Kacheln fehlen noch, und seit wann sich daran zuletzt etwas geändert hat. */
    private int loading;
    private long loadingSince, loadingMoved;

    private void noteLoading(int missing) {
        long now = System.currentTimeMillis();
        if (missing != loading) loadingMoved = now;
        if (loading == 0) loadingSince = now;
        loading = missing;
    }

    /** Warum die Karte gerade noch nicht fertig aussieht; leer, wenn nichts zu erklären ist. */
    private String mapState(String viewed) {
        if (SharedMap.active()) {
            String problem = SharedMap.problem();
            if (!SharedMap.live()) return text(problem != null ? problem : "milos_map.screen.syncing");
            if ("milos_map.shared.limit".equals(problem)) return text(problem);
        }
        long now = System.currentTimeMillis();
        // Kurzes Nachladen beim Schieben sagt nichts; was sich nicht mehr bewegt, kommt auch nicht.
        if (loading > 0 && now - loadingSince > 700 && now - loadingMoved < 5000) {
            return Component.translatable("milos_map.screen.loading", loading).getString();
        }
        return Names.isCut(viewed) ? text("milos_map.screen.cut_hint") : "";
    }

    private void drawBottomLine(GuiGraphicsExtractor g, int mx, int my, String viewed) {
        String statusText = MilosMapClient.renderLine().getString();
        Component guide = Guide.line();
        String first = !statusText.isEmpty() ? statusText : ShareClient.inLobby() ? text("milos_map.screen.lobby") : guide != null ? guide.getString() : mapState(viewed);
        int color = !statusText.isEmpty() ? MilosMapClient.rendering ? 0xFFFFD060 : MilosMapClient.renderFailed ? 0xFFE0A0A0 : 0xFFA0D0A0
                : guide != null && !ShareClient.inLobby() ? 0xFFFF9090 : 0xFFB0C0D0;
        if (following != null) {
            String words = font.plainSubstrByWidth(Component.translatable("milos_map.screen.following", following).getString(), width - 16);
            int w = font.width(words) + 10, x = (width - w) / 2;
            g.fill(x, 30, x + w, 44, 0xC0000000);
            g.text(font, words, x + 5, 33, 0xFF80E090);
        }
        int from = MapSearch.LEFT + MapSearch.WIDTH + 4, room = width - from - SidePanel.RAIL - 8;
        first = font.plainSubstrByWidth(first, Math.max(20, room));
        int y = height - 17;
        // Eine eigene Zeile: Mini bleibt an, andere Meldungen kommen und gehen.
        if (Settings.mini) {
            String mini = font.plainSubstrByWidth(text("milos_map.screen.mini"), Math.max(20, room));
            g.fill(from, y - 16, from + 8 + font.width(mini), y - 4, 0xB0000000);
            g.outline(from, y - 16, font.width(mini) + 8, 12, 0x60505050);
            g.text(font, mini, from + 4, y - 14, 0xFFFFD060);
        }
        if (!first.isEmpty()) {
            int w = font.width(first) + 8;
            g.fill(from, y - 2, from + w, y + 10, 0xB0000000);
            g.outline(from, y - 2, w, 12, 0x60505050);
            g.text(font, first, from + 4, y, color);
        }
    }

    /** Wo „Tag“/„Nacht“ und die Uhrzeit zuletzt standen: linke und rechte Kante, beide 0, wenn nicht gezeigt. */
    private final int[] dayWord = new int[2], dayClock = new int[2];

    /** Die Koordinaten oben: linke und rechte Kante, und das Feld, solange man sie bearbeitet. */
    private final int[] coordsAt = new int[2];
    private EditBox jump;

    /** Ein Klick auf die Koordinaten macht sie zum Eingabefeld, vorbelegt mit der Mitte der Karte. */
    private boolean clickCoords(double x, double y) {
        if (jump != null && jump.isMouseOver(x, y)) return false;
        endJump();
        if (y < UI_TOP || y >= UI_TOP + 16 || x < coordsAt[0] || x >= coordsAt[1] || panel.section() != null && panel.section().wide()) return false;
        jump = new EditBox(font, coordsAt[0], UI_TOP + 4, coordsAt[1] - coordsAt[0], 10, Component.translatable("milos_map.screen.jump"));
        jump.setBordered(false);
        jump.setMaxLength(32);
        jump.setValue((int) Math.floor(centerX) + " ~ " + (int) Math.floor(centerZ));
        jump.moveCursorToEnd(false);
        jump.setHighlightPos(0);
        addWidget(jump);
        setFocused(jump);
        GuiStyle.clickSound();
        return true;
    }

    private void endJump() {
        if (jump == null) return;
        if (getFocused() == jump) setFocused(null);
        removeWidget(jump);
        jump = null;
    }

    /** „X Z“ oder „X Y Z“; eine Tilde {@code ~} lässt die Achse, wie sie ist (wie in Minecraft). */
    private void jumpTyped() {
        List<String> found = new ArrayList<>();
        for (String part : jump.getValue().trim().split("[,\\s]+")) {
            if (part.equals("~") || part.matches("-?\\d{1,8}")) found.add(part);
        }
        if (found.size() < 2) return;
        var player = Minecraft.getInstance().player;
        Integer x = axis(found.get(0), player == null ? null : player.getBlockX());
        Integer z = axis(found.get(found.size() - 1), player == null ? null : player.getBlockZ());
        if (x == null || z == null) return;
        following = null;
        centerBeside(x, z);
        endJump();
    }

    private static Integer axis(String word, Integer current) {
        if (word.equals("~")) return current;
        try {
            return Integer.parseInt(word);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Ein Klick oben rechts auf „Tag“/„Nacht“ oder die Uhrzeit. */
    private boolean clickClock(double x, double y) {
        if (y < UI_TOP || y >= UI_TOP + 16 || panel.section() != null && panel.section().wide()) return false;
        Long ticks = DayNightFeature.ticks(this);
        if (ticks == null) return false;
        if (x >= dayWord[0] && x < dayWord[1]) DayNightFeature.flip(ticks);
        else if (x >= dayClock[0] && x < dayClock[1]) DayNightFeature.toggleFollow(ticks);
        else return false;
        GuiStyle.clickSound();
        return true;
    }

    /** Oben rechts nur kurz: Koordinaten (unter der Maus, sonst deine), Tag oder Nacht und die Uhrzeit. */
    private void drawInfo(GuiGraphicsExtractor g, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        boolean onMap = !panel.contains(mx, my) && !search.contains(mx, my);
        double[] at = pointed(mx, my);
        int blockX = (int) Math.floor(at[0]), blockZ = (int) Math.floor(at[1]);
        if ((mx <= 0 && my <= 0 || !onMap) && mc.player != null) {
            blockX = mc.player.getBlockX();
            blockZ = mc.player.getBlockZ();
        }
        String words = "X " + blockX + "  Z " + blockZ;
        if (mc.player != null && (mx <= 0 && my <= 0 || !onMap)) words = "X " + blockX + "  Y " + mc.player.getBlockY() + "  Z " + blockZ;
        ChunkTimes times = MilosMapClient.times();
        String viewed = MilosMapClient.viewedLayer();
        if (onMap && times != null && Settings.seenShown()) {
            // When you saw it is known for your own layer only, never for "with the shared map on top".
            int[] tile = loadedTimes(times, viewed, Math.floorDiv(blockX, Region.SIZE), Math.floorDiv(blockZ, Region.SIZE));
            int when = tile == null ? 0 : tile[Math.floorMod(blockZ >> 4, ChunkTimes.SIDE) * ChunkTimes.SIDE + Math.floorMod(blockX >> 4, ChunkTimes.SIDE)];
            if (when != 0) words = Component.translatable("milos_map.screen.seen", MilosMapClient.clock(when)).getString() + "  " + words;
        }
        Long ticks = DayNightFeature.ticks(this);
        String word = ticks == null ? "" : text(DayNightFeature.shownNight(ticks) ? "milosmap_daynight.short.night" : "milosmap_daynight.short.day");
        String time = ticks == null ? "" : DayNightFeature.clock(ticks);
        int w = font.width(words) + 10 + (ticks == null ? 0 : font.width(word) + font.width(time) + 16);
        int x = width - w - 6;
        g.fill(x, UI_TOP, x + w, UI_TOP + 16, 0x90101010);
        g.outline(x, UI_TOP, w, 16, 0x80808080);
        coordsAt[0] = x + 5;
        coordsAt[1] = x + 5 + font.width(words);
        if (jump == null) {
            boolean over = inside(mx, my, coordsAt[0], UI_TOP, coordsAt[1] - coordsAt[0], 16);
            g.text(font, words, x + 5, UI_TOP + 4, over ? 0xFFFFD060 : GuiStyle.WHITE);
        } else {
            jump.setPosition(x + 5, UI_TOP + 4);
            jump.setWidth(coordsAt[1] - coordsAt[0]);
            drawWidget(g, jump);
        }
        dayWord[0] = dayWord[1] = dayClock[0] = dayClock[1] = 0;
        if (ticks == null) return;
        dayWord[0] = x + 13 + font.width(words);
        dayWord[1] = dayWord[0] + font.width(word);
        dayClock[0] = dayWord[1] + 8;
        dayClock[1] = dayClock[0] + font.width(time);
        clockWord(g, word, dayWord, mx, my, DayNightFeature.shownNight(ticks) != DayNightFeature.night(ticks));
        clockWord(g, time, dayClock, mx, my, DayNightFeature.held());
    }

    /** Ein anklickbares Wort der Uhr, durchgestrichen, wenn es nicht zur Zeit im Spiel passt. */
    private void clockWord(GuiGraphicsExtractor g, String word, int[] at, int mx, int my, boolean struck) {
        boolean hovered = mx >= at[0] && mx < at[1] && my >= UI_TOP && my < UI_TOP + 16;
        int color = hovered ? 0xFFFFD060 : struck ? 0xFFA0A0A0 : GuiStyle.WHITE;
        g.text(font, word, at[0], UI_TOP + 4, color);
        if (struck) g.fill(at[0], UI_TOP + 7, at[1], UI_TOP + 8, color);
    }

    /** Kartenstücke, die noch nicht gebaut sind: das Übersichtsbild der Webseite steht schon da. */
    private void drawWebOverviews(GuiGraphicsExtractor g, String dimension, List<int[]> built, double left, double right, double top, double bottom) {
        if (!SharedMap.active() || !dimension.endsWith(MapStore.SHARED)) return;
        int fromX = Math.floorDiv((int) Math.floor(left), Region.SIZE), toX = Math.floorDiv((int) Math.floor(right), Region.SIZE);
        int fromZ = Math.floorDiv((int) Math.floor(top), Region.SIZE), toZ = Math.floorDiv((int) Math.floor(bottom), Region.SIZE);
        if ((long) (toX - fromX + 1) * (toZ - fromZ + 1) > SharedMap.MOST_OVERVIEWS_IN_VIEW) return;
        Set<Long> have = new HashSet<>();
        for (int[] r : built) have.add((long) r[0] << 32 | r[1] & 0xFFFFFFFFL);
        for (int rz = fromZ; rz <= toZ; rz++) {
            for (int rx = fromX; rx <= toX; rx++) {
                if (have.contains((long) rx << 32 | rz & 0xFFFFFFFFL) || SharedMap.overview(dimension, rx, rz) == null) continue;
                Identifier over = MapTextures.overview(dimension, rx, rz, true);
                if (over != null) Compat.blit(g, over, rx * Region.SIZE - anchorX, rz * Region.SIZE - anchorZ, Region.SIZE, Region.SIZE,
                        MapTextures.OVERVIEW, MapTextures.OVERVIEW);
            }
        }
    }

    /** Tells the shared map what is on screen: only that is fetched from the server, and only while this screen is open. */
    private void lookAtShared() {
        if (!SharedMap.active() || width == 0) return;
        SharedMap.look(MilosMapClient.viewedLayer(),
                Math.floorDiv((int) Math.floor(screenToBlockX(0)), Region.SIZE), Math.floorDiv((int) Math.floor(screenToBlockX(width)), Region.SIZE),
                Math.floorDiv((int) Math.floor(screenToBlockZ(0)), Region.SIZE), Math.floorDiv((int) Math.floor(screenToBlockZ(height)), Region.SIZE), true);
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
            Compat.blit(g, id, bx * side - anchorX, bz * side - anchorZ, side, side, side * px, side * px);
        }
        return missing;
    }

    /** Die Stücke dieses Bereichs, das mittlere zuerst. */
    private List<int[]> inwards(int x1, int z1, int x2, int z2, double viewX, double viewZ) {
        List<int[]> pieces = new ArrayList<>();
        for (int bz = z1; bz <= z2; bz++) for (int bx = x1; bx <= x2; bx++) pieces.add(new int[] {bx, bz});
        pieces.sort((a, b) -> Double.compare(distance(a[0] + 0.5 - viewX, a[1] + 0.5 - viewZ), distance(b[0] + 0.5 - viewX, b[1] + 0.5 - viewZ)));
        return pieces;
    }

    /** Die Kamera der räumlichen Karte; ist sie flach, liegt alles an seinem Platz. */
    private static final Camera3d CAMERA = new Camera3d();
    private ReliefPainter painter;

    /** Noch näher: die Blöcke räumlich, wie auf der Webseite. Liefert, wie viele sichtbare Stücke noch fehlen. */
    private int drawRaised(GuiGraphicsExtractor g, MapStore store, String layer, double pixels, float dark) {
        var window = Minecraft.getInstance().getWindow();
        double scale = windowScale(), midX = screenToBlockX(middleX()), midZ = screenToBlockZ(middleZ());
        // Tieferes als die Ebene der Kamera rückt vom Rand herein: Ringsum gehört so viel mehr dazu.
        double farX = width / 2.0 / zoom * CAMERA.reach(), farZ = height / 2.0 / zoom * CAMERA.reach();
        int px = MapBridge.detailPx(pixels), side = MapTextures.pieceBlocks(px), missing = 0;
        List<ReliefPainter.Placed> pieces = new ArrayList<>();
        List<Camera3d.Field> fields = new ArrayList<>();
        for (int[] at : inwards(Math.floorDiv((int) Math.floor(midX - farX), side), Math.floorDiv((int) Math.floor(midZ - farZ), side),
                Math.floorDiv((int) Math.floor(midX + farX), side), Math.floorDiv((int) Math.floor(midZ + farZ), side), midX / side, midZ / side)) {
            ReliefPainter.Piece piece = MapTextures.raised(store, layer, at[0], at[1], px);
            if (piece == null) {
                missing++;
                continue;
            }
            pieces.add(new ReliefPainter.Placed(piece, at[0] * side, at[1] * side));
            fields.add(new Camera3d.Field(at[0] * side, at[1] * side, piece.mesh));
        }
        int wide = window.getWidth(), high = window.getHeight();
        CAMERA.fields(fields);
        CAMERA.follow(midX, midZ, pixels, wide, high, wide, high, dark, System.nanoTime() / 1_000_000);
        if (painter == null) painter = new ReliefPainter();
        float right = (float) (wide / scale), bottom = (float) (high / scale);
        painter.draw(g, pieces, CAMERA, new ReliefPainter.View(midX, midZ, pixels, 0, wide, high, middleX() * scale, middleZ() * scale, Camera3d.plants(pixels, high)),
                new float[] {0, 0, 0, bottom, right, bottom, right, 0}, 0, 0, right, bottom, new ScreenRectangle(0, 0, width, height));
        return missing;
    }

    /** Holt nebenbei die echten Blöcke, die andere gesehen haben: wo die Karte räumlich ist, und unter einem Schnitt. */
    private static void fetchPillars(MapStore store, String layer, double left, double right, double top, double bottom, double pixels) {
        if (!layer.endsWith(MapStore.SHARED) || !Names.isCut(layer) && !Settings.reliefShown(pixels, Minecraft.getInstance().getWindow().getHeight())) return;
        String dim = PillarStore.dimensionOf(layer), web[] = SharedMap.webSources();
        if (dim != null) PillarNet.look(store, dim, web == null ? "" : web[2], left, right, top, bottom);
    }

    /** Ganzer Block, auf den sich die Kacheln beim Zeichnen beziehen. */
    private int anchorX, anchorZ;

    /**
     * Ab hier wird in Blöcken gezeichnet, relativ zum Anker. Die Kacheln behalten so beim Bewegen und Zoomen ihre Lage
     * zueinander; einzeln auf ganze Bildpunkte gerundet rückten sie gegeneinander.
     */
    private void beginWorld(GuiGraphicsExtractor g) {
        anchorX = (int) Math.floor(centerX);
        anchorZ = (int) Math.floor(centerZ);
        g.pose().pushMatrix();
        g.pose().translate((float) blockToScreenX(anchorX), (float) blockToScreenZ(anchorZ));
        g.pose().scale((float) zoom, (float) zoom);
    }

    /** Ein Bildpunkt einer Kachel darf höchstens so viele Bildschirmpunkte breit sein; darüber sieht die Karte grob aus. */
    private static final double COARSEST = 1.25;

    /**
     * Blöcke je Bildpunkt einer Kachel (1, 2, 4, 8 oder 16) bei {@code pixels} Bildschirmpunkten je Block. Gemessen am
     * Bildschirm, nicht an der Oberflächengröße des Spiels: sonst ist das Bild bei großer Oberfläche viel gröber als nötig.
     */
    static int tileLod(double pixels) {
        int lod = 1;
        while (lod < 16 && pixels * lod * 2 <= COARSEST) lod <<= 1;
        return lod;
    }

    private static double distance(double dx, double dz) {
        return dx * dx + dz * dz;
    }

    private static String listKey(String layer) {
        return MilosMapClient.worldKey() + "|" + layer;
    }

    /** So viele Bildpunkte an scharfen Stücken liegen bei geschlossener Karte höchstens bereit. */
    private static final long WARM_PIXELS = 16L << 20;

    /**
     * Die Stücke, die die Karte beim Öffnen rund um dich zeigen würde, beim zuletzt genutzten Zoom. Nah herangezoomt
     * nicht: dort sind es große Bilder, deren Hochladen beim Spielen ruckeln könnte, und wenige, die schnell gezeichnet sind.
     */
    static void warmPieces(MapStore store, String layer, double x, double z) {
        loadZoom();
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

    /** Die Rahmen der Gebiete („Insel Ozean“ …) sind aus, bis sie bei „Verbinden“ eingeschaltet werden. */
    public static boolean areaFrames() {
        return "on".equals(Settings.option("areas.frames", "off"));
    }

    /**
     * The areas the server takes blocks from: a green frame and, when there is room, their name. Erst sichtbar, wenn so weit herausgezoomt
     * ist, dass das Gebiet ungefähr ins Bild passt; nah dran wären es nur eine einzelne Linie und ein Name, der am Rand klebt.
     */
    private void drawLiveAreas(GuiGraphicsExtractor g, String layer) {
        Worlds.World world = liveWorld;
        if (world == null || !areaFrames()) return;
        double fine = Minecraft.getInstance().getWindow().getGuiScale();
        for (Worlds.Area area : world.areas()) {
            if (!areaOnLayer(area, layer) || nested(area, world.areas())) continue;
            int left = Math.min(area.x1(), area.x2()), top = Math.min(area.z1(), area.z2());
            double wide = (Math.abs(area.x2() - area.x1()) + 1) * zoom, high = (Math.abs(area.z2() - area.z1()) + 1) * zoom;
            if (wide > width * AREA_FITS || high > height * AREA_FITS) continue;
            // Auf Bildschirmpunkte genau und mit dem Bruchteil der Karte: Auf ganze Oberflächenpunkte gerundet zitterte der Rahmen beim Ziehen.
            g.pose().pushMatrix();
            g.pose().translate(shiftX(), shiftZ());
            if (CAMERA.tilt() > 0) {
                frame(g, area.x1(), area.z1(), area.x2(), area.z2(), 0xFF40E090);
            } else {
                g.pose().translate((float) (Math.round(blockToScreenX(left) * fine) / fine), (float) (Math.round(blockToScreenZ(top) * fine) / fine));
                g.outline(0, 0, Math.max(1, (int) Math.round(wide)), Math.max(1, (int) Math.round(high)), 0xFF40E090);
            }
            g.pose().popMatrix();
            if (!area.name().isEmpty() && wide > font.width(area.name()) + 8 && high > 14) {
                double[] corner = place(left, top);
                g.pose().pushMatrix();
                g.pose().translate((float) (Math.round((corner[0] + shiftX()) * fine) / fine), (float) (Math.round((corner[1] + shiftZ()) * fine) / fine));
                g.fill(2, 2, font.width(area.name()) + 8, 13, 0xC0000000);
                g.text(font, area.name(), 5, 4, 0xFF80E090);
                g.pose().popMatrix();
            }
        }
    }

    /** So viel größer als das Bild darf ein Gebiet sein, damit sein Rahmen gezeigt wird. */
    private static final double AREA_FITS = 1.25;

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

    /** Kreaturen um dich, nur auf deiner Ebene und nah genug herangezoomt; gibt den Namen unter der Maus zurück. */
    private String drawCreatures(GuiGraphicsExtractor g, String layer, int mouseX, int mouseY) {
        if (!RadarSettings.onMap() || zoom < 0.5 || !Names.dimensionOf(layer).equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        int size = RadarSettings.size();
        String under = null;
        for (Radar.Spot spot : Radar.around()) {
            double[] at = place(spot.x(), spot.entity().getY(), spot.z());
            int x = (int) Math.round(at[0]), z = (int) Math.round(at[1]);
            if (x < 0 || x > width || z < 0 || z > height) continue;
            g.pose().pushMatrix();
            g.pose().translate(x, z);
            MobIcons.draw(g, spot, size);
            g.pose().popMatrix();
            if (Math.abs(mouseX - x) <= 3 && Math.abs(mouseY - z) <= 3) under = spot.entity().getDisplayName().getString();
        }
        return under;
    }

    /**
     * Die anderen Spieler der Karte: sichtbar wie bisher mit Kopf und Name; außerhalb des Ausschnitts als kleine,
     * gruppierbare Randmarke. Die Liste kommt schon rechtegeprüft vom Kartenserver, die Randlogik erweitert keine Sichtbarkeit.
     */
    private void drawOthers(GuiGraphicsExtractor g, String layer) {
        edgeGroups = List.of();
        Minecraft mc = Minecraft.getInstance();
        // The name the map server gives the dimension, with the world prefix if the world has one.
        String dimension = SharedMap.positionDimension(layer), me = mc.getUser().getName();
        List<SharedMap.Player> shared = SharedMap.players();
        if (dimension == null || shared.isEmpty() || ServerRules.blocked(ServerRules.Block.PLAYERS)) return;
        List<SharedMap.Player> all = new ArrayList<>(shared);
        all.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        List<EdgeHit> outside = new ArrayList<>();
        Map<String, Vec3> near = MapBridge.inSight(dimension);
        for (SharedMap.Player other : all) {
            if (!other.dimension().equals(dimension) || other.name().equalsIgnoreCase(me)) continue;
            // In Sichtweite zählt, was der Client selbst sieht; sonst wird zwischen den Meldungen gerechnet.
            Vec3 seen = near.get(other.name().toLowerCase(Locale.ROOT));
            Tracks.Point at = seen != null ? new Tracks.Point(seen.x, seen.z) : SharedMap.position(other);
            double[] in = seen != null ? place(at.x(), seen.y, at.z()) : place(at.x(), at.z());
            double bx = in[0], bz = in[1];
            int x = (int) Math.round(bx), z = (int) Math.round(bz);
            if (x >= 0 && x <= width && z >= 0 && z <= height) {
                g.pose().pushMatrix();
                g.pose().translate((float) (bx - x), (float) (bz - z));
                drawVisiblePlayer(g, other, x, z);
                g.pose().popMatrix();
                continue;
            }
            EdgeHit hit = edgeHit(other, bx, bz);
            if (hit != null) outside.add(hit);
        }
        edgeGroups = EdgeMarks.group(outside, EdgeHit::x, EdgeHit::z, EDGE_APART);
        g.pose().pushMatrix();
        g.pose().translate(-shiftX(), -shiftZ());
        for (List<EdgeHit> group : edgeGroups) drawEdgeGroup(g, group);
        g.pose().popMatrix();
    }

    /** Spieler im sichtbaren Ausschnitt: ein kleiner Kopf an der echten Position; der Name erscheint erst unter der Maus. */
    private void drawVisiblePlayer(GuiGraphicsExtractor g, SharedMap.Player other, int x, int z) {
        rim(g, x, z, other.afk() ? PLAYER_AFK : PLAYER_ONLINE);
        MapBridge.head(g, other.name(), x - 3, z - 3, 6);
        heads.add(new Head(other.name(), x, z, 6));
    }

    /** Ein dünner Rahmen um einen 6 großen Kopf: je ein halber Punkt Farbe und Schwarz. */
    private static void rim(GuiGraphicsExtractor g, int x, int z, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, z);
        g.pose().scale(0.5f, 0.5f);
        g.fill(-8, -8, 8, 8, 0xFF000000);
        g.fill(-7, -7, 7, 7, color);
        g.pose().popMatrix();
    }

    private void drawName(GuiGraphicsExtractor g, String name) {
        for (Head head : heads) {
            if (!head.name().equals(name)) continue;
            int w = font.width(name);
            g.fill(head.x() - w / 2 - 2, head.z() + 7, head.x() + w / 2 + 2, head.z() + 17, 0xC0000000);
            g.centeredText(font, name, head.x(), head.z() + 8, 0xFFFFFFFF);
            return;
        }
    }

    // ----- Jemandem folgen ----------------------------------------------------------------------------------------------

    /** Hält die verfolgte Person in der Mitte, solange sie in der gezeigten Dimension ist. */
    private void followPlayer(String viewed) {
        if (following == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && following.equalsIgnoreCase(mc.getUser().getName())) {
            if (Names.dimensionOf(viewed).equals(Names.dimensionOf(MilosMapClient.currentLayer()))) centerOn(mc.player.getX(), mc.player.getZ());
            return;
        }
        String dimension = SharedMap.positionDimension(viewed);
        if (dimension == null) return;
        for (SharedMap.Player other : SharedMap.players()) {
            if (!other.name().equalsIgnoreCase(following) || !other.dimension().equals(dimension)) continue;
            Vec3 seen = MapBridge.inSight(dimension).get(other.name().toLowerCase(Locale.ROOT));
            Tracks.Point at = seen != null ? new Tracks.Point(seen.x, seen.z) : SharedMap.position(other);
            centerOn(at.x(), at.z());
        }
    }

    private void follow(String name) {
        following = name.equalsIgnoreCase(following) ? null : name;
    }

    /** Wen die Karte unter diesem Punkt zeigt: ein Kopf oder eine Randmarke. */
    private Head headAt(double x, double y) {
        for (int i = heads.size() - 1; i >= 0; i--) {
            Head head = heads.get(i);
            if (Math.abs(x - head.x()) <= head.reach() && Math.abs(y - head.z()) <= head.reach()) return head;
        }
        for (List<EdgeHit> group : edgeGroups) {
            EdgeHit first = group.get(0);
            int reach = edgeBox(group.size()) / 2 + 2;
            int gx = (int) Math.round(first.x()), gz = (int) Math.round(first.z());
            if (Math.abs(x - gx) <= reach && Math.abs(y - gz) <= reach) return new Head(first.player().name(), gx, gz, reach);
        }
        return null;
    }

    /** Erster Schnitt des Strahls Kartenmitte → Spieler mit dem freien inneren Bildrand. */
    private EdgeHit edgeHit(SharedMap.Player player, double x, double z) {
        int right = panel.section() == null ? EDGE + 8 : panel.width() + SidePanel.RAIL + 24;
        double minX = EDGE, maxX = width - right, minY = EDGE_TOP, maxY = height - EDGE_BOTTOM;
        if (maxX <= minX + 30) { minX = EDGE; maxX = width - EDGE; }
        if (maxY <= minY + 30) { minY = EDGE_TOP; maxY = height - EDGE_BOTTOM; }
        double[] at = EdgeMarks.place(x, z, width / 2.0, height / 2.0, minX, maxX, minY, maxY);
        double dx = x - width / 2.0, dz = z - height / 2.0, length = Math.hypot(dx, dz);
        return at == null || length == 0 ? null : new EdgeHit(player, at[0], at[1], dx / length, dz / length);
    }

    private static int edgeBox(int count) {
        return count == 1 ? 10 : 18;
    }

    /** Eine kompakte Randmarke: bis zu drei Köpfe, Mengenabzeichen und ein Pfeil in Richtung der Spieler. */
    private void drawEdgeGroup(GuiGraphicsExtractor g, List<EdgeHit> group) {
        EdgeHit first = group.get(0);
        int x = (int) Math.round(first.x()), z = (int) Math.round(first.z()), count = group.size();
        boolean afk = true;
        double dx = 0, dz = 0;
        for (EdgeHit hit : group) {
            afk &= hit.player().afk();
            dx += hit.dx();
            dz += hit.dz();
        }
        if (Math.hypot(dx, dz) < 0.01) {
            dx = first.dx();
            dz = first.dz();
        }
        int color = afk ? PLAYER_AFK : PLAYER_ONLINE;
        int box = edgeBox(count);
        g.fill(x - box / 2 - 1, z - box / 2 - 1, x + box / 2 + 1, z + box / 2 + 1, 0xE0000000);
        g.fill(x - box / 2, z - box / 2, x + box / 2, z + box / 2, color);
        if (count == 1) {
            MapBridge.head(g, first.player().name(), x - 4, z - 4, 8);
        } else {
            int[][] places = {{-7, -3, 7}, {-3, -5, 7}, {1, -7, 7}};
            int shown = Math.min(3, count);
            for (int i = 0; i < shown; i++) {
                MapBridge.head(g, group.get(i).player().name(), x + places[i][0], z + places[i][1], places[i][2]);
            }
            String number = count > 99 ? "99+" : String.valueOf(count);
            int nw = font.width(number) + 3;
            g.fill(x + box / 2 - nw, z + box / 2 - 8, x + box / 2 + 1, z + box / 2 + 1, 0xE0000000);
            g.text(font, number, x + box / 2 - nw + 2, z + box / 2 - 7, 0xFFFFFFFF);
        }

        double length = Math.hypot(dx, dz);
        int ax = clamp((int) Math.round(x + dx / length * 12), 5, width - 5);
        int az = clamp((int) Math.round(z + dz / length * 12), 7, height - 4);
        // Die Kartenrichtung: Norden ist oben, nicht die Blickrichtung des eigenen Spielers.
        String arrow = Guide.arrow(Math.toDegrees(Math.atan2(dx, -dz)));
        int aw = font.width(arrow);
        g.fill(ax - aw / 2 - 2, az - 2, ax + aw / 2 + 2, az + 8, 0xD0000000);
        g.centeredText(font, arrow, ax, az, color);
    }

    private void findEdgeTooltip(int mouseX, int mouseY) {
        for (List<EdgeHit> group : edgeGroups) {
            EdgeHit first = group.get(0);
            int reach = edgeBox(group.size()) / 2 + 4;
            if (Math.abs(mouseX - Math.round(first.x())) > reach || Math.abs(mouseY - Math.round(first.z())) > reach) continue;
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < Math.min(3, group.size()); i++) {
                if (i > 0) names.append(", ");
                names.append(group.get(i).player().name());
            }
            if (group.size() > 3) names.append(" +").append(group.size() - 3);
            edgeTooltip = names.toString();
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    @Override
    public void frame(GuiGraphicsExtractor g, int x1, int z1, int x2, int z2, int color) { frame(g, x1, z1, x2, z2, color, 0); }

    private void frame(GuiGraphicsExtractor g, int x1, int z1, int x2, int z2, int color, int inside) {
        int left = Math.min(x1, x2), right = Math.max(x1, x2) + 1, top = Math.min(z1, z2), bottom = Math.max(z1, z2) + 1;
        if (CAMERA.tilt() > 0) {
            // Jede Ecke steht auf ihrem Boden; dazwischen gerade Linien, wie auf der Webseite.
            double[] a = place(left, top), b = place(left, bottom), c = place(right, bottom), d = place(right, top);
            Quads quads = new Quads(g);
            if (inside != 0) quads.area(a, b, c, d, inside);
            for (double[][] edge : new double[][][] {{a, b}, {b, c}, {c, d}, {d, a}}) DrawingFeature.segment(quads, this, edge[0], edge[1], 1, color);
            quads.draw(g);
            return;
        }
        int sx0 = (int) Math.round(blockToScreenX(left)), sx1 = (int) Math.round(blockToScreenX(right));
        int sz0 = (int) Math.round(blockToScreenZ(top)), sz1 = (int) Math.round(blockToScreenZ(bottom));
        if (inside != 0) g.fill(sx0, sz0, sx1, sz1, inside);
        g.outline(sx0, sz0, Math.max(1, sx1 - sx0), Math.max(1, sz1 - sz0), color);
    }

    private void fillChunks(GuiGraphicsExtractor g, int cx1, int cx2, int cz, int color) {
        if (CAMERA.tilt() > 0) {
            Quads quads = new Quads(g);
            for (int cx = Math.max(cx1, (int) Math.floor(screenToBlockX(0)) / 16 - 2); cx <= Math.min(cx2, (int) Math.floor(screenToBlockX(width)) / 16 + 2); cx++) {
                quads.area(place(cx * 16, cz * 16), place(cx * 16, cz * 16 + 16), place(cx * 16 + 16, cz * 16 + 16), place(cx * 16 + 16, cz * 16), color);
            }
            quads.draw(g);
            return;
        }
        int sx0 = (int) Math.round(blockToScreenX(cx1 * 16.0)), sx1 = (int) Math.round(blockToScreenX((cx2 + 1) * 16.0));
        int sz0 = (int) Math.round(blockToScreenZ(cz * 16.0)), sz1 = (int) Math.round(blockToScreenZ((cz + 1) * 16.0));
        g.fill(sx0, sz0, Math.max(sx0 + 1, sx1), Math.max(sz0 + 1, sz1), color);
    }

    /** The area you want to uncover: its frame, and in red every chunk in it you have never seen. */
    private void drawTarget(GuiGraphicsExtractor g, String layer) {
        Guide.Coverage c = Guide.coverage();
        if (c == null || !c.area().layer().equals(layer)) return;
        int left = Math.max(c.cx1(), (int) Math.floor(screenToBlockX(0)) >> 4), right = Math.min(c.cx1() + c.wide() - 1, (int) Math.floor(screenToBlockX(width)) >> 4);
        int top = Math.max(c.cz1(), (int) Math.floor(screenToBlockZ(0)) >> 4), bottom = Math.min(c.cz1() + c.high() - 1, (int) Math.floor(screenToBlockZ(height)) >> 4);
        // Zoomed far out, one row of the screen stands for several rows of chunks.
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
        frame(g, c.area().x1(), c.area().z1(), c.area().x2(), c.area().z2(), 0xFFFFE040);
        if (c.nearest() != null) {
            // The next gap: a yellow frame that stays visible however far you zoom out.
            double[] at = place(c.nearest()[0] * 16 + 8, c.nearest()[1] * 16 + 8);
            int x = (int) Math.round(at[0]), z = (int) Math.round(at[1]);
            int half = (int) Math.max(5, zoom * 8);
            g.outline(x - half, z - half, 2 * half, 2 * half, 0xFFFFE040);
            g.outline(x - half - 1, z - half - 1, 2 * half + 2, 2 * half + 2, 0xFFFFE040);
        }
    }

    /** The times of a tile if they are in memory; otherwise they are read in the background and there on a later frame. */
    private int[] loadedTimes(ChunkTimes times, String layer, int rx, int rz) {
        int[] tile = times.loaded(layer, rx, rz);
        if (tile == null && loadingTimes.add(layer + " " + rx + " " + rz)) Guide.WORKER.submit(() -> times.tile(layer, rx, rz));
        return tile;
    }

    /** Colours every seen chunk by how long ago that was. */
    private void drawAges(GuiGraphicsExtractor g, String layer) {
        ChunkTimes times = MilosMapClient.times();
        if (times == null) return;
        long now = System.currentTimeMillis() / 1000;
        for (int[] r : regions) {
            double x0 = r[0] * (double) Region.SIZE, z0 = r[1] * (double) Region.SIZE;
            if (x0 > screenToBlockX(width) || x0 + Region.SIZE < screenToBlockX(0) || z0 > screenToBlockZ(height) || z0 + Region.SIZE < screenToBlockZ(0)) continue;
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

    // ----- Die Spalte rechts und die Ebenenwahl ------------------------------------------------------------------------------

    /** Die Plätze der Reihe neben dem Knopf in der Ecke, nach links. */
    private List<String> moreItems() {
        List<String> items = new ArrayList<>();
        for (String id : MORE) {
            boolean there = switch (id) {
                case "gallery" -> MilosMapClient.store() != null;
                case "share" -> true;
                case "stats" -> railAvailable("stats");
                default -> panel.tabs().stream().anyMatch(t -> t.id().equals(id));
            };
            if (there) items.add(id);
        }
        return items;
    }

    private int[] corner() {
        return new int[] {width - SidePanel.RAIL + 2, height - 6 - ICON};
    }

    /** Mitte des geöffneten 3-Punkte-Eintrags in Bildschirm-x, oder -1, wenn der Eintrag fehlt (auch für den Spieltest). */
    public int moreX(String id) {
        int index = moreItems().indexOf(id);
        return index < 0 ? -1 : corner()[0] - (index + 1) * (ICON + ICON_GAP) + ICON / 2;
    }

    private PanelTab tab(String id) {
        return panel.tabs().stream().filter(t -> t.id().equals(id)).findFirst().orElse(null);
    }

    private void drawRail(GuiGraphicsExtractor g, int mx, int my) {
        String tip = null;
        int rowTip = -1;
        for (String id : RAIL) {
            int[] at = rail(id);
            PanelTab tab = tab(id);
            if (at == null || tab == null) continue;
            boolean over = inside(mx, my, at[0], at[1], ICON, ICON);
            if (tab.team()) GuiStyle.teamButton(g, at[0], at[1], tab.symbol(), over, panel.shows(tab));
            else GuiStyle.iconButton(g, at[0], at[1], tab.symbol(), over, panel.shows(tab));
            tab.decorate(g, at[0], at[1]);
            if (over) tip = text(tab.titleKey());
        }
        int[] corner = corner();
        boolean over = inside(mx, my, corner[0], corner[1], ICON, ICON);
        // Dezent: erst unter der Maus ein richtiger Knopf.
        if (over || moreOpen) GuiStyle.iconButton(g, corner[0], corner[1], "dots", over, moreOpen);
        else {
            g.fill(corner[0], corner[1], corner[0] + ICON, corner[1] + ICON, 0x60101010);
            Icons.draw(g, "dots", corner[0] + 4, corner[1] + 4);
        }
        if (!moreOpen) connectionDot(g, corner[0], corner[1]);
        if (moreOpen) {
            List<String> items = moreItems();
            for (int i = 0; i < items.size(); i++) {
                int x = corner[0] - (i + 1) * (ICON + ICON_GAP);
                boolean hover = inside(mx, my, x, corner[1], ICON, ICON);
                PanelTab tab = tab(items.get(i));
                String item = items.get(i);
                boolean connect = item.equals("share");
                String symbol = tab != null ? tab.symbol() : connect ? "share" : item.equals("stats") ? "stats" : "gallery";
                GuiStyle.iconButton(g, x, corner[1], symbol, hover, tab != null && panel.shows(tab));
                if (tab != null) tab.decorate(g, x, corner[1]);
                if (connect) connectionDot(g, x, corner[1]);
                if (hover) {
                    tip = tab != null ? text(tab.titleKey())
                            : text(connect ? "milos_map.share.title" : item.equals("stats") ? "milosmap_stats.menu" : "milos_map.button.gallery");
                    rowTip = x + ICON / 2;
                }
            }
        }
        if (tip == null) return;
        if (rowTip >= 0) GuiStyle.tooltip(g, font, tip, rowTip - font.width(tip) / 2 - 4, corner[1] - 17, width, height);
        else GuiStyle.tooltip(g, font, tip, mx - font.width(tip) - 12, my - 6, width, height);
    }

    /** Der Punkt am Symbol: grün, solange gesendet wird, gelb verbunden ohne Gebiet, grau aus. */
    private static void connectionDot(GuiGraphicsExtractor g, int x, int y) {
        int dot = ShareClient.working() ? 0xFF40E060 : ShareConfig.enabled ? 0xFFE0C040 : 0xFF707070;
        g.fill(x + 14, y + 14, x + 18, y + 18, dot);
        g.outline(x + 13, y + 13, 6, 6, 0xFF101010);
    }

    private boolean pressRail(String id) {
        moreOpen = false;
        if (id.equals("share")) {
            Minecraft.getInstance().setScreenAndShow(new ShareScreen(this));
            return true;
        }
        if (id.equals("gallery")) {
            if (MilosMapClient.store() == null) return false;
            Minecraft.getInstance().setScreenAndShow(new GalleryScreen(this));
            return true;
        }
        if (id.equals("stats")) {
            if (!railAvailable(id)) return false;
            StatsFeature.show();
            return true;
        }
        PanelTab tab = tab(id);
        if (tab == null) return false;
        DrawingFeature.closeTools();
        panel.show(panel.shows(tab) ? "" : id);
        return true;
    }

    private boolean clickRail(double x, double y) {
        // Zeichnen aus einem breiten Fenster heraus: erst das Fenster schließen, die Werkzeuge kommen danach.
        int[] draw = rail("draw");
        if (draw != null && panel.section() != null && panel.section().wide() && inside(x, y, draw[0], draw[1], ICON, ICON)) panel.close();
        for (String id : RAIL) {
            int[] at = rail(id);
            if (at == null || id.equals("draw") || !inside(x, y, at[0], at[1], ICON, ICON)) continue;
            GuiStyle.clickSound();
            moreOpen = false;
            pressRail(id);
            return true;
        }
        int[] corner = corner();
        if (inside(x, y, corner[0], corner[1], ICON, ICON)) {
            GuiStyle.clickSound();
            moreOpen = !moreOpen;
            return true;
        }
        if (moreOpen) {
            List<String> items = moreItems();
            for (int i = 0; i < items.size(); i++) {
                if (!inside(x, y, corner[0] - (i + 1) * (ICON + ICON_GAP), corner[1], ICON, ICON)) continue;
                GuiStyle.clickSound();
                moreOpen = false;
                pressRail(items.get(i));
                return true;
            }
            moreOpen = false;
        }
        return false;
    }

    /** Layers of your own map, plus the dimensions for which the server has live areas even if you have not been there yet. */
    private List<String> dropdownLayers() {
        List<String> own = MilosMapClient.layers(recordedLayers);
        List<String> layers = new ArrayList<>(own);
        Worlds.World world = liveWorld;
        if (world != null) {
            for (Worlds.Area area : world.areas()) {
                String layer = layerFor(area.dimension(), own);
                if (!layers.contains(layer)) layers.add(layer);
            }
        }
        return layers;
    }

    // ----- Oben links: Dimension und darunter die Höhe -----------------------------------------------------------------

    /** Die drei Dimensionen einer Welt gehören zusammen; alles andere (Lobbys, eigene Welten) steht mit Abstand dahinter. */
    private static final List<String> MAIN_DIMENSIONS = List.of("minecraft_overworld", "minecraft_the_nether", "minecraft_the_end");
    private static final int DIM_GAP = 2, DIM_APART = 8, HEIGHT_TOP = UI_TOP + ICON + 2, HEIGHT_W = 46, TRACK_TOP = HEIGHT_TOP + ICON + 2, TRACK = 120;

    private record Chip(String dimension, int x, int width) {}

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

    private final Map<String, ItemStack> dimensionBlocks = new HashMap<>();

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

    /** Die Ansicht einer Dimension ohne Höhe: im Nether die Decke, sonst die Oberfläche. */
    private String surfaceOf(String dimension) {
        boolean nether = dimension.equals("minecraft_the_nether");
        for (String layer : dropdownLayers()) {
            if (!Names.dimensionOf(layer).equals(dimension) || Names.isCave(layer) || Names.isCut(layer)) continue;
            if (nether ? Names.isRoof(layer) : Names.belowY(layer) == null) return layer;
        }
        return nether ? dimension + "_roof" : dimension;
    }

    private String viewedDimension() { return Names.dimensionOf(MilosMapClient.viewedLayer()); }

    /** Die aufgeklappten Namen rechts neben dem Symbol. */
    private List<Chip> chips() {
        List<Chip> chips = new ArrayList<>();
        int x = DROP_X + ICON + DIM_GAP;
        for (String dimension : dimensions()) {
            if (!MAIN_DIMENSIONS.contains(dimension) && (chips.isEmpty() || MAIN_DIMENSIONS.contains(chips.get(chips.size() - 1).dimension()))) x += DIM_APART;
            int w = font.width(dimensionName(dimension)) + 24;
            chips.add(new Chip(dimension, x, w));
            x += w + DIM_GAP;
        }
        return chips;
    }

    private static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean active) {
        g.fill(x, y, x + w, y + h, active ? 0xF4101010 : 0x90101010);
        g.outline(x, y, w, h, active ? 0xFFA0A0A0 : 0x80808080);
    }

    private void drawLayerDropdown(GuiGraphicsExtractor g, int mx, int my) {
        String viewed = viewedDimension();
        box(g, DROP_X, UI_TOP, ICON, ICON, layerOpen || inside(mx, my, DROP_X, UI_TOP, ICON, ICON));
        drawDimensionIcon(g, viewed, DROP_X + 4, UI_TOP + 4);
        if (layerOpen) {
            for (Chip chip : chips()) {
                boolean chosen = chip.dimension().equals(viewed);
                box(g, chip.x(), UI_TOP, chip.width(), ICON, chosen || inside(mx, my, chip.x(), UI_TOP, chip.width(), ICON));
                drawDimensionIcon(g, chip.dimension(), chip.x() + 4, UI_TOP + 4);
                g.text(font, dimensionName(chip.dimension()), chip.x() + 19, UI_TOP + 6, chosen ? GuiStyle.ACCENT : GuiStyle.WHITE);
            }
        } else if (inside(mx, my, DROP_X, UI_TOP, ICON, ICON)) {
            GuiStyle.tooltip(g, font, dimensionName(viewed), mx + 8, my + 8, width, height);
        }
        drawHeight(g, mx, my);
    }

    private boolean heightOpen, draggingHeight;
    /** Während des Ziehens: die Höhe, die beim Loslassen gilt; {@code null}: die Oberfläche. */
    private Integer dragY;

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

    private static volatile int topSeen = 128;
    private static volatile boolean topBusy;
    private long topAt;

    /** Die höchste Stelle im Blick: Darüber gibt es nichts abzuschneiden. Gemessen nebenbei, solange der Regler offen ist und niemand zieht. */
    private int topInView() {
        long now = System.currentTimeMillis();
        MapStore store = MilosMapClient.store();
        if (!heightOpen || draggingHeight || topBusy || now - topAt < 1000 || store == null) return Math.max(topSeen, MapStore.cutY());
        topAt = now;
        topBusy = true;
        String layer = SharedMap.shown("minecraft_overworld");
        int x0 = (int) Math.floor(screenToBlockX(0)), x1 = (int) Math.floor(screenToBlockX(width));
        int z0 = (int) Math.floor(screenToBlockZ(0)), z1 = (int) Math.floor(screenToBlockZ(height));
        java.util.concurrent.CompletableFuture.runAsync(() -> {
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
        });
        return Math.max(topSeen, MapStore.cutY());
    }

    /** Schneidet die Karte auf dieser Höhe auf; {@code null}: die ganze Oberfläche. */
    private void cutAt(Integer y) {
        if (y == null) return;
        boolean fresh = !Names.isCut(MilosMapClient.viewedLayer());
        MapStore.cutY(y);
        SharedMap.caveY(y);
        if (fresh) showLayer(Names.CUT);
    }

    /** Die gewählte Höhe; {@code null}: die Oberfläche (im Nether die Decke). */
    private Integer shownY() {
        String viewed = MilosMapClient.viewedLayer();
        if (Names.isCut(viewed)) return MapStore.cutY();
        if (Names.isCave(viewed)) return SharedMap.caveY();
        return Names.belowY(viewed);
    }

    private String heightLabel(Integer y) {
        return y == null ? text("milos_map.screen.surface") : "Y " + y;
    }

    /** Breite des Höhenfeldes: an der Oberfläche nur das Symbol, sonst daneben die Höhe. */
    private int heightWidth(Integer y) {
        return y == null ? ICON : Math.max(HEIGHT_W, font.width(heightLabel(y)) + 24);
    }

    private void drawHeight(GuiGraphicsExtractor g, int mx, int my) {
        int[] range = heightRange();
        if (range == null) {
            heightOpen = false;
            return;
        }
        follow();
        Integer y = draggingHeight ? dragY : shownY();
        boolean over = inside(mx, my, DROP_X, HEIGHT_TOP, heightWidth(y), ICON);
        box(g, DROP_X, HEIGHT_TOP, heightWidth(y), ICON, heightOpen || over);
        if (following()) head(g, DROP_X + 5, HEIGHT_TOP + 5);
        else Icons.draw(g, "height", DROP_X + 4, HEIGHT_TOP + 4);
        if (y != null) g.text(font, heightLabel(y), DROP_X + 19, HEIGHT_TOP + 6, GuiStyle.WHITE);
        if (!heightOpen) {
            if (over) GuiStyle.tooltip(g, font, heightLabel(y), mx + 8, my + 8, width, height);
            return;
        }
        // Schmaler als das Feld darüber: nur ein dünner Streifen mit feinem Rand.
        g.fill(DROP_X + 4, TRACK_TOP, DROP_X + ICON - 4, TRACK_TOP + TRACK, 0x90101010);
        g.outline(DROP_X + 4, TRACK_TOP, ICON - 8, TRACK, 0x60505050);
        int mid = DROP_X + ICON / 2;
        g.fill(mid - 1, TRACK_TOP + 8, mid + 1, TRACK_TOP + TRACK - 6, 0xFF505050);
        // Ganz oben die Oberfläche, darunter die Höhen von oben nach unten.
        int knob = y == null ? TRACK_TOP + 8 : knobAt(y, range);
        g.fill(mid - 2, TRACK_TOP + 6, mid + 2, TRACK_TOP + 10, 0xFFA0A0A0);
        // Wo du stehst: ein Strich im Regler und daneben dein Kopf. Ein Klick darauf rastet den Regler dort ein.
        Integer mine = myHeight();
        int line = mine == null ? 0 : knobAt(mine, range);
        if (mine != null) g.fill(DROP_X + 1, line, HEAD_X, line + 1, GuiStyle.ACCENT);
        g.fill(mid - 6, knob - 2, mid + 6, knob + 2, GuiStyle.WHITE);
        boolean onHead = false;
        if (mine != null) {
            onHead = inside(mx, my, HEAD_X, line - HEAD / 2, HEAD, HEAD);
            if (following() || onHead) g.fill(HEAD_X - 1, line - HEAD / 2 - 1, HEAD_X + HEAD + 1, line + HEAD / 2 + 1, following() ? GuiStyle.ACCENT : GuiStyle.WHITE);
            head(g, HEAD_X, line - HEAD / 2);
        }
        String note = onHead ? text(following() ? "milos_map.screen.follow_on" : "milos_map.screen.follow") : heightLabel(y);
        GuiStyle.tooltip(g, font, note, HEAD_X + HEAD + 4, onHead ? line - 6 : knob - 6, width, height);
    }

    private static final int HEAD_X = DROP_X + ICON + 2, HEAD = 10;

    private void head(GuiGraphicsExtractor g, int x, int y) {
        MapBridge.head(g, Minecraft.getInstance().getUser().getName(), x, y, HEAD);
    }

    private int knobAt(int y, int[] range) {
        int clamped = Math.max(range[0], Math.min(range[1], y));
        return TRACK_TOP + 20 + (range[1] - clamped) * (TRACK - 26) / Math.max(1, range[1] - range[0]);
    }

    /** Die Höhe, auf der du gerade stehst, in der gezeigten Dimension; {@code null}: Du bist woanders. */
    private Integer myHeight() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !viewedDimension().equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        Integer cut = cutting() ? HeightFollow.height(mc) : null;
        return cut != null ? cut : mc.player.getBlockY() + SharedMap.ABOVE_FEET;
    }

    private boolean following() { return Settings.followHeight() && cutting() && myHeight() != null; }

    /** Eingerastet: Der Schnitt geht mit dir mit. */
    private void follow() {
        if (draggingHeight || !following()) return;
        int y = myHeight();
        if (!Names.isCut(MilosMapClient.viewedLayer()) || MapStore.cutY() != y) cutAt(y);
    }

    private void dragHeight(double mouseY) {
        int[] range = heightRange();
        if (range == null) return;
        Settings.followHeight(false);
        if (mouseY < TRACK_TOP + 15) dragY = null;
        else {
            double part = Math.max(0, Math.min(1, (mouseY - TRACK_TOP - 20) / (TRACK - 26)));
            dragY = (int) Math.round(range[1] - part * (range[1] - range[0]));
        }
        // Der Schnitt folgt schon beim Ziehen; die eigene Schicht erst beim Loslassen (sonst je Stufe eine Ebene).
        if (cutting()) cutAt(dragY);
    }

    private boolean cutting() { return viewedDimension().equals("minecraft_overworld") && MilosMapClient.cutAllowed(); }

    /** Mausrad über dem Höhenfeld oder dem Regler: ein Block je Stufe. {@code false}: Die Maus ist woanders. */
    private boolean scrollHeight(double x, double y, double by) {
        int[] range = heightRange();
        if (range == null || !cutting() || !(inside(x, y, DROP_X, HEIGHT_TOP, heightWidth(shownY()), ICON) || heightOpen && inside(x, y, DROP_X, TRACK_TOP, ICON, TRACK))) return false;
        Settings.followHeight(false);
        Integer now = shownY();
        int next = (now == null ? range[1] + 1 : now) + (by > 0 ? 1 : -1);
        if (next > range[1]) { if (now != null) applyHeight(null); }
        else cutAt(Math.max(range[0], next));
        return true;
    }

    private void applyHeight(Integer y) {
        var level = Minecraft.getInstance().level;
        String dimension = viewedDimension();
        boolean ceiling = level != null && level.dimensionType().hasCeiling() && dimension.equals(Names.dimensionOf(MilosMapClient.currentLayer()));
        if (y == null) {
            Settings.followHeight(false);
            if (ceiling) showLayer(Names.roofLayer(level.dimension().identifier().toString()));
            else {
                if (Settings.slice) {
                    Settings.slice = false;
                    Settings.save();
                }
                showLayer(surfaceOf(dimension));
            }
            return;
        }
        int[] range = heightRange();
        if (range != null && cutting()) { cutAt(y); return; }
        if (level == null) return;
        String id = level.dimension().identifier().toString();
        if (ceiling) {
            Settings.netherY = y;
            if (Settings.netherFrom >= y) Settings.netherFrom = 0;
            Settings.save();
            showLayer(Names.rangeLayer(id, Settings.netherFrom <= 0 ? null : Settings.netherFrom, y));
        } else {
            Settings.slice = true;
            Settings.sliceTo = y;
            if (Settings.sliceFrom >= y) Settings.sliceFrom = level.getMinY();
            Settings.save();
            MilosMapClient.pickLayer(null);
            showLayer(MilosMapClient.currentLayer());
        }
    }

    private boolean clickHeight(double x, double y) {
        if (heightRange() == null || panel.section() != null && panel.section().wide()) return false;
        if (inside(x, y, DROP_X, HEIGHT_TOP, heightWidth(draggingHeight ? dragY : shownY()), ICON)) {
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
        if (inside(x, y, DROP_X, TRACK_TOP, ICON, TRACK)) {
            draggingHeight = true;
            dragY = shownY();
            dragHeight(y);
            return true;
        }
        heightOpen = false;
        return false;
    }

    private static String layerName(String layer) {
        if (Names.isCave(layer)) return text("milos_map.screen.cave");
        if (Names.isCut(layer)) return "Y " + MapStore.cutY();
        return dimensionName(Names.dimensionOf(layer));
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private static String text(String key) {
        return Component.translatable(key).getString();
    }

    /** Das Dimensions-Symbol und die aufgeklappten Namen. Returns whether the click belongs to it. */
    private boolean clickDropdown(double x, double y) {
        if (MilosMapClient.store() == null || panel.section() != null && panel.section().wide()) return false;
        if (inside(x, y, DROP_X, UI_TOP, ICON, ICON)) {
            GuiStyle.clickSound();
            layerOpen = !layerOpen;
            heightOpen = false;
            return true;
        }
        if (!layerOpen) return false;
        for (Chip chip : chips()) {
            if (!inside(x, y, chip.x(), UI_TOP, chip.width(), ICON)) continue;
            GuiStyle.clickSound();
            if (!chip.dimension().equals(viewedDimension())) showLayer(surfaceOf(chip.dimension()));
            break;
        }
        // Like the menus of the game: one click elsewhere only closes the open row.
        layerOpen = false;
        return true;
    }

    // ----- Auswahl abwählen ---------------------------------------------------------------------------------------------

    private static final int CLOSE = 9;

    /** Der Knopf zum Abwählen an der rechten oberen Ecke der Auswahl, immer im Bild; {@code null} ohne sichtbare Auswahl. */
    private int[] selectionClose() {
        int[] sel = Settings.selection;
        if (sel == null) return null;
        int x1 = Math.min(sel[0], sel[2]), x2 = Math.max(sel[0], sel[2]) + 1, z1 = Math.min(sel[1], sel[3]), z2 = Math.max(sel[1], sel[3]) + 1;
        double[] corner = place(x2, z1);
        double left = place(x1, z1)[0], right = corner[0], top = corner[1], bottom = place(x2, z2)[1];
        if (right < 0 || left > width || bottom < 0 || top > height) return null;
        return new int[] {clamp((int) Math.round(right) + 3, 2, width - SidePanel.RAIL - CLOSE - 4),
                clamp((int) Math.round(top) - CLOSE - 3, UI_TOP + ICON + 2, height - CLOSE - 2 - MapSearch.BOX - 8)};
    }

    private void drawSelectionClose(GuiGraphicsExtractor g, int mx, int my) {
        int[] at = selectionClose();
        if (at == null) return;
        boolean over = inside(mx, my, at[0], at[1], CLOSE, CLOSE);
        g.fill(at[0], at[1], at[0] + CLOSE, at[1] + CLOSE, over ? 0xF4101010 : 0xC0101010);
        g.outline(at[0], at[1], CLOSE, CLOSE, over ? 0xFFFFFFFF : 0xFF40A0FF);
        g.text(font, "×", at[0] + (CLOSE - font.width("×")) / 2 + 1, at[1] + 1, GuiStyle.WHITE);
    }

    private static void clearSelection() {
        Settings.selection = null;
        Settings.save();
    }

    private boolean inSelection(double x, double y) {
        int[] sel = Settings.selection;
        if (sel == null) return false;
        double[] at = pointed(x, y);
        int blockX = (int) Math.floor(at[0]), blockZ = (int) Math.floor(at[1]);
        return blockX >= Math.min(sel[0], sel[2]) && blockX <= Math.max(sel[0], sel[2])
                && blockZ >= Math.min(sel[1], sel[3]) && blockZ <= Math.max(sel[1], sel[3]);
    }

    // ----- The menu of a right click ----------------------------------------------------------------------------------------

    /** Opens the menu at this place of the screen. After dragging a rectangle only the parts of the mod add to it. */
    public void openMenu(double mouseX, double mouseY, boolean dragged) {
        menuOfDrag = dragged;
        double[] at = pointed(mouseX, mouseY);
        int blockX = (int) Math.floor(at[0]), blockZ = (int) Math.floor(at[1]);
        MapPoint point = new MapPoint(blockX, blockZ, (int) mouseX, (int) mouseY, MilosMapClient.viewedLayer(),
                dragged || inSelection(mouseX, mouseY) ? Settings.selection : null, dragged);
        MapMenu entries = new MapMenu();
        Features.each(feature -> feature.menu(entries, point, this));
        if (MilosMapClient.rendering) {
            entries.add("render_cancel", Component.translatable("milos_map.button.cancel"), () -> MilosMapClient.renderCancelled = true);
        } else if (point.selection() != null) {
            entries.add("render", Component.translatable("milos_map.menu.render"), () -> {
                PicturePanel.askRender();
                open("picture");
            });
        }
        if (point.selection() != null) {
            entries.add("selection_clear", Component.translatable("milos_map.button.clear"), MapScreen::clearSelection);
        }
        // Oben stehen immer die Koordinaten: die eines Markers, sonst die Stelle bzw. die Auswahl.
        int[] rect = point.selection();
        if (rect != null) entries.kind(MapMenu.Kind.ZONE);
        String words = dragged ? Math.min(rect[0], rect[2]) + " " + Math.min(rect[1], rect[3]) + " – " + Math.max(rect[0], rect[2]) + " "
                + Math.max(rect[1], rect[3]) : point.blockX() + " " + point.blockZ();
        entries.coords(words, clipboard -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(clipboard);
            toast(Component.translatable("milosmap_waypoints.copied", clipboard).getString());
        });
        if (!dragged && Members.member()) {
            entries.add("share", Component.translatable("milos_map.menu.share"), () -> {
                InboxPanel.compose(Component.translatable("milos_map.menu.share_text", String.valueOf(point.blockX()),
                        String.valueOf(point.blockZ()), Names.dimensionLabel(point.layer())).getString());
                open("inbox");
            });
        }
        menu = entries.entries();
        menuKind = entries.kind();
        if (menu.isEmpty()) return;
        menuW = 80;
        for (MapMenu.Entry e : menu) menuW = Math.max(menuW, font.width(e.label()) + (e.coords() ? 28 : 14));
        int h = menu.size() * MENU_ROW + 2;
        menuX = clamp((int) mouseX, 2, Math.max(2, width - menuW - 2));
        menuY = clamp((int) mouseY, 2, Math.max(2, height - h - 2));
    }

    private void closeMenu() {
        menu = List.of();
    }

    private void drawMenu(GuiGraphicsExtractor g, int mx, int my) {
        if (menu.isEmpty()) return;
        int h = menu.size() * MENU_ROW + 2;
        GuiStyle.panel(g, menuX, menuY, menuW, h);
        // Drei Farben: freie Karte grau (wie bisher), Zone blau, Marker türkisgrün.
        if (menuKind != MapMenu.Kind.FREE) {
            boolean zone = menuKind == MapMenu.Kind.ZONE;
            g.fill(menuX + 2, menuY + 2, menuX + menuW - 2, menuY + h - 2, zone ? 0xF0101C34 : 0xF00E2A24);
            g.outline(menuX, menuY, menuW, h, zone ? 0xFF4A80D0 : 0xFF3FB890);
        }
        for (int i = 0; i < menu.size(); i++) {
            MapMenu.Entry e = menu.get(i);
            int top = menuY + 1 + i * MENU_ROW;
            boolean over = inside(mx, my, menuX + 1, top, menuW - 2, MENU_ROW);
            if (e.danger()) g.fill(menuX + 2, top, menuX + menuW - 2, top + MENU_ROW, over ? 0x80C04040 : 0x40A03030);
            else if (over) g.fill(menuX + 2, top, menuX + menuW - 2, top + MENU_ROW, 0x60607890);
            if (e.team()) GuiStyle.teamMark(g, menuX + 2, top, menuW - 4, MENU_ROW);
            if (e.coords()) {
                g.text(font, e.label(), menuX + 7, top + 4, GuiStyle.ACCENT);
                Icons.draw(g, "copy", menuX + menuW - 17, top + 2);
                g.fill(menuX + 4, top + MENU_ROW - 1, menuX + menuW - 4, top + MENU_ROW, 0xFF505050);
                if (over) GuiStyle.tooltip(g, font, text("milos_map.menu.copy_hint"), menuX, menuY + h + 4, width, height);
                continue;
            }
            if (e.danger() && (i == 0 || !menu.get(i - 1).danger())) g.fill(menuX + 4, top, menuX + menuW - 4, top + 1, 0xFF805050);
            g.text(font, e.label(), menuX + 7, top + 4, e.danger() ? 0xFFFFA0A0 : e.team() ? GuiStyle.TEAM : GuiStyle.WHITE);
        }
    }

    /** A click while the menu is open: on an entry it does it, elsewhere it only closes. */
    private void clickMenu(double x, double y, boolean doubleClick) {
        int index = inside(x, y, menuX, menuY + 1, menuW, menu.size() * MENU_ROW) ? (int) ((y - menuY - 1) / MENU_ROW) : -1;
        MapMenu.Entry entry = index >= 0 && index < menu.size() ? menu.get(index) : null;
        // Die Koordinatenzeile kopiert erst der Doppelklick; sie lässt das Menü offen.
        if (entry != null && entry.coords()) {
            if (doubleClick) {
                GuiStyle.clickSound();
                entry.action().run();
            }
            return;
        }
        closeMenu();
        if (entry == null) {
            // Neben das Menü eines gerade gezogenen Rechtecks geklickt: die Auswahl geht mit weg.
            if (menuOfDrag && !inSelection(x, y)) clearSelection();
            return;
        }
        GuiStyle.clickSound();
        MilosMapClient.LOG.info("Map menu: {}", entry.id());
        entry.action().run();
    }

    // ----- Mouse and keys ---------------------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (!menu.isEmpty()) {
            boolean left = e.button() == LEFT;
            if (left) clickMenu(e.x(), e.y(), doubleClick);
            else closeMenu();
            if (left) return true;
        }
        // The menu comes first: whatever else is laid over the screen (another mod, for example) must not swallow its clicks.
        if (e.button() == LEFT && clickRail(e.x(), e.y())) {
            setFocused(null);
            return true;
        }
        if (e.button() == LEFT && (clickDropdown(e.x(), e.y()) || clickHeight(e.x(), e.y()))) {
            setFocused(null);
            return true;
        }
        if (e.button() == LEFT && !panel.contains(e.x(), e.y()) && clickClock(e.x(), e.y())) {
            setFocused(null);
            return true;
        }
        if (search.contains(e.x(), e.y())) {
            if (e.button() != LEFT) return true;
            if (!search.click(e.x(), e.y())) setFocused(search.field());
            return true;
        }
        if (e.button() == LEFT && !panel.contains(e.x(), e.y()) && clickCoords(e.x(), e.y())) return true;
        boolean inPanel = panel.contains(e.x(), e.y());
        if (e.button() == LEFT && inPanel && panel.click(e.x(), e.y())) {
            if (!(getFocused() instanceof EditBox box && box.isMouseOver(e.x(), e.y()))) setFocused(null);
            return true;
        }
        int[] close = selectionClose();
        if (e.button() == LEFT && !inPanel && close != null && inside(e.x(), e.y(), close[0], close[1], CLOSE, CLOSE)) {
            GuiStyle.clickSound();
            clearSelection();
            return true;
        }
        if (super.mouseClicked(e, doubleClick)) return true;
        setFocused(null); // a click elsewhere leaves a text field
        if (inPanel) return true;
        if (MilosMapClient.store() == null) return false;
        if (e.button() == LEFT && (pressedHead = headAt(e.x(), e.y())) != null) {
            pressedX = e.x();
            pressedY = e.y();
            draggingMap = true;
            return true;
        }
        for (Feature feature : Features.all()) {
            if (Settings.enabled && feature.mousePressed(this, e)) {
                held = feature;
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
            draggingSelection = true;
            rightMoved = false;
            rightX = e.x();
            rightY = e.y();
            rightBefore = Settings.selection;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (e.button() == LEFT && draggingHeight) {
            dragHeight(e.y());
            return true;
        }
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
            following = null;
            centerX -= dx / zoom;
            centerZ -= dy / zoom;
            return true;
        }
        if (draggingSelection && e.button() == RIGHT) {
            // A shaking hand is still a click; only from here on it is a rectangle.
            following = null;
            if (!rightMoved && Math.abs(e.x() - rightX) < DRAG_FROM && Math.abs(e.y() - rightY) < DRAG_FROM) return true;
            rightMoved = true;
            double[] from = pointed(rightX, rightY), to = pointed(e.x(), e.y());
            Settings.selection = new int[] {(int) Math.floor(from[0]), (int) Math.floor(from[1]), (int) Math.floor(to[0]), (int) Math.floor(to[1])};
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (draggingHeight && e.button() == LEFT) {
            draggingHeight = false;
            applyHeight(dragY);
            return true;
        }
        if (held != null) {
            held.mouseReleased(this, e);
            held = null;
            return true;
        }
        boolean wasDragging = panel.release() || draggingMap || draggingSelection;
        // Die andere Taste losgelassen, während rechts noch gezogen wird: das Rechteck geht weiter.
        boolean selecting = draggingSelection && e.button() != RIGHT;
        if (draggingSelection && !selecting) {
            if (rightMoved) {
                Settings.save();
                openMenu(e.x(), e.y(), true);
            } else {
                Settings.selection = rightBefore;
                openMenu(rightX, rightY, false);
            }
        }
        if (pressedHead != null && e.button() == LEFT) {
            GuiStyle.clickSound();
            follow(pressedHead.name());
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
        if (!taken && plainClick && e.button() == LEFT && !inSelection(e.x(), e.y()) && Settings.selection != null) clearSelection();
        plainClick = false;
        pressedHead = null;
        draggingMap = false;
        draggingSelection = selecting;
        return wasDragging || super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (scrollY == 0) return super.mouseScrolled(x, y, scrollX, scrollY);
        closeMenu();
        if (panel.contains(x, y)) { panel.scroll(scrollY); return true; }
        if (search.contains(x, y) || scrollHeight(x, y, scrollY)) return true;
        zoomAt(x, y, Math.pow(1.32, scrollY));
        return true;
    }

    /** Die Fingergeste des Touchpads: {@code factor} über 1 holt näher heran, um die Stelle unter der Maus. */
    public void pinch(float factor) {
        if (!(factor > 0) || Float.isInfinite(factor)) return;
        var mc = Minecraft.getInstance();
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow()), y = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (panel.contains(x, y) || search.contains(x, y)) return;
        closeMenu();
        zoomAt(x, y, factor);
    }

    private void zoomAt(double x, double y, double factor) {
        double before = zoom;
        zoom = withinZoom(zoom * factor);
        // The block under the mouse stays under the mouse.
        double blockX = centerX + (x - middleX()) / before, blockZ = centerZ + (y - middleZ()) / before;
        centerX = blockX - (x - middleX()) / zoom;
        centerZ = blockZ - (y - middleZ()) / zoom;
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
        if (jump != null && getFocused() == jump) {
            if (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_NUMPADENTER) {
                jumpTyped();
                return true;
            }
            if (e.key() == InputConstants.KEY_ESCAPE) {
                endJump();
                return true;
            }
        }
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
        if (!(getFocused() instanceof EditBox) && MilosMapClient.searchKey != null && MilosMapClient.searchKey.matches(e)) {
            focusSearch();
            swallowChar = true;
            return true;
        }
        if (!(getFocused() instanceof EditBox)) {
            for (Feature feature : Features.all()) if (Settings.enabled && feature.keyPressed(this, e)) return true;
        }
        if (!(getFocused() instanceof EditBox) && e.key() == InputConstants.KEY_ESCAPE) {
            if (!menu.isEmpty()) {
                closeMenu();
                if (menuOfDrag) clearSelection();
                return true;
            }
            if (layerOpen || heightOpen) { layerOpen = heightOpen = false; return true; }
            if (moreOpen) { moreOpen = false; return true; }
            if (panel.section() != null) { panel.close(); return true; }
            if (Settings.selection != null) { clearSelection(); return true; }
        }
        if (!(getFocused() instanceof EditBox) && MilosMapClient.openKey != null && MilosMapClient.openKey.matches(e)) { onClose(); return true; }
        return super.keyPressed(e);
    }

    @Override
    public void removed() {
        panel.leave();
        Settings.setOption("map.zoom", Double.toString(zoom));
        MapTextures.closeView();
        CAMERA.reset();
        if (painter != null) painter.close();
        super.removed();
    }
}
