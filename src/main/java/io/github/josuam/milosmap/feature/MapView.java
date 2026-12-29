package io.github.josuam.milosmap.feature;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Der Kartenschirm, wie ihn die Funktionen sehen: Blöcke und Bildpunkte umrechnen, hinspringen, ein Seitenfeld öffnen. */
public interface MapView {
    int width();

    int height();

    /** Bildpunkte (der Oberfläche) je Block. */
    double zoom();

    double screenX(double blockX);

    double screenZ(double blockZ);

    double blockX(double screenX);

    double blockZ(double screenZ);

    /**
     * Wo etwas, das an dieser Stelle auf dem Boden steht, im Bild zu sehen ist: Ist die Karte räumlich, rückt Hohes von der Bildmitte weg.
     * Marker und Linien gehören hierhin; {@link #screenX} ist der Platz auf der flachen Karte.
     */
    double[] place(double blockX, double blockZ);

    /** Dasselbe für etwas in der Höhe {@code y}. */
    double[] place(double blockX, double y, double blockZ);

    /** Die Stelle der Karte, die hier zu sehen ist; das Gegenstück zu {@link #place}. */
    double[] pointed(double screenX, double screenY);

    /** Ein Rahmen um die Blöcke von der einen bis zur anderen Ecke (einschließlich). */
    void frame(GuiGraphicsExtractor g, int x1, int z1, int x2, int z2, int color);

    /** Die gezeigte Ebene der eigenen Karte, etwa {@code minecraft_overworld}. */
    String layer();

    /** Der Name, den der Kartenserver der gezeigten Dimension gibt; {@code null}, solange er nicht bekannt ist. */
    String serverDimension();

    /** Die Stelle in die Mitte holen. */
    void centerOn(double blockX, double blockZ);

    /** Öffnet das Seitenfeld mit dieser Kennung ({@link PanelTab#id}). */
    void open(String tab);

    /** Nach einer Änderung neu aufbauen. */
    void rebuild();

    Font font();

    /** Zeigt kurz eine Bestätigung über der Karte. */
    default void toast(String words) {}

    /** Linke obere Ecke des Knopfs dieser Kennung in der Spalte rechts, oder {@code null}. */
    default int[] rail(String id) { return null; }

    /** Schließt das Seitenfeld. */
    default void closePanel() {}
}
