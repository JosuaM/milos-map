package io.github.josuam.milosmap.search;

import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.finder.FinderFeature;
import io.github.josuam.milosmap.mapscreen.BiomeLayer;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.people.People;
import io.github.josuam.milosmap.people.Person;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.Points;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Die Suche unten links auf der Karte (und ohne Karte im {@link SearchScreen}): Spieler, Orte, Wegpunkte und Biome. Ein Klick
 * auf einen Spieler führt zu ihm (sonst zu seiner Base) und öffnet oben links seine {@link MemberCard}; das „n“ rechts führt
 * zu NameMC.
 */
public final class MapSearch {
    /** Das Eingabefeld (schmal, damit die Karte frei bleibt), sein Kasten und die breitere Trefferliste. */
    // Links neben dem Feld steht der Knopf des Item-Finders (6 bis 26).
    public static final int LEFT = 30, BOTTOM = 6, LIST = 245, WIDTH = 156, BOX = 20;
    /** Darüber steht die Ebenenwahl. */
    private static final int TOP = 30;
    private static final int ROW = 20, PLAYERS = 6, PLACES = 6, BIOMES = 4, MINE = 4;
    private static final long SETTLE_MS = 400;
    private static final String T = "milosmap_admin.search.";
    private static final String FORMER = "milosmap_people.former";
    /** Rechts in einer Spielerzeile: das „n“, links davon die Base. */
    private static final int NAMEMC_AT = LEFT + LIST - 16, BASE_AT = LEFT + LIST - 34;

    /** Die Karte, soweit die Suche sie braucht. */
    public interface Surface {
        Screen screen();

        /** Die Mitte auf diesen Block dieser Server-Dimension ({@code overworld}, {@code nether}, {@code end}). */
        void jumpTo(String dimension, int x, int z);

        int width();

        int height();

        /** Der Block in der Mitte der Karte. */
        int[] middle();

        /** Ob ein genau getippter Name mit Base schon beim Tippen dorthin führt. */
        default boolean autoJump() { return true; }
    }

    /** Ob das Feld gerade dem Item-Finder gehört: Er liest den Text, die Spielersuche schweigt. */
    public static boolean finderMode;

    /** Was im Feld steht. */
    public String text() {
        return query;
    }

    /** Ein Spieler in der Liste. */
    public record Row(String name, String uuid, boolean online, boolean outside, boolean formerly) {
        Person person() {
            return new Person(uuid, name);
        }
    }

    /** Ein Ort: Wegpunkt oder eigenes Gebiet. */
    public record Place(String title, String symbol, Map<String, Points.Pos> positions) {}

    private enum Kind { HEADING, NOTHING, PLAYER, PLACE }

    /** Eine Zeile der Trefferliste. */
    private record Line(Kind kind, String words, Row player, Place place) {}

    private static final Cached<List<Points.Point>> POINTS = new Cached<>();

    private static String wanted;
    /** Nach der Wahl eines Spielers klappt die Liste weg, bis wieder getippt oder ins Feld geklickt wird. */
    private static boolean collapsed;

    private final Surface map;
    private final MemberCard card;
    private EditBox box;
    private boolean shown = true, focused;
    private String query = "", typed = "", jumped = "";
    private boolean restored;
    private long typedAt;
    private volatile List<Biomes.Hit> biomes = List.of();
    private String biomesFor = "";
    /** Die Zeilen, wie sie gerade dastehen: Zeichnen und Klicken fragen dieselben, neu gerechnet wird nicht in jedem Bild. */
    private List<Line> lines = List.of();
    private List<FinderFeature.Hit> mine = List.of();
    private String linesFor = "";
    private long linesAt;

    public MapSearch(Surface map) {
        this.map = map;
        this.card = new MemberCard(map, base -> jump(new Place(base.title(), "waypoint", base.positions())));
    }

    /** {@code /map player <Name>}: die Karte öffnet mit diesem Suchwort. */
    public static void ask(String name) {
        wanted = name;
    }

