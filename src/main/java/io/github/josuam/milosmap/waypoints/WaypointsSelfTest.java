package io.github.josuam.milosmap.waypoints;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.core.MemberList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Prüft ohne Spiel und ohne Xaero, was die Wegpunkte lesen, rechnen und in Xaero tun. Läuft mit {@code ./gradlew selfTest}. */
public final class WaypointsSelfTest {
    private WaypointsSelfTest() {}

    /** Eine nachgebildete Minimap: je Welt Sets mit Wegpunkten. */
    private static final class Fake implements Minimap {
        String world = "server\noverworld";
        final Map<String, Map<String, List<Mark>>> worlds = new HashMap<>();

        List<Mark> list(String world, String set) {
            return worlds.computeIfAbsent(world, w -> new HashMap<>()).computeIfAbsent(set, s -> new ArrayList<>());
        }

        @Override public String world() { return world; }
        @Override public List<String> sets() { return List.of("gui.xaero_default"); }
        @Override public boolean contains(String world, String set, Mark mark) { return list(world, set).contains(mark); }
        @Override public boolean add(String world, String set, Mark mark) { return list(world, set).add(mark); }
        @Override public boolean remove(String world, String set, Mark mark) { return list(world, set).remove(mark); }
        @Override public void save(String world) {}
    }

    private static JsonObject set(String id, String name, int world) {
        return JsonParser.parseString("{\"id\":\"" + id + "\",\"typ\":\"waypoint_set\",\"rev\":1,\"welt\":" + world
                + ",\"sichtbarkeit\":\"oeffentlich\",\"daten\":{\"name\":\"" + name + "\"}}").getAsJsonObject();
    }

    private static JsonObject point(String id, String set, String title, String positions) {
        return JsonParser.parseString("{\"id\":\"" + id + "\",\"typ\":\"waypoint\",\"rev\":1,\"welt\":1,\"daten\":{\"set\":\"" + set
                + "\",\"titel\":\"" + title + "\",\"positionen\":" + positions + ",\"kopplung\":\"gekoppelt\",\"farbe\":\"#ff5555\"}}").getAsJsonObject();
    }

    private static void check(boolean right, String what) {
        if (!right) throw new IllegalStateException("Waypoints: " + what);
    }

    /** Rechte, Aussehen, Striche und Mitgliederliste der Gebiete. */
    private static void areas() {
        check(AreaRules.group("flaeche", "") == AreaRules.Group.FREE && AreaRules.group("haus", "dorf") == AreaRules.Group.PLAN
                && AreaRules.group("haus", "") == AreaRules.Group.FREE && AreaRules.group("projekt", "") == AreaRules.Group.PROJECT, "area group");
        check(AreaRules.mayEdit(AreaRules.Group.FREE, false, true, true) && !AreaRules.mayEdit(AreaRules.Group.FREE, false, true, false)
                && AreaRules.mayEdit(AreaRules.Group.PLAN, false, true, false) && !AreaRules.mayEdit(AreaRules.Group.PLAN, false, false, true)
                && !AreaRules.mayEdit(AreaRules.Group.PROJECT, false, true, true) && !AreaRules.mayDelete(AreaRules.Group.PROJECT, true, true, true),
                "area rights");
        AreaRules.Look house = AreaRules.look("haus", "umbau", 0x123456, 0x654321, "", 0, false);
        check((house.fill() & 0xFFFFFF) == 0xFFD93D && house.width() == 2 && !house.hatched(), "status colour wins");
        AreaRules.Look area = AreaRules.look("flaeche", "", -1, 0x654321, "schraffiert", 9, false);
        check((area.fill() & 0xFFFFFF) == 0x654321 && area.hatched() && area.width() == AreaRules.THICKEST && area.line().equals("voll"),
                "set style");
        check((AreaRules.look("flaeche", "", 0x123456, 0x654321, "", 0, false).fill() & 0xFFFFFF) == 0x123456, "own colour over set");
        List<double[]> strokes = new ArrayList<>();
        AreaRules.dashes(0, 0, 20, 0, 6, 4, 0, 100, 100, (ax, ay, bx, by) -> strokes.add(new double[] {ax, bx}));
        check(strokes.size() == 2 && strokes.get(0)[1] == 6 && strokes.get(1)[0] == 10, "dashes");
        strokes.clear();
        AreaRules.dashes(-100000, 50, 100000, 50, 6, 4, 0, 100, 100, (ax, ay, bx, by) -> strokes.add(new double[] {ax, bx}));
        check(strokes.size() < 20, "dashes outside the screen are skipped");
        strokes.clear();
        List<List<double[]>> square = List.of(List.of(new double[] {0, 0}, new double[] {10, 0}, new double[] {10, 10}, new double[] {0, 10}));
        AreaRules.hatch(square, 5, 0, 100, 100, (ax, ay, bx, by) -> strokes.add(new double[] {ax, ay, bx, by}));
        check(!strokes.isEmpty() && strokes.stream().allMatch(l -> l[0] >= 0 && l[2] <= 10 && l[1] <= 10 && l[3] >= 0
                && Math.abs(l[0] + l[1] - l[2] - l[3]) < 1e-9), "hatching stays inside");
        List<MemberList.Member> old = MemberList.read(new JsonPrimitive("Alex, Bo; alex"));
        check(old.size() == 2 && old.get(0).id().isEmpty() && MemberList.json(old, true).isEmpty(), "old members");
        List<MemberList.Member> members = MemberList.read(JsonParser.parseString(
                "[{\"id\":\"069a79f4-44e9-4726-a5be-fca90e38aaf5\",\"name\":\"Alex\"}]"));
        check(members.size() == 1 && members.get(0).id().equals("069a79f444e94726a5befca90e38aaf5")
                && MemberList.add(members, new MemberList.Member("", "ALEX")).size() == 1, "members");
        List<MemberList.Member> roles = List.of(new MemberList.Member(members.getFirst().id(), "Alex", true),
                new MemberList.Member("0123456789abcdef0123456789abcdef", "Bo"));
        check(MemberList.read(MemberList.json(roles, true)).equals(roles), "Besitzer und Mitglieder bleiben erhalten");
    }

