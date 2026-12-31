package io.github.josuam.milosmap.areas;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * Die Ecken des gewählten Gebiets: blockgenau ziehen; die kleinen Punkte in der Mitte einer Kante fügen eine Ecke ein,
 * Rechtsklick nimmt eine weg.
 */
final class CornerEdit {
    static final int GRAB = 6;

    /** Die Ecke, die gerade gezogen wird, und die Form dabei. */
    private int ring = -1, corner = -1;
    private List<List<int[]>> moving;
    private String movingId = "";

    List<List<int[]>> shape(Area area) {
        return moving != null && movingId.equals(area.id()) ? moving : area.rings();
    }

    boolean dragging() {
        return corner >= 0;
    }

    void reset() {
        moving = null;
        ring = corner = -1;
    }

    private static void handle(Quads quads, double[] at, int size, int color) {
        quads.rect((float) at[0] - size - 1, (float) at[1] - size - 1, (float) at[0] + size + 1, (float) at[1] + size + 1, 0xFF000000);
        quads.rect((float) at[0] - size, (float) at[1] - size, (float) at[0] + size, (float) at[1] + size, color);
    }

    void draw(GuiGraphicsExtractor g, MapView view, Area area) {
        Quads handles = new Quads(g);
        for (List<double[]> r : AreaFeature.screen(view, shape(area))) {
            for (int i = 0; i < r.size(); i++) {
                double[] a = r.get(i), b = r.get((i + 1) % r.size());
                if (Math.hypot(b[0] - a[0], b[1] - a[1]) >= 4 * GRAB) handle(handles, new double[] {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2}, 1, 0xFFB0B0B0);
                handle(handles, a, 2, 0xFFFFFFFF);
            }
        }
        handles.draw(g);
    }

    /** {@code true}: Der Klick galt einer Ecke dieses Gebiets. */
    boolean press(MapView view, MouseButtonEvent event, Area area) {
        boolean right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        List<List<double[]>> rings = AreaFeature.screen(view, area.rings());
        for (int r = 0; r < rings.size(); r++) {
            List<double[]> points = rings.get(r);
            for (int i = 0; i < points.size(); i++) {
                if (Math.hypot(points.get(i)[0] - event.x(), points.get(i)[1] - event.y()) > GRAB) continue;
                if (!right) drag(area, r, i, Areas.copy(area.rings()));
                else if (points.size() > 3) {
                    List<List<int[]>> less = Areas.copy(area.rings());
                    less.get(r).remove(i);
                    save(view, area, less);
                }
                return true;
            }
        }
        if (right) return false;
        for (int r = 0; r < rings.size(); r++) {
            List<double[]> points = rings.get(r);
            for (int i = 0; i < points.size(); i++) {
                double[] a = points.get(i), b = points.get((i + 1) % points.size());
                if (Math.hypot(b[0] - a[0], b[1] - a[1]) < 4 * GRAB
                        || Math.hypot((a[0] + b[0]) / 2 - event.x(), (a[1] + b[1]) / 2 - event.y()) > GRAB) continue;
                if (area.rings().stream().mapToInt(List::size).sum() >= io.github.josuam.milosmap.core.Outlines.MOST) return true;
                List<List<int[]>> more = Areas.copy(area.rings());
                more.get(r).add(i + 1, block(view, event.x(), event.y()));
                drag(area, r, i + 1, more);
                return true;
            }
        }
        return false;
    }

    private void drag(Area area, int r, int i, List<List<int[]>> rings) {
        ring = r;
        corner = i;
        moving = rings;
        movingId = area.id();
    }

    /** Die Blockecke unter dem Zeiger. */
    static int[] block(MapView view, double x, double y) {
        double[] at = view.pointed(x, y);
        return new int[] {(int) Math.round(at[0]), (int) Math.round(at[1])};
    }

    void dragged(MapView view, MouseButtonEvent event) {
        if (corner >= 0 && moving != null) moving.get(ring).set(corner, block(view, event.x(), event.y()));
    }

    void released(MapView view) {
        if (corner < 0) return;
        corner = -1;
        for (Area area : PlanActions.areas(Points.dimensionOf(view.layer()))) {
            if (area.id().equals(movingId)) {
                save(view, area, moving);
                return;
            }
        }
        moving = null;
    }

    /** Die neue Form speichern; bis zur Antwort bleibt sie zu sehen. */
    private void save(MapView view, Area area, List<List<int[]>> rings) {
        moving = rings;
        movingId = area.id();
        PlanActions.reshape(Points.dimensionOf(view.layer()), area, rings, () -> moving = null);
    }
}
