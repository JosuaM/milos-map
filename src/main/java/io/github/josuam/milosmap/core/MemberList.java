package io.github.josuam.milosmap.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Die Mitglieder an einem Wegpunkt oder Gebiet: {@code [{"id": UUID ohne Striche, "name"}]}, höchstens {@link #MOST}. */
public final class MemberList {
    public static final int MOST = 20;

    /** {@code id} leer: nur der Name ist bekannt (ältere Einträge). */
    public record Member(String id, String name, boolean owner) {
        public Member(String id, String name) {
            this(id, name, false);
        }
    }

    private MemberList() {}

    /** Liest die Liste; ältere Wegpunkte haben nur Text mit Kommas. */
    public static List<Member> read(JsonElement value) {
        List<Member> members = new ArrayList<>();
        if (value instanceof JsonArray array) {
            for (JsonElement e : array) {
                if (!(e instanceof JsonObject one)) continue;
                members = add(members, new Member(id(string(one, "id")), clean(string(one, "name")), "besitzer".equals(string(one, "rolle"))));
            }
        } else if (value != null && value.isJsonPrimitive()) {
            for (String name : value.getAsString().split("[,;]")) members = add(members, new Member("", clean(name)));
        }
        return members;
    }

    /** {@code identified}: nur Einträge mit UUID (der Kartenserver nimmt keine anderen). */
    public static JsonArray json(List<Member> members, boolean identified) {
        JsonArray out = new JsonArray();
        for (Member member : members) {
            if (identified && member.id().isEmpty()) continue;
            JsonObject one = new JsonObject();
            one.addProperty("id", member.id());
            one.addProperty("name", member.name());
            if (member.owner()) one.addProperty("rolle", "besitzer");
            out.add(one);
        }
        return out;
    }

    /** Die Liste mit diesem Mitglied dazu; unverändert, wenn es schon da ist, keinen Namen hat oder die Liste voll ist. */
    public static List<Member> add(List<Member> members, Member member) {
        List<Member> out = new ArrayList<>(members);
        if (member.name().isEmpty() || out.size() >= MOST || out.stream().anyMatch(m -> same(m, member))) return out;
        out.add(member);
        return out;
    }

    private static boolean same(Member a, Member b) {
        return !a.id().isEmpty() && a.id().equals(b.id()) || a.name().equalsIgnoreCase(b.name());
    }

    /** UUID ohne Striche in Kleinbuchstaben, sonst leer. */
    public static String id(String words) {
        String id = words == null ? "" : words.replace("-", "").toLowerCase(Locale.ROOT);
        return id.matches("[0-9a-f]{32}") ? id : "";
    }

    private static String clean(String name) {
        String out = name == null ? "" : name.replaceAll("[§\\p{Cc}\\p{Cf}]", "").strip();
        return out.length() > 32 ? out.substring(0, 32) : out;
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
