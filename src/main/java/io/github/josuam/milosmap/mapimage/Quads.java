package io.github.josuam.milosmap.mapimage;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.josuam.milosmap.mixin.GuiGraphicsAccessor;
import java.util.Arrays;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/**
 * Viele einfarbige Rechtecke als ein einziger Eintrag der Oberfläche. {@code g.fill} legt je Rechteck einen eigenen an, den das
 * Spiel gegen alle vorherigen einsortiert: bei tausenden Strichen und Kreisen kostete das den Großteil eines Kartenbilds.
 * Gezeichnet wird in der Reihenfolge des Hinzufügens, Punkt für Punkt wie mit {@code g.fill}.
 */
public final class Quads {
    private final Matrix3x2f pose;
    private final ScreenRectangle bounds;
    private float[] corners = new float[8 * 16];
    private int[] colors = new int[16];
    private int count;

    /** Für Rechtecke irgendwo auf dem Bildschirm, in der gerade geltenden Lage. */
    public Quads(GuiGraphicsExtractor g) {
        this(g, new ScreenRectangle(0, 0, g.guiWidth(), g.guiHeight()));
    }

    private Quads(GuiGraphicsExtractor g, ScreenRectangle bounds) {
        pose = new Matrix3x2f(g.pose());
        this.bounds = bounds;
    }

    /** Für etwas Kleines in diesem Rechteck: Was sich nicht überdeckt, kann das Spiel weiter zusammenfassen. */
    public static Quads within(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        return new Quads(g, new ScreenRectangle(x, y, w, h).transformMaxBounds(g.pose()));
    }

    public void rect(float x0, float y0, float x1, float y1, int color) {
        if (x0 == x1 || y0 == y1) return;
        corners(Math.min(x0, x1), Math.min(y0, y1), Math.min(x0, x1), Math.max(y0, y1), Math.max(x0, x1), Math.max(y0, y1), Math.max(x0, x1), Math.min(y0, y1), color);
    }

    /** Ein Strich der Dicke {@code width} von a nach b, wie ein gedrehtes {@code fill(0, -width/2, Länge+1, …)}. */
    public void line(double ax, double ay, double bx, double by, int width, int color) {
        double dx = bx - ax, dy = by - ay;
        float angle = (float) Math.atan2(dy, dx), sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        float x = (float) ax, y = (float) ay, end = (int) Math.round(Math.hypot(dx, dy)) + 1;
        int up = -width / 2, down = up + width;
        corners(x - sin * up, y + cos * up, x - sin * down, y + cos * down, x + cos * end - sin * down, y + sin * end + cos * down,
                x + cos * end - sin * up, y + sin * end + cos * up, color);
    }

    /** Ein beliebiges Viereck, die Ecken gegen den Uhrzeigersinn ab oben links. */
    public void area(double[] a, double[] b, double[] c, double[] d, int color) {
        corners((float) a[0], (float) a[1], (float) b[0], (float) b[1], (float) c[0], (float) c[1], (float) d[0], (float) d[1], color);
    }

    private void corners(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
        if (count == colors.length) {
            corners = Arrays.copyOf(corners, corners.length * 2);
            colors = Arrays.copyOf(colors, colors.length * 2);
        }
        int at = count * 8;
        corners[at] = x0;
        corners[at + 1] = y0;
        corners[at + 2] = x1;
        corners[at + 3] = y1;
        corners[at + 4] = x2;
        corners[at + 5] = y2;
        corners[at + 6] = x3;
        corners[at + 7] = y3;
        colors[count++] = color;
    }

    /** Gibt alles Gesammelte auf einmal ab; danach nicht weiterbenutzen. */
    public void draw(GuiGraphicsExtractor g) {
        if (count > 0) ((GuiGraphicsAccessor) g).milosmap$renderState().addGuiElement(new Element(corners, colors, count, pose, bounds));
    }

    private record Element(float[] corners, int[] colors, int count, Matrix3x2fc pose, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer consumer) {
            for (int i = 0; i < count; i++) {
                for (int v = i * 8; v < i * 8 + 8; v += 2) consumer.addVertexWith2DPose(pose, corners[v], corners[v + 1]).setColor(colors[i]);
            }
        }

        @Override public GuiPipeline pipeline() { return GuiPipeline.DEFAULT; }
        @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
        @Override public ScreenRectangle scissorArea() { return null; }
    }
}
