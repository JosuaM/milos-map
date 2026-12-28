package io.github.josuam.milosmap.tasks;

import java.util.ArrayList;
import java.util.List;

/** Was im Formular einer Aufgabe steht. Wird als Ganzes gemerkt, damit nichts davon verloren geht. */
final class TaskDraft {
    String title = "", description = "", category = "", build = "frei", template = "", notes = "", icon = "";
    /** Nur auf diesem Rechner, niemand sonst sieht sie. */
    boolean privat;
    /** Die Höhe als Text, solange getippt wird; {@code null}: die der Stelle. */
    String y;
    /** Personen, die mitmachen können; 0 = unbegrenzt. */
    int slots = 1;
    /** Die Materialzeilen beim Bearbeiten. */
    List<Tasks.Draft> material = new ArrayList<>();
    /** Beim Bearbeiten: der Stand, zu dem der Entwurf gehört. */
    int rev;
    /** Beim Anlegen: die Stelle vom Rechtsklick auf der Karte; {@code null}: beim Spieler. */
    TaskFeature.Place place;

    Tasks.Extra extra() {
        return new Tasks.Extra(category, category.equals("bauen") ? build : "", template, notes);
    }
}
