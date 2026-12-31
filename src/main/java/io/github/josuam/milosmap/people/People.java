package io.github.josuam.milosmap.people;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Spieler finden und zeigen: die eine Stelle für Suche, Gebiete, Wegpunkte und Mitgliedskarte. */
public final class People {
    private People() {}

    /** Wer zum Getippten passt; lädt im Hintergrund nach, deshalb bei Bedarf je Bild neu fragen. */
    public static List<Person> suggest(String query) {
        return List.of();
    }

    /** Kopf und Name (12 Punkte hoch); zurück: die belegte Breite. */
    public static int draw(GuiGraphicsExtractor g, Font font, Person person, int x, int y) {
        g.text(font, person.name(), x, y + 2, 0xFFFFFFFF, true);
        return font.width(person.name());
    }
}
