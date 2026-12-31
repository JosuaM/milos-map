package io.github.josuam.milosmap.people;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.share.ShareClient;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/** Die Mitgliederliste der verbundenen Karte ({@code personen}), für alle Stellen dieselbe und nur gelegentlich neu geholt. */
public final class Directory {
    private static final long FRESH_MS = 30_000, FAILED_MS = 10_000;

    /** {@code discord} leer und {@code roles} leer: nicht bekannt (nur das Team bekommt den Discord-Namen). */
    public record Member(String uuid, String name, boolean online, String discord, List<String> roles) {}

    private static List<Member> members = List.of();
    private static long nextAt;
    private static boolean loading;
    private static int generation;

    private Directory() {}

    /** Was gerade da ist; fragt nebenbei nach, wenn es alt ist. Leer ohne verbundene Karte. */
    static List<Member> members() {
        long now = System.currentTimeMillis();
        if (loading || now < nextAt) return members;
        var asking = ShareClient.people();
        if (asking == null) return members;
        loading = true;
        int asked = generation;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            if (asked != generation) return;
            loading = false;
            if (answer == null || !answer.has("personen")) { // keine Antwort heißt nicht: niemand
                nextAt = System.currentTimeMillis() + FAILED_MS;
                return;
            }
            nextAt = System.currentTimeMillis() + FRESH_MS;
            List<Member> list = new ArrayList<>();
            for (JsonElement e : answer.getAsJsonArray("personen")) {
                Member member = member(e);
                if (member != null) {
                    list.add(member);
                    People.book().seen(member.uuid(), member.name(), false);
                }
            }
            members = List.copyOf(list);
        }));
        return members;
    }

    /** Der Eintrag zu dieser UUID, sonst zu diesem Namen, sonst {@code null}. */
    public static Member of(Person person) {
        for (Member m : members()) if (!person.uuid().isEmpty() && m.uuid().equals(person.uuid())) return m;
        for (Member m : members()) if (m.name().equalsIgnoreCase(person.name())) return m;
        return null;
    }

    /** Beim Trennen: die Liste gehört zu dieser Karte. */
    static void clear() {
        generation++;
        members = List.of();
        nextAt = 0;
        loading = false;
    }

    private static Member member(JsonElement element) {
        try {
            JsonObject o = element.getAsJsonObject();
            String name = Text.plain(o.get("name").getAsString(), 32);
            if (name.isBlank()) return null;
            String uuid = o.get("uuid").getAsString().replace("-", "").toLowerCase(java.util.Locale.ROOT);
            List<String> roles = new ArrayList<>();
            if (o.has("rollen")) {
                for (JsonElement r : o.getAsJsonArray("rollen")) {
                    String role = Text.plain(r.isJsonPrimitive() ? r.getAsString() : r.getAsJsonObject().get("name").getAsString(), 24);
                    if (!role.isBlank() && roles.size() < 8) roles.add(role);
                }
            }
            return new Member(uuid, name, o.has("online") && o.get("online").getAsBoolean(),
                    o.has("discordName") ? Text.plain(o.get("discordName").getAsString(), 40) : "", List.copyOf(roles));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
