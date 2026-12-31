package io.github.josuam.milosmap.areas;

import com.google.gson.JsonObject;
import io.github.josuam.milosmap.drawing.Toolbar;
import io.github.josuam.milosmap.drawing.Undo;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** Was das Planen ändert (anlegen, umformen, radieren), jedes Mal so, dass „Rückgängig“ es zurückholt. */
final class PlanActions {
    /** Radiert, aber noch nicht gelöscht: schon nicht mehr zu sehen. */
    private static final Set<String> gone = new HashSet<>();

    private PlanActions() {}

    /** Die Gebiete, die auf der Karte zu sehen sind. Ausgeblendete Webseiten-Gebiete lässt schon {@link AreaBook#in} weg. */
    static List<Area> areas(String dimension) {
        if (gone.isEmpty()) return AreaBook.in(dimension);
        return AreaBook.in(dimension).stream().filter(area -> !gone.contains(area.id())).toList();
    }

    static List<PlanRoads.Road> roads(String dimension) {
        List<PlanRoads.Road> all = PlanRoads.in(dimension);
        return gone.isEmpty() ? all : all.stream().filter(road -> !gone.contains(road.id())).toList();
    }

    private static Area find(String dimension, String id) {
        for (Area area : AreaBook.in(dimension)) if (area.id().equals(id)) return area;
        return null;
    }

    /** Ein neues Gebiet in der zuletzt gewählten Sichtbarkeit; danach ist es gewählt und sein Fenster offen. */
    static void create(MapView view, String dimension, List<int[]> ring) {
        create(view, dimension, ring, "");
    }

    /**
     * {@code draft}: der Entwurf, aus dem das Gebiet entsteht (leer: die Form wird jetzt einer). Er fällt erst weg, wenn das
     * Gebiet angelegt ist; klappt das nicht, bleibt er.
     */
    static void create(MapView view, String dimension, List<int[]> ring, String draft) {
        String name = SidePanel.text("milosmap_areas.new", AreaBook.in(dimension).size() + 1);
        String color = Toolbar.planColor(), kept = draft.isEmpty() ? AreaBook.saveDraft("", dimension, ring, false, color) : draft;
        AreaBook.create(dimension, AreaPanel.lastVisibility(), name, color, List.of(ring), null, id -> {
            AreaBook.deleteDraft(kept);
            Undo.push(() -> {
                Area area = find(dimension, id);
                if (AreaFeature.selected().equals(id)) deselect(view);
                if (area != null) AreaBook.delete(area, () -> {}, AreaFeature::say);
            }, null);
            // Die Antwort kann kommen, wenn die Karte schon zu ist.
            if (Minecraft.getInstance().gui.screen() == view) show(view, id);
        }, AreaFeature::say);
    }

    static void show(MapView view, String id) {
        AreaFeature.select(id);
        AreaWindow.show(view, id);
    }

    static void deselect(MapView view) {
        if (AreaFeature.selected().isEmpty()) return;
        AreaFeature.select("");
        view.closePanel();
    }

    static void road(MapView view, String dimension, int[] from, int[] to) {
        boolean shared = PlanRoads.shared();
        PlanRoads.create(dimension, from, to, Toolbar.planColor(), id -> {
            Undo.push(() -> PlanRoads.remove(id, dimension, () -> {}, AreaFeature::say), null);
            if (!shared) view.toast(SidePanel.text("milosmap_drawing.plan.street.local"));
        }, AreaFeature::say);
    }

    /** Speichert eine neue Form; „Rückgängig“ setzt die alte wieder ein. */
    static void reshape(String dimension, Area area, List<List<int[]>> rings, Runnable done) {
        List<List<int[]>> before = area.rings();
        change(area, rings, () -> {
            done.run();
            Undo.push(() -> {
                Area now = find(dimension, area.id());
                if (now != null) change(now, before, () -> {}, () -> {});
            }, null);
        }, done);
    }

    private static void change(Area area, List<List<int[]>> rings, Runnable done, Runnable failed) {
        JsonObject changes = new JsonObject();
        changes.add("ringe", Area.json(rings));
        AreaBook.change(area, changes, done, problem -> {
            failed.run();
            AreaFeature.say(problem);
        });
    }

    /** Ein Zug mit dem Radierer: erst beim Weglegen der Werkzeuge (oder nach einer Weile) wird wirklich gelöscht. */
    static final class Erasing {
        private final String dimension;
        private final List<Area> areas = new ArrayList<>();
        private final List<String> roads = new ArrayList<>();
        private boolean pushed;

        Erasing(String dimension) {
            this.dimension = dimension;
        }

        void area(MapView view, Area area) {
            if (!AreaBook.mayDelete(area) || !gone.add(area.id())) return;
            if (AreaFeature.selected().equals(area.id())) deselect(view);
            areas.add(area);
            keep();
        }

        void road(PlanRoads.Road road) {
            if (!PlanRoads.mayRemove(road) || !gone.add(road.id())) return;
            roads.add(road.id());
            keep();
        }

        private void keep() {
            if (pushed) return;
            pushed = true;
            Undo.push(this::restore, this::delete);
        }

        private void restore() {
            areas.forEach(area -> gone.remove(area.id()));
            roads.forEach(gone::remove);
        }

        private void delete() {
            for (Area area : areas) {
                // Mit dem Stand von jetzt: seit dem Radieren kann sich das Gebiet geändert haben.
                Area now = find(dimension, area.id());
                if (now == null) gone.remove(area.id());
                else AreaBook.delete(now, () -> gone.remove(area.id()), problem -> {
                    gone.remove(area.id());
                    AreaFeature.say(problem);
                });
            }
            for (String id : roads) {
                PlanRoads.remove(id, dimension, () -> gone.remove(id), problem -> {
                    gone.remove(id);
                    AreaFeature.say(problem);
                });
            }
        }
    }

    /** Die Verbindung ist weg: Was noch nicht gelöscht war, bleibt. */
    static void forget() {
        gone.clear();
    }
}