    public static void run() throws Exception {
        areas();
        List<JsonObject> groupObjects = List.of(set("s1", "Bahnhof von Vyt3xx", 1), set("s2", "Andere Welt", 2));
        List<JsonObject> pointObjects = new ArrayList<>(List.of(
                point("p1", "s1", "Tor", "{\"overworld\":{\"x\":-17,\"y\":70,\"z\":800}}"),
                point("p2", "s2", "Fremd", "{\"overworld\":{\"x\":0,\"z\":0}}")));
        List<Points.Group> groups = Points.groups(groupObjects, 1);
        List<Points.Point> points = Points.points(pointObjects, groups);
        check(groups.size() == 1 && points.size() == 1, "other worlds are not filtered out");
        JsonObject timed = set("t1", "Event", 1);
        timed.getAsJsonObject("daten").addProperty("bis", "2026-12-27T18:00:00.000Z");
        Points.Group brief = Points.groups(List.of(timed), 1).getFirst();
        long end = java.time.Instant.parse("2026-12-27T18:00:00Z").toEpochMilli();
        check(brief.until() == end && brief.expired(end) && !brief.expired(end - 1) && groups.getFirst().until() == 0, "lifetime of a shared set");
        check(Points.lifetime(brief, 0, end).toString().contains("\"daten\":{\"bis\":null}"), "permanent again sends null: " + Points.lifetime(brief, 0, end));
        check(Points.lifetime(brief, 1, end).getAsJsonObject("daten").get("bis").getAsString().equals("2026-12-27T19:00:00Z"), "one hour from now");
        Points.Point gate = points.getFirst();
        check(gate.at(Points.NETHER).equals(new Points.Pos(-3, 70, 100)), "Nether side wrong: " + gate.at(Points.NETHER));
        check(gate.at(Points.END) == null && gate.all().size() == 2, "a coupled point has two sides");
        check(Points.moved(gate, Points.NETHER, new Points.Pos(5, null, 6)).toString()
                .equals("{\"positionen\":{\"nether\":{\"x\":5,\"z\":6}},\"kopplung\":\"gekoppelt\"}"), "a coupled point keeps one side only");
        check(Points.decoupled(gate).getAsJsonObject("positionen").size() == 2, "decoupling stores both sides");
        check(Points.coupled(gate, Points.NETHER).getAsJsonObject("positionen").has("nether"), "coupling takes the side you stand on");
        JsonObject painted = set("c1", "Bunt", 1);
        painted.getAsJsonObject("daten").addProperty("farbe", "#55ff55");
        List<Points.Group> one = Points.groups(List.of(painted), 1);
        JsonObject plain = point("c2", "c1", "Grün", "{\"end\":{\"x\":1,\"z\":1}}");
        plain.getAsJsonObject("daten").remove("farbe");
        check(Points.points(List.of(plain), one).getFirst().tint().equals("#55ff55") && one.getFirst().color().equals("#55ff55"),
                "a point without its own colour takes the one of its set");
        check(Points.points(List.of(point("c3", "c1", "Rot", "{\"end\":{\"x\":1,\"z\":1}}")), one).getFirst().tint().equals("#ff5555"),
                "its own colour wins over the set");
        check(Colors.of("#ff5555") == 12 && Colors.of("") == 14 && Colors.of("red") == 14, "colours");

        Fake xaero = new Fake();
        XaeroState state = new XaeroState();
        XaeroSync sync = new XaeroSync(state, xaero);
        String over = "server\noverworld", nether = "server\nnether", name = XaeroSync.online(groups.getFirst().name());
        check(name.equals("[Online] Bahnhof von Vyt3xx"), "online sets are recognisable in Xaero");
        XaeroSync.Result result = sync.fetch("m", groups.getFirst(), points, Points.OVERWORLD, false);
        check(result.added() == 1 && xaero.list(over, name).size() == 1 && xaero.list(nether, name).isEmpty(), "first fetch");
        xaero.world = nether;
        sync.update("m", groups, points, Points.NETHER, true);
        check(xaero.list(nether, name).size() == 1 && xaero.list(nether, name).getFirst().x() == -3, "the Nether side comes in the Nether");
        xaero.world = over;
        check(sync.fetch("m", groups.getFirst(), points, Points.OVERWORLD, false).added() == 0, "a point is entered once only");

        // Own deletions stay, until the set is restored.
        xaero.list(over, name).clear();
        sync.update("m", groups, points, Points.OVERWORLD, true);
        sync.fetch("m", groups.getFirst(), points, Points.OVERWORLD, false);
        check(xaero.list(over, name).isEmpty(), "a deleted point came back");
        check(sync.fetch("m", groups.getFirst(), points, Points.OVERWORLD, true).added() == 1, "restoring the set");

        // Changes of the team reach the points that are still as entered, not the ones you changed yourself.
        Minimap.Mark own = new Minimap.Mark(1, 2, 3, "Meins", 0);
        xaero.list(over, name).add(own);
        pointObjects.set(0, point("p1", "s1", "Neues Tor", "{\"overworld\":{\"x\":40,\"y\":70,\"z\":800}}"));
        pointObjects.add(point("p3", "s1", "Zweites", "{\"overworld\":{\"x\":8,\"z\":8}}"));
        points = Points.points(pointObjects, groups);
        sync.update("m", groups, points, Points.OVERWORLD, true);
        check(xaero.list(over, name).size() == 3 && xaero.list(over, name).contains(own)
                && xaero.list(over, name).stream().anyMatch(m -> m.name().equals("Neues Tor") && m.x() == 40), "live update: " + xaero.list(over, name));
        check(xaero.list(nether, name).stream().anyMatch(m -> m.x() == 5 && m.name().equals("Neues Tor")), "live update of the other dimension");

        // Not live any more: nothing changes.
        sync.liveGroup("m", "s1", false);
        pointObjects.set(0, point("p1", "s1", "Drittes Tor", "{\"overworld\":{\"x\":40,\"y\":70,\"z\":800}}"));
        sync.update("m", groups, Points.points(pointObjects, groups), Points.OVERWORLD, true);
        check(xaero.list(over, name).stream().noneMatch(m -> m.name().equals("Drittes Tor")), "changed although not live");

        // A single point into a set of your choice is moved there, not doubled.
        sync.put("m", points.stream().filter(p -> p.id().equals("p1")).findFirst().orElseThrow(), "Eigenes", Points.OVERWORLD);
        check(xaero.list(over, "Eigenes").size() == 1 && xaero.list(over, name).size() == 2, "moving a single point");
        sync.fetch("m", groups.getFirst(), points, Points.OVERWORLD, false);
        check(xaero.list(over, "Eigenes").size() == 1 && xaero.list(over, name).size() == 2, "the set fetch doubled it");

        // Gone on the map server: removed once everything is loaded, never before.
        pointObjects.removeIf(o -> o.get("id").getAsString().equals("p3"));
        points = Points.points(pointObjects, groups);
        sync.update("m", groups, points, Points.OVERWORLD, false);
        check(xaero.list(over, name).size() == 2, "removed before everything was loaded");
        sync.update("m", groups, points, Points.OVERWORLD, true);
        check(xaero.list(over, name).equals(List.of(own)), "a deleted point stayed: " + xaero.list(over, name));

        Path file = Files.createTempFile("waypoints", ".json");
        state.lastSet = "Eigenes";
        state.save(file);
        XaeroState again = XaeroState.load(file);
        check("Eigenes".equals(again.lastSet) && again.scope("m").points.containsKey("p1") && !again.empty("m") && again.empty("x"), "state is not kept");
        Files.delete(file);
        own();
    }

