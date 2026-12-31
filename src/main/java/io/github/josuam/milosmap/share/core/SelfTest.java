package io.github.josuam.milosmap.share.core;

import static io.github.josuam.milosmap.share.core.QueueSelfTest.*;
import static io.github.josuam.milosmap.share.core.ConnectionSelfTest.*;
import static io.github.josuam.milosmap.share.core.FakeServer.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

/** Tests everything that does not need Minecraft: {@code ./gradlew selfTest}. */
public final class SelfTest {
    static int failures;

    public static void main(String[] args) throws Exception {
        PlayerHits hits = PlayerHits.parse("{\"treffer\":[{\"name\":\"Anna_1\",\"uuid\":null,\"clan\":{\"tag\":\"§cINSL\",\"farbe\":\"#55ff55\"},\"insel\":true,"
                + "\"gespielt\":null,\"link\":\"http://x.example\"},{\"name\":\"bad name\"}],\"quelle\":\"ok\"}");
        check(hits != null && hits.hits().size() == 1 && hits.sourceReached(), "the player search is read, odd names are left out");
        check(hits != null && hits.hits().get(0).tag().equals("cINSL") && hits.hits().get(0).color() == 0xFF55FF55
                && hits.hits().get(0).link().isEmpty() && hits.hits().get(0).uuid().isEmpty(), "tag, colour and only https links");
        check(PlayerHits.parse("<html>") == null, "an answer that is none");
        line();
        discovery();
        part();
        outbox();
        identity();
        pictures();
        release();
        swap();
        web();
        zonesStay();
        reconciler();
        flownPast();
        lanes();
        worlds();
        caves();
        maps();
        edition();
        pace();
        limits();
        members();
        connection();
        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("all good");
    }

    static void caves() {
        check(Caves.band(99) == 0 && Caves.band(59) == 1 && Caves.band(19) == 2 && Caves.band(-21) == 3, "a floor belongs to one band");
        check(Caves.band(100) == -1 && Caves.band(-70) == 3, "above the bands there is none, below them the lowest");
        check(Caves.around(1).equals(List.of(2)) && Caves.around(21).equals(List.of(2, 1)) && Caves.around(120).isEmpty(), "next to a border both bands are recorded");
        // Two bands: water (number 9, see-through) over ground 1 at height 30, ground 2 at 25; ground 3 at 10.
        char[][] ids = {{9, 1, 2}, {3, 0, 0}};
        short[][] heights = {{31, 30, 25}, {10, 0, 0}};
        int[][] colours = new int[2][3];
        char[] id = new char[3];
        short[] height = new short[3];
        int[] colour = new int[3];
        java.util.function.IntPredicate opaque = n -> n != 9;
        Caves.compose(ids, heights, colours, 1, 0, 40, opaque, id, height, colour);
        check(id[0] == 9 && id[2] == 1 && height[2] == 30, "from above the highest floor shows, with the water on it");
        Caves.compose(ids, heights, colours, 1, 0, 29, opaque, id, height, colour);
        check(id[0] == 0 && id[2] == 2 && height[2] == 25, "below it the next floor shows");
        Caves.compose(ids, heights, colours, 1, 0, 24, opaque, id, height, colour);
        check(id[2] == 3 && height[2] == 10, "a lower band follows");
        Caves.compose(ids, heights, colours, 1, 0, 5, opaque, id, height, colour);
        check(id[2] == 0, "below the deepest floor there is nothing");
        Worlds.Area area = new Worlds.Area("A", "overworld", 0, 0, 255, 255);
        Worlds.World world = new Worlds.World("T", "", List.of(), List.of(area), List.of(new Worlds.Area("Z", "overworld", 0, 0, 15, 15)));
        check(world.areaAt(Caves.dimension(2), 100, 100) == area && world.touchesChunk(Caves.dimension(2), 5, 5), "areas count below ground too");
        check(world.areaAt(Caves.dimension(2), 5, 5) == null && !world.touchesChunk(Caves.dimension(2), 0, 0), "lock zones count below ground too");
        Outbox outbox = new Outbox();
        outbox.offer(new Outbox.Item("overworld", 1, 1, Column.empty(), 1, true));
        outbox.offer(new Outbox.Item(Caves.dimension(3), 1, 1, Column.empty(), 1, true));
        check(outbox.size() == 1, "the old cave floors are not sent any more, pillars carry them");
        List<Outbox.Item> many = new java.util.ArrayList<>();
        for (String dimension : new String[] {"overworld", "nether", "end", Caves.dimension(0), Caves.dimension(1)}) many.add(new Outbox.Item(dimension, 1, 1, Column.empty(), 1));
        check(Part.fits(many, java.util.Map.of()) == 4, "a part carries at most four dimensions");
    }

