package io.github.josuam.milosmap.waypoints;

import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.people.People;
import io.github.josuam.milosmap.people.Person;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Wie ein Wegpunkt aussieht, überall gleich (große Karte, Minimap, Welt): ein kleiner Kreis in der Farbe seiner Kategorie
 * oder sein Symbol, darunter Name und in Grau die Koordinaten.
 */
public final class Marker {
    /** Die Grauschrift unter dem Namen. */
    public static final int GRAY = 0xFFB0B8C0;

    private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");

    private Marker() {}

    /** Die Kategorien, zwischen denen man wählt; {@code ""}: keine. */
    public static final List<String> CATEGORIES = List.of("", "base", "abbau", "farm", "struktur", "portal", "dorf");

    /** Die Farben, die ein Set haben kann (dieselben wie auf der Webkarte); {@code ""}: keine. */
    public static final List<String> SET_COLORS = List.of("", "#e04a4a", "#ffaa00", "#ffff55", "#55ff55", "#55ffff", "#8ab6e8", "#5555ff", "#ff55ff", "#aa00aa");

    /** Die Farbe einer Kategorie; 0, wenn es keine ist. */
    public static int categoryColor(String category) {
        return switch (category == null ? "" : category) {
            case "base" -> 0xFF4A90E2;
            case "abbau" -> 0xFFE8913A;
            case "survival" -> 0xFF4FBF45;
            case "dorf" -> 0xFFF2CF55;
            case "farm" -> 0xFF9BD14B;
            case "struktur" -> 0xFFB58AF0;
            case "portal" -> 0xFF8E44D9;
            default -> 0;
        };
    }

    /** Aus dem Kategorie-Wort, der Farbe des Servers, seinem Symbol und sonst {@code fallback}. */
    public static int color(String category, String server, String icon, int fallback) {
        if (categoryColor(category) != 0) return categoryColor(category);
        if (server != null && HEX.matcher(server).matches()) return 0xFF000000 | Integer.parseInt(server.substring(1), 16);
        if (server != null && !server.isEmpty()) {
            int named = switch (server.toLowerCase(Locale.ROOT)) {
                case "red" -> 0xFFFF5555;
                case "green" -> 0xFF55FF55;
                case "blue" -> 0xFF5555FF;
                case "yellow" -> 0xFFFFFF55;
                case "white" -> 0xFFFFFFFF;
                default -> 0;
            };
            if (named != 0) return named;
        }
        int byIcon = categoryColor("dorf".equals(icon) ? "dorf" : "schaufel".equals(icon) ? "abbau" : "");
        return byIcon != 0 ? byIcon : fallback;
    }

    /** Die Kategorie, deren Farbe genau die Serverfarbe ist; sonst {@code ""}. */
    public static String categoryOf(String server) {
        for (String category : CATEGORIES) {
            if (!category.isEmpty() && hex(categoryColor(category)).equalsIgnoreCase(server)) return category;
        }
        return "";
    }

    public static String hex(int color) {
        return String.format(Locale.ROOT, "#%06x", color & 0xFFFFFF);
    }

    /** Ein Kreis mit dunklem Rand um (0,0) bzw. ({@code x}, {@code y}); {@code radius} ohne Rand. */
    public static void dot(GuiGraphicsExtractor g, int x, int y, int radius, int color, int rim) {
        circles(g, x, y, radius + 1, rim, radius, color);
    }

    /** Zwei Kreise übereinander, der äußere zuerst. */
    private static void circles(GuiGraphicsExtractor g, int x, int y, int outer, int outerColor, int inner, int innerColor) {
        Quads quads = Quads.within(g, x - outer, y - outer, 2 * outer, 2 * outer);
        circle(quads, x, y, outer, outerColor);
        circle(quads, x, y, inner, innerColor);
        quads.draw(g);
    }

    private static void circle(Quads quads, int x, int y, int r, int color) {
        for (int dy = -r; dy < r; dy++) {
            double mid = dy + 0.5;
            int half = (int) Math.round(Math.sqrt(r * r - mid * mid));
            quads.rect(x - half, y + dy, x + half, y + dy + 1, color);
        }
    }

    /** Der Marker eines Punkts: sein Symbol, sonst der Kreis. {@code marked}: unter der Maus bzw. anvisiert. */
    public static void draw(GuiGraphicsExtractor g, int x, int y, int radius, int color, String icon, boolean marked) {
        int rim = marked ? 0xFFFFFFFF : 0xFF101010;
        if (Symbols.has(icon)) {
            int size = radius * 2 + 4;
            circles(g, x, y, size / 2 + 2, marked ? 0xFFFFFFFF : color, size / 2 + 1, 0xE0181C20);
            Symbols.draw(g, icon, x - size / 2, y - size / 2, size);
        } else {
            dot(g, x, y, radius, color, rim);
        }
    }

    /** Die Mitglieder an einem Punkt, je eine Zeile mit Kopf links vom Namen, mittig ab der Höhe {@code top}. */
    static void people(GuiGraphicsExtractor g, Font font, int x, int top, List<MemberList.Member> members) {
        if (members.isEmpty()) return;
        int w = members.stream().mapToInt(m -> font.width(m.name())).max().orElse(0) + 21;
        g.fill(x - w / 2, top, x - w / 2 + w, top + members.size() * 13 + 2, 0xA0101418);
        for (int i = 0; i < members.size(); i++) {
            MemberList.Member member = members.get(i);
            People.draw(g, font, new Person(member.id(), member.name()), x - w / 2 + 3, top + 2 + i * 13);
        }
    }

    /** Name und darunter eine graue Zeile, mittig ab der Höhe {@code top}. */
    public static void label(GuiGraphicsExtractor g, Font font, int x, int top, String name, String below) {
        int w = Math.max(font.width(name), font.width(below)) + 6;
        g.fill(x - w / 2, top, x - w / 2 + w, top + 20, 0xA0101418);
        g.text(font, name, x - font.width(name) / 2, top + 2, 0xFFFFFFFF);
        g.text(font, below, x - font.width(below) / 2, top + 11, GRAY);
    }
}
