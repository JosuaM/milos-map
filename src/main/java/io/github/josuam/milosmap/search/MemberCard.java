package io.github.josuam.milosmap.search;

import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.people.Directory;
import io.github.josuam.milosmap.people.People;
import io.github.josuam.milosmap.people.Person;
import io.github.josuam.milosmap.stats.CardStats;
import io.github.josuam.milosmap.waypoints.Marker;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Die Mitgliedskarte oben links: Kopf, Name, Clan-Kürzel, online, Basen als Knöpfe, Discord und Clan-Stats. Sie bleibt offen,
 * bis man sie schließt, auch über Schließen und Neustart.
 */
final class MemberCard {
    static final int WIDTH = 176;
    /** Neben der Ebenenwahl; ist eine Höhe gewählt, unter deren dann breiterem Knopf. */
    private static final int TOP = 28, TOP_BELOW_HEIGHT = 50;
    private static final int PAD = 6, HEADER = 36, BASE = 18, LINE = 10, MOST_BASES = 8;
    private static final String T = "milosmap_people.";

    /** Zahlen zu einer UUID, wenn der Stats-Server welche hat. */
    private static final BiConsumer<String, Consumer<List<String>>> STATS = CardStats::card;

    private static Person person;
    private static boolean restored;
    private static List<String> numbers = List.of();
    private static String numbersFor = "";

    private record Spot(int x, int y, int w, int h, Runnable press) {}

    private final MapSearch.Surface map;
    private final Consumer<Bases.Base> jump;
    private final List<Spot> spots = new ArrayList<>();
    private int height, top = TOP;

    MemberCard(MapSearch.Surface map, Consumer<Bases.Base> jump) {
        this.map = map;
        this.jump = jump;
    }

    static Person shown() {
        restore();
        return person;
    }

    static void show(Person who) {
        restored = true;
        person = who;
        Keep.put("member", who.uuid() + "|" + who.name());
        People.ask(who);
    }

    static void close() {
        restored = true;
        person = null;
        Keep.put("member", "");
    }

    private static void restore() {
        if (restored) return;
        restored = true;
        String[] kept = Keep.get("member").split("\\|", -1);
        if (kept.length == 2 && kept[1].matches("[A-Za-z0-9_]{1,16}")) {
            person = new Person(kept[0], kept[1]);
            People.ask(person);
        }
    }

    /** Die Unterkante der Karte, 0 ohne offene. */
    int bottom() {
        return shown() == null ? 0 : top + height;
    }

    boolean contains(double x, double y) {
        return shown() != null && x >= MapSearch.LEFT && x < MapSearch.LEFT + WIDTH && y >= top && y < top + height;
    }

    boolean click(double x, double y) {
        if (!contains(x, y)) return false;
        for (Spot spot : spots) {
            if (x >= spot.x() && x < spot.x() + spot.w() && y >= spot.y() && y < spot.y() + spot.h()) {
                GuiStyle.clickSound();
                spot.press().run();
                break;
            }
        }
        return true;
    }

    void draw(GuiGraphicsExtractor g, Font font, int mx, int my) {
        spots.clear();
        Person who = shown();
        if (who == null) return;
        String viewed = MilosMapClient.viewedLayer();
        top = Names.isCut(viewed) || Names.isCave(viewed) || Names.belowY(viewed) != null ? TOP_BELOW_HEIGHT : TOP;
        Directory.Member member = Directory.of(who);
        String uuid = who.uuid().isEmpty() && member != null ? member.uuid() : who.uuid();
        requestNumbers(uuid);
        List<String> roles = member == null ? List.of() : member.roles();
        List<Bases.Base> bases = Bases.of(new Person(uuid, who.name()));
        List<String> stats = numbersFor.equals(uuid) ? numbers : List.of();
        int most = Math.max(1, Math.min(MOST_BASES, (map.height() - top - HEADER - 60) / BASE));
        int count = Math.min(most, bases.size());
        List<String> roleLines = wrap(font, roles);
        height = HEADER + (roleLines.isEmpty() ? 0 : roleLines.size() * 12 + 2) + count * (BASE + 1) + stats.size() * LINE
                + (stats.isEmpty() ? 0 : 3) + 4;
        int x = MapSearch.LEFT, y = top;
        GuiStyle.panel(g, x, y, WIDTH, height);
        String tip = header(g, font, who, uuid, member, mx, my);
        int row = y + HEADER;
        for (String line : roleLines) {
            g.fill(x + PAD, row, x + PAD + font.width(line) + 6, row + 11, 0xFF2A3040);
            g.text(font, line, x + PAD + 3, row + 2, GuiStyle.WHITE);
            row += 12;
        }
        if (!roleLines.isEmpty()) row += 2;
        for (Bases.Base base : bases.subList(0, count)) {
            base(g, font, who, base, row, mx, my);
            row += BASE + 1;
        }
        if (!stats.isEmpty()) row += 3;
        for (String line : stats) {
            g.text(font, font.plainSubstrByWidth(line, WIDTH - 2 * PAD), x + PAD, row, GuiStyle.MUTED);
            row += LINE;
        }
        if (tip != null) GuiStyle.tooltip(g, font, tip, mx + 8, my - 16, map.width(), map.height());
    }

