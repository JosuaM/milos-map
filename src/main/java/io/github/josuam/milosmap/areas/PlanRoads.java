package io.github.josuam.milosmap.areas;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PlanShape;
import io.github.josuam.milosmap.drawing.LocalStrokes;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.share.Members;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/**
 * Die Straßen beim Planen: Wer den Dorfplan pflegen darf (Team, Helfer), legt sie für alle an; bei allen anderen bleiben sie
 * auf diesem PC ({@code roads.json}).
 */
final class PlanRoads {
    private static final String FILE = "roads.json";
    /** So breit ist eine neue Straße, in Blöcken. */
    static final int WIDTH = 2;

    /** Eine Straße samt dem Objekt, aus dem sie kommt. */
    record Road(String id, PlanShape shape, JsonObject object) {}

    private static LocalStrokes local;
    private static Path localAt;
    private static final Cached<List<Road>> cached = new Cached<>();

    private PlanRoads() {}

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

    /** Ob eine neue Straße bei allen landet. */
    static boolean shared() {
        return AreaBook.shared() && (Members.team() || Members.helper());
    }

    static List<Road> in(String dimension) {
        LocalStrokes own = local();
        if (dimension == null) return List.of();
        return cached.get(() -> read(own, dimension), dimension, Members.world(), Members.objects().revision(), Members.member(),
                own == null ? 0 : own.revision(), System.identityHashCode(own));
    }

    private static List<Road> read(LocalStrokes own, String dimension) {
        List<JsonObject> objects = new ArrayList<>();
        if (own != null) objects.addAll(own.all());
        if (Members.member()) objects.addAll(Members.objects().of("area"));
        List<Road> roads = new ArrayList<>();
        for (JsonObject object : objects) {
            JsonElement world = object.get("welt"), in = object.get("dimension");
            if (in == null || in.isJsonNull() || !in.getAsString().equals(dimension)) continue;
            if (world != null && !world.isJsonNull() && !Objects.equals(world.getAsInt(), Members.world())) continue;
            PlanShape shape = PlanShape.read(object);
            if (shape != null && shape.art().equals("strasse")) roads.add(new Road(object.get("id").getAsString(), shape, object));
        }
        return roads;
    }

    static boolean mayRemove(Road road) {
        return road.id().startsWith(LocalStrokes.PREFIX) || shared();
    }

    /** Legt eine Straße zwischen zwei Blöcken an; {@code done} bekommt ihre Nummer. */
    static void create(String dimension, int[] from, int[] to, String color, Consumer<String> done, Consumer<Component> failed) {
        JsonObject data = new JsonObject();
        data.addProperty("art", "strasse");
        data.addProperty("plan", "dorf");
        data.addProperty("farbe", color);
        data.addProperty("breite", WIDTH);
        JsonArray line = new JsonArray();
        for (int[] p : List.of(snap(dimension, from), snap(dimension, to))) {
            JsonArray pair = new JsonArray();
            pair.add(p[0]);
            pair.add(p[1]);
            line.add(pair);
        }
        data.add("linie", line);
        Integer world = Members.world();
        if (shared()) {
            data.addProperty("dimension", dimension);
            if (world != null) data.addProperty("welt", world);
            data.addProperty("sichtbarkeit", "oeffentlich");
            JsonObject request = Requests.request("anlegen", "area");
            request.add("daten", data);
            Requests.send(request, answer -> done.accept(answer.getAsJsonObject("objekt").get("id").getAsString()), failed);
            return;
        }
        LocalStrokes own = local();
        if (own == null) return;
        String id = LocalStrokes.newId();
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
    }

    private static int[] snap(String dimension, int[] point) {
        int[] best = point;
        double distance = 2.1;
        for (Road road : in(dimension)) {
            var points = road.shape().line();
            if (points.isEmpty()) continue;
            for (int[] end : List.of(points.getFirst(), points.getLast())) {
                double d = Math.hypot(point[0] - (double) end[0], point[1] - (double) end[1]);
                if (d < distance) { best = end; distance = d; }
            }
        }
        return best;
    }

    static void remove(String id, String dimension, Runnable done, Consumer<Component> failed) {
        for (Road road : in(dimension)) {
            if (!road.id().equals(id)) continue;
            if (!id.startsWith(LocalStrokes.PREFIX)) {
                Requests.send(Requests.request("loeschen", "area", road.object()), answer -> done.run(), failed);
                return;
            }
            LocalStrokes own = local();
            if (own == null) return;
            try {
                own.remove(id);
                done.run();
            } catch (IOException e) {
                failed.accept(Component.literal(e.getMessage()));
            }
            return;
        }
        done.run();
    }
}
