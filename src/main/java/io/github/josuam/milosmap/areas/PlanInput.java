package io.github.josuam.milosmap.areas;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Outlines;
import io.github.josuam.milosmap.core.Wand;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.drawing.PlanTool;
import io.github.josuam.milosmap.drawing.Toolbar;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.panel.AdminPanel;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Was Ziehen und Klicken beim Planen tut: Gebiete von Hand, als Rechteck, Ecke für Ecke oder mit dem Zauberstab, Straßen,
 * Radierer und die Zonen des Teams. Und die Vorschau dazu.
 */
final class PlanInput {
    private static final int GRAB = CornerEdit.GRAB;
    /** Ab so vielen Bildpunkten ist es Ziehen statt Klicken. */
    private static final int DRAGGED = 4;

    final ZoneWindow zone = new ZoneWindow();
    /** Die schon geklickten Ecken eines Gebiets. */
    private final PlanDraft draft = new PlanDraft();
    /** Zählt, wie oft alles beiseitegelegt wurde: Ein spätes Ergebnis des Zauberstabs wird dann zum Entwurf. */
    private int laidAside;
    /** Der laufende Zug in Blöcken, leer: keiner. */
    private final List<double[]> path = new ArrayList<>();
    private PlanTool held = PlanTool.NONE;
    private double startX, startY;
    private boolean moved, searching;
    private PlanActions.Erasing erasing;

    boolean dragging() {
        return held != PlanTool.NONE;
    }

    boolean drawing() {
        return !draft.empty();
    }

    /** Werkzeug oder Karte weg: Angefangene Ecken bleiben als Entwurf. */
    void reset() {
        draft.leave();
        laidAside++;
        path.clear();
        held = PlanTool.NONE;
        erasing = null;
        zone.close();
    }

    // ----- Ziehen --------------------------------------------------------------------------------------------------------

    void press(MapView view, PlanTool tool, double x, double y) {
        held = tool;
        startX = x;
        startY = y;
        moved = false;
        path.clear();
        path.add(view.pointed(x, y));
        erasing = tool == PlanTool.ERASER ? new PlanActions.Erasing(Points.dimensionOf(view.layer())) : null;
    }

    void drag(MapView view, double x, double y) {
        if (held == PlanTool.NONE) return;
        if (Math.hypot(x - startX, y - startY) >= DRAGGED) moved = true;
        double[] to = view.pointed(x, y), last = path.getLast();
        if (held == PlanTool.ERASER) {
            if (moved) erase(view, x, y, false);
        } else if (held != PlanTool.PEN && path.size() > 1) path.set(path.size() - 1, to);
        else if (held != PlanTool.PEN || Math.hypot(view.screenX(to[0]) - view.screenX(last[0]), view.screenZ(to[1]) - view.screenZ(last[1])) >= 2) {
            path.add(to);
        }
    }

    void release(MapView view, double x, double y) {
        PlanTool tool = held;
        held = PlanTool.NONE;
        List<double[]> drawn = new ArrayList<>(path);
        path.clear();
        String dimension = Points.dimensionOf(view.layer());
        if (tool == PlanTool.NONE || dimension == null) return;
        if (!moved) {
            if (tool == PlanTool.ERASER) erase(view, x, y, true);
            else if (!tool.team()) pick(view, x, y);
            erasing = null;
            return;
        }
        erasing = null;
        if (drawn.size() < 2) return;
        int[] from = column(drawn.getFirst()), to = column(drawn.getLast());
        switch (tool) {
            case PEN -> {
                List<int[]> ring = Outlines.freehand(drawn.stream().map(p -> new int[] {(int) Math.round(p[0]), (int) Math.round(p[1])}).toList());
                if (!ring.isEmpty()) PlanActions.create(view, dimension, ring);
            }
            case RECT -> PlanActions.create(view, dimension, Outlines.box(from[0], from[1], to[0], to[1]));
            case STREET -> {
                if (from[0] != to[0] || from[1] != to[1]) PlanActions.road(view, dimension, from, to);
            }
            case DELETE -> zone.open(view, dimension, new int[] {from[0], from[1], to[0], to[1]});
            // Sperrzone und öffentliches Gebiet: wie vom Rechteck der Karte aus, mit ausgefüllten Ecken in der Verwaltung.
            case LOCK -> {
                AdminPanel.lockZone(new int[] {from[0], from[1], to[0], to[1]});
                view.open("admin");
            }
            case PUBLIC -> {
                AdminPanel.publicArea(new int[] {from[0], from[1], to[0], to[1]});
                view.open("admin");
            }
            default -> {}
        }
    }

