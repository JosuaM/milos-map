package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.SelfTest.*;
import static io.github.josuam.milosmap.core.StoreSelfTest.*;
import static io.github.josuam.milosmap.core.LightSelfTest.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

/** Selbsttest für Umzug, Räume, Bewegung, Änderungsprotokoll, Randmarken und Verbinden beim Start. */
final class BasicSelfTest {
    private BasicSelfTest() {}

    /** Umzug vom alten Namen: nichts überschreiben, nichts verlieren, Tasten behalten. */
    static void migration(java.nio.file.Path folder) throws Exception {
        var game = folder.resolve("profiles/a");
        var config = game.resolve("config");
        java.nio.file.Files.createDirectories(game.resolve("high-resolution-map-picture/server_x"));
        java.nio.file.Files.createDirectories(config);
        java.nio.file.Files.writeString(config.resolve("high-resolution-map-picture-share.properties"), "line=1");
        java.nio.file.Files.writeString(config.resolve("hrmp-stats.json"), "{}");
        java.nio.file.Files.writeString(folder.resolve("profiles/high-resolution-map-picture-key.txt"), "key.keyboard.m");
        java.nio.file.Files.writeString(game.resolve("options.txt"), "key_key.high_resolution_map_picture.open:key.keyboard.m\nkey_key.hrmp_minimap.zoom:key.keyboard.n\n");
        require(Migration.run(game, config).isEmpty(), "migration without problems");
        require(java.nio.file.Files.isDirectory(game.resolve("milos-map/server_x")), "map folder moved");
        require(java.nio.file.Files.isRegularFile(config.resolve("milos-map-share.properties")), "share line moved");
        require(java.nio.file.Files.isRegularFile(config.resolve("milosmap-stats.json")), "stats moved");
        require(java.nio.file.Files.isRegularFile(folder.resolve("profiles/milos-map-key.txt")), "key memory moved");
        require(java.nio.file.Files.readString(game.resolve("options.txt")).equals("key_key.milos_map.open:key.keyboard.m\nkey_key.milosmap_minimap.zoom:key.keyboard.n\n"), "keys renamed");
        java.nio.file.Files.writeString(config.resolve("high-resolution-map-picture-share.properties"), "line=old");
        Migration.run(game, config);
        require(java.nio.file.Files.readString(config.resolve("milos-map-share.properties")).equals("line=1"), "never overwrites");
    }

    /** Nur zum Zeichnen gelesene Kacheln werden nach einer Weile freigegeben und unverändert wieder gelesen. */
    static void idleTiles(java.nio.file.Path folder) throws java.io.IOException {
        Region written = new Region(1, -2);
        written.set(5, new short[] {0, 0, 7}, new short[] {0, 0, 64}, new int[] {0, 0, 0x123456});
        written.write(folder.resolve("minecraft_overworld").resolve("r.1.-2.hrm"));
        MapStore store = new MapStore(folder, 4);
        Region first = store.viewRegion("minecraft_overworld", 1, -2);
        require(first != null && first.paletteId[2][5] == 7 && first.height[2][5] == 64 && first.tint[2][5] == 0x123456, "saved and read back");
        store.forgetIdle();
        require(store.viewRegion("minecraft_overworld", 1, -2) == first, "just looked at: kept");
        store.forgetIdle(System.currentTimeMillis() + 1);
        Region again = store.viewRegion("minecraft_overworld", 1, -2);
        require(again != first && again.paletteId[2][5] == 7, "idle: freed and read again");
    }

    static void freshStart() throws java.io.IOException {
        java.nio.file.Path game = java.nio.file.Files.createTempDirectory("milosmap-fresh"), config = game.resolve("config");
        java.nio.file.Files.createDirectories(game.resolve("milos-map"));
        java.nio.file.Files.createDirectories(config);
        java.nio.file.Files.writeString(game.resolve("milos-map").resolve("a"), "1");
        java.nio.file.Files.writeString(config.resolve("milos-map.properties"), "x=1");
        java.nio.file.Files.writeString(config.resolve("other.json"), "{}");
        require(FreshStart.run(game, config) == null, "nothing happens without asking");
        FreshStart.ask(config);
        java.nio.file.Path aside = FreshStart.run(game, config);
        require(aside != null && !java.nio.file.Files.exists(game.resolve("milos-map")) && !java.nio.file.Files.exists(config.resolve("milos-map.properties")), "the mod starts empty");
        require(java.nio.file.Files.exists(aside.resolve("milos-map").resolve("a")) && java.nio.file.Files.exists(aside.resolve("config").resolve("milos-map.properties")), "nothing is deleted");
        require(java.nio.file.Files.exists(config.resolve("other.json")) && FreshStart.run(game, config) == null, "other mods stay, and it happens once");
    }