    /** Baut das Feld; beim Neuaufbau bleibt der Text. */
    public EditBox build(Font font) {
        boolean wasFocused = box != null && box.isFocused();
        box = new EditBox(font, LEFT + 20, edge() - BOX + 6, WIDTH - 24, 12, Component.translatable(T + "hint"));
        box.setBordered(false);
        box.setMaxLength(40);
        if (!restored) {
            restored = true;
            // Was zuletzt getippt war, steht wieder da, ohne dass die Karte deswegen springt.
            query = Keep.get("search");
            typed = jumped = query.strip().toLowerCase(Locale.ROOT);
        }
        if (wanted != null) {
            query = wanted;
            wanted = null;
            collapsed = false;
        }
        box.setValue(query);
        box.setHint(Component.translatable(T + "hint"));
        box.setResponder(t -> {
            query = t;
            collapsed = false;
        });
        box.setFocused(wasFocused);
        box.setVisible(shown);
        return box;
    }

    /** Die Unterkante der Suche. */
    private int edge() {
        return map.height() - BOTTOM;
    }

    public EditBox field() {
        return box;
    }

    public void setVisible(boolean visible) {
        shown = visible;
        if (box != null) box.setVisible(visible);
    }

    public String query() {
        return query;
    }

    public void clear() {
        query = "";
        Keep.put("search", "");
        if (box != null) box.setValue("");
        collapsed = false;
    }

    // ----- Daten --------------------------------------------------------------------------------------------------------

    public void tick() {
        if (restored) Keep.put("search", query);
        boolean now = box != null && box.isFocused();
        if (now && !focused) collapsed = false;
        focused = now;
        String q = query.strip().toLowerCase(Locale.ROOT);
        long time = System.currentTimeMillis();
        if (!q.equals(typed)) {
            typed = q;
            typedAt = time;
            jumped = "";
        }
        if (q.isEmpty() || finderMode || time - typedAt < SETTLE_MS) return;
        if (!q.equals(biomesFor)) searchBiomes(q);
        List<Row> rows = players();
        // Für die sichtbaren Treffer ohne Angabe fragt die Mod einzeln nach (gemerkt, je Name einmal).
        for (Row row : rows.subList(0, Math.min(PLAYERS, rows.size()))) {
            if (LastSeen.of(row.name()) == null) LastSeen.find(row.name());
        }
        // Genau der Name getippt und eine Base: die Kamera springt gleich dorthin (einmal je Suchwort).
        if (map.autoJump() && !q.equals(jumped) && !People.online(q) && rows.stream().noneMatch(r -> r.name().equalsIgnoreCase(q) && r.online())) {
            Bases.Base base = Bases.home(q);
            if (base != null) {
                jumped = q;
                jump(new Place(base.title(), "waypoint", base.positions()));
            }
        }
    }

    /** Die nächsten Stellen der passenden Biome, von der Mitte der Karte aus; liest nebenbei, auch ohne Verbindung. */
    private void searchBiomes(String q) {
        biomesFor = q;
        biomes = List.of();
        String dimension = BiomeLayer.dimensionOf(MilosMapClient.viewedLayer());
        if (q.length() < 2 || dimension == null) return;
        int[] middle = map.middle();
        CompletableFuture.runAsync(() -> {
            List<Biomes.Hit> found = Biomes.find(dimension, biome -> biome.contains(q)
                    || BiomeLayer.name(biome).toLowerCase(Locale.ROOT).contains(q), middle[0], middle[1], BIOMES);
            Minecraft.getInstance().execute(() -> { if (q.equals(biomesFor)) biomes = found; });
        });
    }

    /** Die gefundenen Biome als Orte in der gezeigten Dimension. */
    public List<Place> biomes() {
        String dimension = BiomeLayer.dimensionOf(MilosMapClient.viewedLayer());
        if (dimension == null || !query.strip().toLowerCase(Locale.ROOT).equals(biomesFor)) return List.of();
        return biomes.stream().map(hit -> new Place(BiomeLayer.name(hit.biome()) + "  " + hit.x() + " " + hit.z(), "waypoint",
                Map.of(dimension, new Points.Pos(hit.x(), null, hit.z())))).toList();
    }

