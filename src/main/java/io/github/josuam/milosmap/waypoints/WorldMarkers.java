package io.github.josuam.milosmap.waypoints;

import java.util.Locale;
import io.github.josuam.milosmap.minimap.MinimapRenderer;
import io.github.josuam.milosmap.Icons;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.Text;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

/**
 * Wegpunkte des aktiven Sets und Todespunkte an Ort und Stelle: ein kleiner Kreis (oder Symbol) mit Name, Koordinaten und Entfernung, über der Welt
 * gezeichnet. Nur Anzeige, an den Server geht nichts.
 */
final class WorldMarkers {
    /** So viele Marken tragen höchstens eine Schrift (die nächsten); die übrigen sind nur der Marker. */
    private static final int LABELS = 12;
    /** So nah an der Bildmitte gilt ein Marker als anvisiert (Bildpunkte). */
    private static final double AIM = 30;

    private record Placed(Marks.Mark mark, float x, float y, double distance) {}

    private static final Cached<List<Marks.Mark>> SHOWN = new Cached<>();

    private WorldMarkers() {}

    private static List<Marks.Mark> shown(String dimension) {
        boolean waypoints = Waypoints.inWorld(), deaths = Settings.deathsInWorld;
        List<Marks.Mark> marks = Marks.in(dimension), dead = deaths ? Marks.deaths(dimension) : List.of();
        return SHOWN.get(() -> {
            List<Marks.Mark> all = new ArrayList<>();
            if (waypoints) marks.stream().filter(m -> !m.death()).forEach(all::add);
            all.addAll(dead);
            return all;
        }, marks, dead, waypoints);
    }

    static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        String dimension = Waypoints.dimension();
        if (dimension == null) return;
        List<Marks.Mark> marks = shown(dimension);
        if (marks.isEmpty()) return;
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        var forward = camera.forwardVector();
        int width = g.guiWidth(), height = g.guiHeight();
        // Unter der Minimap bliebe von Marken und Schrift nur ein Rest am Rand zu sehen.
        int[] minimap = MinimapRenderer.covered(width, height);
        List<Placed> placed = new ArrayList<>();
        // Der anvisierte Marker (am nächsten an der Bildmitte) ist immer zu sehen, auch unter der Minimap.
        Marks.Mark aimed = null;
        double aim = AIM;
        for (Marks.Mark mark : marks) {
            Vec3 at = new Vec3(mark.x() + 0.5, mark.y() == null ? mc.player.getEyeY() : mark.y() + 1.2, mark.z() + 0.5);
            if ((at.x - eye.x) * forward.x() + (at.y - eye.y) * forward.y() + (at.z - eye.z) * forward.z() < 0.2) continue;
            Vec3 screen = mc.gameRenderer.projectPointToScreen(at);
            double off = Math.hypot(screen.x / 2 * width, screen.y / 2 * height);
            if (off < aim) {
                aim = off;
                aimed = mark;
            }
        }
        for (Marks.Mark mark : marks) {
            double y = mark.y() == null ? mc.player.getEyeY() : mark.y() + 1.2;
            Vec3 at = new Vec3(mark.x() + 0.5, y, mark.z() + 0.5);
            double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
            if (dx * forward.x() + dy * forward.y() + dz * forward.z() < 0.2) continue; // hinter dir
            Vec3 screen = mc.gameRenderer.projectPointToScreen(at);
            float sx = (float) ((screen.x + 1) / 2 * width), sy = (float) ((1 - screen.y) / 2 * height);
            if (sx < -20 || sy < -20 || sx > width + 20 || sy > height + 20) continue;
            if (mark != aimed && minimap != null && overlaps(minimap, new int[] {Math.round(sx) - 6, Math.round(sy) - 6, 12, 12})) continue;
            double away = mark.y() == null ? Math.hypot(mark.x() + 0.5 - mc.player.getX(), mark.z() + 0.5 - mc.player.getZ())
                    : mc.player.position().distanceTo(new Vec3(mark.x() + 0.5, mark.y(), mark.z() + 0.5));
            placed.add(new Placed(mark, sx, sy, away));
        }
        Marks.Mark target = aimed;
        placed.sort(Comparator.<Placed, Boolean>comparing(p -> p.mark() != target).thenComparingDouble(Placed::distance));
        // Schrift für den anvisierten und die nächsten, und nur, wo sie keine nähere verdeckt.
        List<int[]> taken = new ArrayList<>();
        boolean[] labelled = new boolean[placed.size()];
        Font font = mc.font;
        for (int i = 0; i < placed.size() && taken.size() < LABELS; i++) {
            Placed p = placed.get(i);
            int w = Math.max(font.width(name(p.mark())), font.width(below(p))) + 6;
            int[] box = {Math.round(p.x()) - w / 2, Math.round(p.y()) + 8, w, 20};
            if (p.mark() != target && (minimap != null && overlaps(minimap, box) || taken.stream().anyMatch(other -> overlaps(other, box)))) continue;
            taken.add(box);
            labelled[i] = true;
        }
        for (int i = placed.size() - 1; i >= 0; i--) marker(g, font, placed.get(i), labelled[i], placed.get(i).mark() == target);
    }

    /** Ob sich zwei Rechtecke {x, y, Breite, Höhe} überdecken. */
    private static boolean overlaps(int[] a, int[] b) {
        return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
    }

    private static String name(Marks.Mark mark) {
        return Text.plain(mark.name(), 24);
    }

    private static String distance(double blocks) {
        return blocks < 1000 ? Math.round(blocks) + " m" : String.format(Locale.ROOT, "%.1f km", blocks / 1000);
    }

    private static String below(Placed p) {
        Marks.Mark m = p.mark();
        return m.x() + (m.y() == null ? " " : " " + m.y() + " ") + m.z() + " · " + distance(p.distance());
    }

    private static void marker(GuiGraphicsExtractor g, Font font, Placed p, boolean labelled, boolean aimed) {
        g.pose().pushMatrix();
        g.pose().translate(p.x(), p.y());
        if (p.mark().death()) {
            Marker.dot(g, 0, 0, 5, 0xE0202020, aimed ? 0xFFFFFFFF : p.mark().color());
            g.pose().scale(0.75f, 0.75f);
            Icons.draw(g, "grave", -6, -6);
        } else {
            Marker.draw(g, 0, 0, 3, p.mark().color(), p.mark().icon(), aimed);
        }
        g.pose().popMatrix();
        if (labelled) Marker.label(g, font, Math.round(p.x()), Math.round(p.y()) + 8, name(p.mark()), below(p));
    }
}