    /** Private Sets, Laufzeit, Verlauf, ältere Dateien und die Farben der Kategorien. */
    private static void own() throws Exception {
        Path dir = Files.createTempDirectory("ownpoints"), file = dir.resolve(OwnPoints.FILE);
        Files.writeString(file, "{\"points\":[{\"name\":\"Alt\",\"dimension\":\"overworld\",\"x\":1,\"y\":2,\"z\":3,\"death\":false}]}");
        OwnPoints own = new OwnPoints(file);
        check(own.all().size() == 1 && own.all().getFirst().setId().equals(OwnPoints.PRIVATE), "an older file is not read");
        OwnPoints.LocalSet tour = own.addSet("Tour");
        own.add("Mine", "Punkt", "overworld", 4, 5, 6, tour.id(), "abbau", "");
        check(own.lifetime(tour.id(), 1, 1000) && own.expire(1000).isEmpty() && own.all().size() == 2, "expired too early");
        check(own.expire(1000 + 3_600_000).equals(List.of("Tour")) && own.all().size() == 1 && own.sets().isEmpty(), "a set does not expire");
        check(own.history().size() == 1 && own.history().getFirst().setName().equals("Tour"), "expired points are not in the history");
        OwnPoints.Own back = new OwnPoints(file).restore(new OwnPoints(file).history().getFirst());
        check(back != null && back.setId().equals(OwnPoints.PRIVATE) && back.category().equals("abbau"), "restore without the set: " + back);
        own = new OwnPoints(file);
        check(!own.addSet("Neu").id().equals(tour.id()) && !own.addSet("Neu").id().equals(own.sets().getFirst().id()), "a new set gets the id of a deleted one");
        check(own.remove(back) && new OwnPoints(file).history().getFirst().point().name().equals("Mine"), "deleted points are not kept");
        OwnPoints.LocalSet painted = own.addSet("Bunt");
        own.color(painted.id(), "#ffaa00");
        own.color(OwnPoints.PRIVATE, "#5555ff");
        own.lifetime(painted.id(), 1, 1000);
        OwnPoints again = new OwnPoints(file);
        check(again.color(painted.id()).equals("#ffaa00") && again.color(OwnPoints.PRIVATE).equals("#5555ff") && again.color("fehlt").isEmpty(),
                "set colours are not kept");
        again.color(painted.id(), "");
        check(new OwnPoints(file).color(painted.id()).isEmpty(), "a set colour cannot be removed");
        check(Marker.color("abbau", "#112233", "", 0) == Marker.categoryColor("abbau") && Marker.color(null, "#112233", "dorf", 0) == 0xFF112233
                && Marker.color(null, "", "dorf", 7) == Marker.categoryColor("dorf") && Marker.color(null, "", "", 7) == 7, "marker colours");
        check(Marker.categoryOf(Marker.hex(Marker.categoryColor("base"))).equals("base"), "category from the server colour");
        var list = java.net.URI.create("https://example.org/s/icons/symbole.json");
        var found = Symbols.parse("{\"symbole\":{\"dorf\":{\"bild\":\"v.png\"},\"Böse\":{\"bild\":\"x.png\"},\"a\":{\"bild\":\"ftp://x/a.png\"}}}", list);
        check(found.size() == 1 && found.get("dorf").toString().equals("https://example.org/s/icons/v.png"), "symbol list: " + found);
        check(Symbols.sourceOf("{\"ansehen\":{\"bloecke\":\"https://example.org/s/bloecke/bloecke.json\"}}").equals("https://example.org/s/icons/symbole.json")
                && Symbols.sourceOf("{}").isEmpty(), "symbol source");
        // Nur gerade nicht lesbar: nie darüber schreiben. (Windows kennt diese Sperre nicht, dort entfällt die Prüfung.)
        int before = new OwnPoints(file).all().size();
        if (file.toFile().setReadable(false) && !Files.isReadable(file)) {
            OwnPoints locked = new OwnPoints(file);
            boolean refused = false;
            try {
                locked.add("Zu früh", "Punkt", "overworld", 1, 1, 1);
            } catch (java.io.IOException expected) {
                refused = true;
            }
            check(refused && locked.all().isEmpty(), "an unreadable file is not overwritten");
            file.toFile().setReadable(true);
            locked.add("Danach", "Punkt", "overworld", 1, 1, 1);
            check(new OwnPoints(file).all().size() == before + 1, "nothing is lost once it can be read");
        }
        file.toFile().setReadable(true);
        Files.delete(file);
        Files.delete(dir);
    }
}