    static void worlds() {
        System.out.println("worlds and areas");
        Worlds worlds = Worlds.parse("{\"welten\":[{\"name\":\"Island\",\"kennung\":\"63|-64|384|0,0\",\"adressen\":[\"example.net\"],\"gebiete\":["
                + "{\"name\":\"Ocean\",\"dim\":\"overworld\",\"x1\":1000,\"z1\":-2000,\"x2\":1999,\"z2\":-1001},"
                + "{\"name\":\"Nether\",\"dim\":\"nether\",\"x1\":100,\"z1\":-250,\"x2\":199,\"z2\":-126}]}]}");
        check(worlds != null && worlds.list().size() == 1, "the answer of the map server is read");
        if (worlds == null) return;
        Worlds.World island = worlds.find("example.net", "63|-64|384|0,0");
        check(island != null, "right server, right world");
        check(worlds.find("mc.example.net:25570", "63|-64|384|0,0") != null, "a subdomain and a port are the same server");
        check(worlds.find("otherexample.net", "63|-64|384|0,0") == null, "an address that only ends alike is another server");
        check(worlds.find("another.org", "63|-64|384|0,0") == null && !worlds.knowsAddress("another.org"), "another server");
        check(worlds.find("example.net", "63|-64|384|8,8") == null && worlds.knowsAddress("example.net"), "right server, another world (a lobby)");
        check(worlds.find("example.net", null) == null && worlds.find(null, "63|-64|384|0,0") == null, "nothing before the world is recognised");
        Worlds wide = Worlds.parse("{\"welten\":[{\"name\":\"Whole\",\"kennung\":\"\",\"adressen\":[\"event.example.org\"],\"gebiete\":[]},"
                + "{\"name\":\"Main\",\"kennung\":\"63|-64|384|0,0\",\"adressen\":[\"event.example.org\"],\"gebiete\":[]}]}");
        check(wide != null && wide.find("event.example.org", "1|2|3|4,5").name().equals("Whole") && wide.find("event.example.org", "63|-64|384|0,0").name().equals("Main"),
                "a world without fingerprint is every world of its server, one named outright goes first");
        check(wide != null && wide.find("other.example.org", "1|2|3|4,5") == null, "but only on its server");
        if (island == null) return;
        check(island.areaAt("overworld", 1000, -2000) != null && island.areaAt("overworld", 1999, -1001).name().equals("Ocean"), "the corners belong to the area");
        check(island.areaAt("overworld", 999, -1500) == null && island.areaAt("overworld", 1500, -1000) == null, "one block further does not");
        check(island.areaAt("nether", 1500, -1500) == null && island.areaAt("nether", 150, -200).name().equals("Nether"), "every dimension has its own areas");
        check(island.areaAt("end", 1500, -1500) == null, "a dimension without areas has none");
        check(island.touchesChunk("overworld", 62, -125) && !island.touchesChunk("overworld", 61, -125), "a chunk counts as soon as one column is inside");
        check(island.areaNames().equals("Ocean, Nether") && worlds.addresses().equals("example.net"), "names for the player");
        Worlds cave = Worlds.parse("{\"welten\":[{\"name\":\"Cave\",\"kennung\":\"\",\"adressen\":[\"example.net\"],\"gebiete\":["
                + "{\"name\":\"Base\",\"dim\":\"overworld\",\"x1\":0,\"z1\":0,\"x2\":99,\"z2\":99,\"hoehe\":{\"von\":62,\"bis\":176}},"
                + "{\"name\":\"Plain\",\"dim\":\"overworld\",\"x1\":200,\"z1\":0,\"x2\":299,\"z2\":99},"
                + "{\"name\":\"Broken\",\"dim\":\"overworld\",\"x1\":400,\"z1\":0,\"x2\":499,\"z2\":99,\"hoehe\":{\"von\":200,\"bis\":10}}]}]}");
        Worlds.World caves = cave == null ? null : cave.find("example.net", "x");
        check(caves != null && caves.areaAt("overworld", 50, 50).sliced() && caves.areaAt("overworld", 50, 50).yMin() == 62
                && caves.areaAt("overworld", 50, 50).yMax() == 176, "an area with a height range is a cross-section");
        check(caves != null && !caves.areaAt("overworld", 250, 50).sliced() && !caves.areaAt("overworld", 450, 50).sliced(),
                "no range (or a nonsensical one) means the surface");
        check(Worlds.parse("{\"welten\":null}") == null && Worlds.parse("nonsense") == null && Worlds.parse("") == null, "no worlds, no sharing");
        check(Line.parse("https://maps.example.org/s26/#k").worlds().toString().equals("https://maps.example.org/s26/welten"), "where the areas are asked for");
    }

