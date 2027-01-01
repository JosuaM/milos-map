package io.github.josuam.milosmap.waypoints;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.gallery.PictureViewScreen;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.tasks.TaskFeature;
import io.github.josuam.milosmap.tasks.Tasks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Die Infotafel links auf der Karte: Name, Kurztext, Koordinaten, Mitglieder, Bilder und auf Wunsch Plan und Aufgaben. */
public final class InfoBoard implements Feature {
    private static final int X = 6, Y = 30, W = 170, PAD = 6;

    private record Hit(String id, int x, int y, int w, int h, Runnable action) {}

    private static String shown = "";
    private static MapView on;
    private static boolean details;
    private final List<Hit> hits = new ArrayList<>();
    private int bottom;

    public static void open(MapView view, String point) {
        shown = point;
        on = view;
        details = false;
    }

    private static boolean here(MapView view) {
        return view == on && !shown.isEmpty();
    }

    private static String words(String key, Object... args) {
        return Component.translatable("milosmap_waypoints." + key, args).getString();
    }

    @Override
    public void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        hits.clear();
        if (!here(view)) return;
        Places.Info info = Places.of(shown);
        Points.Point point = Waypoints.point(shown);
        if (info == null || point == null) {
            shown = "";
            return;
        }
        Font font = view.font();
        String dimension = Points.dimensionOf(view.layer());
        Points.Pos pos = dimension == null ? null : point.at(dimension);
        if (pos == null) pos = point.all().values().stream().findFirst().orElse(null);
        List<String> text = wrap(font, info.text(), W - 2 * PAD);
        List<Tasks.Task> tasks = details && info.special() ? TaskFeature.inArea(info.area()) : List.of();
        int height = 20 + text.size() * 10 + 14 + info.members().size() * 11 + (info.pictures().isEmpty() ? 0 : 22)
                + (info.special() ? 22 : 0) + (details && !info.plan().isEmpty() ? 22 : 0)
                + (details ? 2 + Math.max(1, Math.min(6, tasks.size())) * 12 : 0) + 4;
        bottom = Y + height;
        GuiStyle.panel(g, X, Y, W, height);
        g.text(font, font.plainSubstrByWidth(info.title(), W - 28), X + PAD, Y + 7, GuiStyle.WHITE);
        button(g, font, "info_close", X + W - 20, Y + 2, 16, 16, "", "clear", mouseX, mouseY, () -> shown = "");
        int y = Y + 20;
        for (String line : text) {
            g.text(font, line, X + PAD, y, GuiStyle.MUTED);
            y += 10;
        }
        if (pos != null) {
            String coords = pos.x() + (pos.y() == null ? " " : " " + pos.y() + " ") + pos.z();
            boolean over = inside(mouseX, mouseY, X + PAD, y, W - 2 * PAD, 12);
            g.text(font, coords, X + PAD, y + 2, over ? 0xFFFFD060 : GuiStyle.ACCENT);
            Icons.draw(g, "copy", X + PAD + font.width(coords) + 4, y);
            hits.add(new Hit("info_coords", X + PAD, y, W - 2 * PAD, 12, () -> Waypoints.copy(view, coords)));
        }
        y += 14;
        for (String member : info.members()) {
            MapBridge.head(g, member, X + PAD, y, 9);
            g.text(font, font.plainSubstrByWidth(member, W - 2 * PAD - 13), X + PAD + 13, y + 1, GuiStyle.WHITE);
            y += 11;
        }
        if (!info.pictures().isEmpty()) {
            button(g, font, "info_pictures", X + PAD, y, W - 2 * PAD, 20, words("picture_count", info.pictures().size()), "image", mouseX, mouseY,
                    () -> Minecraft.getInstance().setScreenAndShow(new PictureViewScreen(Minecraft.getInstance().gui.screen(), info.pictures())));
            y += 22;
        }
        if (!info.special()) return;
        button(g, font, "info_details", X + PAD, y, W - 2 * PAD, 20, words(details ? "less" : "details"), details ? "less" : "more",
                mouseX, mouseY, () -> details = !details);
        y += 22;
        if (!details) return;
        if (!info.plan().isEmpty()) {
            button(g, font, "info_plan", X + PAD, y, W - 2 * PAD, 20, words("plan"), "area", mouseX, mouseY,
                    () -> Minecraft.getInstance().setScreenAndShow(new PictureViewScreen(Minecraft.getInstance().gui.screen(), List.of("web:" + info.plan()))));
            y += 22;
        }
        y += 2;
        if (tasks.isEmpty()) g.text(font, words("no_tasks"), X + PAD, y + 1, GuiStyle.MUTED);
        for (Tasks.Task task : tasks.subList(0, Math.min(6, tasks.size()))) {
            boolean over = inside(mouseX, mouseY, X + PAD, y, W - 2 * PAD, 12);
            Icons.draw(g, "tasks", X + PAD, y);
            g.text(font, font.plainSubstrByWidth(task.title(), W - 2 * PAD - 16), X + PAD + 16, y + 2, over ? 0xFFFFD060 : GuiStyle.WHITE);
            hits.add(new Hit("info_task_" + task.id(), X + PAD, y, W - 2 * PAD, 12, () -> TaskFeature.show(view, task.id())));
            y += 12;
        }
    }

    private void button(GuiGraphicsExtractor g, Font font, String id, int x, int y, int w, int h, String words, String symbol, int mouseX,
            int mouseY, Runnable action) {
        GuiStyle.button(g, x, y, w, h, inside(mouseX, mouseY, x, y, w, h), true);
        if (words.isEmpty()) Icons.draw(g, symbol, x + (w - Icons.SIZE) / 2, y + (h - Icons.SIZE) / 2);
        else {
            Icons.draw(g, symbol, x + 5, y + 4);
            g.text(font, font.plainSubstrByWidth(words, w - 28), x + 22, y + 6, GuiStyle.WHITE);
        }
        hits.add(new Hit(id, x, y, w, h, action));
    }

    private static List<String> wrap(Font font, String words, int width) {
        List<String> rows = new ArrayList<>();
        String rest = words.replace('\n', ' ').strip();
        while (!rest.isEmpty() && rows.size() < 6) {
            String part = font.plainSubstrByWidth(rest, width);
            if (part.isEmpty()) break;
            int space = part.lastIndexOf(' ');
            if (part.length() < rest.length() && space > 0) part = part.substring(0, space);
            rows.add(part);
            rest = rest.substring(part.length()).strip();
        }
        return rows;
    }

    private static boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    @Override
    public boolean mousePressed(MapView view, MouseButtonEvent event) {
        if (!here(view) || !inside(event.x(), event.y(), X, Y, W, bottom - Y)) return false;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (Hit hit : hits) {
                if (!inside(event.x(), event.y(), hit.x, hit.y, hit.w, hit.h)) continue;
                GuiStyle.clickSound();
                hit.action.run();
                break;
            }
        }
        // Die Tafel schluckt jeden Klick: darunter bewegt sich nichts.
        return true;
    }

    @Override
    public boolean keyPressed(MapView view, KeyEvent event) {
        if (!here(view) || event.key() != InputConstants.KEY_ESCAPE) return false;
        shown = "";
        return true;
    }

    /** Für den Spieltest: drückt den Knopf mit dieser Kennung. */
    public boolean press(String id) {
        for (Hit hit : hits) {
            if (!hit.id.equals(id)) continue;
            hit.action.run();
            return true;
        }
        return false;
    }

    @Override
    public void disconnected() {
        shown = "";
    }
}
