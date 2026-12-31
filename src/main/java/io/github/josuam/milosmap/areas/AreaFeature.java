package io.github.josuam.milosmap.areas;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Wand;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Gebiete auf der Karte: immer zu sehen (Einstellung), bearbeitet werden sie mit dem Werkzeug neben den Zeichenwerkzeugen.
 * Klicken setzt Ecken, die erste Ecke oder Enter schließt; ein Klick in ein Gebiet wählt es, dann lassen sich die Ecken
 * blockgenau ziehen (kleine Punkte in der Mitte einer Kante fügen eine Ecke ein, Rechtsklick nimmt eine weg).
 */
public final class AreaFeature implements Feature {
    static final String SHOWN = "areasShown", PLAN = "areasPlan";
    private static final int BUTTON = 20, GRAB = 6, CORNERS_MOST = 1500;

    private static final String LEVEL = "areasWandLevel";
    private static boolean editing, wand, searching;
    private static String selected = "";
    private final List<int[]> fresh = new ArrayList<>();
    private String freshOn = "";
    private MapView shownIn;
    /** Die Ecke, die gerade gezogen wird, und die Form dabei. */
    private int ring = -1, corner = -1;
    private List<List<int[]>> moving;
    private String movingId = "";

    static String selected() {
        return selected;
    }

    static void select(String id) {
        selected = id;
    }

    private void look(MapView view) {
        if (view != shownIn) {
            shownIn = view;
            stop();
        }
        // Ein Zeichenwerkzeug wurde gewählt, oder die Werkzeuge sind zu.
        if (editing && (DrawingFeature.toolChosen() || DrawingFeature.extraButton(view) == null)) stop();
    }

    private void stop() {
        editing = false;
        wand = false;
        selected = "";
        fresh.clear();
        moving = null;
        ring = corner = -1;
    }

    private static boolean hidden() {
        return "off".equals(Settings.option(SHOWN, "on")) && !editing;
    }

    private List<List<int[]>> shape(Area area) {
        return moving != null && movingId.equals(area.id()) ? moving : area.rings();
    }