    static void maps() {
        System.out.println("maps of the server");
        Maps maps = Maps.parse("{\"karten\":[{\"id\":\"s26\",\"name\":\"Survival\"},{\"id\":\"event\",\"name\":\"Event\"}]}");
        check(maps != null && maps.list().size() == 2 && maps.list().get(1).name().equals("Event"), "the list of maps is read");
        check(maps != null && maps.entry("s26").name().equals("Survival") && maps.entry("nope") == null, "a map by id");
        check(Maps.parse("{\"karten\":[]}") != null && Maps.parse("{\"karten\":\"x\"}") == null && Maps.parse("nonsense") == null && Maps.parse("") == null, "an empty list is an answer, nonsense is not");
        Line line = Line.parse("https://maps.example.org/s26/#k");
        check(line.maps().toString().equals("https://maps.example.org/karten"), "where the maps are asked for");
        check(line.action("fehlerbericht").toString().equals("https://maps.example.org/s26/fehlerbericht"), "Diagnoseadresse ohne Schlüssel");
        Line other = line.forMap("event");
        check(other.map().equals("event") && other.key().equals("k") && other.host().equals(line.host())
                && other.socket().toString().equals("wss://maps.example.org/event/senden")
                && other.worlds().toString().equals("https://maps.example.org/event/welten"), "the same line for another map");
        check(line.forMap("s26").equals(line) && line.forMap("Bad Id") == line && line.forMap(null) == line, "the own map, and nonsense, is the same line");

        // Which map a world belongs to: an exact fingerprint wins over "every world" of another map.
        Worlds main = Worlds.parse("{\"welten\":[{\"name\":\"Main\",\"kennung\":\"1|2|3|4|5,6\",\"adressen\":[\"example.net\"],\"gebiete\":[]},"
                + "{\"name\":\"Any\",\"kennung\":\"\",\"adressen\":[\"example.net\"],\"gebiete\":[]}]}");
        Worlds event = Worlds.parse("{\"welten\":[{\"name\":\"Event\",\"kennung\":\"7|8|9|10|11,12\",\"adressen\":[\"example.net\"],\"gebiete\":[]}]}");
        Map<String, Worlds> byId = Map.of("s26", main, "event", event);
        String lobby = "63|-64|384|111,315|surf:space_lobby";
        Worlds castCrafter = Worlds.parse("""
                {"welten":[{"name":"CastCrafter","kennung":"","adressen":["castcrafter.de"],"gebiete":[]}],
                 "lobbys":{"castcrafter.de":"63|-64|384|111,315|surf:space_lobby"}}""");
        Map<String, Worlds> castCrafterMaps = Map.of("s26", castCrafter);
        check(castCrafter.isLobby("play.castcrafter.de:25565", lobby), "Die Lobby gilt auf Unteradressen des Servers");
        check(!castCrafter.isLobby("fremdcastcrafter.de", lobby), "Eine fremde Adresse hat keine CastCrafter-Lobby");
        check(Maps.find(maps.list(), castCrafterMaps, "castcrafter.de", lobby) == null, "Die Lobby hat auch bei einer Server-Freigabe Vorrang");
        check(Maps.find(maps.list(), castCrafterMaps, "castcrafter.de", "63|-64|384|0,0") != null, "Die Spielwelt bleibt freigegeben");
        List<Maps.Entry> order = List.of(new Maps.Entry("s26", "Survival"), new Maps.Entry("event", "Event"));
        check(Maps.find(order, byId, "example.net", "7|8|9|10|11,12").map().equals("event"), "exact of the second map beats the wildcard of the first");
        check(Maps.find(order, byId, "example.net", "1|2|3|4|5,6").map().equals("s26"), "exact of the first map");
        check(Maps.find(order, byId, "example.net", "9|9|9|9|9,9").map().equals("s26"), "the wildcard when nothing is named");
        check(Maps.find(order, byId, "other.net", "7|8|9|10|11,12") == null, "another server belongs to no map");
        check(Maps.find(order, byId, "example.net", null) == null && Maps.find(order, Map.of(), "example.net", "1|2") == null, "nothing before the world is recognised");
    }

