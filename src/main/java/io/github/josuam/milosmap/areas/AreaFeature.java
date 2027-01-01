package io.github.josuam.milosmap.areas;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.Outlines;
import io.github.josuam.milosmap.core.PlanShape;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.drawing.PlanTool;
import io.github.josuam.milosmap.drawing.Toolbar;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Gebiete auf der Karte: immer zu sehen (Einstellung), bearbeitet werden sie beim Planen. Was die Werkzeuge dabei tun, steht
 * in {@link PlanInput}, das Ziehen der Ecken in {@link CornerEdit}.
 */
public final class AreaFeature implements Feature {
    static final String SHOWN = "areasShown", PLAN = "areasPlan", FILL = "areasFill";

    private static String selected = "";
    private final PlanInput input = new PlanInput();
    private final CornerEdit corners = new CornerEdit();
    private MapView shownIn;
    private PlanTool tool = PlanTool.NONE;

    public AreaFeature() {
        AreaBook.resume = this::resume;
        // „Fertig anlegen“ in der Liste bekommt so dieselben Stufen wie das Werkzeug.
        AreaBook.stairs = corners -> {
            List<int[]> ring = Outlines.stairs(corners);
            return ring.isEmpty() ? corners : ring;
        };
    }

    /** Aus der Liste der Gebiete: beim Planen mit „Gebiete“ an diesem Entwurf weiterzeichnen. */
    private void resume(MapView view, String id) {
        AreaBook.Draft draft = AreaBook.draft(id);
        if (draft == null) return;
        Toolbar.planArea(view);
        look(view);
        selected = "";
        input.take(draft);
    }

    static String selected() {
        return selected;
    }

    static void select(String id) {
        selected = id;
    }

    private void look(MapView view) {
        PlanTool now = Toolbar.planTool(view);
        if (view != shownIn) {
            shownIn = view;
            selected = "";
            input.reset();
            corners.reset();
        }
        if (now == tool) return;
        tool = now;
        input.reset();
        if (now == PlanTool.NONE) {
            selected = "";
            corners.reset();
        }
    }

    private boolean planning() {
        return tool != PlanTool.NONE;
    }

    static boolean filled() {
        return "on".equals(Settings.option(FILL, "off"));
    }

    private boolean hidden() {
        return "off".equals(Settings.option(SHOWN, "on")) && !planning();
    }

    private Area chosen(MapView view) {
        if (selected.isEmpty()) return null;
        for (Area area : PlanActions.areas(Points.dimensionOf(view.layer()))) if (area.id().equals(selected)) return area;
        return null;
    }

    private static double[] screen(MapView view, int[] p) {
        return view.place(p[0], p[1]);
    }

    static List<List<double[]>> screen(MapView view, List<List<int[]>> rings) {
        List<List<double[]>> out = new ArrayList<>();
        for (List<int[]> ring : rings) out.add(ring.stream().map(p -> screen(view, p)).toList());
        return out;
    }