    private static Area chosen(MapView view) {
        for (Area area : AreaBook.in(Points.dimensionOf(view.layer()))) if (area.id().equals(selected)) return area;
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

    private static void handle(Quads quads, double[] at, int size, int color) {
        quads.rect((float) at[0] - size - 1, (float) at[1] - size - 1, (float) at[0] + size + 1, (float) at[1] + size + 1, 0xFF000000);
        quads.rect((float) at[0] - size, (float) at[1] - size, (float) at[0] + size, (float) at[1] + size, color);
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
        if (!"off".equals(Settings.option(PLAN, "on"))) PlanLayer.draw(g, view, AreaBook.plan(dimension));
        if (hidden()) return;
        List<Area> areas = AreaBook.in(dimension);
        List<List<List<double[]>>> shapes = new ArrayList<>(areas.size());
        Quads quads = new Quads(g);
        for (Area area : areas) {
            List<List<double[]>> rings = screen(view, shape(area));
            shapes.add(rings);
            if (!onScreen(view, rings)) continue;
            boolean chosen = editing && area.id().equals(selected);
            fill(quads, view, rings, (chosen ? 0x50000000 : 0x28000000) | area.color());
            for (List<double[]> r : rings) outline(quads, view, r, true, chosen ? 2 : 1, 0xFF000000 | area.color());
        }
        if (!fresh.isEmpty() && dimension.equals(freshOn)) {
            List<double[]> line = new ArrayList<>(fresh.stream().map(p -> screen(view, p)).toList());
            line.add(view.place(Math.round(view.pointed(mouseX, mouseY)[0]), Math.round(view.pointed(mouseX, mouseY)[1])));
            outline(quads, view, line, false, 1, 0xFFFFFFFF);
            for (int i = 0; i < fresh.size(); i++) handle(quads, line.get(i), i == 0 ? 3 : 2, 0xFFFFFFFF);
        }
        quads.draw(g);
        for (int i = 0; i < areas.size(); i++) label(g, view, areas.get(i), shape(areas.get(i)), shapes.get(i));
        Area area = editing ? chosen(view) : null;
        if (area == null || !AreaBook.mayShape(area)) return;
        Quads handles = new Quads(g);
        for (List<double[]> r : screen(view, shape(area))) {
            for (int i = 0; i < r.size(); i++) {
                double[] a = r.get(i), b = r.get((i + 1) % r.size());
                if (Math.hypot(b[0] - a[0], b[1] - a[1]) >= 4 * GRAB) handle(handles, new double[] {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2}, 1, 0xFFB0B0B0);
                handle(handles, a, 2, 0xFFFFFFFF);
            }
        }
        handles.draw(g);
    }

    private static void label(GuiGraphicsExtractor g, MapView view, Area area, List<List<int[]>> rings, List<List<double[]>> shape) {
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

    @Override
    public void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        look(view);
        int[] at = DrawingFeature.extraButton(view);
        if (at == null) return;
        if (editing) {
            int[] stick = above(at, 0), how = above(at, 1);
            GuiStyle.iconButton(g, stick[0], stick[1], "wand", inside(stick, mouseX, mouseY), wand);
            if (wand) {
                GuiStyle.button(g, how[0], how[1], BUTTON, BUTTON, inside(how, mouseX, mouseY), true);
                String number = String.valueOf(level() + 1);
                g.text(view.font(), number, how[0] + (BUTTON - view.font().width(number)) / 2, how[1] + 6, GuiStyle.WHITE, true);
            }
            String words = inside(stick, mouseX, mouseY) ? SidePanel.text("milosmap_areas.wand")
                    : wand && inside(how, mouseX, mouseY) ? SidePanel.text("milosmap_areas.wand.level" + level()) : null;
            if (words != null) {
                GuiStyle.tooltip(g, view.font(), words, stick[0] + BUTTON / 2 - view.font().width(words) / 2 - 4, stick[1] - 17, view.width(), view.height());
            }
        }
        if (editing && !selected.isEmpty()) {
            int[] pen = above(at, 2);
            GuiStyle.iconButton(g, pen[0], pen[1], "edit", inside(pen, mouseX, mouseY), false);
            if (inside(pen, mouseX, mouseY)) {
                String words = SidePanel.text("milosmap_areas.settings");
                GuiStyle.tooltip(g, view.font(), words, pen[0] + BUTTON / 2 - view.font().width(words) / 2 - 4, pen[1] - 17, view.width(), view.height());
            }
        }
        boolean over = inside(at, mouseX, mouseY);
        GuiStyle.iconButton(g, at[0], at[1], "area", over, editing);
        if (over) {
            String words = SidePanel.text("milosmap_areas.tool");
            GuiStyle.tooltip(g, view.font(), words, at[0] + BUTTON / 2 - view.font().width(words) / 2 - 4, at[1] - 17, view.width(), view.height());
        }
    }

    /** Zauberstab (0) und seine Stufe (1, links daneben) stehen über dem Gebiet-Werkzeug. */
    private static int[] above(int[] at, int i) {
        return new int[] {at[0] - i * (BUTTON + 3), at[1] - BUTTON - 3};
    }

    private static int level() {
        String saved = Settings.option(LEVEL, "1");
        return saved.equals("0") ? 0 : saved.equals("2") ? 2 : 1;
    }

    /** Die Fläche um den Block suchen (abseits des Spiel-Fadens) und als neues Gebiet anlegen. */
    private void spread(MapView view, String dimension, int x, int z) {
        MapStore store = MilosMapClient.store();
        if (store == null || searching) return;
        searching = true;
        String layer = view.layer();
        int level = level();
        CompletableFuture.supplyAsync(() -> Wand.find(new MapCells(store, layer), x, z, level))
                .whenComplete((ring, error) -> Minecraft.getInstance().execute(() -> {
                    searching = false;
                    if (ring == null || ring.size() < 3) say(Component.translatable("milosmap_areas.wand.none"));
                    else if (editing) create(view, dimension, List.of(ring));
                }));
    }

    private static boolean inside(int[] at, double x, double y) {
        return x >= at[0] && x < at[0] + BUTTON && y >= at[1] && y < at[1] + BUTTON;
    }

    @Override
    public boolean overButton(MapView view, double x, double y) {
        int[] at = DrawingFeature.extraButton(view);
        if (at == null) return false;
        return inside(at, x, y) || editing && (inside(above(at, 0), x, y) || wand && inside(above(at, 1), x, y)
                || !selected.isEmpty() && inside(above(at, 2), x, y));
    }

    @Override
    public boolean mousePressed(MapView view, MouseButtonEvent event) {
        look(view);
        int[] at = DrawingFeature.extraButton(view);
        if (at != null && event.button() == InputConstants.MOUSE_BUTTON_LEFT && inside(at, event.x(), event.y())) {
            GuiStyle.clickSound();
            if (editing) {
                stop();
                view.closePanel();
            } else {
                DrawingFeature.noTool();
                editing = true;
                view.toast(SidePanel.text("milosmap_areas.help"));
            }
            return true;
        }
        if (!editing) return false;
        if (at != null && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (inside(above(at, 0), event.x(), event.y())) {
                GuiStyle.clickSound();
                wand = !wand;
                fresh.clear();
                return true;
            }
            if (wand && inside(above(at, 1), event.x(), event.y())) {
                GuiStyle.clickSound();
                Settings.setOption(LEVEL, String.valueOf((level() + 1) % 3));
                return true;
            }
        }
        if (at != null && !selected.isEmpty() && event.button() == InputConstants.MOUSE_BUTTON_LEFT && inside(above(at, 2), event.x(), event.y())) {
            GuiStyle.clickSound();
            view.open(AreaPanel.ID);
            view.rebuild();
            return true;
        }
        boolean right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        if (right && !fresh.isEmpty()) {
            fresh.removeLast();
            return true;
        }
        Area area = chosen(view);
        if (area == null || !AreaBook.mayShape(area)) return false;
        List<List<double[]>> rings = screen(view, area.rings());
        for (int r = 0; r < rings.size(); r++) {
            List<double[]> points = rings.get(r);
            for (int i = 0; i < points.size(); i++) {
                if (Math.hypot(points.get(i)[0] - event.x(), points.get(i)[1] - event.y()) > GRAB) continue;
                if (right) {
                    if (points.size() > 3) {
                        List<List<int[]>> less = Areas.copy(area.rings());
                        less.get(r).remove(i);
                        save(view, area, less);
                    }
                } else drag(area, r, i, Areas.copy(area.rings()));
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
                if (area.rings().stream().mapToInt(List::size).sum() >= CORNERS_MOST) return true;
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
    private static int[] block(MapView view, double x, double y) {
        double[] at = view.pointed(x, y);
        return new int[] {(int) Math.round(at[0]), (int) Math.round(at[1])};
    }

    @Override
    public void mouseDragged(MapView view, MouseButtonEvent event) {
        if (corner >= 0 && moving != null) moving.get(ring).set(corner, block(view, event.x(), event.y()));
    }

    @Override
    public void mouseReleased(MapView view, MouseButtonEvent event) {
        if (corner < 0) return;
        corner = -1;
        for (Area area : AreaBook.in(Points.dimensionOf(view.layer()))) {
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
        JsonObject changes = new JsonObject();
        changes.add("ringe", Area.json(rings));
        AreaBook.change(area, changes, () -> moving = null, problem -> {
            moving = null;
            say(problem);
        });
    }

    @Override
    public boolean clicked(MapView view, double x, double y) {
        look(view);
        String dimension = Points.dimensionOf(view.layer());
        if (!editing || dimension == null) return false;
        if (wand) {
            double[] point = view.pointed(x, y);
            spread(view, dimension, (int) Math.floor(point[0]), (int) Math.floor(point[1]));
            return true;
        }
        if (!fresh.isEmpty()) {
            double[] first = screen(view, fresh.getFirst());
            if (fresh.size() >= 3 && Math.hypot(first[0] - x, first[1] - y) <= GRAB) finish(view);
            else if (fresh.size() < CORNERS_MOST) add(view, x, y);
            return true;
        }
        double[] at = view.pointed(x, y);
        int bx = (int) Math.floor(at[0]), bz = (int) Math.floor(at[1]);
        String hit = "";
        for (Area area : AreaBook.in(dimension)) if (area.contains(bx, bz)) hit = area.id();
        if (!hit.isEmpty()) {
            selected = hit;
            view.closePanel();
        } else if (!selected.isEmpty()) {
            selected = "";
            view.closePanel();
        } else {
            freshOn = dimension;
            add(view, x, y);
        }
        return true;
    }

    private void add(MapView view, double x, double y) {
        int[] p = block(view, x, y);
        if (fresh.isEmpty() || fresh.getLast()[0] != p[0] || fresh.getLast()[1] != p[1]) fresh.add(p);
    }

    private void finish(MapView view) {
        List<List<int[]>> rings = List.of(List.copyOf(fresh));
        String dimension = freshOn;
        fresh.clear();
        if (Areas.size(rings.getFirst()) < 1) return;
        create(view, dimension, rings);
    }

    /** Ein neues Gebiet in der zuletzt gewählten Sichtbarkeit; danach ist es gewählt und lässt sich benennen. */
    static void create(MapView view, String dimension, List<List<int[]>> rings) {
        String name = SidePanel.text("milosmap_areas.new", AreaBook.in(dimension).size() + 1);
        AreaBook.create(dimension, AreaPanel.lastVisibility(), name, DrawingFeature.chosenColor(), rings, null, id -> {
            selected = id;
        }, AreaFeature::say);
    }

    static void say(Component problem) {
        MilosMapClient.chat(MilosMapClient.prefixed(problem.copy().withStyle(ChatFormatting.RED)));
    }

    @Override
    public boolean keyPressed(MapView view, KeyEvent event) {
        look(view);
        if (!editing) return false;
        if (event.key() == InputConstants.KEY_RETURN && fresh.size() >= 3) {
            finish(view);
            return true;
        }
        if (event.key() != InputConstants.KEY_ESCAPE) return false;
        if (!fresh.isEmpty()) fresh.clear();
        else if (!selected.isEmpty()) {
            selected = "";
            view.closePanel();
        } else stop();
        return true;
    }

    @Override
    public String settingsSection() {
        return "map";
    }

    @Override
    public void settings(SidePanel panel) {
        panel.toggle("areas_shown", "milosmap_areas.shown", () -> !"off".equals(Settings.option(SHOWN, "on")),
                () -> Settings.setOption(SHOWN, "off".equals(Settings.option(SHOWN, "on")) ? null : "off"));
        panel.toggle("areas_plan", "milosmap_areas.plan", () -> !"off".equals(Settings.option(PLAN, "on")),
                () -> Settings.setOption(PLAN, "off".equals(Settings.option(PLAN, "on")) ? null : "off"));
    }

    @Override
    public void disconnected() {
        stop();
    }
}