    /** Die CurseForge-Ausgabe erreicht nur die fest eingebauten Adressen; die von GitHub jede. */
    static void edition() throws Exception {
        java.net.URI foreign = java.net.URI.create("https://maps.example.org/s26/welten");
        check(Edition.allowed(foreign) != Edition.CURSEFORGE, "which addresses this edition reaches");
        check(Edition.allowed(java.net.URI.create("wss://api.cc-insel.de/s26/senden")), "the own map server is reached");
        check(Edition.allowed(java.net.URI.create("https://kacheln.cc-insel.de/hd/a.bin")), "the public tile store is reached");
        check("https://kacheln.cc-insel.de/hd/u/0_0.webp?v=ab".equals(String.valueOf(
                Web.store(java.net.URI.create("https://cc-insel.de/kacheln/hd/u/0_0.webp?v=ab")))), "a tile is asked for in the public store first");
        for (String other : new String[] {"https://cc-insel.de/kacheln/hd/live/0_0.bin", "https://cc-insel.de/kacheln/liste.json",
                "https://cc-insel.de/kacheln/a.js", "https://cc-insel.de/s26map/a.png", "https://api.cc-insel.de/kacheln/a.bin"})
            check(Web.store(java.net.URI.create(other)) == null, "only there: " + other);
        if (!Edition.CURSEFORGE) return;
        boolean refused = false;
        try (var http = Edition.client().build()) {
            http.send(java.net.http.HttpRequest.newBuilder(foreign).timeout(java.time.Duration.ofSeconds(5)).build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding());
        } catch (java.io.IOException e) {
            refused = e instanceof java.net.ConnectException;
            if (!refused) System.out.println("unexpected: " + e);
        }
        check(refused, "a foreign address is not contacted");
    }

    static void check(boolean good, String what) {
        System.out.println((good ? "  ok     " : "  FAILED ") + what);
        if (!good) failures++;
    }

    static void line() {
        System.out.println("connection line");
        Line line = Line.parse("  https://Maps.Example.org/s26/#secret-Key_1 ");
        check(line != null && line.socket().toString().equals("wss://maps.example.org/s26/senden"), "address of the socket");
        check(line != null && line.key().equals("secret-Key_1") && line.map().equals("s26") && line.host().equals("maps.example.org"), "key, map, host");
        check(line != null && !line.toString().contains("secret"), "the key is not part of what gets printed");
        check(line != null && !line.socket().toString().contains("secret"), "the key is not part of the URL");
        check(Line.parse("https://a.example:8443/probe#k").host().equals("a.example:8443"), "a port belongs to the host");
        check(Line.parse("https://a.example:443/probe#k").host().equals("a.example"), "the usual port does not");
        check(Line.parse("http://127.0.0.1:8787/s26/#k") != null, "a server on this computer may use http");
        for (String bad : new String[] {"http://maps.example.org/s26/#k", "https://maps.example.org/s26/", "https://maps.example.org/#k",
                "https://maps.example.org/s26/#", "maps.example.org/s26/#k", "https://user@maps.example.org/s26/#k", "https://maps.example.org/s26/?a=1#k", "hello", "", null}) {
            check(Line.parse(bad) == null, "refused: " + bad);
        }
    }

