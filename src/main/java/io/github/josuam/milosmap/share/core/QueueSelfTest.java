package io.github.josuam.milosmap.share.core;

import static io.github.josuam.milosmap.share.core.SelfTest.*;
import static io.github.josuam.milosmap.share.core.ConnectionSelfTest.*;
import static io.github.josuam.milosmap.share.core.FakeServer.*;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Selbsttest der Warteschlange: Spuren, Abgleich, Tempo und Grenzen. */
final class QueueSelfTest {
    private QueueSelfTest() {}

    static void lanes() throws IOException {
        System.out.println("live lane and background lane");
        Outbox box = new Outbox();
        for (int i = 0; i < 5000; i++) box.offer(background(i, 0));
        box.offer(item("overworld", 7, 7, null, null, 0));
        List<Outbox.Item> first = box.ready(10_000, 4000);
        check(!first.get(0).background() && first.get(0).x() == 7, "what the player changes goes first, even behind thousands of waiting columns");
        check(first.size() == 1 + Outbox.BACKGROUND_PART, "and the background lane fills a part only up to its size");
        box.take(first, 10_000);
        check(box.ready(10_001, 4000).size() == Outbox.BACKGROUND_PART, "the burst allows a second part right away");
        box.take(box.ready(10_001, 4000), 10_001);
        check(box.ready(10_002, 4000).isEmpty(), "then the background lane is held back");
        check(box.ready(10_002 + 1000, 4000).isEmpty(), "a part that is too small is not worth sending yet");
        check(box.ready(10_002 + 2000, 4000).size() == 1000, "after a while it carries on, at its own pace");
        Outbox.Item same = background(1, 1);
        Outbox box2 = new Outbox();
        box2.offer(same);
        box2.offer(item("overworld", 1, 1, null, null, 5));
        check(box2.size() == 1 && !box2.snapshot().get(0).background(), "a change made by the player replaces the catching up of the same column");
        box2.offer(background(1, 1));
        check(box2.size() == 1 && !box2.snapshot().get(0).background(), "and catching up never replaces a change that has not gone out yet");
        Outbox box3 = new Outbox();
        for (int i = 0; i < Outbox.LIMIT; i++) box3.offer(background(i, 0));
        box3.offer(item("overworld", -1, -1, null, null, 0));
        check(box3.size() == Outbox.LIMIT && !box3.ready(5000, 10).isEmpty() && box3.ready(5000, 10).get(0).x() == -1, "when it is full, a change by the player pushes out catching up");
        check(box3.chunksWaiting("overworld").contains(Reconciler.key(0, 0)) && box3.chunksWaiting("nether").isEmpty(), "which chunks still have columns waiting");

        System.out.println("the waiting columns survive a game start");
        Path file = Files.createTempFile("backlog", ".bin");
        try {
            Tex stone = new Tex("minecraft:stone", Tex.OPAQUE, 0x7D7D7D);
            Tex water = new Tex("minecraft:water", Tex.WATER, 0x3F76E4);
            List<Outbox.Item> kept = List.of(item("overworld", -5, 7, water, stone, -12), item("nether", 1, 2, null, stone, 127));
            long now = 1_000_000_000L;
            kept = kept.stream().map(i -> new Outbox.Item(i.dimension(), i.x(), i.z(), i.column(), now)).toList();
            Backlog.save(file, "Island|63", kept, now);
            List<Outbox.Item> back = Backlog.load(file, "Island|63", now + 600_000L);
            check(back.size() == 2 && back.get(0).x() == -5 && back.get(0).z() == 7 && back.get(0).dimension().equals("overworld") && back.get(1).dimension().equals("nether"), "columns come back where they were");
            check(back.get(0).background() && back.get(0).column().textures()[0].key().equals(water.key()) && back.get(0).column().textures()[0].color() == water.color() && back.get(0).column().textures()[1] == null && back.get(0).column().textures()[2].key().equals(stone.key())
                    && back.get(0).column().heights()[2] == -12 && back.get(0).column().colors()[2] == 0xABCDEF, "with their layers, heights and colours");
            check(Backlog.load(file, "Other|63", now).isEmpty(), "not for another world");
            check(Backlog.load(file, "Island|63", now + Backlog.MAX_AGE_MS + 1).isEmpty(), "not when it is too old to be true");
            // Saved again much later (the game kept running without reaching the server): the age is that of the column.
            Backlog.save(file, "Island|63", back, now + Backlog.MAX_AGE_MS - 1000);
            check(Backlog.load(file, "Island|63", now + Backlog.MAX_AGE_MS - 500).size() == 2 && Backlog.load(file, "Island|63", now + Backlog.MAX_AGE_MS + 500).isEmpty(),
                    "a column ages from when it was seen, however often it is put aside");
            Backlog.save(file, "Island|63", List.of(), now);
            check(!Files.exists(file) && Backlog.load(file, "Island|63", now).isEmpty(), "nothing waiting: no file");
            Files.write(file, new byte[] {1, 2, 3});
            check(Backlog.load(file, "Island|63", now).isEmpty(), "a damaged file is ignored");
            Path own = file.resolveSibling(file.getFileName() + ".world");
            Backlog.save(file, "Island|63", back, now);
            Backlog.takeOver(file, own, "Other|63", System.currentTimeMillis());
            check(Files.exists(file) && !Files.exists(own), "the old single file waits for its own world");
            Backlog.takeOver(file, own, "Island|63", now);
            check(!Files.exists(file) && Backlog.load(own, "Island|63", now).size() == 2, "and becomes its file");
            Files.move(own, file);
            Backlog.takeOver(file, own, "Other|63", System.currentTimeMillis() + Backlog.MAX_AGE_MS + 60_000L);
            check(!Files.exists(file), "once too old, it goes");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    static void reconciler() {
        System.out.println("comparing chunks with the map");
        String a = "1".repeat(16), b = "2".repeat(16), c = "3".repeat(16);
        Reconciler r = new Reconciler();
        long one = Reconciler.key(5, -7), two = Reconciler.key(-6, 8);
        long t = 100_000;
        check(r.ask("overworld", t, 0, 0) == null, "nothing loaded, nothing asked");
        r.seen(one, a, t);
        check(r.ask("overworld", t + 1000, 0, 0) == null, "a chunk that only just appeared is not asked about yet");
        t += Reconciler.STABLE_MS;
        check(("{\"pruefen\":{\"d\":\"overworld\",\"c\":[[5,-7,\"" + a + "\",\"\"]]}}").equals(r.ask("overworld", t, 0, 0)), "then it is, with negative coordinates intact");
        check(r.ask("overworld", t + 10, 0, 0) == null, "one question at a time");
        check(r.answer(json("{\"fehlt\":[],\"warte\":[]}"), t).isEmpty() && !r.uploading(), "the map has it: nothing is sent");
        t += 60_000;
        check(r.ask("overworld", t, 0, 0) == null, "and it is not asked about again while it looks the same");

        r.seen(one, b, t);
        t += Reconciler.STABLE_MS;
        String question = r.ask("overworld", t, 0, 0);
        check(question != null && question.contains("[5,-7,\"" + b + "\",\"" + a + "\"]"), "after a change it is asked with what was known before");
        check(r.answer(json("{\"fehlt\":[[5,-7]],\"warte\":[]}"), t).equals(List.of(one)), "a chunk the map lacks is wanted");
        check(r.wanted(one) && r.look(one) != null && !r.wanted(two), "with its picture");
        check(r.ask("overworld", t + 20_000, 0, 0) == null, "nothing is asked during an upload");
        check(("{\"fertig\":{\"d\":\"overworld\",\"c\":[[5,-7,\"" + b + "\"]]}}").equals(r.finished()) && !r.uploading(), "when all has arrived, the map is told");
        t += 60_000;
        check(r.ask("overworld", t, 0, 0) == null, "and the chunk is settled");

        r.seen(two, c, t);
        t += Reconciler.STABLE_MS;
        check(r.ask("overworld", t, 0, 0) != null && r.answer(json("{\"fehlt\":[],\"warte\":[[-6,8]]}"), t).isEmpty(), "somebody else is already sending it: nothing to do");
        check(r.ask("overworld", t + 10_000, 0, 0) == null && r.ask("overworld", t + 31_000, 0, 0) != null, "it is asked about again later");
        t += 31_000;
        r.detach(two);
        check(r.answer(json("{\"fehlt\":[[-6,8]],\"warte\":[]}"), t).equals(List.of(two)) && r.look(two) != null, "a chunk that was unloaded meanwhile is still sent");
        r.finished();
        r.detach(one);
        check(r.waiting() == 0 && !r.watched(one) && !r.watched(two), "what the map has is forgotten with the chunk");

        r.seen(two, c, t);
        t += 60_000;
        check(r.ask("overworld", t, 0, 0) != null && r.answer(json("{\"spaeter\":true}"), t).isEmpty(), "told to come back later");
        check(r.ask("overworld", t + 1000, 0, 0) == null && r.ask("overworld", t + 6000, 0, 0) != null, "it comes back later");
        t += 6000;
        check(r.ask("overworld", t + 31_000, 0, 0) != null, "a question that is never answered is asked again");
        t += 31_000;
        r.answer(json("{\"fehlt\":[[-6,8]],\"warte\":[]}"), t);
        r.failed(t);
        check(!r.uploading() && r.ask("overworld", t + 5000, 0, 0) == null && r.ask("overworld", t + 31_000, 0, 0) != null, "a refused upload is not reported as done and is tried again");

        r.clear();
        r.seen(one, b, t);
        t += 60_000;
        check(r.ask("overworld", t, 0, 0).contains("[5,-7,\"" + b + "\",\"\"]"), "after a new connection nothing counts as known");

        Reconciler p = new Reconciler();
        long near = Reconciler.key(1, 1), far = Reconciler.key(9, 9), more = Reconciler.key(2, 2);
        long u = 1_000_000;
        p.seen(far, a, u);
        p.seen(near, b, u);
        u += Reconciler.STABLE_MS;
        String q = p.ask("overworld", u, 0, 0);
        check(q != null && q.indexOf("[1,1,") < q.indexOf("[9,9,"), "the chunks nearest to the player are asked about first");
        p.answer(json("{\"fehlt\":[[1,1],[9,9]],\"warte\":[]}"), u);
        p.seen(more, c, u);
        u += Reconciler.STABLE_MS;
        q = p.ask("overworld", u, 0, 0);
        check(q != null && q.contains("[2,2,") && !q.contains("[1,1,"), "the next question is asked while the last chunks are still on their way");
        p.answer(json("{\"fehlt\":[],\"warte\":[]}"), u);
        String told = p.finished(List.of(near));
        check(told != null && told.contains("[1,1,") && p.inFlight().equals(List.of(far)), "chunks are reported one by one as they arrive");
        check(p.finished(List.of(near)) == null, "and not twice");
        p.detach(far);
        check(p.inFlight().equals(List.of(far)), "a chunk that was unloaded still counts as on its way");
        p.drop(far);
        check(p.inFlight().isEmpty(), "unless it cannot be sent");

        Reconciler m = new Reconciler();
        long v = 1_000_000;
        m.room(35);
        for (int i = 0; i < 300; i++) m.seen(Reconciler.key(300 - i, 0), a, v);
        v += Reconciler.STABLE_MS;
        var first = json(m.ask("overworld", v, 0, 0)).getAsJsonObject("pruefen").getAsJsonArray("c");
        check(first.size() == 35 && first.get(0).getAsJsonArray().get(0).getAsInt() == 1 && first.get(34).getAsJsonArray().get(0).getAsInt() == 35
                && first.get(0).getAsJsonArray().size() == 4, "only as many as can be on their way, the nearest ones in order");
        StringBuilder all = new StringBuilder();
        for (int i = 1; i <= 35; i++) all.append(i == 1 ? "" : ",").append('[').append(i).append(",0]");
        m.answer(json("{\"fehlt\":[" + all + "],\"warte\":[]}"), v);
        v += 60_000;
        check(m.ask("overworld", v, 0, 0) == null, "with all of them on their way nothing more is taken");
        m.finished(m.inFlight());
        m.ages(true);
        first = json(m.ask("overworld", v, 300, 0)).getAsJsonObject("pruefen").getAsJsonArray("c");
        check(first.get(0).getAsJsonArray().get(0).getAsInt() == 300 && first.get(0).getAsJsonArray().get(4).getAsLong() == 63,
                "then what is near now comes first, with the age of its picture");
        m.answer(json("{\"fehlt\":[],\"warte\":[]}"), v);
        v += Reconciler.ASK_EVERY_MS;
        check(json(m.ask("overworld", v, 0, 0)).getAsJsonObject("pruefen").getAsJsonArray("c").size() == Reconciler.BATCH,
                "where the map has it all, more is asked about at once");
    }

    static void flownPast() throws IOException {
        System.out.println("chunks that were only flown past");
        Tex stone = new Tex("minecraft:stone", Tex.OPAQUE, 0x7D7D7D);
        Tex water = new Tex("minecraft:water", Tex.WATER, 0x3F76E4);
        Column[] columns = new Column[Look.COLUMNS];
        columns[0] = item("overworld", 0, 0, water, stone, -12).column();
        columns[17] = item("overworld", 1, 1, null, stone, 90).column();
        byte[] look = Look.pack(columns);
        List<Outbox.Item> back = Look.unpack(look, null, "overworld", -1, 2, 5);
        check(back.size() == 2 && back.get(0).x() == -16 && back.get(0).z() == 32 && back.get(1).x() == -15 && back.get(1).z() == 33
                && back.get(0).background() && back.get(0).column().textures()[0].equals(water) && back.get(0).column().textures()[1] == null
                && back.get(0).column().heights()[2] == -12 && back.get(0).column().colors()[2] == 0xABCDEF, "the picture of a chunk comes back as it was");

        String a = "1".repeat(16), b = "2".repeat(16);
        Reconciler r = new Reconciler();
        long one = Reconciler.key(3, 4);
        long t = 100_000;
        r.seen(one, a, t, () -> look);
        r.changed(one, 17);
        r.detach(one);
        check(r.waiting() == 1, "unloaded at once, it still waits");
        check(Look.unpack(look, r.skip(one), "overworld", 3, 4, t).size() == 1, "without the column that went out live since");

        Path file = Files.createTempFile("stock", ".bin");
        try {
            Stock.save(file, "Island|63", Map.of("overworld", r.kept()));
            check(Stock.load(file, "Other|63", t).isEmpty(), "not for another world");
            check(Stock.load(file, "Island|63", t + Reconciler.MAX_AGE_MS + 1).values().stream().allMatch(List::isEmpty), "not when it is too old to be true");
            Reconciler next = new Reconciler();
            Stock.load(file, "Island|63", t + 3_600_000L).get("overworld").forEach(next::restore);
            long later = t + 3_600_000L;
            String question = next.ask("overworld", later, 0, 0);
            check(question != null && question.contains("[3,4,\"" + a + "\",\"\"]"), "and it is asked about after a game start");
            next.answer(json("{\"fehlt\":[[3,4]],\"warte\":[]}"), later);
            check(Arrays.equals(next.look(one), look) && next.skip(one) != null, "with its picture");
            next.finished();
            check(next.waiting() == 0 && next.kept().isEmpty(), "until the map has it");
            Stock.save(file, "Island|63", Map.of("overworld", next.kept()));
            check(!Files.exists(file), "nothing waiting: no file");
        } finally {
            Files.deleteIfExists(file);
        }

        r.seen(one, b, t, () -> look);
        check(r.watched(one) && r.skip(one) == null, "seen again, the new look counts");
        r.reconnect();
        check(r.waiting() == 1, "a new connection keeps the pictures");
    }

    static void pace() {
        System.out.println("pace of the parts");
        Pace pace = new Pace();
        long t = 1_000_000;
        int sent = 0;
        // Somebody building without a break for a minute: as much as the server takes, and never more.
        double server = 10;
        long at = t, longest = 0, last = t;
        boolean refused = false;
        for (long now = t; now < t + 60_000; now += 50) {
            if (!pace.ready(now)) continue;
            server = Math.min(10, server + (now - at) / 1000.0);
            at = now;
            if (server < 1) refused = true;
            server -= 1;
            pace.used(now, false);
            longest = Math.max(longest, now - last);
            last = now;
            sent++;
        }
        check(!refused, "a part is never one too many for the server");
        check(sent >= 40 && longest <= Pace.SLOW_GAP_MS + 50, "and none waits longer than a moment (" + sent + " parts, longest gap " + longest + " ms)");
        Pace p = new Pace();
        for (int i = 0; i <= Pace.BURST - Pace.RESERVE; i++) p.used(t, false);
        check(p.ready(t + Pace.SLOW_GAP_MS) && !p.background(t + Pace.SLOW_GAP_MS), "the last parts in reserve are not for the surroundings");
        check(p.background(t + 4 * Pace.REFILL_MS), "which go again once the reserve is full");
        p.used(t + 4 * Pace.REFILL_MS, true);
        check(!p.background(t + 4 * Pace.REFILL_MS + 500), "but not in every part");
        p.refused(t + 10_000);
        check(!p.ready(t + 10_500), "after \"too often\" it starts from nothing");
    }

    static Outbox.Item aged(int x, long noticedAt, boolean background) {
        Outbox.Item live = item("overworld", x, 0, null, null, 0);
        return new Outbox.Item("overworld", x, 0, live.column(), noticedAt, background);
    }

    static void limits() {
        System.out.println("limits");
        Outbox box = new Outbox();
        box.offer(background(1, 0));
        box.offer(item("overworld", 2, 0, null, null, 0));
        check(box.ready(1000, 100, false).size() == 1 && box.ready(1000, 100, true).size() == 2, "the background lane can be left out of a part");
        Outbox old = new Outbox();
        long now = 10_000_000;
        old.offer(aged(1, now - Backlog.MAX_AGE_MS - 1, false));
        old.offer(aged(2, now - Backlog.MAX_AGE_MS - 1, true));
        old.offer(aged(3, now, false));
        check(old.ready(now, 100).size() == 1 && old.size() == 1 && old.lost() == 2, "what was seen too long ago is given up, and counted");
        Outbox full = new Outbox();
        for (int i = 0; i < Outbox.LIMIT; i++) full.offer(background(i, 0));
        check(full.lost() == 0, "a full outbox has given up nothing yet");
        full.offer(background(-1, 0));
        check(full.lost() == 1, "a column that does not fit is counted");
        full.offer(item("overworld", -2, 0, null, null, 0));
        check(full.lost() == 2, "so is one that had to make room");

        Reconciler r = new Reconciler();
        long t = 100_000;
        StringBuilder wanted = new StringBuilder();
        for (int i = 0; i < 160; i++) r.seen(Reconciler.key(i, 0), "a".repeat(16), t);
        t += Reconciler.STABLE_MS;
        for (int round = 0; round < 2; round++) {
            String question = r.ask("overworld", t, 0, 0);
            JsonObject body = json(question).getAsJsonObject("pruefen");
            wanted.setLength(0);
            for (var row : body.getAsJsonArray("c")) wanted.append(wanted.isEmpty() ? "" : ",").append('[').append(row.getAsJsonArray().get(0).getAsInt()).append(",0]");
            r.answer(json("{\"fehlt\":[" + wanted + "],\"warte\":[]}"), t);
            t += Reconciler.ASK_EVERY_MS;
        }
        check(r.inFlight().size() == 160, "160 chunks on their way");
        r.seen(Reconciler.key(500, 0), "a".repeat(16), t);
        t += Reconciler.STABLE_MS;
        check(r.ask("overworld", t, 0, 0) != null, "and the next one is asked about all the same");
        r.answer(json("{\"fehlt\":[],\"warte\":[]}"), t);
        String told = r.finished(r.inFlight());
        check(json(told).getAsJsonObject("fertig").getAsJsonArray("c").size() == Reconciler.PER_MESSAGE && r.inFlight().size() == 160 - Reconciler.PER_MESSAGE,
                "one message never names more chunks than the server takes");
        check(json(r.finished(r.inFlight())).getAsJsonObject("fertig").getAsJsonArray("c").size() == 32 && !r.uploading(), "the rest follows");

        String memory = Worlds.memory("example.net", "63|-64|384|0,0");
        check("63|-64|384|0,0".equals(Worlds.remembered(memory, "example.net", 0, 0)), "joined in the Nether: the world you were in last");
        check(Worlds.remembered(memory, "other.net", 0, 0) == null && Worlds.remembered(memory, "example.net", 8, 8) == null
                && Worlds.remembered("", "example.net", 0, 0) == null && Worlds.remembered(memory, null, 0, 0) == null, "not on another server or with another spawn point");
    }
}
