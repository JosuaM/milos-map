package io.github.josuam.milosmap.areas;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PlanShape;
import io.github.josuam.milosmap.drawing.LocalStrokes;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.inbox.Mail;
import io.github.josuam.milosmap.share.Members;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Alle Gebiete einer Dimension und was man mit ihnen tut: „Nur ich“ liegt in {@code areas.json} auf diesem PC, alles andere
 * beim Kartenserver. Wechselt die Sichtbarkeit, wird neu angelegt und das Alte gelöscht.
 */
public final class AreaBook {
    static final String FILE = "areas.json", FUNCTION = "gebiete";
    /** Sichtbarkeit in der Auswahl: nur ich, alle; sonst die Nummer der Gruppe. */
    static final String LOCAL = "lokal", ALL = "";

    private static LocalStrokes local;
    private static Path localAt;
    private static final Cached<List<Area>> cached = new Cached<>();
    private static final Cached<List<PlanShape>> planned = new Cached<>();

    private AreaBook() {}

    private static LocalStrokes local() {
        MapStore store = MilosMapClient.store();
        if (store == null) return null;
        Path file = store.root().resolve(FILE);
        if (!file.equals(localAt)) {
            localAt = file;
            local = new LocalStrokes(file, "area");
        }
        return local;
    }

    static boolean shared() {
        return Members.member() && Members.has(FUNCTION);
    }

    static String me() {
        return Mail.key(Minecraft.getInstance().getUser().getProfileId().toString());
    }

    /** Die Gebiete dieser Dimension, große zuerst (kleine liegen oben und sind anklickbar). */
    public static List<Area> in(String dimension) {
        LocalStrokes own = local();
        if (dimension == null) return List.of();
        return cached.get(() -> read(own, dimension), dimension, Members.world(), Members.objects().revision(),
                Members.member(), own == null ? 0 : own.revision(), System.identityHashCode(own));
    }

    private static List<Area> read(LocalStrokes own, String dimension) {
        List<JsonObject> objects = new ArrayList<>();
        if (own != null) objects.addAll(own.all());
        if (Members.member()) objects.addAll(Members.objects().of("area"));
        List<Area> list = new ArrayList<>();
        for (JsonObject object : objects) {
            if (!here(object, dimension)) continue;
            Area area = Area.read(object);
            if (area != null) list.add(area);
        }
        list.sort(Comparator.comparingDouble((Area a) -> -a.rings().stream().mapToDouble(Areas::size).sum()));
        return list;
    }

    /** Die Einträge des Dorfplans dieser Dimension (nur für Mitglieder, vom Kartenserver). */
    static List<PlanShape> plan(String dimension) {
        if (dimension == null || !Members.member()) return List.of();
        return planned.get(() -> Members.objects().of("area").stream().filter(object -> here(object, dimension))
                .map(PlanShape::read).filter(Objects::nonNull).toList(), dimension, Members.world(), Members.objects().revision());
    }

    private static boolean here(JsonObject object, String dimension) {
        JsonElement world = object.get("welt"), own = object.get("dimension");
        if (own == null || own.isJsonNull() || !own.getAsString().equals(dimension)) return false;
        return world == null || world.isJsonNull() || Objects.equals(world.getAsInt(), Members.world());
    }

    static boolean mayEdit(Area area) {
        return area.local() || shared() && (Members.team() || area.creator().equals(me()));
    }

    /** Wem das Gebiet zugewiesen ist, darf nur die Form ändern. */
    static boolean mayShape(Area area) {
        return mayEdit(area) || shared() && area.assignedId().equals(me());
    }

    private static JsonObject data(String name, String color, List<List<int[]>> rings) {
        JsonObject data = new JsonObject();
        data.addProperty("name", name);
        data.addProperty("farbe", color);
        data.add("ringe", Area.json(rings));
        return data;
    }

    static String color(Area area) {
        return String.format(java.util.Locale.ROOT, "#%06x", area.color());
    }

    /** Legt ein neues Gebiet an; {@code done} bekommt seine Nummer. */
    static void create(String dimension, String visibility, String name, String color, List<List<int[]>> rings, String assigned,
            Consumer<String> done, Consumer<Component> failed) {
        JsonObject data = data(name, color, rings);
        Integer world = Members.world();
        if (visibility.equals(LOCAL) || !shared()) {
            LocalStrokes own = local();
            if (own == null) return;
            String id = Area.LOCAL_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            JsonObject object = new JsonObject();
            object.addProperty("dimension", dimension);
            if (world != null) object.addProperty("welt", world);
            object.add("daten", data);
            try {
                own.put(id, object);
                done.accept(id);
            } catch (IOException e) {
                failed.accept(Component.literal(e.getMessage()));
            }
            return;
        }
        data.addProperty("dimension", dimension);
        if (world != null) data.addProperty("welt", world);
        if (visibility.equals(ALL)) data.addProperty("sichtbarkeit", "oeffentlich");
        else data.addProperty("board", visibility);
        if (assigned != null && !assigned.isEmpty()) data.addProperty("zugewiesen", assigned);
        JsonObject request = Requests.request("anlegen", "area");
        request.add("daten", data);
        Requests.send(request, answer -> done.accept(answer.getAsJsonObject("objekt").get("id").getAsString()), failed);
    }

    /** Ändert Felder eines Gebiets ({@code name}, {@code farbe}, {@code ringe}, {@code zugewiesen}). */
    static void change(Area area, JsonObject changes, Runnable done, Consumer<Component> failed) {
        if (area.local()) {
            LocalStrokes own = local();
            if (own == null) return;
            JsonObject object = area.object().deepCopy();
            changes.entrySet().forEach(e -> object.getAsJsonObject("daten").add(e.getKey(), e.getValue()));
            try {
                own.put(area.id(), object);
                done.run();
            } catch (IOException e) {
                failed.accept(Component.literal(e.getMessage()));
            }
            return;
        }
        JsonObject request = Requests.request("aendern", "area", area.object());
        request.add("daten", changes);
        Requests.send(request, answer -> done.run(), failed);
    }

    static void delete(Area area, Runnable done, Consumer<Component> failed) {
        if (area.local()) {
            LocalStrokes own = local();
            if (own == null) return;
            try {
                own.remove(area.id());
                done.run();
            } catch (IOException e) {
                failed.accept(Component.literal(e.getMessage()));
            }
            return;
        }
        Requests.send(Requests.request("loeschen", "area", area.object()), answer -> done.run(), failed);
    }

    static String visibility(Area area) {
        if (area.local()) return LOCAL;
        return area.board().isEmpty() ? ALL : area.board();
    }
}
