package io.github.josuam.milosmap.areas;

import com.google.gson.JsonObject;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Manage;
import io.github.josuam.milosmap.share.Members;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Das Fenster nach dem Aufziehen einer Löschzone: pausieren, die jetzigen Kacheln löschen oder auch alle Stände. */
final class ZoneWindow {
    private static final int WIDTH = 190, ROW = 22, HEADER = 22;
    private static final List<String> MODES = List.of("pausieren", "karte", "alles");

    /** Blöcke {x1, z1, x2, z2}, {@code null}: zu. */
    private int[] rect;
    private String dimension = "";
    /** Die Lösch-Art, die auf den zweiten Klick wartet. */
    private String asked = "";

    boolean open() {
        return rect != null;
    }

    int[] rect() {
        return rect;
    }

    void open(MapView view, String shown, int[] blocks) {
        rect = blocks;
        String server = view.serverDimension();
        dimension = server == null ? shown : server;
        asked = "";
    }

    void close() {
        rect = null;
        asked = "";
    }

    /** Ein Kartenserver ohne {@code loeschmodus} würde auch beim Pausieren löschen: dann gibt es nur das Löschen wie bisher. */
    private static List<String> modes() {
        return Members.has("loeschmodus") ? MODES : List.of("karte");
    }

    private static String symbol(String mode) {
        return mode.equals("pausieren") ? "pause" : mode.equals("karte") ? "delete" : "age";
    }

    private static String words(String mode) {
        return mode.equals("pausieren") ? "pause" : mode.equals("karte") ? "map" : "all";
    }

    private static int height() {
        return HEADER + modes().size() * ROW + 6;
    }

    private static int left(MapView view) {
        return (view.width() - WIDTH) / 2;
    }

    private static int top(MapView view) {
        return Math.max(4, (view.height() - height()) / 2);
    }

    /** Die Zeile unter dem Zeiger, {@code -1}: keine. */
    private static int row(MapView view, double x, double y) {
        if (x < left(view) + 4 || x >= left(view) + WIDTH - 4) return -1;
        int i = (int) Math.floor((y - top(view) - HEADER) / ROW);
        return y >= top(view) + HEADER && i < modes().size() ? i : -1;
    }

    private static boolean overClose(MapView view, double x, double y) {
        return x >= left(view) + WIDTH - 20 && x < left(view) + WIDTH - 4 && y >= top(view) + 3 && y < top(view) + 19;
    }

    private static boolean inside(MapView view, double x, double y) {
        return x >= left(view) && x < left(view) + WIDTH && y >= top(view) && y < top(view) + height();
    }

    void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        int left = left(view), top = top(view);
        GuiStyle.panel(g, left, top, WIDTH, height());
        Icons.draw(g, "delzone", left + 6, top + 5, GuiStyle.TEAM);
        String size = (Math.abs(rect[2] - rect[0]) + 1) + " × " + (Math.abs(rect[3] - rect[1]) + 1);
        g.text(view.font(), SidePanel.text("milosmap_drawing.zone.title", size), left + 22, top + 7, GuiStyle.WHITE, true);
        GuiStyle.button(g, left + WIDTH - 20, top + 3, 16, 16, overClose(view, mouseX, mouseY), true);
        Icons.draw(g, "clear", left + WIDTH - 18, top + 5);
        List<String> modes = modes();
        for (int i = 0; i < modes.size(); i++) {
            int y = top + HEADER + i * ROW;
            boolean sure = asked.equals(modes.get(i));
            GuiStyle.button(g, left + 4, y, WIDTH - 8, ROW - 2, row(view, mouseX, mouseY) == i, true);
            Icons.draw(g, symbol(modes.get(i)), left + 8, y + 4);
            String words = SidePanel.text(sure ? "milosmap_drawing.zone.sure"
                    : "milosmap_drawing.zone." + words(modes.get(i)));
            g.text(view.font(), words, left + 24, y + 6, sure ? GuiStyle.BAD : GuiStyle.WHITE, true);
        }
    }

    /** Ein Linksklick, solange das Fenster offen ist; daneben schließt es, ohne etwas anzulegen. */
    void click(MapView view, double x, double y) {
        int i = row(view, x, y);
        if (i < 0) {
            if (overClose(view, x, y) || !inside(view, x, y)) {
                GuiStyle.clickSound();
                close();
            }
            return;
        }
        GuiStyle.clickSound();
        String mode = modes().get(i);
        // Löschen ist endgültig: erst der zweite Klick.
        if (!mode.equals("pausieren") && !asked.equals(mode)) {
            asked = mode;
            return;
        }
        send(view, mode);
        close();
    }

    private void send(MapView view, String mode) {
        JsonObject command = Manage.cmd("ausblenden");
        command.addProperty("dim", dimension);
        command.addProperty("x1", Math.min(rect[0], rect[2]));
        command.addProperty("z1", Math.min(rect[1], rect[3]));
        command.addProperty("x2", Math.max(rect[0], rect[2]));
        command.addProperty("z2", Math.max(rect[1], rect[3]));
        command.addProperty("modus", mode);
        CompletableFuture<JsonObject> answer = Manage.ask(command);
        if (answer == null) {
            AreaFeature.say(Component.translatable("milosmap_inbox.error.nicht_verbunden"));
            return;
        }
        answer.whenComplete((result, failure) -> Minecraft.getInstance().execute(() -> {
            if (result == null || result.has("fehler")) {
                AreaFeature.say(Component.translatable("milos_map.share.team.failed"));
            } else view.toast(SidePanel.text("milosmap_drawing.zone.done"));
        }));
    }
}
