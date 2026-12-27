package io.github.josuam.milosmap.drawing;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.inbox.Mail;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Die Zeichengruppen ({@code board}-Objekte des Kartenservers). Ohne Spielklassen, für den Selbsttest. */
public final class Boards {
    public record Person(String id, String name) {}

    public record Board(String id, String name, String leader, List<Person> members, JsonObject object) {
        /** Eingeladen oder selbst angelegt; nur dann sieht man die Gruppe von selbst. */
        public boolean mine(String me) {
            return leader.equals(me) || members.stream().anyMatch(p -> p.id().equals(me));
        }
    }

    private Boards() {}

    private static Person person(JsonElement element) {
        JsonObject p = element.getAsJsonObject();
        return new Person(Mail.key(p.get("id").getAsString()), Text.plain(p.has("name") ? p.get("name").getAsString() : "?", 32));
    }

    public static List<Board> read(List<JsonObject> objects) {
        List<Board> boards = new ArrayList<>();
        for (JsonObject object : objects) {
            try {
                JsonObject data = object.getAsJsonObject("daten");
                List<Person> members = new ArrayList<>();
                if (data.has("mitglieder")) for (JsonElement e : data.getAsJsonArray("mitglieder")) members.add(person(e));
                boards.add(new Board(object.get("id").getAsString(), Text.plain(data.get("name").getAsString(), 40),
                        person(data.get("leiter")).id(), members, object));
            } catch (RuntimeException e) {
                // Eine Gruppe, die diese Mod nicht lesen kann.
            }
        }
        boards.sort(Comparator.comparing(b -> b.name().toLowerCase(java.util.Locale.ROOT)));
        return boards;
    }
}
