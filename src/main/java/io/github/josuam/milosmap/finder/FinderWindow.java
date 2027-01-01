package io.github.josuam.milosmap.finder;

import com.mojang.blaze3d.platform.InputConstants;
import static io.github.josuam.milosmap.finder.FinderIcons.slot;

import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.inbox.InboxPanel;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.search.MapSearch;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Der Knopf des Finders unten links und das Fenster darüber: die zuletzt hingestellten Behälter oder der ganze Verlauf, mit
 * Kopieren, Senden und Markieren. Solange es offen ist, gehört das Suchfeld daneben dem Finder.
 */
final class FinderWindow {
    static final String OPEN = "finderOpen";
    private static final String HISTORY = "finderHistory", T = "milosmap_finder.";
    /** Knopf und Fenster; unter dem Fenster bleibt Platz für den Höhenknopf über dem Finder. */
    private static final int X = 6, KNOB = 20, WIDE = 210, LIFT = 53, TOP_LIMIT = 30, HEAD = 18, ROW = 26, FOOT = 15, MOST_ROWS = 5;
    private static final int MAIL = 500, GRID = 9, CELL = 18, NAMED = 5, GOLD = 0xFFFFC020;

    private static int page;
    private static String lastQuery = "";
    private static boolean focus;

    /** Eine Zeile: ein Behälter oder ein benannter Gegenstand, der gerade woanders ist. */
    private record Row(FindStore.Find find, ShareRules.Tracked thing) {}

    private record Layout(String query, List<Row> rows, int pages, int top, int height, boolean ask) {
        int rowTop(int row) {
            return top + HEAD + (ask ? ROW : 0) + row * ROW;
        }
    }

    private FinderWindow() {}

    static boolean open() {
        return "on".equals(Settings.option(OPEN, "off"));
    }

    static boolean history() {
        return "on".equals(Settings.option(HISTORY, "off"));
    }

    /** Beim nächsten Zeichnen den Cursor ins Suchfeld ({@code /map find}). */
    static void focusNext() {
        focus = true;
    }

    // ----- Aufteilung -----------------------------------------------------------------------------------------------------

