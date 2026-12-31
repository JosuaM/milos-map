package io.github.josuam.milosmap.stats;

import java.util.List;

/** Prüft Zählen, Spielzeit-Lesen und Überholen ohne Minecraft (Teil von {@code ./gradlew selfTest}). */
public final class StatsSelfTest {
    private StatsSelfTest() {}

    public static void run() {
        long now = 1_000 * Counts.BUCKET_MS + 5;
        Counts counts = new Counts("lauf0001");
        counts.add(now, "gesetzt", "minecraft:wheat", 3);
        counts.add(now, "gesetzt", "minecraft:wheat", 2);
        counts.time(now, 1, true);
        counts.time(now, 1, false);
        List<Counts.Upload> first = counts.pending();
        require(first.size() == 1 && first.get(0).body().toString().equals(
                "{\"lauf\":\"lauf0001\",\"eimer\":[{\"t\":1000,\"gesetzt\":{\"minecraft:wheat\":5},\"zeit\":2,\"aktiv\":1}]}"), "bucket: " + first.get(0).body());
        // Was während des Sendens dazukommt, geht beim nächsten Mal noch einmal mit, als ganzer Stand.
        counts.add(now, "gesetzt", "minecraft:wheat", 1);
        counts.sent(first.get(0), now);
        require(counts.pending().get(0).body().toString().contains("\"minecraft:wheat\":6"), "changed while sending");
        counts.sent(counts.pending().get(0), now + Counts.BUCKET_MS);
        require(counts.pending().isEmpty() && counts.save(now + Counts.BUCKET_MS).size() == 0, "done buckets are forgotten");
        counts.add(now, "weg", "walk", 250);
        Counts again = new Counts("lauf0002");
        again.load(counts.save(now));
        require(again.pending().size() == 1 && again.pending().get(0).run().equals("lauf0001"), "survives a restart");

        AreaEvents areas = new AreaEvents();
        areas.take(com.google.gson.JsonParser.parseString("{\"events\":[{\"id\":\"abcdef12\",\"von\":0,\"bis\":100,\"gebiet\":{\"dimension\":\"overworld\",\"ringe\":[[[0,0],[10,0],[10,10],[0,10]]]}},{\"id\":\"ohne\"}]}").getAsJsonObject());
        require(areas.at(50, "overworld", 5, 5).equals(List.of("abcdef12")) && areas.at(50, "nether", 5, 5).isEmpty()
                && areas.at(100, "overworld", 5, 5).isEmpty() && areas.at(50, "overworld", 10, 5).isEmpty(), "area events");
        Counts inside = new Counts("lauf0003");
        inside.addIn(now, "abcdef12", "gesetzt", "minecraft:wheat");
        Counts reread = new Counts("lauf0004");
        reread.load(inside.save(now));
        require(reread.pending().get(0).body().toString().contains("\"ev\":{\"abcdef12\":{\"gesetzt\":{\"minecraft:wheat\":1}}}"), "area counts survive");

        // Zwischendurch gehen nur fertige Eimer raus.
        Counts half = new Counts("lauf0003");
        half.add(now, "gesetzt", "minecraft:wheat", 1);
        require(half.pending(now).isEmpty(), "the running bucket waits");
        half.add(now + Counts.BUCKET_MS, "gesetzt", "minecraft:wheat", 1);
        require(half.pending(now + Counts.BUCKET_MS).get(0).versions().keySet().equals(java.util.Set.of(1000L)), "only finished buckets");

        // Lange ohne Server: die Datei behält alles, nicht nur ein Paket voll (200 Eimer).
        Counts long0 = new Counts("lauf0004");
        for (int i = 0; i < 300; i++) long0.add(now + i * Counts.BUCKET_MS, "gesetzt", "minecraft:wheat", 1);
        require(long0.save(now + 300 * Counts.BUCKET_MS).getAsJsonArray("lauf0004").size() == 300, "nothing is lost in the file");
        require(long0.pending().get(0).versions().size() == 200, "one upload stays small");

        // Wortgleich die Antwort von CastCrafter (25.12.2026), als eine Meldung und zeilenweise.
        String answer = String.join("\n", "» | Your playtime", "» |", "» | Total: 2393h 41m 39s", "» | Login streak: 14 days (best: 19 days)", "» |",
                "» | — » | - survival: 2092h 10m 23s", "» | — » |     Survival Season 2026: 919h 23m 58s",
                "» | — » |     Survival Season 1.21 (Server 2): 1166h 10m 28s", "» |", "» | — » | - event: 250h 56m 49s",
                "» | — » |     XP Event: 100 Millionen XP: 31m 52s", "» | — » |     wj25: 58s", "» | — » | - lobby: 50h 34m 27s",
                "» | — » |     lobby03: 3h 30m 14s");
        for (List<String> messages : List.of(List.of(answer), List.of(answer.split("\n")))) {
            Playtime.Reading read = Playtime.read(messages);
            require(read.seconds() == 2393 * 3600 + 41 * 60 + 39, "total, not the sum of all lines");
            require(read.groups().size() == 3 && read.groups().get(0).name().equals("survival") && read.groups().get(0).entries().size() == 2, "groups");
            require(read.groups().get(1).entries().get(0).name().equals("XP Event: 100 Millionen XP"), "name with colon");
            require(read.groups().get(1).entries().get(1).seconds() == 58, "seconds only");
        }
        require(Playtime.read(List.of("Hallo")) == null, "nothing");
        require(Playtime.read(List.of("Ben: bin in 5 min da", "Spielzeit: 3h")) == null, "chat is not a play time");

        List<String> before = List.of("a", "me", "b"), after = List.of("a", "b", "me");
        require(Ranks.changes(before, after, List.of("A", "B", "Ich"), "me", false).equals(List.of(new Ranks.Change(true, "B", 3))), "overtaken");
        require(Ranks.changes(after, before, List.of("A", "Ich", "B"), "me", false).equals(List.of(new Ranks.Change(false, "B", 2))), "climbed");
        require(Ranks.changes(before, before, List.of("A", "Ich", "B"), "me", true).isEmpty(), "unchanged");
        require(Ranks.changes(List.of("me", "b"), before, List.of("A", "Ich", "B"), "me", false).isEmpty(), "a new member has not overtaken anyone");
        require(Ranks.changes(List.of("me", "b"), before, List.of("A", "Ich", "B"), "me", true).size() == 1, "in an event everyone starts at 0");
        require(Ranks.changes(List.of(), before, List.of("A", "Ich", "B"), "me", true).isEmpty(), "first look says nothing");
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError("Stats: " + what);
    }
}
