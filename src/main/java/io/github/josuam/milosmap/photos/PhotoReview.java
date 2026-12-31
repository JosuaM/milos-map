package io.github.josuam.milosmap.photos;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.feature.TeamMessage;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.inbox.Mail;
import io.github.josuam.milosmap.share.Members;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Was das Team zu einem Foto noch sagen muss, und das Ja oder Nein dazu. Offen ist ein Foto, das noch wartet, oder eines, das
 * schon auf der Karte steht, aber für die Galerie noch nicht entschieden ist. Das Team bekommt jedes einmal je Sitzung im
 * Spiel gemeldet, mit Bildvorschau ({@link PhotoCard}).
 */
final class PhotoReview {
    private static final String T = "milosmap_photos.";
    /** So heißt die Zusatzfunktion des Kartenservers für die Galerie. */
    static final String GALLERY = "galerie";
    /** Mehr neue auf einmal werden zu einer Meldung. */
    private static final int MOST_AT_ONCE = 3;

    private static final Set<String> announced = new HashSet<>();

    private PhotoReview() {}

    private static String field(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static JsonObject data(JsonObject object) {
        JsonElement data = object.get("daten");
        return data != null && data.isJsonObject() ? data.getAsJsonObject() : new JsonObject();
    }

    static String id(JsonObject object) {
        return field(object, "id");
    }

    static String blob(JsonObject object) {
        return field(data(object), "blob");
    }

    static String name(JsonObject object) {
        JsonElement by = object.get("erstelltVon");
        return by != null && by.isJsonObject() ? Text.plain(field(by.getAsJsonObject(), "name"), 32) : "?";
    }

    static boolean waiting(JsonObject object) {
        return "wartet".equals(field(data(object), "zustand"));
    }

    static boolean inGallery(JsonObject object) {
        return "true".equals(field(data(object), "galerie"));
    }

    /** Auf der Karte, aber noch ohne Antwort für die Galerie. */
    private static boolean undecided(JsonObject object) {
        return Members.has(GALLERY) && "frei".equals(field(data(object), "zustand")) && !data(object).has("galerie");
    }

    static boolean pending(JsonObject object) {
        return waiting(object) || undecided(object);
    }

    static List<JsonObject> open() {
        return Members.team() ? Members.objects().of("foto").stream().filter(PhotoReview::pending).toList() : List.of();
    }

    static JsonObject find(String id) {
        return Members.objects().of("foto").stream().filter(o -> id.equals(id(o))).findFirst().orElse(null);
    }

    private static boolean mine(JsonObject object) {
        JsonElement by = object.get("erstelltVon");
        return by != null && by.isJsonObject()
                && Mail.key(field(by.getAsJsonObject(), "id")).equals(Mail.key(Minecraft.getInstance().getUser().getProfileId().toString()));
    }

    /** Die Beschriftung des Ja bzw. Nein, passend zu dem, was noch offen ist. */
    static Component yes(JsonObject object) {
        return Component.translatable(T + (waiting(object) ? "approve" : "gallery.yes"));
    }

    static Component no(JsonObject object) {
        return Component.translatable(T + (waiting(object) ? "reject" : "gallery.no"));
    }

    private static void send(JsonObject object, String key, JsonElement value, Consumer<Component> done, String words, Consumer<Component> failed) {
        JsonObject request = Requests.request("aendern", "foto", object), change = new JsonObject();
        change.add(key, value);
        request.add("daten", change);
        Requests.send(request, answer -> done.accept(Component.translatable(T + words)), failed);
    }

    /** Ein wartendes Foto freigeben (der Server stellt es damit auch in die Galerie), sonst nur in die Galerie stellen. */
    static void allow(JsonObject object, Consumer<Component> done, Consumer<Component> failed) {
        if (waiting(object)) send(object, "zustand", new com.google.gson.JsonPrimitive("frei"), done, "allowed", failed);
        else send(object, "galerie", new com.google.gson.JsonPrimitive(true), done, "gallery.added", failed);
    }

    /** Ein wartendes Foto löschen; eines, das schon auf der Karte steht, bleibt dort und kommt nur nicht in die Galerie. */
    static void deny(JsonObject object, Consumer<Component> done, Consumer<Component> failed) {
        if (waiting(object)) {
            Requests.send(Requests.request("loeschen", "foto", object), answer -> done.accept(Component.translatable(T + "denied")), failed);
        } else {
            send(object, "galerie", new com.google.gson.JsonPrimitive(false), done, "gallery.kept", failed);
        }
    }

    /** Neues fürs Team melden. Eigene Fotos des Teams sind schon entschieden und brauchen keine Meldung. */
    static void tick() {
        if (!Members.team() || !Members.objects().complete()) return;
        List<JsonObject> fresh = open().stream().filter(o -> !mine(o) && announced.add(id(o))).toList();
        if (fresh.isEmpty()) return;
        if (fresh.size() > MOST_AT_ONCE) {
            JsonObject newest = fresh.getLast();
            TeamMessage.show(Component.translatable(T + "team.many", fresh.size()), "",
                    List.of(TeamMessage.button(Component.translatable(T + "menu.view"), "/map photo look " + id(newest), ChatFormatting.AQUA)));
        } else {
            for (JsonObject object : fresh) tell(object);
        }
        for (JsonObject object : fresh) PhotoCard.offer(id(object));
    }

    private static void tell(JsonObject object) {
        String id = id(object);
        TeamMessage.show(Component.translatable(T + "request", name(object)),
                Component.translatable(T + (waiting(object) ? "team.waiting" : "team.undecided")).getString(),
                List.of(TeamMessage.button(Component.translatable(T + "menu.view"), "/map photo look " + id, ChatFormatting.AQUA),
                        TeamMessage.button(yes(object), "/map photo ok " + id, ChatFormatting.GREEN),
                        TeamMessage.button(no(object), "/map photo deny " + id, ChatFormatting.RED)));
    }

    /** Nicht (mehr) melden. */
    static void seen(String id) {
        announced.add(id);
    }

    static void disconnected() {
        announced.clear();
    }
}