    /** Die passenden Spieler: Name oder UUID, erst die Liste der Karte, sonst von außen (siehe {@link People#find}). */
    public List<Row> players() {
        if (query.isBlank()) return List.of();
        return People.find(query).stream()
                .map(f -> new Row(f.person().name(), f.person().uuid(), f.online(), f.outside(), f.formerly()))
                .toList();
    }

    private static List<Points.Point> points() {
        return POINTS.get(() -> Points.points(Members.objects().of("waypoint"),
                Points.groups(Members.objects().of("waypoint_set"), Members.world())), Members.objects().revision(), Members.world());
    }

    /** Wegpunkte und eigene Gebiete, deren Name passt. */
    public List<Place> places() {
        String q = query.strip().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return List.of();
        List<Place> places = new ArrayList<>();
        for (Points.Point p : points()) {
            if (p.title().toLowerCase(Locale.ROOT).contains(q)) places.add(new Place(p.title(), "waypoint", p.all()));
        }
        String world = MilosMapClient.worldKey();
        synchronized (Settings.class) {
            for (Settings.Preset p : Settings.presets) {
                if (!p.in(world) || !p.name().toLowerCase(Locale.ROOT).contains(q)) continue;
                String dimension = Points.dimensionOf(p.layer());
                if (dimension == null) continue;
                places.add(new Place(p.name(), "area", Map.of(dimension,
                        new Points.Pos((p.x1() + p.x2()) / 2, null, (p.z1() + p.z2()) / 2))));
            }
        }
        places.sort(Comparator.comparing((Place p) -> !p.title().toLowerCase(Locale.ROOT).startsWith(q)));
        return places;
    }

    // ----- Zeichnen ------------------------------------------------------------------------------------------------------

    /** Ob etwas gesucht wird (auch wenn die Liste nach einer Wahl weggeklappt ist). */
    public boolean open() {
        return !finderMode && box != null && shown && !query.isBlank();
    }

    private boolean listOpen() {
        return open() && !collapsed;
    }

    /** Selbst Hingestelltes aus dem Finder, das zum Suchwort passt. */
    private List<Place> mine() {
        mine = FinderFeature.hits(query, MINE);
        return mine.stream().map(hit -> {
            String dimension = Points.dimensionOf(hit.layer());
            return new Place(hit.title(), "search", Map.of(dimension == null ? hit.layer() : dimension, new Points.Pos(hit.x(), null, hit.z())));
        }).toList();
    }

    /** Die Zeilen der Liste, höchstens so viele, wie über das Suchfeld passen; von jeder Art bleibt etwas stehen. */
    private List<Line> lines() {
        long now = System.currentTimeMillis();
        if (query.equals(linesFor) && now - linesAt < 100) return lines;
        List<Row> players = players();
        List<Place> places = places(), found = biomes(), own = mine();
        int[] count = {Math.min(PLAYERS, players.size()), Math.min(PLACES, places.size()), Math.min(BIOMES, found.size()), own.size()};
        int most = Math.max(1, (edge() - BOX - 7 - Math.max(TOP, card.bottom() + 4)) / ROW);
        while (rows(count) > most) {
            int longest = 0;
            for (int i = 1; i < count.length; i++) if (count[i] > count[longest]) longest = i;
            if (count[longest] <= 1) break;
            count[longest]--;
        }
        List<Line> list = new ArrayList<>();
        // Die Liste wächst nach oben: die Spieler stehen zuletzt, also direkt über dem Eingabefeld.
        if (count[1] > 0) list.add(new Line(Kind.HEADING, "points", null, null));
        for (Place place : places.subList(0, count[1])) list.add(new Line(Kind.PLACE, "", null, place));
        if (count[2] > 0) list.add(new Line(Kind.HEADING, "biomes", null, null));
        for (Place place : found.subList(0, count[2])) list.add(new Line(Kind.PLACE, "", null, place));
        if (count[3] > 0) list.add(new Line(Kind.HEADING, "mine", null, null));
        for (Place place : own.subList(0, count[3])) list.add(new Line(Kind.PLACE, "", null, place));
        if (count[0] > 0) list.add(new Line(Kind.HEADING, "players", null, null));
        for (Row row : players.subList(0, count[0])) list.add(new Line(Kind.PLAYER, "", row, null));
        if (list.isEmpty()) list.add(new Line(Kind.NOTHING, People.searching() ? "looking" : "nothing", null, null));
        lines = list.size() > most ? List.copyOf(list.subList(list.size() - most, list.size())) : list;
        linesFor = query;
        linesAt = now;
        return lines;
    }

