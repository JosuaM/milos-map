package io.github.josuam.milosmap.waypoints;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.share.Members;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Was an einem geteilten Wegpunkt über seine Stelle hinaus steht: besondere Orte (Inseldorf, Schloss) mit Kurztext und
 * Plan, zugeordnete Mitglieder und Bilder. Die reinen Funktionen prüft der Selbsttest.
 */
public final class Places {
    /** Die Farbe der Kategorie „Base“, wie sie beim Server steht. */
    private static final String BASE = "#4a90e2";

    /** {@code area}: {@code dorf}, {@code schloss} oder leer. {@code pictures}: Blob-Ids und {@code web:fotos/…}. */
    public record Info(String id, String title, String area, String text, String plan, List<String> members, List<String> pictures) {
        public boolean special() {
            return !area.isEmpty();
        }

        public boolean worthShowing() {
            return special() || !members.isEmpty() || !pictures.isEmpty();
        }
    }

    public record Home(String name, String point) {}

    private Places() {}

    private static String string(JsonObject data, String key) {
        return data.has(key) && data.get(key).isJsonPrimitive() ? data.get(key).getAsString() : "";
    }

    static String area(String named, String title) {
        if (named.equals("dorf") || named.equals("schloss")) return named;
        String words = title.strip().toLowerCase(Locale.ROOT);
        return words.equals("dorf") || words.contains("inseldorf") ? "dorf" : words.equals("schloss") ? "schloss" : "";
    }

    /** Die Namen der Mitglieder: als Liste mit UUID, in älteren Wegpunkten als Text mit Kommas. */
    private static List<String> names(JsonObject data) {
        return MemberList.read(data.get("mitglieder")).stream().map(MemberList.Member::name).toList();
    }

    /** {@code null}, wenn das Objekt nicht zu lesen ist. */
    public static Info read(JsonObject object) {
        try {
            JsonObject data = object.getAsJsonObject("daten");
            String title = Text.plain(string(data, "titel"), 80);
            List<String> pictures = new ArrayList<>();
            if (data.has("bilder") && data.get("bilder").isJsonArray()) {
                for (JsonElement e : data.getAsJsonArray("bilder")) {
                    if (e.getAsString().matches("[a-z0-9_-]{1,60}")) pictures.add(e.getAsString());
                }
            }
            if (data.has("fotos") && data.get("fotos").isJsonArray()) {
                for (JsonElement e : data.getAsJsonArray("fotos")) {
                    if (e.getAsString().matches("fotos/[A-Za-z0-9][A-Za-z0-9._-]{0,90}\\.(webp|jpe?g|png)")) pictures.add("web:" + e.getAsString());
                }
            }
            String text = string(data, "kurztext");
            if (text.isBlank()) text = string(data, "beschreibung");
            String plan = string(data, "plan");
            return new Info(object.get("id").getAsString(), title, area(string(data, "ortsart"), title), Text.plain(text, 300),
                    plan.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,90}\\.(webp|jpe?g|png)") && !plan.contains("..") ? plan : "",
                    names(data), pictures);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Wer wo seine Base hat: zugeordnete Mitglieder, sonst bei Basen der Name des Punkts. */
    public static List<Home> homes(List<JsonObject> waypoints) {
        List<Home> homes = new ArrayList<>();
        for (JsonObject object : waypoints) {
            Info info = read(object);
            if (info == null || info.special()) continue;
            for (String member : info.members()) homes.add(new Home(member, info.id()));
            if (info.members().isEmpty() && BASE.equalsIgnoreCase(string(object.getAsJsonObject("daten"), "farbe"))) {
                homes.add(new Home(info.title(), info.id()));
            }
        }
        homes.sort(Comparator.comparing(h -> h.name().toLowerCase(Locale.ROOT)));
        return homes;
    }

    public static Info of(String id) {
        for (JsonObject object : Members.objects().of("waypoint")) {
            if (object.has("id") && object.get("id").getAsString().equals(id)) return read(object);
        }
        return null;
    }

    static boolean manage(String id) {
        if (Members.team()) return true;
        if (!Members.has("spielerrollen")) return false;
        for (JsonObject object : Members.objects().of("waypoint")) {
            if (id.equals(string(object, "id")) && object.get("erstelltVon") instanceof JsonObject creator) {
                return me().equals(MemberList.id(string(creator, "id")));
            }
        }
        return false;
    }

    private static String me() {
        return MemberList.id(net.minecraft.client.Minecraft.getInstance().getUser().getProfileId().toString());
    }

    static boolean editable(String id) {
        return manage(id) || Members.has("spielerrollen") && memberList(id).stream().anyMatch(m -> me().equals(m.id()));
    }

    static List<MemberList.Member> memberList(String id) {
        for (JsonObject object : Members.objects().of("waypoint")) {
            if (object.has("id") && object.get("id").getAsString().equals(id) && object.get("daten") instanceof JsonObject data) {
                return MemberList.read(data.get("mitglieder"));
            }
        }
        return List.of();
    }
}
