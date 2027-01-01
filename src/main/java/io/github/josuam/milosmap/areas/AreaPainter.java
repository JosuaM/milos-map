package io.github.josuam.milosmap.areas;

import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.people.People;
import io.github.josuam.milosmap.people.Person;
import io.github.josuam.milosmap.waypoints.SetStyles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import static io.github.josuam.milosmap.areas.AreaFeature.onScreen;

/**
 * Wie ein Gebiet auf der Karte aussieht: Status als Farbe, Art als Form (wie auf der Webseite), Linienart und Dicke vom Set.
 * Im Grundstück stehen Name, Besitzer und Mitglieder, soweit sie hineinpassen.
 */
final class AreaPainter {
    private static final int PERSON = 12, HEAD = 15;
    /** Abstand der Schraffur, in Bildpunkten wie auf der Webseite. */
    private static final double HATCH = 7;

    /** Das aus der Liste angesprungene Gebiet und bis wann es blinkt. */
    private static String flashed = "";
    private static long flashEnd;

    private record Label(String id, int x, int y, int width) {}
    private static final List<Label> labels = new ArrayList<>();

    private AreaPainter() {}

    static void beginLabels() { labels.clear(); }

    static boolean clickLabel(double x, double y) {
        for (Label label : labels) {
            if (x >= label.x && x < label.x + label.width && y >= label.y && y < label.y + 9) {
                flash(label.id);
                return true;
            }
        }
        return false;
    }

    static void flash(String id) {
        flashed = id;
        flashEnd = System.currentTimeMillis() + 4000;
    }

    private static AreaRules.Look look(Area area, boolean chosen) {
        SetStyles.Style set = SetStyles.of(area.set());
        int setColor = set == null || !set.color().matches("#[0-9a-fA-F]{6}") ? -1 : Integer.parseInt(set.color().substring(1), 16);
        return AreaRules.look(area.art(), area.status(), area.color(), setColor, set == null ? "" : set.line(),
                set == null ? 0 : set.width(), chosen);
    }

    static void paint(Quads quads, MapView view, Area area, List<List<double[]>> rings, boolean chosen) {
        long left = flashEnd - System.currentTimeMillis();
        boolean flash = left > 0 && flashed.equals(area.id()) && left / 400 % 2 == 1;
        AreaRules.Look look = look(area, chosen || flash);
        int width = Math.min(look.width(), view.zoom() < 0.5 ? 1 : 2);
        if (flash) width++;
        int stroke = width;
        // Standardmäßig nur der Rand: Große Gebiete legten sich sonst wie ein Kasten über die Karte.
        boolean filled = !Area.fromWeb(area.object()) && AreaFeature.filled();
        // Webseiten-Gebiete bleiben transparent. Beim Anklicken leuchtet das ganze Gebiet kurz auf.
        if (filled || flash) AreaFeature.fill(quads, view, rings, flash ? (0x70000000 | (look.border() & 0xFFFFFF)) : look.fill());
        if (filled && look.hatched()) {
            // Am Kartenursprung verankert: So wandert die Schraffur beim Schieben mit dem Gebiet.
            AreaRules.hatch(rings, HATCH, view.screenX(0) + view.screenZ(0), view.width(), view.height(),
                    (ax, ay, bx, by) -> quads.line(ax, ay, bx, by, 2, look.hatch()));
        }
        if (Area.fromWeb(area.object())) {
            for (List<double[]> ring : rings) AreaFeature.outline(quads, view, ring, true, flash ? 3 : 2, look.border());
            return;
        }
        boolean dotted = look.line().equals("gepunktet");
        for (List<double[]> ring : rings) {
            if (look.line().equals("voll")) {
                AreaFeature.outline(quads, view, ring, true, width, look.border());
                continue;
            }
            double on = dotted ? look.width() : 3 + 2 * look.width(), off = dotted ? 2 + look.width() : 2 + look.width();
            double phase = 0;
            for (int i = 0; i < ring.size(); i++) {
                double[] a = ring.get(i), b = ring.get((i + 1) % ring.size());
                phase = AreaRules.dashes(a[0], a[1], b[0], b[1], on, off, phase, view.width(), view.height(),
                        (ax, ay, bx, by) -> quads.line(ax, ay, bx, by, stroke, look.border()));
            }
        }
    }

