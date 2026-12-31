package io.github.josuam.milosmap.finder;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Das Teilen mit dem Kartenserver ohne Minecraft: wie die Meldungen zu Behältern und benannten Gegenständen aussehen, was der
 * Server zurückgibt und in welchem Takt gesendet wird (nur Geändertes, höchstens eine Meldung je {@link Queue#GAP_MS}).
 */
final class ShareRules {
    static final String BOX = "behaelter", ITEM = "gegenstand";
    static final int MOST_STACKS = 54;
    /** Darf den Eintrag anlegen; {@link #REPORT} ändert nur, was der Server schon kennt. */
    static final String CREATE = "anlegen", REPORT = "melden";

    private ShareRules() {}

    private static JsonObject place(String dimension, int x, int y, int z) {
        JsonObject at = new JsonObject();
        at.addProperty("dim", dimension);
        at.addProperty("x", x);
        at.addProperty("y", y);
        at.addProperty("z", z);
        return at;
    }

    private static JsonObject request(String action, String type, Integer world, JsonObject data) {
        if (world != null) data.addProperty("welt", world);
        JsonObject request = new JsonObject();
        request.addProperty("aktion", action);
        request.addProperty("typ", type);
        request.add("daten", data);
        return request;
    }

    /**
     * Der Stand eines Behälters an seiner Stelle (Format: {@code server-karte/OBJEKTE.md}, „Teilen“). {@code inside}
     * {@code null}: unbekannt. {@code placed}: gerade selbst hingestellt. Was fehlt, behält der Server.
     */
    static JsonObject box(Integer world, String dimension, int x, int y, int z, String block, String name, List<FindStore.Stack> inside,
            boolean gone, boolean placed) {
        JsonObject data = place(dimension, x, y, z);
        data.addProperty("block", block);
        // Wer fremde Kisten öffnet, kennt ihren Namen nicht: Ein leerer darf den gemerkten nicht löschen.
        if (placed || !name.isEmpty()) data.addProperty("name", name);
        if (inside != null) {
            JsonArray stacks = new JsonArray();
            for (FindStore.Stack stack : inside.subList(0, Math.min(MOST_STACKS, inside.size()))) {
                JsonObject one = new JsonObject();
                one.addProperty("id", full(stack.id()));
                if (!stack.name().isEmpty()) one.addProperty("name", stack.name());
                one.addProperty("anzahl", stack.count());
                stacks.add(one);
            }
            data.add("inhalt", stacks);
        }
        data.addProperty("weg", gone);
        return request(placed ? CREATE : REPORT, BOX, world, data);
    }

    static String full(String item) {
        return item.indexOf(':') < 0 ? "minecraft:" + item : item;
    }

    static String key(String item, String name) {
        return full(item) + "|" + name;
    }

    /** Wo ein benannter Gegenstand ist: bei mir ({@code dimension == null}) oder an dieser Stelle. */
    static JsonObject item(Integer world, String item, String name, String dimension, int x, int y, int z, boolean mayCreate) {
        JsonObject data = new JsonObject();
        data.addProperty("schluessel", key(item, name));
        data.addProperty("item", full(item));
        data.addProperty("name", name);
        if (dimension == null) data.addProperty("traeger", true);
        else data.add("ort", place(dimension, x, y, z));
        return request(mayCreate ? CREATE : REPORT, ITEM, world, data);
    }

    // ----- Was der Server sagt --------------------------------------------------------------------------------------------

    /** Ein Behälter, wie ihn der Server seinem Besitzer zeigt. {@code time}: ms der letzten Meldung, 0 unbekannt. */
    record Remote(Integer world, String dimension, int x, int y, int z, String block, String name, List<FindStore.Stack> inside,
            boolean gone, String owner, String lastId, String lastName, long time) {}

    /** Ein benannter Gegenstand: bei {@code holder} oder an der Stelle ({@code dimension} dann nicht {@code null}). */
    record Tracked(Integer world, String item, String name, String owner, String holderId, String holder, String dimension, int x,
            int y, int z) {}

    /** {@code null}, wenn unlesbar. */
    static Remote remote(JsonObject object) {
        try {
            JsonObject data = object.getAsJsonObject("daten");
            JsonObject at = data.has("x") ? data : object.getAsJsonObject("ort");
            String dimension = text(data, "dim").isEmpty() ? text(object, "dimension") : text(data, "dim");
            List<FindStore.Stack> inside = null;
            if (data.has("inhalt") && data.get("inhalt").isJsonArray()) {
                inside = new ArrayList<>();
                for (JsonElement element : data.getAsJsonArray("inhalt")) {
                    if (inside.size() >= MOST_STACKS) break;
                    JsonObject one = element.getAsJsonObject();
                    String id = text(one, "id");
                    inside.add(new FindStore.Stack(id.startsWith("minecraft:") ? id.substring(10) : id, text(one, "name"),
                            one.get("anzahl").getAsInt()));
                }
            }
            JsonObject last = object(data, "zuletzt");
            return new Remote(number(object, data, "welt"), dimension, at.get("x").getAsInt(), at.get("y").getAsInt(),
                    at.get("z").getAsInt(), text(data, "block"), text(data, "name"), inside,
                    data.has("weg") && data.get("weg").getAsBoolean(), id(object(data, "besitzer")), id(last), text(last, "name"),
                    millis(last.has("zeit") ? last.get("zeit") : data.get("zeit")));
        } catch (RuntimeException e) {
            return null;
        }
    }

    static Tracked tracked(JsonObject object) {
        try {
            JsonObject data = object.getAsJsonObject("daten");
            JsonObject holder = object(data, "traeger"), at = object(data, "ort");
            boolean placed = at.has("x");
            return new Tracked(number(object, data, "welt"), text(data, "item"), text(data, "name"), id(object(data, "besitzer")),
                    id(holder), text(holder, "name"), placed ? text(at, "dim") : null, placed ? at.get("x").getAsInt() : 0,
                    placed ? at.get("y").getAsInt() : 0, placed ? at.get("z").getAsInt() : 0);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static JsonObject object(JsonObject from, String field) {
        JsonElement value = from.get(field);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static String text(JsonObject from, String field) {
        JsonElement value = from.get(field);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static Integer number(JsonObject hull, JsonObject data, String field) {
        JsonElement value = hull.has(field) ? hull.get(field) : data.get(field);
        return value != null && value.isJsonPrimitive() ? value.getAsInt() : null;
    }

    private static String id(JsonObject who) {
        return text(who, "id").replace("-", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static long millis(JsonElement time) {
        if (time == null || !time.isJsonPrimitive()) return 0;
        try {
            return time.getAsJsonPrimitive().isNumber() ? time.getAsLong() : Instant.parse(time.getAsString()).toEpochMilli();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    // ----- Der Takt -------------------------------------------------------------------------------------------------------

    /** Was noch hinaus soll: je Stelle nur der neueste Stand, ein unveränderter Behälter gar nicht. */
    static final class Queue {
        static final long GAP_MS = 2000;
        private static final int MOST = 500;

        private final Map<String, JsonObject> waiting = new LinkedHashMap<>();
        private final Map<String, String> sent = new java.util.HashMap<>();
        private long next;

        void add(String key, JsonObject request) {
            JsonObject data = request.getAsJsonObject("daten");
            JsonObject old = waiting.get(key);
            // Ein noch nicht gesendetes Anlegen darf durch einen späteren Stand nicht verloren gehen.
            if (old != null && CREATE.equals(old.get("aktion").getAsString()) && !(data.has("weg") && data.get("weg").getAsBoolean())) {
                request.addProperty("aktion", CREATE);
            }
            // Bei Gegenständen und neu Hingestelltem kann der Server inzwischen anderes wissen: immer senden.
            if (BOX.equals(request.get("typ").getAsString()) && REPORT.equals(request.get("aktion").getAsString())
                    && data.toString().equals(sent.get(key))) {
                waiting.remove(key);
                return;
            }
            waiting.put(key, request);
            if (waiting.size() > MOST) {
                Iterator<String> first = waiting.keySet().iterator();
                first.next();
                first.remove();
            }
        }

        /** Die nächste Meldung, wenn jetzt eine dran ist; sie bleibt, bis {@link #sent} sie bestätigt. */
        Map.Entry<String, JsonObject> due(long now) {
            return now < next || waiting.isEmpty() ? null : waiting.entrySet().iterator().next();
        }

        void sent(String key, long now) {
            JsonObject request = waiting.remove(key);
            if (request != null) sent.put(key, request.getAsJsonObject("daten").toString());
            next = now + GAP_MS;
        }

        /** Abgelehnt: beim nächsten Mal wieder versuchen. */
        void refused(String key) {
            sent.remove(key);
        }

        int size() {
            return waiting.size();
        }

        void clear() {
            waiting.clear();
            sent.clear();
        }
    }
}