    static void discovery() {
        System.out.println("automatic connection discovery");
        check(DiscoveryCore.bare(" Play.CastCrafter.de.:25570 ").equals("play.castcrafter.de"), "server address without case, port and trailing dots");
        check(DiscoveryCore.local("localhost:8787") && DiscoveryCore.local("127.0.0.1"), "this computer may be asked without TLS");
        check(!DiscoveryCore.local("localhost.example.org") && !DiscoveryCore.local("127.0.0.1.example.org:80"), "a name that only begins alike is not this computer");
        check(DiscoveryCore.hostMatches("play.castcrafter.de", "castcrafter.de"), "a subdomain belongs to the public server address");
        check(!DiscoveryCore.hostMatches("fremdcastcrafter.de", "castcrafter.de"), "only real subdomains, not names that merely end alike");
        check(DiscoveryCore.hostMatches("example.net:25570", "example.net"), "a port does not hide the server");
        check(DiscoveryCore.hostMatches("85.155.227.68", "85.155.227.68"), "the really connected IP matches exactly");
        check(!DiscoveryCore.hostMatches("85.155.227.69", "85.155.227.68") && !DiscoveryCore.hostMatches("1.85.155.227.68", "85.155.227.68"), "another IP does not");
        String uuid = "00000000000000000000000000000001";
        check(DiscoveryCore.sha256(uuid).equals("e0cca2965509df678c8064f5e0b9076016fa752f88a6c749768db83479450cc5"), "the same member fingerprint as the map server");
        var members = JsonParser.parseString("[\"u:e0cca2965509df678c8064f5e0b9076016fa752f88a6c749768db83479450cc5\",\"n:ba9c736f19e7f60b7f6764adb0b7908c0a2b394e09b6c09863528c7f2bc86095\"]");
        check(DiscoveryCore.member(members, uuid, "AndererName"), "member by UUID");
        check(DiscoveryCore.member(members, "0123456789abcdef0123456789abcdef", "Probe"), "member by name, without case");
        check(!DiscoveryCore.member(members, "0123456789abcdef0123456789abcdef", "Fremder"), "no member, no offer");
        for (String both : new String[] {"{\"ab\":3,\"bis\":3}", "{\"ab\":3,\"bis\":4}", "{\"ab\":4,\"bis\":4}"}) {
            check(DiscoveryCore.protocol(JsonParser.parseString(both).getAsJsonObject(), Sender.OLDEST_PROTOCOL, Sender.PROTOCOL), "the directory speaks a protocol of this mod: " + both);
        }
        check(!DiscoveryCore.protocol(JsonParser.parseString("{\"ab\":5,\"bis\":6}").getAsJsonObject(), Sender.OLDEST_PROTOCOL, Sender.PROTOCOL)
                && !DiscoveryCore.protocol(JsonParser.parseString("{}").getAsJsonObject(), Sender.OLDEST_PROTOCOL, Sender.PROTOCOL), "another or missing protocol means no offer");
    }