    private static Layout layout(MapScreen screen) {
        String query = screen.search().text().strip();
        if (!query.equals(lastQuery)) {
            lastQuery = query;
            page = 0;
        }
        List<Row> things = new ArrayList<>();
        String[] words = FindStore.words(query);
        if (words.length > 0) {
            for (ShareRules.Tracked thing : FinderShare.tracked()) {
                String text = (thing.name() + " " + FinderFeature.itemName(thing.item())).toLowerCase(java.util.Locale.ROOT);
                if (java.util.Arrays.stream(words).allMatch(text::contains)) things.add(new Row(null, thing));
            }
        }
        List<FindStore.Find> boxes = FinderFeature.boxes(query, history());
        int count = things.size() + boxes.size();
        boolean ask = FinderShare.asks();
        int bottom = screen.height() - LIFT;
        int per = Math.max(2, Math.min(MOST_ROWS, (bottom - TOP_LIMIT - HEAD - FOOT - (ask ? ROW : 0)) / ROW));
        int pages = Math.max(1, (count + per - 1) / per);
        page = Math.max(0, Math.min(page, pages - 1));
        List<Row> rows = new ArrayList<>();
        for (int i = page * per; i < Math.min(count, (page + 1) * per); i++) {
            rows.add(i < things.size() ? things.get(i) : new Row(boxes.get(i - things.size()), null));
        }
        int height = HEAD + Math.max(1, pages > 1 ? per : rows.size()) * ROW + (pages > 1 ? FOOT : 0) + (ask ? ROW : 0) + 2;
        return new Layout(query, rows, pages, bottom - height, height, ask);
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private static boolean onKnob(MapScreen screen, double x, double y) {
        return inside(x, y, X, screen.height() - 6 - KNOB, open() ? MapSearch.LEFT - X : KNOB, KNOB);
    }

    static boolean over(MapScreen screen, double x, double y) {
        if (onKnob(screen, x, y)) return true;
        if (!open()) return false;
        Layout layout = layout(screen);
        return inside(x, y, X, layout.top(), WIDE, layout.height());
    }

    // ----- Zeichnen -------------------------------------------------------------------------------------------------------

    static void draw(GuiGraphicsExtractor g, MapScreen screen, int mx, int my) {
        boolean open = open();
        Font font = screen.font();
        EditBox field = screen.search().field();
        if (open) {
            MapSearch.finderMode = true;
            if (focus) {
                focus = false;
                screen.focusSearch();
            }
            if (field != null) field.setHint(Component.translatable(T + "hint"));
            FinderShare.news = false;
        }
        drawKnob(g, screen, mx, my, open, field != null && field.isFocused());
        if (!open) return;
        Layout layout = layout(screen);
        boolean within = inside(mx, my, X, layout.top(), WIDE, layout.height());
        // Hinweise von darunter (Biom, Wegpunkt) gehören nicht über das Fenster.
        if (within) GuiStyle.collectTooltips();
        else FinderMarks.tooltip(g, screen, mx, my);
        g.nextStratum();
        int top = layout.top();
        GuiStyle.panel(g, X, top, WIDE, layout.height());
        boolean history = history();
        g.text(font, SidePanel.text(T + (history ? "history" : "recent")), X + 6, top + 6, GuiStyle.MUTED);
        boolean onToggle = inside(mx, my, X + WIDE - 20, top + 2, 16, 15);
        if (onToggle || history) g.fill(X + WIDE - 20, top + 2, X + WIDE - 4, top + 17, 0xFF2A3440);
        Icons.draw(g, "age", X + WIDE - 18, top + 4, history ? GOLD : GuiStyle.WHITE);
        if (onToggle) hint(g, screen, T + (history ? "recent" : "history"), mx, my);
        if (layout.ask()) {
            g.text(font, SidePanel.text(T + "consent"), X + 6, top + HEAD + 9, GuiStyle.WHITE);
            button(g, "check", X + WIDE - 36, top + HEAD + 5, mx, my);
            button(g, "clear", X + WIDE - 18, top + HEAD + 5, mx, my);
            if (inside(mx, my, X + 2, top + HEAD, WIDE - 40, ROW)) hint(g, screen, T + "share.tip", mx, my);
        }
        if (layout.rows().isEmpty()) g.text(font, SidePanel.text(T + "nothing"), X + 6, layout.rowTop(0) + 9, GuiStyle.MUTED);
        Row peek = null;
        int peekTop = 0;
        for (int i = 0; i < layout.rows().size(); i++) {
            Row row = layout.rows().get(i);
            int y = layout.rowTop(i);
            drawRow(g, screen, row, y, mx, my);
            if (row.find() != null && inside(mx, my, X + 4, y + 3, CELL, CELL)) {
                peek = row;
                peekTop = y;
            }
        }
        if (layout.pages() > 1) {
            int y = top + layout.height() - FOOT - 1;
            String number = (page + 1) + "/" + layout.pages();
            g.text(font, number, X + (WIDE - font.width(number)) / 2, y + 3, GuiStyle.WHITE);
            button(g, "less", X + WIDE / 2 - 34, y, mx, my);
            button(g, "more", X + WIDE / 2 + 20, y, mx, my);
        }
        if (peek != null) drawContents(g, screen, peek.find(), peekTop);
    }

    private static void drawKnob(GuiGraphicsExtractor g, MapScreen screen, int mx, int my, boolean open, boolean focused) {
        int y = screen.height() - 6 - KNOB;
        boolean over = onKnob(screen, mx, my);
        if (open) {
            // Knopf und Suchfeld bilden eine graue Fläche.
            g.fill(X, y, MapSearch.LEFT + 1, y + KNOB, 0xF4181818);
            int rim = focused || over ? 0xFFA0A0A0 : 0x80808080;
            g.fill(X, y, MapSearch.LEFT + 1, y + 1, rim);
            g.fill(X, y + KNOB - 1, MapSearch.LEFT + 1, y + KNOB, rim);
            g.fill(X, y + 1, X + 1, y + KNOB - 1, rim);
        } else if (over) {
            GuiStyle.button(g, X, y, KNOB, KNOB, true, true);
        } else {
            g.fill(X, y, X + KNOB, y + KNOB, 0x60101010);
        }
        g.item(FinderIcons.shulker(), X + 2, y + 2);
        g.fill(X + 15, y + 14, X + 19, y + 18, open ? 0xFF40D060 : 0xFF707070);
        if (FinderShare.news && !open) g.fill(X + 14, y + 2, X + 18, y + 6, GOLD);
        if (over && !open) hint(g, screen, T + "title", mx, my);
    }

    private static void hint(GuiGraphicsExtractor g, MapScreen screen, String key, int mx, int my) {
        GuiStyle.tooltip(g, screen.font(), SidePanel.text(key), mx + 8, my - 16, screen.width(), screen.height());
    }

    private static void button(GuiGraphicsExtractor g, String symbol, int x, int y, int mx, int my) {
        if (inside(mx, my, x, y, 14, 14)) g.fill(x, y, x + 14, y + 14, 0xFF404A58);
        Icons.draw(g, symbol, x + 1, y + 1);
    }

    private static void drawRow(GuiGraphicsExtractor g, MapScreen screen, Row row, int y, int mx, int my) {
        Font font = screen.font();
        FindStore.Find f = row.find();
        boolean gone = f != null && !f.stands();
        boolean hovered = inside(mx, my, X + 2, y, WIDE - 4, ROW);
        boolean chosen = f != null && same(f, FinderFeature.chosen);
        if (hovered || chosen) g.fill(X + 2, y + 1, X + WIDE - 2, y + ROW, chosen ? 0xFF203040 : 0xFF252525);
        slot(g, X + 4, y + 4);
        g.item(f != null ? FinderIcons.block(f.block()) : FinderIcons.item(row.thing().item()), X + 5, y + 5);
        if (gone) {
            g.fill(X + 5, y + 5, X + 21, y + 21, 0xA0101010);
            Icons.draw(g, "clear", X + 7, y + 7, GuiStyle.BAD);
        }
        String name = f != null ? FinderFeature.name(f) : Text.plain(row.thing().name(), 64);
        String who = f != null && f.by() != null && FinderShare.allowed() ? " · " + Text.plain(f.by(), 32) : "";
        int room = WIDE - 30 - font.width(who);
        String shown = font.plainSubstrByWidth(name, room);
        g.text(font, shown, X + 26, y + 4, gone ? GuiStyle.MUTED : GuiStyle.WHITE);
        if (!who.isEmpty()) g.text(font, who, X + 26 + font.width(shown), y + 4, GuiStyle.ACCENT);
        g.text(font, font.plainSubstrByWidth(below(row), WIDE - 76), X + 26, y + 15, GuiStyle.MUTED);
        if (!located(row)) return;
        button(g, "copy", X + WIDE - 47, y + 12, mx, my);
        if (Members.member()) button(g, "mail", X + WIDE - 32, y + 12, mx, my);
        if (f != null) {
            if (inside(mx, my, X + WIDE - 17, y + 12, 14, 14)) g.fill(X + WIDE - 17, y + 12, X + WIDE - 3, y + 26, 0xFF404A58);
            Icons.draw(g, "target", X + WIDE - 16, y + 13, f.mark() ? GOLD : 0xFF808080);
        }
    }

    private static boolean located(Row row) {
        return row.find() != null || row.thing().dimension() != null;
    }

    private static boolean same(FindStore.Find a, FindStore.Find b) {
        return b != null && a.x() == b.x() && a.y() == b.y() && a.z() == b.z() && a.dimension().equals(b.dimension());
    }

    private static String folder(Row row) {
        if (row.find() != null) return row.find().dimension();
        return switch (row.thing().dimension()) {
            case "nether" -> "minecraft_the_nether";
            case "end" -> "minecraft_the_end";
            default -> "minecraft_overworld";
        };
    }

    private static int[] position(Row row) {
        FindStore.Find f = row.find();
        return f != null ? new int[] {f.x(), f.y(), f.z()} : new int[] {row.thing().x(), row.thing().y(), row.thing().z()};
    }

    private static String below(Row row) {
        if (!located(row)) return SidePanel.text(T + "carried", Text.plain(row.thing().holder(), 32));
        int[] at = position(row);
        String coords = at[0] + " " + at[1] + " " + at[2];
        var player = Minecraft.getInstance().player;
        if (player == null) return coords;
        String folder = folder(row);
        if (!folder.equals(FinderFeature.dimension(player.level()))) return coords + " · " + dimensionName(folder);
        return coords + " · " + Math.round(Math.hypot(at[0] + 0.5 - player.getX(), at[2] + 0.5 - player.getZ())) + " m";
    }

    private static String dimensionName(String folder) {
        String server = Points.dimensionOf(folder);
        return server == null ? folder : SidePanel.text(T + server);
    }

    /** Was beim letzten Reinschauen darin war, rechts neben der Liste. */
    private static void drawContents(GuiGraphicsExtractor g, MapScreen screen, FindStore.Find f, int rowTop) {
        Font font = screen.font();
        List<FindStore.Stack> stacks = f.slots() != null ? f.slots() : f.items() == null ? null
                : f.items().entrySet().stream().map(e -> new FindStore.Stack(e.getKey(), "", e.getValue())).limit(54).toList();
        int left = X + WIDE + 3;
        g.nextStratum();
        if (stacks == null || stacks.isEmpty()) {
            String words = SidePanel.text(T + (stacks == null ? "unseen" : "empty"));
            GuiStyle.panel(g, left, rowTop + 3, font.width(words) + 10, 18);
            g.text(font, words, left + 5, rowTop + 8, GuiStyle.MUTED);
            return;
        }
        List<FindStore.Stack> named = stacks.stream().filter(s -> !s.name().isEmpty()).limit(NAMED).toList();
        int columns = Math.max(1, Math.min(stacks.size(), GRID));
        int rows = (stacks.size() + columns - 1) / columns;
        int widestCount = stacks.stream().mapToInt(stack -> font.width(String.valueOf(stack.count()))).max().orElse(0);
        int cell = Math.max(CELL, widestCount + 4);
        int width = columns * cell + 6, height = rows * CELL + 6 + named.size() * 10;
        left = Math.max(2, Math.min(left, screen.width() - width - 2));
        int top = Math.max(2, Math.min(rowTop, screen.height() - height - 2));
        GuiStyle.panel(g, left, top, width, height);
        for (int i = 0; i < stacks.size(); i++) {
            FindStore.Stack stack = stacks.get(i);
            int x = left + 3 + i % columns * cell + cell - CELL, y = top + 3 + i / columns * CELL;
            slot(g, x, y);
            var icon = FinderIcons.item(stack.id());
            g.item(icon, x + 1, y + 1);
            if (stack.count() > 1) g.itemDecorations(font, icon, x + 1, y + 1, String.valueOf(stack.count()));
        }
        for (int i = 0; i < named.size(); i++) {
            FindStore.Stack stack = named.get(i);
            String words = "„" + Text.plain(stack.name(), 40) + "“" + (stack.count() > 1 ? " ×" + stack.count() : "");
            g.text(font, font.plainSubstrByWidth(words, width - 8), left + 4, top + 4 + rows * CELL + i * 10, GuiStyle.ACCENT);
        }
    }

    // ----- Klicken --------------------------------------------------------------------------------------------------------

    static boolean press(MapScreen screen, MouseButtonEvent e) {
        boolean left = e.button() == InputConstants.MOUSE_BUTTON_LEFT;
        if (onKnob(screen, e.x(), e.y())) {
            if (left) toggle(screen);
            return true;
        }
        if (!open()) return false;
        Layout layout = layout(screen);
        int top = layout.top();
        if (!inside(e.x(), e.y(), X, top, WIDE, layout.height())) return false;
        // Der Cursor bleibt im Suchfeld, auch nach einem Klick ins Fenster.
        screen.setFocused(screen.search().field());
        if (!left) return true;
        double x = e.x(), y = e.y();
        if (inside(x, y, X + WIDE - 20, top + 2, 16, 15)) {
            GuiStyle.clickSound();
            Settings.setOption(HISTORY, history() ? "off" : "on");
            page = 0;
        } else if (layout.ask() && inside(x, y, X + WIDE - 36, top + HEAD + 5, 32, 14)) {
            GuiStyle.clickSound();
            FinderShare.choose(x < X + WIDE - 20);
        } else if (layout.pages() > 1 && y >= top + layout.height() - FOOT - 1) {
            if (x >= X + WIDE / 2 - 34 && x < X + WIDE / 2 - 20 && page > 0) {
                GuiStyle.clickSound();
                page--;
            } else if (x >= X + WIDE / 2 + 20 && x < X + WIDE / 2 + 34 && page < layout.pages() - 1) {
                GuiStyle.clickSound();
                page++;
            }
        } else {
            for (int i = 0; i < layout.rows().size(); i++) {
                int rowTop = layout.rowTop(i);
                if (y >= rowTop && y < rowTop + ROW) pressRow(screen, layout, layout.rows().get(i), x, y - rowTop);
            }
        }
        return true;
    }

    private static void pressRow(MapScreen screen, Layout layout, Row row, double x, double inRow) {
        if (!located(row)) return;
        FindStore.Find f = row.find();
        int[] at = position(row);
        GuiStyle.clickSound();
        if (inRow >= 12 && x >= X + WIDE - 47 && x < X + WIDE - 33) {
            Minecraft.getInstance().keyboardHandler.setClipboard(at[0] + " " + at[1] + " " + at[2]);
            screen.toast(SidePanel.text(T + "copied"));
        } else if (inRow >= 12 && x >= X + WIDE - 32 && x < X + WIDE - 18 && Members.member()) {
            send(screen, row);
        } else if (inRow >= 12 && x >= X + WIDE - 17 && x < X + WIDE - 3 && f != null) {
            FinderFeature.change(store -> store.replace(f, f.marked(!f.mark())));
            FinderFeature.save();
        } else {
            if (f != null) FinderFeature.choose(f);
            jump(screen, folder(row), at[0], at[2]);
        }
    }

    private static void jump(MapScreen screen, String folder, int x, int z) {
        String server = Points.dimensionOf(folder);
        if (server != null) screen.jumpTo(server, x, z);
        else if (folder.equals(Names.dimensionOf(screen.layer()))) screen.centerBeside(x, z);
    }

    /** Öffnet das Schreiben mit dem Fund als Text; an wen, wählt man dort. */
    private static void send(MapScreen screen, Row row) {
        int[] at = position(row);
        FindStore.Find f = row.find();
        String title = f != null ? FinderFeature.title(f) : Text.plain(row.thing().name(), 64);
        String content = f == null ? "" : f.content().entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue()).limit(6)
                .map(e -> e.getValue() + " " + FinderFeature.itemName(e.getKey())).collect(Collectors.joining(", "));
        String text = SidePanel.text(T + "message", title, String.valueOf(at[0]), String.valueOf(at[1]), String.valueOf(at[2]),
                dimensionName(folder(row))) + (content.isEmpty() ? "" : ": " + content);
        InboxPanel.compose(text.length() > MAIL ? text.substring(0, MAIL - 1) + "…" : text);
        screen.open("inbox");
    }

    private static void toggle(MapScreen screen) {
        boolean open = !open();
        GuiStyle.clickSound();
        FinderFeature.show(open);
        // Finder und Spielersuche teilen sich das Feld, nicht den Text.
        // Der eingegebene Suchtext bleibt beim Umschalten erhalten.
        MapSearch.finderMode = open;
        page = 0;
        if (open) {
            screen.focusSearch();
        } else {
            screen.setFocused(null);
            FinderFeature.chosen = null;
            EditBox field = screen.search().field();
            if (field != null) field.setHint(Component.translatable("milosmap_admin.search.hint"));
        }
    }
}
