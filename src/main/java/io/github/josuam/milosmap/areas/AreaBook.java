package io.github.josuam.milosmap.areas;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.core.PlanShape;
import io.github.josuam.milosmap.drawing.LocalStrokes;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.inbox.Mail;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.OwnPoints;
import io.github.josuam.milosmap.waypoints.Points;
import io.github.josuam.milosmap.waypoints.SetStyles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Alle Gebiete einer Dimension und was man mit ihnen tut: „Nur ich“ liegt in {@code areas.json} auf diesem PC, alles andere
 * beim Kartenserver. Wechselt die Sichtbarkeit, wird neu angelegt und das Alte gelöscht.
 */
public final class AreaBook {
    static final String FILE = "areas.json", FUNCTION = "gebiete", WEB = "areasWeb";
    /** Kann der Kartenserver Sets und Mitglieder an Gebieten und die Arten ohne Dorfplan? */
    static final String SETS = "gebietssets";
    private static final String OFF = "areas.off", DRAFTS = "areas.drafts";
    /** Sichtbarkeit in der Auswahl: nur ich, alle; sonst die Nummer der Gruppe. */
    static final String LOCAL = "lokal", ALL = "";

    private static LocalStrokes local;
    private static Path localAt;
    /** Je Dimension ein Zwischenspeicher: Die Sets fragen alle drei nacheinander. */
    private static final Map<String, Cached<List<Area>>> cached = new HashMap<>(), visible = new HashMap<>();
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

    /** Ob die von der Webseite übernommenen Gebiete zu sehen sind (Einstellung {@code areasWeb}). */
    public static boolean webShown() {
        return !"off".equals(Settings.option(WEB, "on"));
    }

    public static void toggleWeb() {
        Settings.setOption(WEB, webShown() ? "off" : null);
    }

    /**
     * Die Gebiete dieser Dimension, wie sie auf der Karte liegen: große zuerst (kleine liegen oben und sind anklickbar), ohne
     * ausgeschaltete Sets, ohne Webseiten-Gebiete und Dorfplan, wenn die aus sind.
     */
    public static List<Area> in(String dimension) {
        boolean web = webShown(), village = !"off".equals(Settings.option(AreaFeature.PLAN, "on"));
        List<Area> all = all(dimension);
        return visible.computeIfAbsent(String.valueOf(dimension), d -> new Cached<>()).get(() -> all.stream().filter(a -> thisWorld(a.object())
                && (web || !Area.fromWeb(a.object())) && (village || a.group() != AreaRules.Group.PLAN) && !SetStyles.hidden(a.displaySet())
                && !off(a.id())).toList(), all, web, village, SetStyles.offState(), Settings.option(OFF, ""), Members.world());
    }

    /** Alle Gebiete dieser Dimension, auch die ausgeblendeten und die aus anderen Welten des Servers. */
    static List<Area> all(String dimension) {
        LocalStrokes own = local();
        if (dimension == null) return List.of();
        return cached.computeIfAbsent(dimension, d -> new Cached<>()).get(() -> read(own, dimension), Members.objects().revision(),
                Members.member(), own == null ? 0 : own.revision(), System.identityHashCode(own));
    }

    /** Das Gebiet mit dieser Kennung in irgendeiner Dimension; {@code null}, wenn es keines gibt. */
    static Area find(String id) {
        if (id.isEmpty()) return null;
        for (String dimension : List.of(Points.OVERWORLD, Points.NETHER, Points.END)) {
            for (Area area : all(dimension)) if (area.id().equals(id)) return area;
        }
        return null;
    }

    private static List<Area> read(LocalStrokes own, String dimension) {
        List<JsonObject> objects = new ArrayList<>();
        if (own != null) objects.addAll(own.all());
        if (Members.member()) objects.addAll(Members.objects().of("area"));
        List<Area> list = new ArrayList<>();
        for (JsonObject object : objects) {
            if (!ofDimension(object, dimension)) continue;
            Area area = Area.read(object);
            if (area != null) list.add(area);
        }
        list.sort(Comparator.comparingDouble((Area a) -> -a.rings().stream().mapToDouble(Areas::size).sum()));
        return list;
    }

    /**
     * Straßen und Wegpunkte des Dorfplans dieser Dimension (nur für Mitglieder, vom Kartenserver). Häuser, Felder und
     * Grundstücke liegen als Gebiete auf der Karte; nur wenn die Gebiete aus sind, zeichnet sie der Plan selbst.
     */
    static List<PlanShape> plan(String dimension) {
        if (dimension == null || !Members.member()) return List.of();
        boolean web = webShown(), alone = "off".equals(Settings.option(AreaFeature.SHOWN, "on"));
        return planned.get(() -> Members.objects().of("area").stream().filter(object -> ofDimension(object, dimension) && thisWorld(object))
                .filter(object -> (web || !Area.fromWeb(object)) && !SetStyles.hidden(setOf(object)) && !off(idOf(object)))
                .filter(object -> !(Area.read(object) instanceof Area area) || alone && area.group() == AreaRules.Group.PLAN)
                .map(PlanShape::read).filter(Objects::nonNull).toList(),
                dimension, Members.world(), Members.objects().revision(), web, alone, SetStyles.offState(), Settings.option(OFF, ""));
    }

