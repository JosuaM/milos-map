package io.github.josuam.milosmap.share.core;

import static io.github.josuam.milosmap.share.core.SelfTest.*;
import static io.github.josuam.milosmap.share.core.QueueSelfTest.*;
import static io.github.josuam.milosmap.share.core.FakeServer.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Selbsttest der Verbindung, der Mitglieder und der Bilder. */
final class ConnectionSelfTest {
    private ConnectionSelfTest() {}

    static void connection() throws Exception {
        System.out.println("the connection");
        Supplier<Identity> who = () -> new Identity(UUID.fromString("01234567-89ab-cdef-0123-456789abcdef"), "Steve", null);
        List<Sender.State> states = new CopyOnWriteArrayList<>();
        Sender.Listener listener = new Sender.Listener() {
            @Override
            public void state(Sender.State state, String detail) {
                states.add(state);
            }

            @Override
            public void sent(int columns, long millis) {}
        };
        try (FakeServer server = new FakeServer(false)) {
            Outbox box = new Outbox();
            long now = System.currentTimeMillis();
            for (int i = 0; i < 100; i++) box.offer(aged(i, now, false));
            Sender sender = new Sender(server.line(), "test", "w", box, who, listener).start();
            check(server.part.await(10, TimeUnit.SECONDS) && box.size() == 0, "a part is on its way");
            sender.close(2000);
            check(box.size() == 100, "closing hands the part that was on its way back to the outbox");
        }
        try (FakeServer server = new FakeServer(false)) {
            server.welcome = "{\"ok\":true,\"orte\":true}";
            server.onPart = "{\"ortTakt\":600}";
            Outbox box = new Outbox();
            long now = System.currentTimeMillis();
            for (int i = 0; i < 10; i++) box.offer(aged(i, now, false));
            Sender sender = new Sender(server.line(), "test", "w", box, who, listener).start();
            for (int i = 0; i < 200 && sender.placeMs() != 600; i++) Thread.sleep(50);
            check(sender.placeMs() == 600 && sender.refused() == 0, "the map server sets the pace of positions, the part stays on its way");
            sender.place("overworld", 1.5, -2.5, false);
            for (int i = 0; i < 100 && server.places.get() == 0; i++) Thread.sleep(50);
            check(server.places.get() >= 1, "the position goes out");
            sender.close(2000);
            check(box.size() == 10, "and the part is kept");
        }
        try (FakeServer server = new FakeServer(false)) {
            server.onPart = "{\"etwasNeues\":1}";
            Outbox box = new Outbox();
            long now = System.currentTimeMillis();
            for (int i = 0; i < 10; i++) box.offer(aged(i, now, false));
            Sender sender = new Sender(server.line(), "test", "w", box, who, listener).start();
            check(server.part.await(10, TimeUnit.SECONDS), "a part is on its way");
            Thread.sleep(300);
            check(sender.refused() == 0 && !sender.idle(), "a message it does not know is no answer to the part");
            sender.close(2000);
            check(box.size() == 10, "and the part is kept");
        }
        try (FakeServer server = new FakeServer(false)) {
            server.onPart = "{\"saeulenSpaeter\":60}";
            AtomicInteger later = new AtomicInteger();
            Sender.Listener waiting = new Sender.Listener() {
                @Override
                public void state(Sender.State state, String detail) {}

                @Override
                public void sent(int columns, long millis) {}

                @Override
                public void pillarsLater(int seconds) {
                    later.set(seconds);
                }
            };
            Outbox box = new Outbox();
            box.offer(aged(1, System.currentTimeMillis(), false));
            Sender sender = new Sender(server.line(), "test", "w", box, who, waiting).start();
            for (int i = 0; i < 200 && later.get() == 0; i++) Thread.sleep(50);
            check(later.get() == 60 && sender.refused() == 0, "dropped block pillars are asked for again later");
            sender.close(2000);
        }
        try (FakeServer server = new FakeServer(false)) {
            server.welcome = "{\"ok\":true,\"orte\":true}";
            List<Integer> numbers = new ArrayList<>();
            // Sharing switched off and on again: a new sender, and what was said on the old connection is said anew.
            for (int n = 0; n < 2; n++) {
                Sender sender = new Sender(server.line(), "test", "w", new Outbox(), who, listener).start();
                for (int i = 0; i < 200 && sender.placing() == 0; i++) Thread.sleep(50);
                numbers.add(sender.placing());
                sender.close(2000);
            }
            check(numbers.get(0) != 0 && numbers.get(1) != 0 && !numbers.get(0).equals(numbers.get(1)), "no two connections share a number, also of two senders");
        }
        try (FakeServer server = new FakeServer(false)) {
            server.welcome = "{\"ok\":true,\"saeulen\":true,\"buendel\":true}";
            Sender sender = new Sender(server.line(), "test", "w", new Outbox(), who, listener).start();
            for (int i = 0; i < 200 && sender.pillars() == 0; i++) Thread.sleep(50);
            long asked = System.currentTimeMillis();
            sender.sayPillars("{\"saeulen\":1}");
            sender.sayPillars("{\"saeulen\":2}");
            for (int i = 0; i < 200 && server.bundled.isEmpty(); i++) Thread.sleep(50);
            check(server.bundled.equals(List.of("[{\"saeulen\":1},{\"saeulen\":2}]")) && System.currentTimeMillis() - asked >= 1500,
                    "what is not urgent waits a moment and goes out as one message");
            server.bundled.clear();
            for (int i = 0; i < 500; i++) sender.sayPillars("{\"saeulen\":" + i + "}");
            java.util.function.IntSupplier arrived = () -> server.bundled.stream().mapToInt(b -> JsonParser.parseString(b).getAsJsonArray().size()).sum();
            for (int i = 0; i < 200 && arrived.getAsInt() < 500; i++) Thread.sleep(50);
            check(arrived.getAsInt() == 500 && server.bundled.stream().allMatch(b -> JsonParser.parseString(b).getAsJsonArray().size() <= Bundle.MAX),
                    "a great many go out in several messages the server takes");
            sender.close(2000);
        }
        states.clear();
        List<Sender.Welcome> welcomes = new CopyOnWriteArrayList<>();
        Sender.Listener both = new Sender.Listener() {
            @Override
            public void state(Sender.State state, String detail) {
                states.add(state);
            }

            @Override
            public void sent(int columns, long millis) {}

            @Override
            public void welcome(Sender.Welcome welcome) {
                if (welcome != null) welcomes.add(welcome);
            }
        };
        try (FakeServer server = new FakeServer(false)) {
            server.old = true;
            Sender sender = new Sender(server.line(), "test", "w", new Outbox(), who, both).start();
            for (int i = 0; i < 200 && !states.contains(Sender.State.CONNECTED); i++) Thread.sleep(50);
            check(states.contains(Sender.State.CONNECTED) && !states.contains(Sender.State.SERVER_TOO_OLD) && server.connections.get() == 2,
                    "an older map server is spoken to with protocol 3");
            check(server.said.get(1).contains("\"p\":3") && !server.said.get(2).contains("positionen") && sender.extended() == 0
                    && welcomes.isEmpty() && sender.token() == null, "and gets nothing of protocol 4");
            check(!sender.object(new JsonObject()).join().get("ok").getAsBoolean(), "an object request is answered with no at once");
            sender.close(2000);
        }
        try (FakeServer server = new FakeServer(false)) {
            server.welcome = "{\"ok\":true,\"objektformat\":1,\"geschuetzteErkundung\":true,\"welt\":1,\"rolle\":\"mitglied\",\"sperrzonen\":[],"
                    + "\"mitglieder\":{\"token\":\"abc\",\"bis\":\"2099-01-01T00:00:00.000Z\"},\"postfach\":{\"ungelesen\":2}}";
            Sender sender = new Sender(server.line(), "test", "w", new Outbox(), who, both).start();
            for (int i = 0; i < 200 && sender.extended() == 0; i++) Thread.sleep(50);
            check(sender.extended() != 0 && welcomes.size() == 1 && welcomes.get(0).everywhere() && welcomes.get(0).world() == 1
                    && welcomes.get(0).unread() == 2 && "abc".equals(sender.token().token()), "the welcome of protocol 4 is read");
            check(server.said.get(1).contains("\"positionen\":true"), "the sign-in says whether the position is shown");
            sender.positions(false);
            JsonObject answer = sender.object(new JsonObject()).get(5, TimeUnit.SECONDS);
            check(answer.get("ok").getAsBoolean() && server.said.contains("{\"positionen\":false}"), "switch and object requests go out, the answer comes back");
            JsonObject last = new JsonObject();
            last.addProperty("typ", "trace");
            sender.farewell(last);
            sender.close(3000);
            for (int i = 0; i < 100 && !server.said.get(server.said.size() - 1).contains("trace"); i++) Thread.sleep(20);
            check(server.said.get(server.said.size() - 1).contains("trace"), "the last message goes out before closing");
        }
        states.clear();
        Sender.laterPauseMs = 100;
        try (FakeServer server = new FakeServer(true)) {
            Sender sender = new Sender(server.line(), "test", "w", new Outbox(), who, listener).start();
            for (int i = 0; i < 200 && server.connections.get() < 2; i++) Thread.sleep(50);
            check(states.contains(Sender.State.NO_CERTIFICATE) && server.connections.get() >= 2, "without a certificate it is said, and tried again");
            sender.close(2000);
        }
        states.clear();
        Sender.laterPauseMs = 100;
        try (FakeServer server = new FakeServer(true)) {
            server.refusal = "Ausweis ungueltig: abgelaufen";
            Sender sender = new Sender(server.line(), "test", "w", new Outbox(), who, listener).start();
            for (int i = 0; i < 200 && server.connections.get() < 2; i++) Thread.sleep(50);
            check(states.contains(Sender.State.CERTIFICATE_EXPIRED) && server.connections.get() >= 2 && !sender.ended(), "an expired certificate is tried again: the game gets a new one");
            sender.close(2000);
        } finally {
            Sender.laterPauseMs = 30_000;
        }
    }

