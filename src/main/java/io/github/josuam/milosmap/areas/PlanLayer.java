package io.github.josuam.milosmap.areas;

import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.core.PlanShape;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.mapimage.Quads;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Der Dorfplan auf der Karte, nur zum Ansehen (gezeichnet wird er auf der Webseite): Straßen unten, darüber Flächen und Namen. */
final class PlanLayer {
    private PlanLayer() {}

    /** Die Mitte des Blocks: Linien des Plans liegen auf Blöcken, nicht auf Blockecken. */
    private static List<double[]> line(MapView view, List<int[]> blocks) {
        return blocks.stream().map(p -> view.place(p[0] + 0.5, p[1] + 0.5)).toList();
    }

    static void draw(GuiGraphicsExtractor g, MapView view, List<PlanShape> plan) {
        Quads quads = new Quads(g);
        List<PlanShape> named = new ArrayList<>();
        for (PlanShape shape : plan) {
            if (!shape.art().equals("strasse")) continue;
            List<double[]> points = line(view, shape.line());
            int width = (int) Math.max(1, Math.round(shape.width() * view.zoom()));
            for (int i = 1; i < points.size(); i++) DrawingFeature.segment(quads, view, points.get(i - 1), points.get(i), width, 0xC0000000 | shape.color());
        }
        for (PlanShape shape : plan) {
            if (shape.rings().isEmpty()) continue;
            List<List<double[]>> rings = AreaFeature.screen(view, shape.rings());
            int[] box = Areas.bounds(shape.rings());
            // Weit herausgezoomt wäre ein Haus nur noch ein Krümel.
            if (!AreaFeature.onScreen(view, rings) || (box[2] - box[0]) * view.zoom() < 3) continue;
            int alpha = switch (shape.art()) {
                case "haus", "platz" -> 0x90000000;
                case "feld" -> 0x50000000;
                default -> 0x20000000;
            };
            AreaFeature.fill(quads, view, rings, alpha | shape.color());
            for (List<double[]> ring : rings) AreaFeature.outline(quads, view, ring, true, 1, 0xFF000000 | shape.color());
            named.add(shape);
        }
        List<double[]> dots = new ArrayList<>();
        List<String> dotNames = new ArrayList<>();
        for (PlanShape shape : plan) {
            if (!shape.art().equals("waypoint") || view.zoom() < 0.5) continue;
            double[] at = line(view, shape.line()).getFirst();
            if (at[0] < 0 || at[1] < 0 || at[0] > view.width() || at[1] > view.height()) continue;
            quads.rect((float) at[0] - 3, (float) at[1] - 3, (float) at[0] + 3, (float) at[1] + 3, 0xFFFFFFFF);
            quads.rect((float) at[0] - 2, (float) at[1] - 2, (float) at[0] + 2, (float) at[1] + 2, 0xFF000000 | shape.color());
            dots.add(at);
            dotNames.add(Text.plain(shape.name(), 60));
        }
        quads.draw(g);
        for (PlanShape shape : named) label(g, view, shape);
        for (int i = 0; i < dots.size(); i++) centered(g, view, dotNames.get(i), dots.get(i)[0], dots.get(i)[1] - 13, 0xFFFFFFFF);
    }

    /** Name und Besitzer, sobald sie in die Fläche passen. */
    private static void label(GuiGraphicsExtractor g, MapView view, PlanShape shape) {
        String name = Text.plain(shape.name(), 60), owner = Text.plain(shape.owner(), 80);
        int[] box = Areas.bounds(shape.rings());
        double wide = (box[2] - box[0]) * view.zoom();
        double[] middle = Areas.labelPoint(shape.rings());
        double[] at = view.place(middle[0], middle[1]);
        boolean both = !name.isEmpty() && !owner.isEmpty();
        if (!name.isEmpty() && view.font().width(name) <= wide) centered(g, view, name, at[0], at[1] - (both ? 9 : 4), 0xFFFFFFFF);
        if (!owner.isEmpty() && view.font().width(owner) <= wide) centered(g, view, owner, at[0], at[1] + (both ? 1 : -4), 0xFFD0D0D0);
    }

    private static void centered(GuiGraphicsExtractor g, MapView view, String words, double x, double y, int color) {
        g.text(view.font(), words, (int) x - view.font().width(words) / 2, (int) y, color, true);
    }
}
