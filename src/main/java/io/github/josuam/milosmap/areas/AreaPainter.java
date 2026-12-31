package io.github.josuam.milosmap.areas;

import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapimage.Quads;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import static io.github.josuam.milosmap.areas.AreaFeature.onScreen;

/** Wie ein Gebiet auf der Karte aussieht: Fläche, Rand und Beschriftung. */
final class AreaPainter {
    private AreaPainter() {}

    static void paint(Quads quads, MapView view, Area area, List<List<double[]>> rings, boolean chosen) {
        AreaFeature.fill(quads, view, rings, (chosen ? 0x50000000 : 0x28000000) | area.color());
        for (List<double[]> r : rings) AreaFeature.outline(quads, view, r, true, chosen ? 2 : 1, 0xFF000000 | area.color());
    }

    static void label(GuiGraphicsExtractor g, MapView view, Area area, List<List<int[]>> rings, List<List<double[]>> shape) {
        if (!onScreen(view, shape)) return;
        int[] box = Areas.bounds(rings);
        double wide = Math.abs(view.screenX(box[2]) - view.screenX(box[0]));
        if (wide < 24) return;
        double[] middle = Areas.labelPoint(rings);
        double[] at = view.place(middle[0], middle[1]);
        int x = (int) at[0], y = (int) at[1] - (area.assignedName().isEmpty() ? 4 : 9);
        if (view.font().width(area.name()) <= wide + 40) g.text(view.font(), area.name(), x - view.font().width(area.name()) / 2, y, 0xFFFFFFFF, true);
        if (!area.assignedName().isEmpty()) {
            g.text(view.font(), area.assignedName(), x - view.font().width(area.assignedName()) / 2, y + 10, 0xFF000000 | area.color(), true);
        }
    }
}