    private static String setOf(JsonObject object) {
        return object.get("daten") instanceof JsonObject data && data.get("set") instanceof JsonElement set && set.isJsonPrimitive()
                ? set.getAsString() : "";
    }

    private static boolean ofDimension(JsonObject object, String dimension) {
        JsonElement own = object.get("dimension");
        return own != null && !own.isJsonNull() && own.getAsString().equals(dimension);
    }

    /** Ohne Verbindung ist die Welt unbekannt: Dann bleibt alles zu sehen, sonst wäre Gespeichertes scheinbar weg. */
    static boolean thisWorld(JsonObject object) {
        JsonElement world = object.get("welt");
        Integer now = Members.world();
        return world == null || world.isJsonNull() || now == null || Objects.equals(world.getAsInt(), now);
    }

    private static String idOf(JsonObject object) {
        return object.get("id") instanceof JsonElement id && id.isJsonPrimitive() ? id.getAsString() : "";
    }

    /** Ob dieses eine Gebiet ausgeblendet ist (Auge in der Liste). */
    static boolean off(String id) {
        return (" " + Settings.option(OFF, "") + " ").contains(" " + id + " ");
    }

    static void flip(String id) {
        List<String> ids = new ArrayList<>(List.of(Settings.option(OFF, "").split(" ")));
        ids.remove("");
        if (!ids.remove(id)) ids.add(id);
        Settings.setOption(OFF, ids.isEmpty() ? null : String.join(" ", ids));
    }

    static String state() {
        LocalStrokes own = local();
        return (own == null ? 0 : own.revision()) + " " + Settings.option(OFF, "") + " " + Keep.get(DRAFTS).hashCode();
    }

    /**
     * Ein angefangenes Gebiet (noch nicht angelegt); bleibt auf diesem PC, bis es angelegt oder ausdrücklich gelöscht ist.
     * {@code world} ist die Welt des Kartenservers (ohne Verbindung {@code null}), {@code steps} die Wahl „Stufen“,
     * {@code color} „#rrggbb“ oder leer.
     */
    public record Draft(String id, String dimension, Integer world, List<int[]> corners, boolean steps, String color) {}

    /** Weiterzeichnen aus der Liste: Das Werkzeug trägt sich hier ein; {@code null}, solange es das nicht kann. */
    static BiConsumer<MapView, String> resume;
    /** Macht aus Ecken die Stufen-Form; setzt ebenfalls das Werkzeug. */
    static UnaryOperator<List<int[]>> stairs;

    public static List<Draft> drafts() {
        try {
            List<Draft> list = new Gson().fromJson(Keep.get(DRAFTS), new TypeToken<List<Draft>>() {}.getType());
            return list == null ? List.of() : list.stream()
                    .filter(d -> d != null && d.id() != null && d.dimension() != null && d.corners() != null && !d.corners().isEmpty()).toList();
        } catch (JsonParseException e) {
            return List.of();
        }
    }

    /** {@code null}, wenn es den Entwurf nicht (mehr) gibt. */
    public static Draft draft(String id) {
        return drafts().stream().filter(d -> d.id().equals(id)).findFirst().orElse(null);
    }

    /**
     * Speichert die angefangenen Ecken {@code {x, z}} sofort auf diesem PC. {@code id} leer oder {@code null}: ein neuer
     * Entwurf; die zurückgegebene Kennung beim nächsten Mal mitgeben. Ohne Ecken wird der Entwurf gelöscht.
     */
    public static String saveDraft(String id, String dimension, List<int[]> corners, boolean steps, String color) {
        String key = id == null || id.isEmpty() ? "draft-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16) : id;
        List<Draft> list = new ArrayList<>(drafts());
        Draft old = draft(key);
        list.removeIf(d -> d.id().equals(key));
        if (!corners.isEmpty()) {
            Integer world = old != null && old.world() != null ? old.world() : Members.world();
            list.add(new Draft(key, dimension, world, List.copyOf(corners), steps, color == null ? "" : color));
        }
        Keep.put(DRAFTS, list.isEmpty() ? "" : new Gson().toJson(list));
        return key;
    }

    /** Ohne Angabe bleiben Stufen und Farbe, wie sie beim Entwurf stehen (ein neuer: ohne). */
    public static String saveDraft(String id, String dimension, List<int[]> corners) {
        Draft old = id == null || id.isEmpty() ? null : draft(id);
        return saveDraft(id, dimension, corners, old != null && old.steps(), old == null ? "" : old.color());
    }

    public static void deleteDraft(String id) {
        saveDraft(id, "", List.of(), false, "");
    }

    static boolean mayEdit(Area area) {
        return mayManage(area) || shared() && Members.has("spielerrollen") && area.group() == AreaRules.Group.FREE
                && area.board().isEmpty() && area.members().stream().anyMatch(m -> m.id().equals(me()));
    }

    static boolean mayManage(Area area) {
        return area.local() || shared() && AreaRules.mayEdit(area.group(), Members.team(), Members.helper(), area.creator().equals(me()));
    }