    /** Der Block unter der Stelle. */
    private static int[] column(double[] at) {
        return new int[] {(int) Math.floor(at[0]), (int) Math.floor(at[1])};
    }

    /** Ein Klick (ohne Ziehen) wählt das Gebiet darunter; daneben ist nichts mehr gewählt. */
    private boolean pick(MapView view, double x, double y) {
        Area hit = under(view, x, y);
        if (hit == null) PlanActions.deselect(view);
        else PlanActions.show(view, hit.id());
        return hit != null;
    }

    /** Das kleinste Gebiet unter dem Zeiger (es liegt oben). */
    private static Area under(MapView view, double x, double y) {
        double[] at = view.pointed(x, y);
        Area hit = null;
        for (Area area : PlanActions.areas(Points.dimensionOf(view.layer()))) {
            if (area.contains((int) Math.floor(at[0]), (int) Math.floor(at[1]))) hit = area;
        }
        return hit;
    }

    /** Radiert, was der Zeiger berührt: Straßen und Ränder; ein Klick auch das Gebiet, in dem er liegt. */
    private void erase(MapView view, double x, double y, boolean click) {
        if (erasing == null) return;
        String dimension = Points.dimensionOf(view.layer());
        for (PlanRoads.Road road : PlanActions.roads(dimension)) {
            List<double[]> line = road.shape().line().stream().map(p -> view.place(p[0] + 0.5, p[1] + 0.5)).toList();
            if (touches(line, false, x, y, Math.max(GRAB, road.shape().width() * view.zoom() / 2))) {
                erasing.road(road);
                if (click) return;
            }
        }
        if (click) {
            Area hit = under(view, x, y);
            if (hit != null) erasing.area(view, hit);
            return;
        }
        for (Area area : PlanActions.areas(dimension)) {
            for (List<double[]> ring : AreaFeature.screen(view, area.rings())) {
                if (touches(ring, true, x, y, GRAB)) erasing.area(view, area);
            }
        }
    }