    static void members() {
        System.out.println("members");
        Worlds.World here = new Worlds.World("W", "w", List.of(), List.of(new Worlds.Area("A", "overworld", 0, 0, 255, 255)));
        check(here.widened(false, List.of()) == here, "without anything from the map server the world is as it is");
        MapObjects objects = new MapObjects();
        objects.zones(JsonParser.parseString("[{\"id\":\"z1\",\"typ\":\"zone\",\"welt\":1,\"dimension\":\"overworld\",\"daten\":{\"x1\":30,\"z1\":5,\"x2\":20,\"z2\":5,\"aktiv\":true}},"
                + "{\"id\":\"z2\",\"typ\":\"zone\",\"welt\":2,\"dimension\":\"overworld\",\"daten\":{\"x1\":0,\"z1\":0,\"x2\":1,\"z2\":1,\"aktiv\":true}}]").getAsJsonArray());
        List<Worlds.Area> locked = objects.locked(1);
        check(locked.size() == 1 && locked.get(0).x1() == 16 && locked.get(0).x2() == 31 && locked.get(0).z1() == 0 && locked.get(0).z2() == 15,
                "lock zones of this world, as whole chunks");
        Worlds.World wide = here.widened(true, locked);
        check(wide.areaAt("overworld", 20, 3) == null && !wide.touchesChunk("overworld", 1, 0), "nothing is looked at inside a lock zone");
        check(wide.areaAt("overworld", 5, 3) != null && wide.areaAt("overworld", 100_000, -100_000) != null && wide.areaAt("nether", 5, 3) != null
                && here.areaAt("overworld", 100_000, 0) == null, "for members also outside the areas");
        Worlds.World deep = here.widened(true, List.of(new Worlds.Area("", "overworld", 0, 0, 15, 15, -30, 10, true)));
        check(deep.areaAt("overworld", 5, 5) != null && deep.areaAt(Caves.dimension(2), 5, 5) == null && deep.areaAt(Caves.dimension(0), 5, 5) != null
                && deep.locked("overworld", 5, 5), "a zone can leave the surface open and lock only some heights");
        JsonObject page = JsonParser.parseString("{\"ok\":true,\"neuLaden\":false,\"aenderung\":7,\"weiter\":3,\"objekte\":[{\"id\":\"d1\",\"typ\":\"death\"}],\"geloescht\":[]}").getAsJsonObject();
        check(objects.page(page, true) == 3L && objects.of("death").size() == 1 && !objects.request(null).has("ab"), "objects come page by page");
        page.remove("weiter");
        check(objects.page(page, false) == null && objects.request(null).get("ab").getAsLong() == 7, "afterwards only what changed is asked for");
        objects.event(JsonParser.parseString("{\"objektId\":\"d1\",\"typ\":\"death\",\"geloescht\":true}").getAsJsonObject());
        check(objects.of("death").isEmpty(), "a removed object is gone");
        objects.event(JsonParser.parseString("{\"objektId\":\"s1\",\"rev\":1,\"objekt\":{\"id\":\"s1\",\"typ\":\"drawing\",\"rev\":1,\"daten\":{\"punkte\":[[1,1]]}}}").getAsJsonObject());
        JsonObject more = JsonParser.parseString("{\"objektId\":\"s1\",\"rev\":2,\"anhang\":{\"punkte\":[[2,2],[3,3]]}}").getAsJsonObject();
        objects.event(more);
        objects.event(more);
        check(objects.of("drawing").get(0).getAsJsonObject("daten").getAsJsonArray("punkte").size() == 3, "a stroke that is being drawn grows, once");

        Trail trail = new Trail();
        trail.connected(1);
        for (int i = 0; i < 250; i++) trail.add(new JsonObject());
        JsonObject bundle = trail.bundle(false);
        check(bundle.getAsJsonObject("daten").get("folge").getAsInt() == 1 && bundle.getAsJsonObject("daten").getAsJsonArray("eintraege").size() == 200,
                "the history goes out in bundles");
        trail.done(bundle, 1);
        check(trail.size() == 50 && trail.bundle(true).getAsJsonObject("daten").get("folge").getAsInt() == 201, "numbered on from where it was");
        trail.connected(2);
        trail.done(bundle, 1);
        check(trail.size() == 50 && trail.bundle(false).getAsJsonObject("daten").get("folge").getAsInt() == 1, "a new connection starts counting again");
    }

    static void pictures() throws IOException {
        System.out.println("pictures");
        int[] argb = new int[16 * 16];
        Arrays.fill(argb, 0xFF3366CC);
        Pictures.Square back = Pictures.read(Pictures.png(argb, 16));
        check(back != null && back.size() == Pictures.CELL && back.argb()[0] == 0xFF3366CC && back.argb()[back.argb().length - 1] == 0xFF3366CC, "a texture becomes 32 x 32");
    }
}
