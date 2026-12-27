package io.github.josuam.milosmap.feature;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/**
 * Die Einträge des kleinen Menüs, das ein Rechtsklick auf die Karte öffnet. Oben stehen die Koordinaten, die ein Klick
 * kopiert; unten rot, was löscht. Die Farbe des Menüs sagt, worauf man geklickt hat.
 */
public final class MapMenu {
    /** Freie Karte, Zone (Auswahl) oder ein Marker (Wegpunkt, Aufgabe, Todespunkt). */
    public enum Kind { FREE, ZONE, POINT }

    /** {@code danger}: rot und unten abgesetzt; {@code coords}: die Koordinatenzeile oben. */
    public record Entry(String id, Component label, Runnable action, boolean danger, boolean coords, boolean team) {}

    private final List<Entry> entries = new ArrayList<>();
    private Kind kind = Kind.FREE;

    public void add(String id, Component label, Runnable action) {
        if (!has(id)) entries.add(new Entry(id, label, action, false, false, false));
    }

    public void danger(String id, Component label, Runnable action) {
        if (!has(id)) entries.add(new Entry(id, label, action, true, false, false));
    }

    /** Markiert den Eintrag als Team-Funktion (orange). */
    public void team(String id) {
        entries.replaceAll(e -> e.id().equals(id) ? new Entry(e.id(), e.label(), e.action(), e.danger(), e.coords(), true) : e);
    }

    /** Die Koordinatenzeile; die erste gilt (ein Marker vor der freien Stelle). */
    public void coords(String words, Consumer<String> copy) {
        if (!has("copy")) entries.add(new Entry("copy", Component.literal(words), () -> copy.accept(words), false, true, false));
    }

    /** Ein Marker geht vor der Zone. */
    public void kind(Kind wanted) {
        if (wanted.ordinal() > kind.ordinal()) kind = wanted;
    }

    public Kind kind() { return kind; }

    public boolean has(String id) {
        return entries.stream().anyMatch(e -> e.id().equals(id));
    }

    public List<Entry> entries() {
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort((a, b) -> a.coords() != b.coords() ? Boolean.compare(b.coords(), a.coords()) : Boolean.compare(a.danger(), b.danger()));
        return sorted;
    }
}