    static String sentTex(List<Outbox.Item> items, Map<String, Integer> known) throws IOException {
        byte[] raw = new GZIPInputStream(new ByteArrayInputStream(Part.encode(items, known))).readAllBytes();
        int length = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).getInt(4);
        return JsonParser.parseString(new String(raw, 8, length, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("tex").toString();
    }

    static Outbox.Item item(String dimension, int x, int z, Tex top, Tex bottom, int height) {
        return new Outbox.Item(dimension, x, z, new Column(new Tex[] {top, null, bottom}, new short[] {(short) (height + 1), 0, (short) height}, new int[] {0x123456, 0, 0xABCDEF}), 0);
    }

    static void part() throws IOException {
        System.out.println("parts");
        Tex stone = new Tex("minecraft:stone", 1, 0x7D7D7D), water = new Tex("minecraft:water", 2, 0x3F76E4);
        List<Outbox.Item> items = List.of(item("overworld", -5, 7, water, stone, -12), item("overworld", 30000, -1, null, stone, 200), item("nether", 1, 2, null, stone, 127));
        byte[] raw = new GZIPInputStream(new ByteArrayInputStream(Part.encode(items, Map.of(stone.name(), 42)))).readAllBytes();
        ByteBuffer b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        check(new String(raw, 0, 4, StandardCharsets.US_ASCII).equals("S26L"), "magic");
        int length = b.getInt(4);
        JsonObject head = JsonParser.parseString(new String(raw, 8, length, StandardCharsets.UTF_8)).getAsJsonObject();
        check(head.getAsJsonObject("n").get("overworld").getAsInt() == 2 && head.getAsJsonObject("n").get("nether").getAsInt() == 1, "columns per dimension");
        check(head.getAsJsonArray("tex").toString().equals("[[40000,2,\"minecraft:water\"," + 0x3F76E4 + "]]"), "an unknown block travels by name and colour, never as a picture");

        String ripe = Tex.variant("minecraft:wheat", 0x0badf00d);
        check(ripe.equals("minecraft:wheat/v-0badf00d") && Tex.plain(ripe).equals("minecraft:wheat") && Tex.plain("minecraft:wheat").equals("minecraft:wheat")
                && Tex.plain("mod:wood/v-old_oak").equals("mod:wood/v-old_oak"), "the name of a look and back");
        List<Outbox.Item> field = List.of(item("overworld", 1, 1, new Tex(ripe, 0, 0x808000), stone, 64));
        check(sentTex(field, Map.of(stone.name(), 42, ripe, 43)).equals("[]"), "a look the map knows travels as its number");
        check(sentTex(field, Map.of(stone.name(), 42)).equals("[[40000,0,\"minecraft:wheat\"," + 0x808000 + "]]"), "a look the map does not know travels as the block");
        check(!head.toString().contains("iVBOR") && head.getAsJsonArray("tex").get(0).getAsJsonArray().size() == 4, "no picture in a part");
        check(raw.length == 8 + length + 32 * 3, "32 bytes per column");
        int o = 8 + length, k = 2;
        check(b.getInt(o) == -5 && b.getInt(o + 4) == 30000 && b.getInt(o + 4 * k) == 7 && b.getInt(o + 4 * k + 4) == -1, "x, then z");
        int n = o + 8 * k;
        check((b.getShort(n) & 0xFFFF) == 40000 && b.getShort(n + 2) == 0, "top layer");
        check(b.getShort(n + 2 * (2 * k)) == 42 && b.getShort(n + 2 * (2 * k + 1)) == 42, "bottom layer with the number of the map");
        int h = o + 14 * k;
        check(b.getShort(h) == -11 && b.getShort(h + 2 * (2 * k)) == -12 && b.getShort(h + 2 * (2 * k + 1)) == 200, "heights");
        int c = o + 20 * k;
        check(b.getInt(c) == 0x123456 && b.getInt(c + 4 * (2 * k)) == 0xABCDEF, "colours");
        int second = o + 32 * k;
        check(b.getInt(second) == 1 && b.getInt(second + 4) == 2 && b.getShort(second + 8 + 4) == 42, "second dimension follows");

        List<Outbox.Item> many = new ArrayList<>();
        for (int i = 0; i < 300; i++) many.add(item("overworld", i, 0, null, new Tex("t" + i, 1, 0), 0));
        check(Part.fits(many, Map.of()) == Part.MAX_TEXTURES, "a part ends before it needs more new blocks than the server takes");
        List<Outbox.Item> same = new ArrayList<>();
        for (int i = 0; i < 6000; i++) same.add(item("overworld", i, 0, null, stone, 0));
        check(Part.fits(same, Map.of()) == Part.MAX_COLUMNS, "a part has a largest size");

        Rhythm rhythm = new Rhythm();
        check(!rhythm.held(1000, 0) && rhythm.most() == Part.MAX_COLUMNS, "without braking nothing waits");
        check(rhythm.place(1000, false), "a position with nothing to ride on goes right away");
        check(!rhythm.place(1000, true) && !rhythm.waitedEnough(1500) && rhythm.waitedEnough(1000 + Rhythm.RIDE_MS), "it waits a moment for a part");
        rhythm.sent(1800);
        check(!rhythm.waitedEnough(5000), "and is gone with it");
        rhythm.every(30_000);
        rhythm.sent(2000);
        check(rhythm.held(3000, 100) && rhythm.most() == Rhythm.BIG_PART, "braked, changes are collected");
        check(!rhythm.held(3000, Rhythm.BIG_PART), "a full big part goes all the same");
        check(!rhythm.place(3000, false), "braked, a position waits for the next message");
        rhythm.hurried();
        check(!rhythm.held(32_000, 1), "after the pause it goes, however much hurried by in between");
        check(Part.fits(same, Map.of(), Rhythm.BIG_PART) == same.size(), "a big part takes more");
        rhythm.every(0);
        check(!rhythm.held(3000, 0), "letting go lifts the brake");
    }

    static void outbox() {
        System.out.println("outbox");
        Outbox box = new Outbox();
        box.offer(item("overworld", 1, 1, null, null, 5));
        box.offer(item("overworld", 1, 1, null, null, 6));
        check(box.size() == 1 && box.ready(1000, 10).get(0).column().heights()[2] == 6, "per column only the newest state waits");
        List<Outbox.Item> flying = box.ready(1000, 10);
        box.take(flying, 1000);
        check(box.size() == 0, "taken");
        box.offer(item("overworld", 1, 1, null, null, 7));
        check(box.ready(1500, 10).isEmpty(), "the same column waits a moment before it goes again");
        check(box.ready(1000 + Outbox.COLUMN_PAUSE_MS, 10).size() == 1, "and goes then");
        box.putBack(flying);
        check(box.size() == 1 && box.ready(9000, 10).get(0).column().heights()[2] == 7, "a failed send does not replace a newer state");
        box.clear();
        box.putBack(flying);
        check(box.size() == 1, "a failed send comes back");
        box.clear();
        for (int i = 0; i < Outbox.LIMIT + 100; i++) box.offer(item("overworld", i, 0, null, null, 0));
        check(box.size() == Outbox.LIMIT, "the outbox has a limit");
    }

    static void identity() throws Exception {
        System.out.println("certificate answer");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        UUID uuid = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
        Instant expires = Instant.ofEpochMilli(1_900_000_000_123L);
        Line line = Line.parse("https://maps.example.org/s26/#k");
        String random = "ab".repeat(32);
        Identity who = new Identity(uuid, "Steve", new Identity.Certificate(pair.getPrivate(), pair.getPublic(), expires, new byte[] {9, 9}));
        JsonObject answer = JsonParser.parseString(who.answer(line, random)).getAsJsonObject();
        check(answer.get("uuid").getAsString().equals("0123456789abcdef0123456789abcdef"), "uuid without dashes");
        check(answer.get("ablauf").getAsLong() == 1_900_000_000_123L, "expiry in milliseconds");
        check(Base64.getDecoder().decode(answer.get("mojang").getAsString()).length == 2, "Mojang's signature is passed on");
        Signature verify = Signature.getInstance("SHA256withRSA");
        verify.initVerify(pair.getPublic());
        verify.update(("gemeinschaftskarte:v1:maps.example.org:s26:" + random + ":Steve").getBytes(StandardCharsets.UTF_8));
        check(verify.verify(Base64.getDecoder().decode(answer.get("unterschrift").getAsString())), "the signature covers address, map, random value and name");
        check(!who.answer(line, random).contains(Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded())), "the private key is not in the answer");
        check(new Identity(uuid, "Steve", null).answer(line, random).equals("{\"uuid\":\"0123456789abcdef0123456789abcdef\",\"name\":\"Steve\"}"), "without a certificate only uuid and name");
        check(CloseReasons.refusal("Ausweis ungueltig: mojang") == Sender.State.CERTIFICATE_NOT_MOJANG
                && CloseReasons.refusal("Ausweis ungueltig: abgelaufen") == Sender.State.CERTIFICATE_EXPIRED
                && CloseReasons.refusal("Ausweis ungueltig: unterschrift") == Sender.State.CERTIFICATE_SIGNATURE
                && CloseReasons.refusal("Ausweis ungueltig: gesperrt") == Sender.State.BANNED
                && CloseReasons.refusal("Ausweis ungueltig: kein Mitglied") == Sender.State.NOT_MEMBER
                && CloseReasons.refusal("Ausweis ungueltig") == Sender.State.CERTIFICATE_REFUSED, "the server's reasons are told apart");
    }

