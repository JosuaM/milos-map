package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.MapMenu;
import io.github.josuam.milosmap.feature.MapPoint;
import io.github.josuam.milosmap.inbox.InboxPanel;
import io.github.josuam.milosmap.panel.PicturePanel;
import io.github.josuam.milosmap.share.Members;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import static io.github.josuam.milosmap.mapscreen.GuiStyle.clamp;
import static io.github.josuam.milosmap.mapscreen.GuiStyle.inside;
import static io.github.josuam.milosmap.mapscreen.GuiStyle.text;

/** The menu of a right click: was darin steht, wie es aussieht und was ein Klick tut. */
final class MapContextMenu {
    private static final int ROW = 16;

    private final MapScreen screen;
    private final MapViewport view;
    private final MapSelection selection;
    /** The menu of a right click while it is open, and where it stands. */
    private List<MapMenu.Entry> entries = List.of();
    private int x, y, width;
    private MapMenu.Kind kind = MapMenu.Kind.FREE;
    /** Das offene Menü gehört zu einem gerade gezogenen Rechteck. */
    private boolean ofDrag;

    MapContextMenu(MapScreen screen, MapViewport view, MapSelection selection) {
        this.screen = screen;
        this.view = view;
        this.selection = selection;
    }

    boolean isOpen() { return !entries.isEmpty(); }

    boolean ofDrag() { return ofDrag; }

    /** Die Kennungen der Einträge. */
    List<String> ids() { return entries.stream().map(MapMenu.Entry::id).toList(); }

    String label(String id) { return entries.stream().filter(e -> e.id().equals(id)).map(e -> e.label().getString()).findFirst().orElse(null); }

    /** Die Koordinatenzeile. */
    String words() { return entries.stream().filter(MapMenu.Entry::coords).map(e -> e.label().getString()).findFirst().orElse(null); }

    void close() {
        entries = List.of();
    }