    /** So viele Zeilen brauchen diese Treffer mit ihren Überschriften. */
    private static int rows(int[] count) {
        int rows = 0;
        for (int n : count) rows += n == 0 ? 0 : n + 1;
        return rows;
    }

    private int listTop() {
        return edge() - BOX - 3 - lines().size() * ROW - 4;
    }

    public boolean contains(double x, double y) {
        if (box == null || !shown) return false;
        int bottom = edge();
        if (card.contains(x, y) || x >= LEFT && x < LEFT + WIDTH && y >= bottom - BOX && y < bottom) return true;
        return listOpen() && x >= LEFT && x < LEFT + LIST && y >= listTop() && y < bottom - BOX - 3;
    }

    /** Hinter dem Feld: halb durchsichtig, deckend bei Maus oder Fokus. */
    public void drawBox(GuiGraphicsExtractor g, int mx, int my) {
        if (box == null || !shown) return;
        int top = edge() - BOX;
        boolean active = box.isFocused() || mx >= LEFT && mx < LEFT + WIDTH && my >= top && my < top + BOX;
        GuiStyle.inset(g, LEFT, top, WIDTH, BOX, active, finderMode || box.isFocused());
        Icons.draw(g, "search", LEFT + 4, top + 4);
    }

    /** Die Trefferliste und oben links die Mitgliedskarte. */
    public void drawList(GuiGraphicsExtractor g, Font font, int mx, int my) {
        if (box == null || !shown) return;
        String tip = null;
        if (listOpen()) {
            List<Line> lines = lines();
            int top = listTop(), y = top + 2;
            GuiStyle.panel(g, LEFT, top, LIST, lines.size() * ROW + 4);
            for (Line line : lines) {
                boolean text = line.kind() == Kind.HEADING || line.kind() == Kind.NOTHING;
                if (!text && hovered(mx, my, y)) g.fill(LEFT + 2, y, LEFT + LIST - 2, y + ROW, 0xFF2A3440);
                switch (line.kind()) {
                    case HEADING -> g.text(font, text(T + line.words()), LEFT + 6, y + 8, GuiStyle.MUTED);
                    case NOTHING -> g.text(font, text(T + line.words()), LEFT + 8, y + 6, GuiStyle.MUTED);
                    case PLAYER -> {
                        boolean onSign = drawPlayer(g, font, line.player(), y, mx, my);
                        if (onSign) tip = text(FORMER);
                    }
                    case PLACE -> entry(g, font, line.place().symbol(), line.place().title(), y);
                }
                y += ROW;
            }
        }
        card.draw(g, font, mx, my);
        if (tip != null) GuiStyle.tooltip(g, font, tip, mx + 8, my - 16, map.width(), map.height());
    }

    private static void entry(GuiGraphicsExtractor g, Font font, String symbol, String words, int y) {
        Icons.draw(g, symbol, LEFT + 6, y + 4);
        g.text(font, font.plainSubstrByWidth(words, LIST - 32), LEFT + 24, y + 6, GuiStyle.WHITE);
    }

    private static boolean hovered(int mx, int my, int y) {
        return mx >= LEFT && mx < LEFT + LIST && my >= y && my < y + ROW;
    }

