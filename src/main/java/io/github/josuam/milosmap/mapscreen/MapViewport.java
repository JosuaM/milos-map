package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.Camera3d;
import io.github.josuam.milosmap.core.Names;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Der Ausschnitt der Karte: Mitte und Zoom (bleiben über das Schließen hinaus, der Zoom auch über einen Neustart) und die
 * Umrechnung zwischen Bildpunkten der Oberfläche und Blöcken, samt der Kamera der räumlichen Karte.
 *
 * <p>Die Verschiebung der Karte liegt auf ganzen Bildschirmpunkten. Gerechnet wird ab einem ganzen Oberflächenpunkt, damit
 * Kacheln, Marker und Gebiete gleich runden; den Rest (unter einem Oberflächenpunkt) verschiebt {@link #shiftWorld} alles
 * gemeinsam. So rückt beim Schieben nichts gegeneinander, und jeder Block sieht immer gleich aus.
 */
final class MapViewport {
    /** Centre and zoom (screen pixels per block) are kept when the screen is opened again; the zoom also over a restart. */
    private static double centerX = Double.NaN, centerZ, zoom = 1.0;
    private static boolean zoomLoaded;
    /** Dimension the centre belongs to (nether coordinates are an eighth of overworld coordinates). */
    private static String centerDimension = "";
    /** Welt, zu der die Kartenmitte gehört: in einer anderen geht die Karte bei dir auf. */
    private static String centerWorld = "";
    /** Von außen gesetzte Ansicht (Spieltest): beim nächsten Öffnen nicht auf den Spieler springen. */
    private static boolean keepView;

    /** Die Kamera der räumlichen Karte; ist sie flach, liegt alles an seinem Platz. */
    static final Camera3d CAMERA = new Camera3d();

    private final MapScreen screen;
    /** Ganzer Block, auf den sich die Kacheln beim Zeichnen beziehen. */
    private int anchorX, anchorZ;

    MapViewport(MapScreen screen) {
        this.screen = screen;
    }

    // ----- Mitte und Zoom ------------------------------------------------------------------------------------------------

    static void loadZoom() {
        if (zoomLoaded) return;
        zoomLoaded = true;
        try {
            double saved = Double.parseDouble(Settings.option("map.zoom", "1.0"));
            if (saved > 0 && Double.isFinite(saved)) zoom = withinZoom(saved);
        } catch (NumberFormatException e) {
            // Unlesbar: es bleibt beim Üblichen.
        }
    }

    static void saveZoom() {
        Settings.setOption("map.zoom", Double.toString(zoom));
    }

    static double windowScale() { return Minecraft.getInstance().getWindow().getGuiScale(); }

    /** As on the website: from the whole island (64 blocks per screen pixel) to 128 screen pixels per block, in the same steps. */
    private static double withinZoom(double zoom) {
        return Math.max(1 / 64.0 / windowScale(), Math.min(128.0 / windowScale(), zoom));
    }

    /** Looks at a place of the current dimension from outside (for automated tests). */
    static void lookAt(double x, double z, double pixelsPerBlock) {
        centerX = x;
        centerZ = z;
        zoom = pixelsPerBlock;
        centerDimension = Names.dimensionOf(MilosMapClient.currentLayer());
        centerWorld = MilosMapClient.worldKey();
        keepView = true;
        zoomLoaded = true;
    }

    static double[] center() { return new double[] {centerX, centerZ}; }

    /** Bildpunkte (der Oberfläche) je Block; ohne offene Karte der zuletzt genutzte Wert. */
    static double zoom() { return zoom; }

    double centerX() { return centerX; }

    double centerZ() { return centerZ; }

    void centerOn(double blockX, double blockZ) {
        centerX = blockX;
        centerZ = blockZ;
    }

    /** Nach einer anderen Oberflächengröße gelten andere Grenzen. */
    void clampZoom() {
        zoom = withinZoom(zoom);
    }

    void zoomTo(double wanted) {
        zoom = withinZoom(wanted);
    }

    /** Jedes Öffnen zeigt dich in der Mitte; eine angesehene andere Dimension wird dabei verlassen. */
    void centerOnSelf() {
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

    /** Die Mitte gehört ab jetzt zu dieser Dimension, so wie sie gerade steht. */
    void dimension(String dimension) {
        centerDimension = dimension;
    }

    /**
     * Keep looking at the same place of the world: rechnet die Mitte auf diese Dimension um.
     * {@code false}: Sie gehörte schon zu ihr.
     */
    boolean switchDimension(String dimension) {
        if (dimension.equals(centerDimension)) return false;
        double factor = dimension.equals("minecraft_the_nether") ? 0.125 : centerDimension.equals("minecraft_the_nether") ? 8 : 1;
        centerX *= factor;
        centerZ *= factor;
        centerDimension = dimension;
        return true;
    }

    /** Verschiebt die Karte um so viele Bildpunkte mit der Maus. */
    void pan(double dx, double dy) {
        centerX -= dx / zoom;
        centerZ -= dy / zoom;
    }

    void zoomAt(double x, double y, double factor) {
        double before = zoom;
        zoom = withinZoom(zoom * factor);
        // The block under the mouse stays under the mouse.
        double blockX = centerX + (x - middleX()) / before, blockZ = centerZ + (y - middleZ()) / before;
        centerX = blockX - (x - middleX()) / zoom;
        centerZ = blockZ - (y - middleZ()) / zoom;
    }

    // ----- Umrechnen -----------------------------------------------------------------------------------------------------

    double middleX() { return screen.width / 2.0; }

    double middleZ() { return screen.height / 2.0; }

    /** Lage des Blocks 0 in Oberflächenpunkten, auf ganze Bildschirmpunkte gerundet. */
    private static double origin(double middle, double center) {
        double scale = windowScale();
        return Math.round((middle - center * zoom) * scale) / scale;
    }

    double screenX(double blockX) { return Math.floor(origin(middleX(), centerX)) + blockX * zoom; }

    double screenZ(double blockZ) { return Math.floor(origin(middleZ(), centerZ)) + blockZ * zoom; }

    double blockX(double screenX) { return (screenX - origin(middleX(), centerX)) / zoom; }

    double blockZ(double screenZ) { return (screenZ - origin(middleZ(), centerZ)) / zoom; }

    /** Die Blöcke an den vier Rändern des Bildes. */
    double left() { return blockX(0); }

    double right() { return blockX(screen.width); }

    double top() { return blockZ(0); }

    double bottom() { return blockZ(screen.height); }

    float shiftX() { double o = origin(middleX(), centerX); return (float) (o - Math.floor(o)); }

    float shiftZ() { double o = origin(middleZ(), centerZ); return (float) (o - Math.floor(o)); }

    /** Ab hier liegt alles auf der Karte; endet mit {@code popMatrix}. */
    void shiftWorld(GuiGraphicsExtractor g) {
        g.pose().pushMatrix();
        g.pose().translate(shiftX(), shiftZ());
    }

    /**
     * Ab hier wird in Blöcken gezeichnet, relativ zum Anker ({@link #anchorX}, {@link #anchorZ}). Die Kacheln behalten so beim
     * Bewegen und Zoomen ihre Lage zueinander; einzeln auf ganze Bildpunkte gerundet rückten sie gegeneinander.
     */
    void beginWorld(GuiGraphicsExtractor g) {
        anchorX = (int) Math.floor(centerX);
        anchorZ = (int) Math.floor(centerZ);
        g.pose().pushMatrix();
        g.pose().translate((float) screenX(anchorX), (float) screenZ(anchorZ));
        g.pose().scale((float) zoom, (float) zoom);
    }

    int anchorX() { return anchorX; }

    int anchorZ() { return anchorZ; }

    /** Wo etwas in der Höhe {@code y} ({@code NaN}: am Boden) im Bild zu sehen ist. */
    double[] place(double blockX, double y, double blockZ) {
        double[] at = CAMERA.placed(blockX, blockZ, y);
        return new double[] {screenX(at[0]), screenZ(at[1])};
    }

    /** Auf welchen Block diese Stelle des Schirms zeigt; nah herangezoomt neigt sich, was hoch ist, über seine Nachbarn. */
    double[] pointed(double mouseX, double mouseY) {
        var window = Minecraft.getInstance().getWindow();
        return CAMERA.pointed(blockX(drawn(mouseX, window.getWidth(), window.getGuiScaledWidth())),
                blockZ(drawn(mouseY, window.getHeight(), window.getGuiScaledHeight())));
    }

    /**
     * Die Mausposition in den Punkten, in denen gezeichnet wird, in der Mitte ihres Bildpunkts. Minecraft rundet die Oberflächengröße
     * auf und teilt die Maus danach: Ist das Fenster nicht durch die Oberflächengröße teilbar, läuft sie zum Rand hin um bis zu einen
     * Oberflächenpunkt davon, und ein Klick träfe den Nachbarblock.
     */
    private static double drawn(double mouse, int pixels, int gui) {
        double scale = windowScale();
        return mouse * (pixels / scale) / gui + 0.5 / scale;
    }

    /** Dasselbe als ganzer Block. */
    int[] pointedBlock(double mouseX, double mouseY) {
        double[] at = pointed(mouseX, mouseY);
        return new int[] {(int) Math.floor(at[0]), (int) Math.floor(at[1])};
    }
}