    /** Die JAR der Mod wird ausgetauscht: nie zwei Fassungen im Ordner, und bei Fehlern bleibt die alte. */
    static void swap() throws Exception {
        System.out.println("exchanging the jar of the mod");
        java.nio.file.Path mods = java.nio.file.Files.createTempDirectory("milosmap-swap");
        java.nio.file.Path old = mods.resolve("map-1.0.jar"), download = mods.resolve(".milosmap-update.tmp"), next = mods.resolve("map-1.1.jar");
        java.nio.file.Files.writeString(old, "old");
        java.nio.file.Files.writeString(download, "new");
        String sum = io.github.josuam.milosmap.update.Swap.sha256(download);
        check(!io.github.josuam.milosmap.update.Swap.replace(old, download, next, "0".repeat(64), 1), "a wrong checksum is refused");
        check(java.nio.file.Files.exists(old) && !java.nio.file.Files.exists(next) && !java.nio.file.Files.exists(download), "the old jar stays");
        java.nio.file.Files.writeString(download, "new");
        java.nio.file.Files.writeString(next, "someone else");
        check(!io.github.josuam.milosmap.update.Swap.replace(old, download, next, sum, 1), "a file in the way");
        check(java.nio.file.Files.readString(old).equals("old") && !java.nio.file.Files.exists(download), "the old jar comes back");
        java.nio.file.Files.delete(next);
        java.nio.file.Files.writeString(download, "new");
        check(io.github.josuam.milosmap.update.Swap.replace(old, download, next, sum, 1), "exchanged");
        try (var files = java.nio.file.Files.list(mods)) {
            check(files.map(f -> f.getFileName().toString()).toList().equals(java.util.List.of("map-1.1.jar")), "only the new jar is left");
        }
        java.nio.file.Files.writeString(download, "new");
        check(io.github.josuam.milosmap.update.Swap.replace(next, download, next, sum, 1), "exchanged under the same name");
        check(java.nio.file.Files.readString(next).equals("new"), "same name, new content");
        java.nio.file.Files.writeString(old, "old");
        java.nio.file.Files.writeString(mods.resolve("map-1.0.jar.old"), "left over");
        java.nio.file.Files.writeString(download, "new");
        check(io.github.josuam.milosmap.update.Swap.replace(old, download, next, sum, 1), "the new one was already put there by hand");
        try (var files = java.nio.file.Files.list(mods)) {
            check(files.map(f -> f.getFileName().toString()).toList().equals(java.util.List.of("map-1.1.jar")), "still only one jar, nothing left over");
        }
        java.nio.file.Files.delete(next);
        java.nio.file.Files.delete(mods);
    }

