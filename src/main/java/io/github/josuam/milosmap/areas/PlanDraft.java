package io.github.josuam.milosmap.areas;

import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.drawing.Toolbar;
import io.github.josuam.milosmap.share.Members;
import java.util.ArrayList;
import java.util.List;

/**
 * Die angefangenen Ecken beim Werkzeug „Gebiete“. Jede liegt sofort als Entwurf auf diesem PC ({@link AreaBook#saveDraft}):
 * Werkzeugwechsel, Karte zu, Neustart und Esc legen ihn nur beiseite, weg ist er erst durch ausdrückliches Löschen.
 */
final class PlanDraft {
    private final List<int[]> corners = new ArrayList<>();
    private String id = "", dimension = "";
    /** Wofür zuletzt ein Entwurf wieder aufgenommen wurde (Dimension und Welt), leer: noch nicht. */
    private String followed = "";
    /** Stufen und Farbe, wie sie gespeichert sind. */
    private boolean steps;
    private String color = "";

    boolean empty() {
        return corners.isEmpty();
    }

    List<int[]> corners() {
        return corners;
    }

    String id() {
        return id;
    }

    String dimension() {
        return dimension;
    }

    /** Beim Wählen des Werkzeugs und beim Wechsel der Dimension ist der zuletzt angefangene Entwurf wieder da. */
    void follow(String shown) {
        String key = shown + "|" + Members.world();
        if (key.equals(followed)) return;
        followed = key;
        aside();
        AreaBook.Draft last = null;
        for (AreaBook.Draft draft : AreaBook.drafts()) {
            // Der zuletzt gespeicherte steht hinten.
            if (draft.dimension().equals(shown) && sameWorld(draft.world(), Members.world())) last = draft;
        }
        if (last != null) take(last);
    }

    /** Ohne Verbindung ist die Welt unbekannt: Dort oder damals Angefangenes passt dann zu jeder. */
    private static boolean sameWorld(Integer drafted, Integer shown) {
        return drafted == null || shown == null || drafted.equals(shown);
    }

    /** Diesen Entwurf in die Hand nehmen; das Werkzeug stellt sich auf seine Stufen und seine Farbe. */
    void take(AreaBook.Draft draft) {
        corners.clear();
        corners.addAll(draft.corners());
        id = draft.id();
        dimension = draft.dimension();
        followed = dimension + "|" + Members.world();
        Toolbar.adopt(draft.steps(), draft.color());
        steps = Toolbar.stairs();
        color = DrawingFeature.chosenColor();
    }

    void add(String shown, int[] corner) {
        if (corners.isEmpty()) {
            id = "";
            dimension = shown;
        }
        corners.add(corner);
        save();
    }

    /** Nimmt die letzte Ecke ausdrücklich zurück; ohne Ecken ist auch der Entwurf gelöscht. */
    void removeLast() {
        if (corners.isEmpty()) return;
        corners.removeLast();
        save();
    }

    /** Aus der Hand legen: Gespeichert bleibt er. */
    void aside() {
        corners.clear();
        id = "";
    }

    /** Das Werkzeug ist weg: beim nächsten Mal wird wieder aufgenommen. */
    void leave() {
        aside();
        followed = "";
    }

    /** Was inzwischen in der Liste abgeschlossen oder gelöscht wurde, ist auch hier weg; umgestellte Stufen und Farbe gelten. */
    void check() {
        if (corners.isEmpty()) return;
        if (AreaBook.draft(id) == null) aside();
        else if (steps != Toolbar.stairs() || !color.equals(DrawingFeature.chosenColor())) save();
    }

    private void save() {
        steps = Toolbar.stairs();
        color = DrawingFeature.chosenColor();
        id = AreaBook.saveDraft(id, dimension, corners, steps, color);
    }
}