    static void linkTrouble() {
        LinkTrouble watch = new LinkTrouble();
        require(watch.look(true, 1000) == LinkTrouble.Say.NOTHING && watch.look(true, 30_000) == LinkTrouble.Say.NOTHING, "not at once");
        require(watch.look(true, 62_000) == LinkTrouble.Say.TROUBLE && watch.look(true, 90_000) == LinkTrouble.Say.NOTHING, "once");
        require(watch.look(false, 100_000) == LinkTrouble.Say.NOTHING && watch.look(false, 111_000) == LinkTrouble.Say.BACK, "and once when it works again");
        require(watch.look(true, 120_000) == LinkTrouble.Say.NOTHING && watch.look(true, 200_000) == LinkTrouble.Say.NOTHING, "not again soon");
    }

    static void rooms() {
        // Ein Zimmer 7×7 innen, Boden 64, Decke 69, mit offener Tür ins Freie.
        Room.Walls house = (x, y, z) -> y <= 63 || x >= -1 && x <= 7 && z >= -1 && z <= 7
                && (y == 69 || y < 69 && (x == -1 || x == 7 || z == -1 || z == 7) && !(x == 3 && z == 7 && y < 66));
        if (!Integer.valueOf(68).equals(Room.cut(house, 2, 64, 2))) throw new IllegalStateException("The room is cut below its ceiling");
        if (Room.cut(house, 20, 64, 20) != null) throw new IllegalStateException("No room under the open sky");
        // Halle (x 0..5, Decke 70), daneben eine 2 hohe Nische (x 6..9, Decke 66) und ein 1 hoher Kriechgang (x 10..16, Decke 65).
        Room.Walls mixed = (x, y, z) -> y <= 63 || z < 0 || z > 4 || x < 0 || x > 16 || y >= (x <= 5 ? 70 : x <= 9 ? 66 : 65);
        Room.Found found = Room.find(mixed, 2, 64, 2, false);
        require(found != null && found.at(2, 2, 0) == 69, "the hall is cut below its own ceiling");
        require(found.at(7, 2, 0) == 65 && found.at(12, 2, 0) == 64, "lower parts are cut below their lower ceilings, not at the hall's");
        require(found.at(2, -1, 0) == 69 && found.at(7, 5, 0) == 65, "walls are cut like the room next to them");
        require(found.at(30, 30, 7) == 7, "outside the room the usual height holds");
        // Im 1 hohen Gang selbst: geschnitten auf Fußhöhe, die Decke bleibt weg.
        Room.Found crawl = Room.find(mixed, 13, 64, 2, false);
        require(crawl != null && crawl.at(13, 2, 0) == 64 && crawl.at(2, 2, 0) == 69, "a passage one block high is a room too");
        // Stufen: Der Boden steigt um einen Block, die Decke mit.
        Room.Walls stairs = (x, y, z) -> z < 0 || z > 2 || x < 0 || x > 11 || y <= (x <= 5 ? 63 : 64) || y >= (x <= 5 ? 67 : 69);
        Room.Found up = Room.find(stairs, 2, 64, 1, false);
        require(up != null && up.at(2, 1, 0) == 66 && up.at(9, 1, 0) == 68, "the room goes on over a step");
        // Große Höhle ohne Himmel und ohne erreichbare Decke.
        Room.Walls cavern = (x, y, z) -> y <= 63 || Math.abs(x) > 8 || Math.abs(z) > 8;
        require(Room.find(cavern, 0, 64, 0, false) == null && Room.find(cavern, 0, 64, 0, true) != null, "a cavern without a near ceiling counts in the dark");
        // Höhle, deren Boden alle 2 Blöcke um einen steigt: Ohne Himmel wird sie auch 8 Stufen höher noch gezeigt.
        Room.Walls slope = (x, y, z) -> z < 0 || z > 2 || x < 0 || x > 16 || y <= 63 + x / 2 || y >= 68 + x / 2;
        Room.Found high = Room.find(slope, 0, 64, 1, true), low = Room.find(slope, 0, 64, 1, false);
        require(high != null && high.at(16, 1, 0) >= 72, "a cave is shown up and down its slopes");
        require(low != null && low.at(16, 1, -1) == -1, "with daylight the room ends after two steps");
        // Am Fenster und unter einem Loch in der Decke bleibt die Karte drinnen, erst draußen nach einer Weile nicht mehr.
        RoomHold hold = new RoomHold();
        if (!Integer.valueOf(68).equals(hold.look(68, false, 64, 3, 1000)) || !Integer.valueOf(68).equals(hold.look(null, false, 64, 3, 1500))
                || !Integer.valueOf(68).equals(hold.look(null, true, 64, 3, 9000)) || hold.look(null, false, 64, 3, 9100) == null
                || hold.look(null, false, 64, 3, 10700) != null) throw new IllegalStateException("The minimap flickers in rooms");
    }

