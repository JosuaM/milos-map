package io.github.josuam.milosmap.inbox;

import com.google.gson.JsonObject;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.feature.TeamMessage;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.share.Members;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

/**
 * Jede Meldung, die der Kartenserver nur dem Team gibt (Tickets vom Inselbot, Abgehaktes, neue Webleser, Künftiges), im
 * Team-Rahmen ({@link TeamMessage}). Jede kommt einmal, auch über Neustarts; nur als reiner Text, nichts darin ist
 * anklickbar oder wird ausgeführt. Was eine Handlung meldet ({@code daten.aktion}), kommt nur, solange man dabei ist.
 */
final class TeamNotices {
    private static final int REMEMBERED = 300;
    /** Mehr auf einmal wird zu einer Zeile „weitere im Postfach“. */
    private static final int MOST_AT_ONCE = 5;

    private Set<String> told;
    /** Der erste Blick nach dem Verbinden: Was schon geschehen war, ist keine Neuigkeit mehr. */
    private boolean first = true;

    private static Path file() {
        return FabricLoader.getInstance().getGameDir().resolve("milos-map").resolve("tickets-gemeldet.txt");
    }

    void disconnected() {
        first = true;
    }

    void tell(List<JsonObject> notices) {
        if (!Members.team()) return;
        boolean changed = false;
        int shown = 0, more = 0;
        Set<String> alive = new HashSet<>();
        for (JsonObject notice : notices) {
            try {
                JsonObject data = notice.getAsJsonObject("daten");
                if (data == null) continue;
                JsonObject ticket = data.has("ticket") ? data.getAsJsonObject("ticket") : null;
                if (ticket == null && !"teamintern".equals(field(notice, "sichtbarkeit", 20))) continue;
                String id = ticket != null ? ticket.get("id").getAsString()
                        : notice.get("id").getAsString() + "/" + field(notice, "rev", 12);
                alive.add(id);
                if (told().contains(id)) continue;
                told.add(id);
                changed = true;
                if (first && data.has("aktion")) continue;
                if (shown >= MOST_AT_ONCE) {
                    more++;
                    continue;
                }
                show(data, ticket);
                shown++;
            } catch (RuntimeException e) {
                // Eine unlesbare Meldung hält die anderen nicht auf.
                MilosMapClient.LOG.warn("Unreadable team notice", e);
            }
        }
        first = false;
        if (more > 0) TeamMessage.show(Component.translatable("milosmap_inbox.team.more", more), "", List.of());
        if (changed) save(alive);
    }

    private static void show(JsonObject data, JsonObject ticket) {
        if (ticket == null) {
            String title = field(data, "titel", 80), text = field(data, "text", 1000);
            // Beim Abgehakten steht im Text nur, wer es war.
            boolean who = data.has("aktion") && !text.isBlank();
            TeamMessage.show(Component.literal(who ? title + " (" + text + ")" : title), who ? "" : text, List.of());
            return;
        }
        String kind = field(ticket, "art", 40), from = field(ticket, "discordName", 60), minecraft = field(ticket, "minecraftName", 32);
        if (!minecraft.isEmpty() && "angabe".equals(field(ticket, "minecraftQuelle", 16)))
            minecraft = Component.translatable("milosmap_inbox.ticket.unchecked", minecraft).getString();
        Component head = minecraft.isEmpty() ? Component.translatable("milosmap_inbox.ticket", kind, from)
                : Component.translatable("milosmap_inbox.ticket.named", kind, from, minecraft);
        TeamMessage.show(head, field(data, "text", 1000), List.of());
    }

    private static String field(JsonObject from, String name, int most) {
        return from.has(name) && !from.get(name).isJsonNull() ? Text.plain(from.get(name).getAsString(), most) : "";
    }

    private Set<String> told() {
        if (told != null) return told;
        told = new LinkedHashSet<>();
        try {
            told.addAll(Files.readAllLines(file(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            // Noch keine Datei: nichts gemeldet.
        }
        return told;
    }

    /** Vergessen wird nur, was es nicht mehr gibt: Sonst käme eine noch stehende Meldung bei jedem Blick wieder. */
    private void save(Set<String> alive) {
        for (var it = told.iterator(); told.size() > REMEMBERED && it.hasNext(); ) {
            if (!alive.contains(it.next())) it.remove();
        }
        try {
            Files.createDirectories(file().getParent());
            Files.write(file(), told, StandardCharsets.UTF_8);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot remember told notices", e);
        }
    }
}