    static void label(GuiGraphicsExtractor g, MapView view, Area area, List<List<int[]>> rings, List<List<double[]>> shape) {
        if (!onScreen(view, shape)) return;
        double left = Double.MAX_VALUE, top = Double.MAX_VALUE, right = -Double.MAX_VALUE, bottom = -Double.MAX_VALUE;
        for (List<double[]> ring : shape) {
            for (double[] p : ring) {
                left = Math.min(left, p[0]);
                right = Math.max(right, p[0]);
                top = Math.min(top, p[1]);
                bottom = Math.max(bottom, p[1]);
            }
        }
        double wide = right - left, high = bottom - top;
        if (wide < 24 || high < 10) return;
        List<Person> people = Area.fromWeb(area.object()) ? List.of() : people(area);
        // Ohne eigenen Namen sagen die Leute, wessen es ist; sonst die Art.
        String name = !area.name().isEmpty() ? area.name()
                : people.isEmpty() && !area.art().equals(AreaRules.FREE_ART) ? SidePanel.text("milosmap_areas.art." + area.art()) : "";
        if (view.font().width(name) > wide) name = "";
        String assigned = view.font().width(area.assignedName()) > wide ? "" : area.assignedName();
        int texts = (name.isEmpty() ? 0 : 10) + (assigned.isEmpty() ? 0 : 10);

        List<Person> fitting = people.stream().filter(p -> view.font().width(p.name()) + HEAD <= wide - 2).toList();
        int room = Math.max(0, (int) ((high - texts - 2) / PERSON));
        int shown = Math.min(fitting.size(), room);
        // Passen nicht alle, steht in der letzten Zeile, wie viele noch fehlen.
        boolean more = false;
        if (shown > 0 && shown < people.size() && room > 1) {
            if (shown == room) shown--;
            more = true;
        }

        double[] middle = Areas.labelPoint(rings);
        double[] at = view.place(middle[0], middle[1]);
        int x = (int) at[0], y = (int) at[1] - (texts + shown * PERSON + (more ? PERSON : 0)) / 2;
        if (!name.isEmpty()) {
            int icon = area.status().equals("imbau") && view.font().width(name) + 14 <= wide ? 14 : 0;
            int start = x - (view.font().width(name) + icon) / 2;
            if (icon != 0) io.github.josuam.milosmap.mapscreen.Icons.draw(g, "pickaxe", start, y - 1, 0xFFFFAA33);
            g.text(view.font(), name, start + icon, y + 1, 0xFFFFFFFF, true);
            if (Area.fromWeb(area.object())) labels.add(new Label(area.id(), start + icon, y + 1, view.font().width(name)));
            y += 10;
        }
        if (!assigned.isEmpty() && !Area.fromWeb(area.object())) {
            g.text(view.font(), assigned, x - view.font().width(assigned) / 2, y + 1, 0xFF000000 | look(area, false).border(), true);
            y += 10;
        }
        for (int i = 0; i < shown; i++) {
            Person person = fitting.get(i);
            People.draw(g, view.font(), person, x - (view.font().width(person.name()) + HEAD) / 2, y);
            y += PERSON;
        }
        if (more) {
            String words = "+" + (people.size() - shown);
            g.text(view.font(), words, x - view.font().width(words) / 2, y + 2, 0xFFD0D0D0, true);
        }
    }

    /** Besitzer (auch mehrere, mit Komma) und Mitglieder, jeder einmal. */
    private static List<Person> people(Area area) {
        List<MemberList.Member> all = new ArrayList<>();
        for (MemberList.Member owner : MemberList.read(new com.google.gson.JsonPrimitive(area.owner()))) all = MemberList.add(all, owner);
        for (MemberList.Member member : area.members()) {
            int at = -1;
            for (int i = 0; i < all.size(); i++) if (all.get(i).name().equalsIgnoreCase(member.name())) at = i;
            // Als Mitglied kennt man auch die UUID des Besitzers: die ist genauer als sein Name.
            if (at >= 0) all.set(at, member);
            else all.add(member);
        }
        return all.stream().map(m -> new Person(m.id(), m.name())).toList();
    }
}