    static boolean mayDelete(Area area) {
        return area.local() || shared() && AreaRules.mayDelete(area.group(), Members.team(), Members.helper(), area.creator().equals(me()));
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

    /** Die eigene Farbe als „#rrggbb“, ohne eigene leer. */
    static String color(Area area) {
        return area.color() < 0 ? "" : String.format(java.util.Locale.ROOT, "#%06x", area.color());
    }

    /** Legt ein neues Gebiet an; {@code done} bekommt seine Nummer. */
    static void create(String dimension, String visibility, String name, String color, List<List<int[]>> rings, String assigned,
            Consumer<String> done, Consumer<Component> failed) {
        JsonObject data = data(name, color, rings);
        String set = AreaPanel.lastSet(visibility);
        if (!set.isEmpty()) data.addProperty("set", set);
        add(dimension, visibility, data, assigned, done, failed);
    }

    /** Dasselbe Gebiet noch einmal in einer anderen Sichtbarkeit, mit allen Angaben. */
    static void copy(Area area, String visibility, String assigned, Consumer<String> done, Consumer<Component> failed) {
        boolean local = visibility.equals(LOCAL);
        JsonObject from = area.object().getAsJsonObject("daten"), data = new JsonObject();
        for (String field : List.of("name", "farbe", "art", "zustand", "einrichtung", "besitzer", "set", "notiz")) {
            if (from.has(field) && !from.get(field).isJsonNull()) data.add(field, from.get(field).deepCopy());
        }
        data.add("ringe", Area.json(area.rings()));
        if (!area.members().isEmpty()) data.add("mitglieder", MemberList.json(area.members(), !local));
        // Ein Set nur auf diesem PC kennt der Kartenserver nicht.
        if (local != area.set().startsWith(OwnPoints.PRIVATE)) data.remove("set");
        // Ältere Mods zeigen nur Gebiete mit eigener Farbe.
        if (!data.has("farbe")) {
            SetStyles.Style set = SetStyles.of(area.set());
            data.addProperty("farbe", set != null && set.shared() && !set.color().isEmpty() ? set.color() : "#ffffff");
        }
        add(area.object().get("dimension").getAsString(), visibility, data, assigned, done, failed);
    }

    private static void add(String dimension, String visibility, JsonObject data, String assigned, Consumer<String> done,
            Consumer<Component> failed) {
        Integer world = Members.world();
        if (!visibility.equals(LOCAL) && !shared()) {
            failed.accept(Component.translatable("milosmap_inbox.error.nicht_verbunden"));
            return;
        }
        if (visibility.equals(LOCAL)) {
            LocalStrokes own = local();
            if (own == null) {
                failed.accept(Component.translatable("milosmap_waypoints.own.failed"));
                return;
            }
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
        plain(data, true);
        data.addProperty("dimension", dimension);
        if (world != null) data.addProperty("welt", world);
        if (visibility.equals(ALL)) data.addProperty("sichtbarkeit", "oeffentlich");
        else data.addProperty("board", visibility);
        if (assigned != null && !assigned.isEmpty()) data.addProperty("zugewiesen", assigned);
        JsonObject request = Requests.request("anlegen", "area");
        request.add("daten", data);
        Requests.send(request, answer -> done.accept(answer.getAsJsonObject("objekt").get("id").getAsString()), failed);
    }

    /** Ein Kartenserver ohne {@code gebietssets} nimmt Set, Mitglieder und die Arten freier Gebiete nicht an. */
    private static void plain(JsonObject data, boolean free) {
        if (Members.has(SETS)) return;
        data.remove("set");
        data.remove("mitglieder");
        if (free) data.remove("art");
    }

    /** Ändert Felder eines Gebiets ({@code name}, {@code farbe}, {@code ringe}, {@code zugewiesen}). */
    static void change(Area area, JsonObject changes, Runnable done, Consumer<Component> failed) {
        if (area.local()) {
            LocalStrokes own = local();
            if (own == null) {
                failed.accept(Component.translatable("milosmap_waypoints.own.failed"));
                return;
            }
            JsonObject object = area.object().deepCopy();
            changes.entrySet().forEach(e -> {
                if (e.getValue().isJsonNull()) object.getAsJsonObject("daten").remove(e.getKey());
                else object.getAsJsonObject("daten").add(e.getKey(), e.getValue());
            });
            try {
                own.put(area.id(), object);
                done.run();
            } catch (IOException e) {
                failed.accept(Component.literal(e.getMessage()));
            }
            return;
        }
        plain(changes, area.group() == AreaRules.Group.FREE);
        if (changes.size() == 0) {
            done.run();
            return;
        }
        JsonObject request = Requests.request("aendern", "area", area.object());
        request.add("daten", changes);
        Requests.send(request, answer -> done.run(), failed);
    }

    static void delete(Area area, Runnable done, Consumer<Component> failed) {
        if (area.local()) {
            LocalStrokes own = local();
            if (own == null) {
                failed.accept(Component.translatable("milosmap_waypoints.own.failed"));
                return;
            }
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