    /** Kopf, Name, Kürzel, die Zeichen rechts; zurück: ein Hinweis unter der Maus oder {@code null}. */
    private String header(GuiGraphicsExtractor g, Font font, Person who, String uuid, Directory.Member member, int mx, int my) {
        int x = MapSearch.LEFT, y = top, right = x + WIDTH - 16;
        String tip = null;
        MapBridge.head(g, who.name(), x + PAD, y + PAD, 24);
        if (People.online(who.name()) || member != null && member.online()) g.fill(x + PAD + 19, y + PAD + 19, x + PAD + 25, y + PAD + 25, 0xFF40E060);
        boolean over = hover(mx, my, right, y + 4, 12, 12);
        Icons.draw(g, "clear", right, y + 4, 12, over ? GuiStyle.WHITE : GuiStyle.MUTED);
        spots.add(new Spot(right, y + 4, 12, 12, MemberCard::close));
        if (over) tip = text("close");
        right -= 14;
        Person known = new Person(uuid, who.name());
        if (People.nameMc(known) != null) {
            over = hover(mx, my, right, y + 5, 10, 10);
            People.drawNameMc(g, right, y + 5, over);
            spots.add(new Spot(right, y + 5, 10, 10, () -> People.openNameMc(map.screen(), known)));
            if (over) tip = text("namemc");
            right -= 4;
        }
        int left = x + PAD + 30, room = right - left;
        People.Tag tag = People.tag(who);
        String name = font.plainSubstrByWidth(who.name(), room);
        g.text(font, name, left, y + 9, GuiStyle.WHITE);
        boolean beside = tag != null && font.width(name) + 4 + font.width(tag.text()) <= room;
        if (beside) g.text(font, tag.text(), left + font.width(name) + 4, y + 9, tag.color());
        String under = member != null && !member.discord().isEmpty() ? Component.translatable(T + "discord", member.discord()).getString() : "";
        if (tag != null && !beside) g.text(font, tag.text(), left, y + 20, tag.color());
        else if (!under.isEmpty()) g.text(font, font.plainSubstrByWidth(under, WIDTH - (left - x) - PAD), left, y + 20, GuiStyle.MUTED);
        return tip;
    }

    private void base(GuiGraphicsExtractor g, Font font, Person who, Bases.Base base, int y, int mx, int my) {
        int x = MapSearch.LEFT + PAD, w = WIDTH - 2 * PAD;
        boolean over = hover(mx, my, x, y, w, BASE);
        GuiStyle.inset(g, x, y, w, BASE, over, false);
        if (base.area()) Icons.draw(g, "area", x + 3, y + 3, 12, base.color());
        else Marker.draw(g, x + 9, y + 9, 3, base.color(), base.icon(), false);
        String dimension = base.positions().containsKey(Points.OVERWORLD) || base.positions().isEmpty() ? Points.OVERWORLD
                : base.positions().keySet().iterator().next();
        Points.Pos pos = base.positions().get(dimension);
        String label = base.title().equalsIgnoreCase(who.name()) && pos != null ? pos.x() + "  " + pos.z() : base.title();
        int end = x + w - 4;
        if (!dimension.equals(Points.OVERWORLD)) {
            Icons.draw(g, dimension.equals(Points.NETHER) ? "dim_nether" : "dim_end", end - 12, y + 3);
            end -= 14;
        }
        g.text(font, font.plainSubstrByWidth(label, end - x - 20), x + 20, y + 5, GuiStyle.WHITE);
        spots.add(new Spot(x, y, w, BASE, () -> jump.accept(base)));
    }

    private static void requestNumbers(String uuid) {
        if (uuid.isEmpty() || uuid.equals(numbersFor)) return;
        numbersFor = uuid;
        numbers = List.of();
        STATS.accept(uuid, lines -> {
            if (uuid.equals(numbersFor)) numbers = lines;
        });
    }

    /** Die Rollen nebeneinander, so viele je Zeile wie passen. */
    private static List<String> wrap(Font font, List<String> roles) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String role : roles) {
            String next = line.isEmpty() ? role : line + " · " + role;
            if (!line.isEmpty() && font.width(next) > WIDTH - 2 * PAD - 8) {
                lines.add(line);
                next = role;
            }
            line = next;
        }
        if (!line.isEmpty()) lines.add(line);
        return lines.size() > 3 ? lines.subList(0, 3) : lines;
    }

    private static boolean hover(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static String text(String key) {
        return Component.translatable(T + key).getString();
    }
}