    /** Die Fläche in waagerechten Streifen: jeder zweite Abschnitt zwischen den Kanten liegt innen. */
    static void fill(Quads quads, MapView view, List<List<double[]>> rings, int color) {
        double top = view.height(), bottom = 0;
        for (List<double[]> ring : rings) {
            for (double[] p : ring) {
                top = Math.min(top, p[1]);
                bottom = Math.max(bottom, p[1]);
            }
        }
        top = Math.max(0, top);
        bottom = Math.min(view.height(), bottom);
        List<Double> cuts = new ArrayList<>();
        for (double y = top; y < bottom; y += 2) {
            double middle = y + 1;
            cuts.clear();
            for (List<double[]> ring : rings) {
                for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
                    double[] a = ring.get(i), b = ring.get(j);
                    if ((a[1] > middle) != (b[1] > middle)) cuts.add(a[0] + (middle - a[1]) * (b[0] - a[0]) / (b[1] - a[1]));
                }
            }
            cuts.sort(null);
            for (int i = 0; i + 1 < cuts.size(); i += 2) {
                double from = Math.max(0, cuts.get(i)), to = Math.min(view.width(), cuts.get(i + 1));
                if (to > from) quads.rect((float) from, (float) y, (float) to, (float) Math.min(y + 2, bottom), color);
            }
        }
    }

    static void outline(Quads quads, MapView view, List<double[]> ring, boolean closed, int width, int color) {
        for (int i = 1; i < ring.size(); i++) DrawingFeature.segment(quads, view, ring.get(i - 1), ring.get(i), width, color);
        if (closed && ring.size() > 2) DrawingFeature.segment(quads, view, ring.getLast(), ring.getFirst(), width, color);
    }

    static boolean onScreen(MapView view, List<List<double[]>> rings) {
        double left = Double.MAX_VALUE, top = Double.MAX_VALUE, right = -Double.MAX_VALUE, bottom = -Double.MAX_VALUE;
        for (List<double[]> ring : rings) {
            for (double[] p : ring) {
                left = Math.min(left, p[0]);
                right = Math.max(right, p[0]);
                top = Math.min(top, p[1]);
                bottom = Math.max(bottom, p[1]);
            }
        }
        return right >= 0 && bottom >= 0 && left <= view.width() && top <= view.height();
    }

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        look(view);
        String dimension = Points.dimensionOf(view.layer());
        if (dimension == null) return;
        input.follow(tool, dimension);
        if (planning() || !"off".equals(Settings.option(PLAN, "on"))) {
            // Die Straßen kommen aus dem Planen (auch die nur auf diesem PC, ohne die gerade radierten).
            List<PlanShape> plan = new ArrayList<>(AreaBook.plan(dimension));
            plan.removeIf(shape -> shape.art().equals("strasse"));
            PlanActions.roads(dimension).forEach(road -> plan.add(road.shape()));
            PlanLayer.draw(g, view, plan);
        }
        Quads quads = new Quads(g);
        List<Area> areas = hidden() ? List.of() : PlanActions.areas(dimension);
        List<List<List<double[]>>> shapes = new ArrayList<>(areas.size());
        for (Area area : areas) {
            List<List<double[]>> rings = screen(view, corners.shape(area));
            shapes.add(rings);
            if (!onScreen(view, rings)) continue;
            boolean chosen = planning() && area.id().equals(selected);
            AreaPainter.paint(quads, view, area, rings, chosen);
        }
        if (planning()) input.preview(quads, view, dimension, mouseX, mouseY);
        quads.draw(g);
        for (int i = 0; i < areas.size(); i++) AreaPainter.label(g, view, areas.get(i), corners.shape(areas.get(i)), shapes.get(i));
        Area area = planning() ? chosen(view) : null;
        if (area != null && AreaBook.mayShape(area)) corners.draw(g, view, area);
    }

    @Override
    public void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        look(view);
        if (input.zone.open()) input.zone.draw(g, view, mouseX, mouseY);
    }

    @Override
    public boolean overButton(MapView view, double x, double y) {
        return input.zone.open();
    }

    @Override
    public boolean mousePressed(MapView view, MouseButtonEvent event) {
        look(view);
        boolean left = event.button() == InputConstants.MOUSE_BUTTON_LEFT, right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        if (input.zone.open()) {
            if (left) input.zone.click(view, event.x(), event.y());
            return true;
        }
        // Die Knöpfe gehören den Werkzeugen.
        if (!planning() || Toolbar.covers(view, event.x(), event.y()) || Points.dimensionOf(view.layer()) == null) return false;
        if (right && input.back()) return true;
        Area area = chosen(view);
        boolean shaping = area != null && !input.drawing() && tool != PlanTool.ERASER && !tool.team() && AreaBook.mayShape(area);
        if ((left || right) && shaping && corners.press(view, event, area)) return true;
        if (!left || !tool.drags()) return false;
        input.press(view, tool, event.x(), event.y());
        return true;
    }

    @Override
    public void mouseDragged(MapView view, MouseButtonEvent event) {
        if (corners.dragging()) corners.dragged(view, event);
        else input.drag(view, event.x(), event.y());
    }

    @Override
    public void mouseReleased(MapView view, MouseButtonEvent event) {
        if (corners.dragging()) corners.released(view);
        else if (input.dragging()) input.release(view, event.x(), event.y());
    }

    @Override
    public boolean clicked(MapView view, double x, double y) {
        look(view);
        return planning() && input.click(view, tool, x, y);
    }

    static void say(Component problem) {
        MilosMapClient.chat(MilosMapClient.prefixed(problem.copy().withStyle(ChatFormatting.RED)));
    }

    @Override
    public boolean keyPressed(MapView view, KeyEvent event) {
        look(view);
        boolean escape = event.key() == InputConstants.KEY_ESCAPE;
        if (input.zone.open()) {
            if (escape) input.zone.close();
            return escape;
        }
        if (!planning()) return false;
        if (event.key() == InputConstants.KEY_RETURN) return input.finish(view);
        if (!escape) return false;
        // Esc legt Angefangenes beiseite (es bleibt als Entwurf in der Liste); die Werkzeuge bleiben.
        if (input.drawing()) input.aside();
        else if (!selected.isEmpty()) PlanActions.deselect(view);
        else return false;
        return true;
    }

    @Override
    public void tick(Minecraft mc) {
        if (input.drawing()) input.check();
    }

    @Override
    public String settingsSection() {
        return "map";
    }

    @Override
    public void settings(SidePanel panel) {
        panel.toggle("areas_shown", "milosmap_areas.shown", () -> !"off".equals(Settings.option(SHOWN, "on")),
                () -> Settings.setOption(SHOWN, "off".equals(Settings.option(SHOWN, "on")) ? null : "off"));
        panel.toggle("areas_fill", "milosmap_areas.fill", AreaFeature::filled,
                () -> Settings.setOption(FILL, filled() ? null : "on"));
        panel.toggle("areas_plan", "milosmap_areas.plan", () -> !"off".equals(Settings.option(PLAN, "on")),
                () -> Settings.setOption(PLAN, "off".equals(Settings.option(PLAN, "on")) ? null : "off"));
        panel.toggle("areas_web", "milosmap_areas.web", AreaBook::webShown, AreaBook::toggleWeb);
    }

    @Override
    public void disconnected() {
        selected = "";
        input.reset();
        corners.reset();
        PlanActions.forget();
    }
}