    /** Kopf, Name, Clan-Kürzel, rechts wann zuletzt, Base und NameMC. {@code true}: die Maus steht auf „hieß früher so“. */
    private static boolean drawPlayer(GuiGraphicsExtractor g, Font font, Row row, int y, int mx, int my) {
        MapBridge.head(g, row.name(), LEFT + 6, y + 4, 12);
        if (row.online()) g.fill(LEFT + 15, y + 13, LEFT + 19, y + 17, 0xFF40E060);
        int right = BASE_AT + 14;
        if (People.nameMc(row.person()) != null) {
            People.drawNameMc(g, NAMEMC_AT, y + 5, row.outside() || hovered(mx, my, y) && mx >= NAMEMC_AT - 2);
        }
        if (Bases.first(row.person()) != null) {
            Icons.draw(g, "waypoint", BASE_AT, y + 4);
            right = BASE_AT - 4;
        }
        String seen = seen(row);
        g.text(font, seen, right - font.width(seen), y + 6, GuiStyle.MUTED);
        if (!seen.isEmpty()) right -= font.width(seen) + 6;
        People.Tag tag = People.tag(row.person());
        int sign = row.formerly() ? 13 : 0;
        int room = right - LEFT - 24 - sign - (tag == null ? 0 : font.width(tag.text()) + 4);
        String name = font.plainSubstrByWidth(row.name(), room);
        g.text(font, name, LEFT + 24, y + 6, GuiStyle.WHITE);
        int end = LEFT + 24 + font.width(name);
        if (tag != null) {
            g.text(font, tag.text(), end + 4, y + 6, tag.color());
            end += 4 + font.width(tag.text());
        }
        if (!row.formerly()) return false;
        People.drawFormer(g, end + 4, y + 5);
        return mx >= end + 3 && mx < end + 14 && my >= y && my < y + ROW;
    }

    /** Wann zuletzt, wenn nicht gerade online; ohne Angabe nichts. */
    public static String seen(Row row) {
        if (row.online()) return "";
        LastSeen.Player p = LastSeen.of(row.name());
        if (p == null || p.lastSeen() == 0) return "";
        var time = Instant.ofEpochMilli(p.lastSeen()).atZone(ZoneId.systemDefault());
        LocalDate day = time.toLocalDate(), today = LocalDate.now();
        String when = day.equals(today) ? time.format(DateTimeFormatter.ofPattern("HH:mm"))
                : day.equals(today.minusDays(1)) ? text(T + "yesterday")
                : time.format(DateTimeFormatter.ofPattern("dd.MM.yy"));
        return Component.translatable(T + "seen", when).getString();
    }

    // ----- Klicken ----------------------------------------------------------------------------------------------------------

    /** Ein Klick in die Karte oder die Trefferliste; {@code true}, wenn er ihnen gehört. */
    public boolean click(double x, double y) {
        if (box == null || !shown) return false;
        if (card.click(x, y)) return true;
        if (x >= LEFT && x < LEFT + WIDTH && y >= edge() - BOX && y < edge()) {
            collapsed = false;
            return false;
        }
        if (!listOpen() || x < LEFT || x >= LEFT + LIST) return false;
        int top = listTop();
        if (y < top || y >= edge() - BOX - 3) return false;
        int index = (int) Math.floor((y - top - 2) / ROW);
        if (index < 0 || index >= lines.size()) return true;
        Line line = lines.get(index);
        if (line.kind() == Kind.HEADING || line.kind() == Kind.NOTHING) return true;
        GuiStyle.clickSound();
        if (line.kind() == Kind.PLACE) {
            jump(line.place());
            point(line.place());
            return true;
        }
        Person person = line.player().person();
        Bases.Base base = Bases.first(person);
        if (x >= NAMEMC_AT - 2 && People.nameMc(person) != null) People.openNameMc(map.screen(), person);
        else if (base != null && x >= BASE_AT - 2 && x < NAMEMC_AT - 2) jump(new Place(base.title(), "waypoint", base.positions()));
        else choose(line.player());
        return true;
    }