    /** Spielerköpfe gleiten ruhig zwischen den Meldungen, ziehen nach Stillstand kurz nach und springen bei großen Sprüngen. */
    static void movement() {
        Tracks tracks = new Tracks();
        for (int i = 0; i <= 3; i++) tracks.heard("a", "overworld", 10 * i, 0, 2000L * i);
        if (Math.abs(tracks.at("a", 2000 + 3000).x() - 15) > 0.01) throw new IllegalStateException("No calm movement: " + tracks.at("a", 5000).x());
        if (tracks.at("a", 100_000).x() != 30) throw new IllegalStateException("Does not stop at the last place");
        tracks.heard("a", "overworld", 30, 0, 9000); // unverändert: zählt nicht
        tracks.heard("a", "overworld", 40, 0, 60_000); // nach langem Stillstand
        if (tracks.at("a", 59_000).x() != 30) throw new IllegalStateException("Glides slowly after standing still");
        if (tracks.at("a", 62_000).x() != 40) throw new IllegalStateException("Does not catch up within one step");
        tracks.heard("a", "overworld", 500, 0, 61_000);
        if (tracks.at("a", 61_100).x() != 500) throw new IllegalStateException("A jump is not set directly");
        tracks.heard("a", "the_nether", 501, 0, 62_000);
        if (tracks.at("a", 62_100).x() != 501) throw new IllegalStateException("A dimension change is not set directly");
        tracks.keep(java.util.Set.of());
        if (tracks.at("a", 62_000) != null) throw new IllegalStateException("A player who left stays");
    }

    /** {@code /map changelog} zeigt die neueste Fassung mit neuen Funktionen; reine Fehlerbehebungen nicht. */
    static void changelog() throws java.io.IOException {
        Changelog.Entry entry = Changelog.latestMajor("# Änderungen\n\n## 3\n**Fehlerbehebung**\n\n- c\n\n## 2\n**Großes Update**\n\n- b lang\n  umbrochen\n- b2\n\n### Ausführlich\n\nLanger Text.\n\n- nur Web\n\n## 1\n**Großes Update**\n- a\n");
        if (entry == null || !entry.version().equals("2") || !entry.lines().equals(java.util.List.of("b lang umbrochen", "b2"))) {
            throw new IllegalStateException("Changelog read wrong: " + entry);
        }
        if (Changelog.latestMajor("## 3\n**Fehlerbehebung**\n- c\n") != null) throw new IllegalStateException("A bugfix counts as major");
        Path real = Path.of("CHANGELOG.md");
        if (Files.exists(real) && Changelog.latestMajor(Files.readString(real)) == null) throw new IllegalStateException("The real changelog has no major entry");
    }

    /** Marken am Kartenrand verdecken sich nie, wo auch immer die Spieler stehen. */
    static void edgeMarks() {
        // Zwei mit einem Punkt Abstand gehören zusammen, auch wo ein festes Raster seine Grenze hätte.
        var near = EdgeMarks.group(java.util.List.of(new double[] {100, 85.9}, new double[] {100, 86.1}), p -> p[0], p -> p[1], 38);
        expect("groups " + near.size(), "groups 1");
        Random random = new Random(3);
        java.util.List<double[]> many = new java.util.ArrayList<>();
        for (int i = 0; i < 200; i++) many.add(new double[] {random.nextInt(2) * 370 + 28, 48 + random.nextDouble() * 150});
        var groups = EdgeMarks.group(many, p -> p[0], p -> p[1], 38);
        int members = 0;
        for (var group : groups) {
            members += group.size();
            for (var other : groups) {
                double[] a = group.get(0), b = other.get(0);
                if (group != other && Math.abs(a[0] - b[0]) < 38 && Math.abs(a[1] - b[1]) < 38) throw new IllegalStateException("Two edge markers overlap");
            }
        }
        expect("players " + members, "players 200");
        // Seitenfeld auf schmalem Schirm: die freie Fläche endet links der Mitte. Nordost zeigt trotzdem Nordost.
        double[] at = EdgeMarks.place(1100, 20, 213, 120, 28, 183, 48, 206);
        if (at == null || at[0] != 183 || at[1] >= 127) throw new IllegalStateException("Marker to the north east: " + Arrays.toString(at));
        at = EdgeMarks.place(1100, 120, 213, 120, 28, 399, 48, 206);
        expect(Math.round(at[0]) + " " + Math.round(at[1]), "399 120");
    }

    /** „Beim Start verbinden“: genau einmal, und nie nachdem schon eine Welt, ein Versuch oder eine Trennung da war. */
    static void autoJoin() {
        AutoJoinRule rule = new AutoJoinRule();
        if (rule.due(AutoJoinRule.Seen.OTHER) || rule.due(AutoJoinRule.Seen.OTHER)) throw new IllegalStateException("Joined while the game loads");
        if (!rule.due(AutoJoinRule.Seen.TITLE)) throw new IllegalStateException("Not joined on the first title screen");
        if (rule.due(AutoJoinRule.Seen.TITLE) || rule.due(AutoJoinRule.Seen.GAME) || rule.due(AutoJoinRule.Seen.TITLE)) throw new IllegalStateException("Joined twice");
        rule = new AutoJoinRule();
        if (rule.due(AutoJoinRule.Seen.GAME) || rule.due(AutoJoinRule.Seen.TITLE)) throw new IllegalStateException("Joined after a game or a kick");
        System.out.println("  ok     join at start: once, never after a game or a disconnect");
    }
}