    /** A line that stops in the middle of an answer must not hold anyone up for ever. */
    static void web() throws Exception {
        System.out.println("files from the web");
        try (var server = new java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress()); var http = java.net.http.HttpClient.newHttpClient()) {
            Thread.ofPlatform().daemon().start(() -> {
                List<java.net.Socket> open = new ArrayList<>();
                try {
                    while (true) {
                        var socket = server.accept();
                        open.add(socket);
                        byte[] asked = new byte[4096];
                        String path = new String(asked, 0, Math.max(0, socket.getInputStream().read(asked)));
                        String body = path.startsWith("GET /stall") ? "12" : "1234567890";
                        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\n" + body).getBytes());
                        socket.getOutputStream().flush();
                    }
                } catch (java.io.IOException e) {
                    // the test is over
                }
            });
            var at = java.net.URI.create("http://127.0.0.1:" + server.getLocalPort() + "/");
            check(Web.get(http, java.net.http.HttpRequest.newBuilder(at).build(), 10, 5).body().length == 10, "a whole answer");
            boolean large = false, slow = false;
            try {
                Web.get(http, java.net.http.HttpRequest.newBuilder(at).build(), 9, 5);
            } catch (java.io.IOException e) {
                large = true;
            }
            long before = System.nanoTime();
            try {
                Web.get(http, java.net.http.HttpRequest.newBuilder(at.resolve("stall")).build(), 100, 1);
            } catch (java.io.IOException e) {
                slow = System.nanoTime() - before < 4_000_000_000L;
            }
            check(large, "too large is refused");
            check(slow, "a stalled answer ends after its time");
            http.shutdownNow();
        }
    }

    /** While the objects are loaded anew, page by page, the lock zones still count. */
    static void zonesStay() {
        System.out.println("lock zones while loading anew");
        MapObjects objects = new MapObjects();
        objects.zones(json("{\"z\":[{\"id\":\"a\",\"typ\":\"zone\",\"dimension\":\"overworld\",\"daten\":{\"aktiv\":true,\"x1\":0,\"z1\":0,\"x2\":9,\"z2\":9}}]}").getAsJsonArray("z"));
        objects.event(json("{\"objektId\":\"b\",\"objekt\":{\"id\":\"b\",\"typ\":\"death\"}}"));
        objects.page(json("{\"ok\":true,\"neuLaden\":true,\"objekte\":[],\"weiter\":5}"), true);
        check(objects.locked(null).size() == 1 && objects.of("death").isEmpty() && !objects.complete(), "the zone stays, the rest is loaded anew");
    }

    static void release() {
        System.out.println("newer versions of the mod");
        Release r = Release.parse("{\"version\":\"0.10.0\",\"link\":\"https://example.org/mod\"}");
        check(r != null && r.link() != null && r.link().toString().equals("https://example.org/mod"), "version and link");
        check(r.newerThan("0.2.0") && r.newerThan("0.9.9+mc26.3"), "newer, also than the build for another Minecraft");
        check(!r.newerThan("0.10.0") && !r.newerThan("0.10.0+mc26.3") && !r.newerThan("1.0") && !r.newerThan("dev"), "not newer");
        check(Release.parse("{\"version\":\"0.3.0\"}").link() == null, "the link is optional");
        for (String link : new String[] {"http://example.org/mod", "file:///C:/x.jar", "javascript:alert(1)", "https://user@example.org/", "not a link"}) {
            check(Release.parse("{\"version\":\"0.3.0\",\"link\":\"" + link + "\"}").link() == null, "no link from: " + link);
        }
        for (String bad : new String[] {"", "[]", "{}", "{\"version\":\"\u00a7cClick here\"}", "<html>"}) check(Release.parse(bad) == null, "no announcement: " + bad);
    }

    static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    static Outbox.Item background(int x, int z) {
        Outbox.Item live = item("overworld", x, z, null, null, 0);
        return new Outbox.Item(live.dimension(), x, z, live.column(), 0, true);
    }

}
