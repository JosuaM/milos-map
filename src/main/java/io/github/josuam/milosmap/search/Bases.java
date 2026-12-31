package io.github.josuam.milosmap.search;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.people.Person;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Die Basen einer Person: ihr Wegpunkt im öffentlichen Set „S26“ (mit ihrem Namen), Wegpunkte, an denen sie als Mitglied hängt,
 * und Häuser oder Grundstücke, die ihr gehören.
 */
final class Bases {
    private static final String HOME_SET = "S26";

    /** {@code area}: ein Gebiet statt eines Wegpunkts; {@code positions} je Server-Dimension. */
    record Base(String title, String icon, int color, boolean area, Map<String, Points.Pos> positions) {}

    private static final Cached<Map<String, List<Base>>> MEMO = new Cached<>();

    private Bases() {}

    /** Die erste, oder {@code null}. */
    static Base first(Person person) {
        List<Base> bases = of(person);
        return bases.isEmpty() ? null : bases.getFirst();
    }

    /** Der Wegpunkt aus dem Set „S26“ mit genau diesem Namen, oder {@code null}: dorthin springt schon das Tippen. */
    static Base home(String name) {
        return of(new Person("", name)).stream().filter(b -> !b.area() && b.title().strip().equalsIgnoreCase(name)).findFirst()
                .orElse(null);
    }

    static List<Base> of(Person person) {
        Map<String, List<Base>> memo = MEMO.get(HashMap::new, Members.objects().revision(), Members.world());
        return memo.computeIfAbsent(person.uuid() + "|" + person.name().toLowerCase(Locale.ROOT), key -> read(person));
    }

    private static List<Base> read(Person person) {
        List<Base> bases = new ArrayList<>();
        List<Points.Group> groups = Points.groups(Members.objects().of("waypoint_set"), Members.world());
        List<String> home = groups.stream()
                .filter(g -> g.name().equalsIgnoreCase(HOME_SET) && "oeffentlich".equals(g.visibility())).map(Points.Group::id).toList();
        Map<String, JsonObject> raw = new HashMap<>();
        for (JsonObject o : Members.objects().of("waypoint")) raw.put(string(o, "id"), o);
        for (Points.Point p : Points.points(Members.objects().of("waypoint"), groups)) {
            boolean mine = home.contains(p.group()) && p.title().strip().equalsIgnoreCase(person.name());
            if (!mine && !listed(data(raw.get(p.id())), person)) continue;
            Base base = new Base(p.title(), p.icon() == null ? "" : p.icon(), color(p.tint()), false, p.all());
            // Der eigene Wegpunkt aus „S26“ steht vorn.
            if (mine) bases.addFirst(base);
            else bases.add(base);
        }
        for (JsonObject o : Members.objects().of("area")) {
            JsonObject data = data(o);
            if (data.has("board") || !data.has("ringe")) continue;
            String art = string(data, "art");
            boolean house = art.equals("haus") || art.equals("grundstueck");
            if (!(house && string(data, "besitzer").strip().equalsIgnoreCase(person.name())) && !listed(data, person)) continue;
            Points.Pos middle = middle(data);
            String dimension = string(o, "dimension");
            if (middle == null || dimension.isEmpty()) continue;
            String name = Text.plain(string(data, "name"), 60);
            bases.add(new Base(name.isBlank() ? person.name() : name, "", color(string(data, "farbe")), true, Map.of(dimension, middle)));
        }
        return List.copyOf(bases);
    }

    /** Ob die Person in {@code mitglieder} steht ({@code [{id, name}]}). */
    private static boolean listed(JsonObject data, Person person) {
        JsonElement members = data.get("mitglieder");
        if (members == null || !members.isJsonArray()) return false;
        for (JsonElement e : members.getAsJsonArray()) {
            if (!e.isJsonObject()) continue;
            String id = string(e.getAsJsonObject(), "id").replace("-", "").toLowerCase(Locale.ROOT);
            if (!person.uuid().isEmpty() && id.equals(person.uuid())) return true;
            if (id.isEmpty() && string(e.getAsJsonObject(), "name").equalsIgnoreCase(person.name())) return true;
        }
        return false;
    }

    private static Points.Pos middle(JsonObject data) {
        try {
            int x1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
            for (JsonElement ring : data.getAsJsonArray("ringe")) {
                for (JsonElement point : ring.getAsJsonArray()) {
                    int x = point.getAsJsonArray().get(0).getAsInt(), z = point.getAsJsonArray().get(1).getAsInt();
                    x1 = Math.min(x1, x);
                    z1 = Math.min(z1, z);
                    x2 = Math.max(x2, x);
                    z2 = Math.max(z2, z);
                }
            }
            return x1 > x2 ? null : new Points.Pos((int) (((long) x1 + x2) / 2), null, (int) (((long) z1 + z2) / 2));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int color(String hex) {
        return hex.matches("#[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(hex.substring(1), 16) : 0xFF55FFFF;
    }

    private static JsonObject data(JsonObject object) {
        return object != null && object.get("daten") instanceof JsonObject data ? data : new JsonObject();
    }

    private static String string(JsonObject object, String field) {
        JsonElement value = object.get(field);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