    /** Opens the menu at this place of the screen. After dragging a rectangle only the parts of the mod add to it. */
    void open(double mouseX, double mouseY, boolean dragged) {
        ofDrag = dragged;
        int[] at = view.pointedBlock(mouseX, mouseY);
        MapPoint point = new MapPoint(at[0], at[1], (int) mouseX, (int) mouseY, MilosMapClient.viewedLayer(),
                dragged || selection.contains(mouseX, mouseY) ? Settings.selection : null, dragged);
        MapMenu menu = new MapMenu();
        Features.each(feature -> feature.menu(menu, point, screen));
        if (MilosMapClient.rendering) {
            menu.add("render_cancel", Component.translatable("milos_map.button.cancel"), () -> MilosMapClient.renderCancelled = true);
        } else if (point.selection() != null) {
            menu.add("render", Component.translatable("milos_map.menu.render"), () -> {
                PicturePanel.askRender();
                screen.open("picture");
            });
        }
        if (point.selection() != null) {
            menu.add("selection_clear", Component.translatable("milos_map.button.clear"), MapSelection::clear);
        }
        // Oben stehen immer die Koordinaten: die eines Markers, sonst die Stelle bzw. die Auswahl.
        int[] rect = point.selection();
        if (rect != null) menu.kind(MapMenu.Kind.ZONE);
        String words = dragged ? Math.min(rect[0], rect[2]) + " " + Math.min(rect[1], rect[3]) + " – " + Math.max(rect[0], rect[2]) + " "
                + Math.max(rect[1], rect[3]) : point.blockX() + " " + point.blockZ();
        menu.coords(words, clipboard -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(clipboard);
            screen.toast(Component.translatable("milosmap_waypoints.copied", clipboard).getString());
        });
        if (!dragged && Members.member()) {
            menu.add("share", Component.translatable("milos_map.menu.share"), () -> {
                InboxPanel.compose(Component.translatable("milos_map.menu.share_text", String.valueOf(point.blockX()),
                        String.valueOf(point.blockZ()), Names.dimensionLabel(point.layer())).getString());
                screen.open("inbox");
            });
        }
        entries = menu.entries();
        kind = menu.kind();
        if (entries.isEmpty()) return;
        width = 80;
        for (MapMenu.Entry e : entries) width = Math.max(width, screen.font().width(e.label()) + (e.coords() ? 28 : 14));
        x = clamp((int) mouseX, 2, Math.max(2, screen.width - width - 2));
        y = clamp((int) mouseY, 2, Math.max(2, screen.height - height() - 2));
    }

    private int height() { return entries.size() * ROW + 2; }

    void draw(GuiGraphicsExtractor g, int mx, int my) {
        if (entries.isEmpty()) return;
        var font = screen.font();
        int h = height();
        GuiStyle.panel(g, x, y, width, h);
        // Drei Farben: freie Karte grau (wie bisher), Zone blau, Marker türkisgrün.
        if (kind != MapMenu.Kind.FREE) {
            boolean zone = kind == MapMenu.Kind.ZONE;
            g.fill(x + 2, y + 2, x + width - 2, y + h - 2, zone ? 0xF0101C34 : 0xF00E2A24);
            g.outline(x, y, width, h, zone ? 0xFF4A80D0 : 0xFF3FB890);
        }
        for (int i = 0; i < entries.size(); i++) {
            MapMenu.Entry e = entries.get(i);
            int top = y + 1 + i * ROW;
            boolean over = inside(mx, my, x + 1, top, width - 2, ROW);
            if (e.danger()) g.fill(x + 2, top, x + width - 2, top + ROW, over ? 0x80C04040 : 0x40A03030);
            else if (over) g.fill(x + 2, top, x + width - 2, top + ROW, 0x60607890);
            if (e.team()) GuiStyle.teamMark(g, x + 2, top, width - 4, ROW);
            if (e.coords()) {
                g.text(font, e.label(), x + 7, top + 4, GuiStyle.ACCENT);
                Icons.draw(g, "copy", x + width - 17, top + 2);
                g.fill(x + 4, top + ROW - 1, x + width - 4, top + ROW, 0xFF505050);
                if (over) GuiStyle.tooltip(g, font, text("milos_map.menu.copy_hint"), x, y + h + 4, screen.width, screen.height);
                continue;
            }
            if (e.danger() && (i == 0 || !entries.get(i - 1).danger())) g.fill(x + 4, top, x + width - 4, top + 1, 0xFF805050);
            g.text(font, e.label(), x + 7, top + 4, e.danger() ? 0xFFFFA0A0 : e.team() ? GuiStyle.TEAM : GuiStyle.WHITE);
        }
    }

    /** A click while the menu is open: on an entry it does it, elsewhere it only closes. */
    void click(double mouseX, double mouseY, boolean doubleClick) {
        int index = inside(mouseX, mouseY, x, y + 1, width, entries.size() * ROW) ? (int) ((mouseY - y - 1) / ROW) : -1;
        MapMenu.Entry entry = index >= 0 && index < entries.size() ? entries.get(index) : null;
        // Die Koordinatenzeile kopiert erst der Doppelklick; sie lässt das Menü offen.
        if (entry != null && entry.coords()) {
            if (doubleClick) {
                GuiStyle.clickSound();
                entry.action().run();
            }
            return;
        }
        close();
        if (entry == null) {
            // Neben das Menü eines gerade gezogenen Rechtecks geklickt: die Auswahl geht mit weg.
            if (ofDrag && !selection.contains(mouseX, mouseY)) MapSelection.clear();
            return;
        }
        GuiStyle.clickSound();
        MilosMapClient.LOG.info("Map menu: {}", entry.id());
        entry.action().run();
    }

    /** Führt den Eintrag mit dieser Kennung aus, wie ein Klick. {@code false}: Es gibt ihn nicht. */
    boolean press(String id) {
        for (MapMenu.Entry entry : entries) {
            if (!entry.id().equals(id)) continue;
            close();
            entry.action().run();
            return true;
        }
        return false;
    }
}