    /** Die Eingabetaste: der erste Treffer. */
    public void enter() {
        if (finderMode) return;
        List<Row> players = players();
        if (!players.isEmpty()) choose(players.getFirst());
        else if (!places().isEmpty()) jump(places().getFirst());
        else if (!mine().isEmpty()) {
            Place first = mine().getFirst();
            jump(first);
            point(first);
        }
        else if (!biomes().isEmpty()) jump(biomes().getFirst());
    }

    /** Ein Treffer aus dem Finder wird auf der Karte markiert. */
    private void point(Place place) {
        if (!place.symbol().equals("search")) return;
        mine.stream().filter(hit -> hit.title().equals(place.title())).findFirst().ifPresent(FinderFeature::point);
    }

    /** Ein Spieler: seine Karte öffnet sich, die Karte geht zu ihm, sonst zu seiner Base, sonst bleibt sie. */
    private void choose(Row row) {
        MemberCard.show(row.person());
        collapsed = true;
        if (jumpToPlayer(row.name())) {
            io.github.josuam.milosmap.mapscreen.Follow.lock(row.name());
            return;
        }
        if (row.online()) {
            io.github.josuam.milosmap.Hud.notice(Component.translatable("milos_map.screen.no_position", row.name()));
            return;
        }
        Bases.Base base = Bases.first(row.person());
        if (base != null) jump(new Place(base.title(), "waypoint", base.positions()));
    }

    /** Wo der Spieler gerade steht, in welcher Dimension auch immer; {@code false}: nicht bekannt. */
    private boolean jumpToPlayer(String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.getUser().getName().equalsIgnoreCase(name)) {
            String dimension = Points.dimensionOf(MilosMapClient.currentLayer());
            if (dimension == null) return false;
            map.jumpTo(dimension, mc.player.getBlockX(), mc.player.getBlockZ());
            return true;
        }
        for (String layer : new String[] {MilosMapClient.viewedLayer(), "minecraft_overworld", "minecraft_the_nether", "minecraft_the_end"}) {
            String dimension = Points.dimensionOf(layer);
            if (dimension == null) continue;
            for (var other : MapBridge.others(layer)) {
                if (!other.name().equalsIgnoreCase(name)) continue;
                map.jumpTo(dimension, (int) Math.floor(other.x()), (int) Math.floor(other.z()));
                return true;
            }
        }
        return false;
    }

    /** Für den Spieltest: {@code player0}, {@code profile0} (NameMC), {@code point0}, {@code biome0}. */
    public boolean press(String id) {
        for (String kind : new String[] {"player", "profile", "point", "biome"}) {
            if (!id.startsWith(kind)) continue;
            int i;
            try {
                i = Integer.parseInt(id.substring(kind.length()));
            } catch (NumberFormatException e) {
                return false;
            }
            if (kind.equals("point") || kind.equals("biome")) {
                List<Place> places = kind.equals("point") ? places() : biomes();
                if (i >= places.size()) return false;
                jump(places.get(i));
            } else {
                List<Row> players = players();
                if (i >= players.size()) return false;
                if (kind.equals("player")) choose(players.get(i));
                else if (People.nameMc(players.get(i).person()) == null) return false;
                else People.openNameMc(map.screen(), players.get(i).person());
            }
            return true;
        }
        return false;
    }

    private void jump(Place place) {
        if (place.positions().isEmpty()) return;
        String shown = Points.dimensionOf(MilosMapClient.viewedLayer());
        String dimension = shown != null && place.positions().containsKey(shown) ? shown
                : place.positions().containsKey(Points.OVERWORLD) ? Points.OVERWORLD : place.positions().keySet().iterator().next();
        Points.Pos pos = place.positions().get(dimension);
        map.jumpTo(dimension, pos.x(), pos.z());
    }

    private static String text(String key) {
        return Component.translatable(key).getString();
    }
}