    private static boolean touches(List<double[]> line, boolean closed, double x, double y, double reach) {
        for (int i = 0; i + 1 < line.size() + (closed ? 1 : 0); i++) {
            double[] a = line.get(i), b = line.get((i + 1) % line.size());
            double dx = b[0] - a[0], dy = b[1] - a[1], length = dx * dx + dy * dy;
            double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / length));
            if (Math.hypot(x - a[0] - t * dx, y - a[1] - t * dy) <= reach) return true;
        }
        return false;
    }

    /** An diesem Entwurf aus der Liste weiterzeichnen. */
    void take(AreaBook.Draft kept) {
        draft.take(kept);
    }

    /** Die angefangenen Ecken beiseitelegen, um etwas anderes anzufangen. */
    void aside() {
        draft.aside();
    }

    /** Je Bild: zur gezeigten Dimension den angefangenen Entwurf aufnehmen. */
    void follow(PlanTool tool, String dimension) {
        if (tool == PlanTool.AREA) draft.follow(dimension);
    }

    /** Je Takt: In der Liste Gelöschtes verschwindet auch hier. */
    void check() {
        draft.check();
    }

    // ----- Klicken -------------------------------------------------------------------------------------------------------

    /** Ein Klick mit „Gebiete“ oder dem Zauberstab. */
    boolean click(MapView view, PlanTool tool, double x, double y) {
        String dimension = Points.dimensionOf(view.layer());
        if (dimension == null) return false;
        if (tool == PlanTool.WAND) {
            int[] at = column(view.pointed(x, y));
            spread(view, dimension, at[0], at[1]);
            return true;
        }
        if (tool != PlanTool.AREA) return false;
        draft.check();
        if (!draft.empty()) {
            List<int[]> corners = draft.corners();
            double[] first = view.place(corners.getFirst()[0], corners.getFirst()[1]);
            if (corners.size() >= 3 && Math.hypot(first[0] - x, first[1] - y) <= GRAB) finish(view);
            else if (corners.size() < Outlines.MOST) add(view, dimension, x, y);
            return true;
        }
        // Erst was gewählt ist abwählen, dann anfangen.
        boolean chosen = !AreaFeature.selected().isEmpty();
        if (!pick(view, x, y) && !chosen) add(view, dimension, x, y);
        return true;
    }

    private void add(MapView view, String dimension, double x, double y) {
        int[] p = CornerEdit.block(view, x, y);
        List<int[]> corners = draft.corners();
        if (corners.isEmpty() || corners.getLast()[0] != p[0] || corners.getLast()[1] != p[1]) draft.add(dimension, p);
    }

    /** Rechtsklick nimmt die letzte Ecke zurück. */
    boolean back() {
        draft.check();
        if (draft.empty()) return false;
        draft.removeLast();
        return true;
    }

    boolean finish(MapView view) {
        draft.check();
        if (draft.corners().size() < 3) return false;
        List<int[]> ring = Toolbar.stairs() ? Outlines.stairs(draft.corners()) : List.copyOf(draft.corners());
        // Alle Ecken auf einer Linie: nichts anzulegen, aber auch nichts wegzuwerfen.
        if (ring.isEmpty() || Areas.size(ring) < 1) return true;
        String dimension = draft.dimension(), id = draft.id();
        draft.aside();
        PlanActions.create(view, dimension, ring, id);
        return true;
    }

    /** Die Fläche um den Block suchen (abseits des Spiel-Fadens) und als neues Gebiet anlegen. */
    private void spread(MapView view, String dimension, int x, int z) {
        MapStore store = MilosMapClient.store();
        if (store == null || searching) return;
        searching = true;
        String layer = view.layer();
        int level = Toolbar.wandLevel(), asked = laidAside;
        String color = Toolbar.planColor();
        CompletableFuture.supplyAsync(() -> Wand.find(new MapCells(store, layer), x, z, level))
                .whenComplete((ring, error) -> Minecraft.getInstance().execute(() -> {
                    searching = false;
                    if (ring == null || ring.size() < 3) AreaFeature.say(Component.translatable("milosmap_areas.wand.none"));
                    else if (asked == laidAside && Minecraft.getInstance().gui.screen() == view) PlanActions.create(view, dimension, ring);
                    else AreaBook.saveDraft("", dimension, ring, false, color);
                }));
    }

    // ----- Vorschau ------------------------------------------------------------------------------------------------------

    void preview(Quads quads, MapView view, String dimension, int mouseX, int mouseY) {
        if (!draft.empty() && dimension.equals(draft.dimension())) polygon(quads, view, mouseX, mouseY);
        int color = 0xFF000000 | Integer.parseInt(Toolbar.planColor().substring(1), 16);
        if (zone.open()) box(quads, view, zone.rect(), 0xFFFF4040);
        if (held == PlanTool.NONE || held == PlanTool.ERASER || !moved || path.size() < 2) return;
        double[] first = path.getFirst(), last = path.getLast();
        switch (held) {
            case PEN -> AreaFeature.outline(quads, view, path.stream().map(p -> view.place(p[0], p[1])).toList(), false, 1, color);
            case STREET -> DrawingFeature.segment(quads, view, centre(view, column(first)), centre(view, column(last)),
                    (int) Math.max(1, Math.round(PlanRoads.WIDTH * view.zoom())), color);
            default -> {
                int[] a = column(first), b = column(last);
                int shade = held == PlanTool.DELETE ? 0xFFFF4040 : held == PlanTool.LOCK ? 0xFFFFA030 : held == PlanTool.PUBLIC ? 0xFF40E060 : color;
                box(quads, view, new int[] {a[0], a[1], b[0], b[1]}, shade);
            }
        }
    }

    private static double[] centre(MapView view, int[] block) {
        return view.place(block[0] + 0.5, block[1] + 0.5);
    }

    private static void box(Quads quads, MapView view, int[] rect, int color) {
        List<int[]> corners = Outlines.box(rect[0], rect[1], rect[2], rect[3]);
        AreaFeature.outline(quads, view, AreaFeature.screen(view, List.of(corners)).getFirst(), true, 1, color);
    }

    private void polygon(Quads quads, MapView view, int mouseX, int mouseY) {
        List<int[]> fresh = draft.corners(), line = new ArrayList<>(fresh);
        line.add(CornerEdit.block(view, mouseX, mouseY));
        List<int[]> shown = Toolbar.stairs() ? Outlines.stairPath(line, line) : line;
        AreaFeature.outline(quads, view, AreaFeature.screen(view, List.of(shown)).getFirst(), false, 1, 0xFFFFFFFF);
        for (int i = 0; i < fresh.size(); i++) {
            double[] at = view.place(fresh.get(i)[0], fresh.get(i)[1]);
            int size = i == 0 ? 3 : 2;
            quads.rect((float) at[0] - size - 1, (float) at[1] - size - 1, (float) at[0] + size + 1, (float) at[1] + size + 1, 0xFF000000);
            quads.rect((float) at[0] - size, (float) at[1] - size, (float) at[0] + size, (float) at[1] + size, 0xFFFFFFFF);
        }
    }
}
