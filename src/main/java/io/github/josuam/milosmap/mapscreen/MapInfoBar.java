package io.github.josuam.milosmap.mapscreen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.Guide;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.ChunkTimes;
import io.github.josuam.milosmap.core.Coordinates;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.daynight.DayNightFeature;
import io.github.josuam.milosmap.search.MapSearch;
import io.github.josuam.milosmap.share.ShareClient;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import static io.github.josuam.milosmap.mapscreen.GuiStyle.inside;
import static io.github.josuam.milosmap.mapscreen.GuiStyle.text;

/**
 * Die kurzen Zeilen der Karte: oben rechts Koordinaten (anklickbar zum Hinspringen), Tag oder Nacht und Uhrzeit, unten der
 * Zustand, dazu die Bestätigung oben.
 */
final class MapInfoBar {
    /** Oben rechts auf derselben Höhe wie die Leiste oben links. */
    static final int TOP = LayerBar.TOP;

    private final MapScreen screen;
    private final SidePanel panel;
    private final MapTerrain terrain;
    private final MapOverlays overlays;
    private final PlayerMarks marks;

    /** Die kurze Bestätigung oben („Koordinaten kopiert“) und bis wann sie steht. */
    private String toast;
    private long toastUntil;
    /** Wo „Tag“/„Nacht“ und die Uhrzeit zuletzt standen: linke und rechte Kante, beide 0, wenn nicht gezeigt. */
    private final int[] dayWord = new int[2], dayClock = new int[2];
    /** Die Koordinaten oben: linke und rechte Kante, und das Feld, solange man sie bearbeitet. */
    private final int[] coordsAt = new int[2];
    private EditBox jump;
    private int unlockLeft, unlockRight;

    boolean unlock(double x, double y) {
        if (marks.following() == null || x < unlockLeft || x >= unlockRight || y < 30 || y >= 46) return false;
        Follow.clear();
        GuiStyle.clickSound();
        return true;
    }

    MapInfoBar(MapScreen screen, SidePanel panel, MapTerrain terrain, MapOverlays overlays, PlayerMarks marks) {
        this.screen = screen;
        this.panel = panel;
        this.terrain = terrain;
        this.overlays = overlays;
        this.marks = marks;
    }

    // ----- Bestätigung ---------------------------------------------------------------------------------------------------

    void toast(String words) {
        toast = words;
        toastUntil = System.currentTimeMillis() + 2500;
        io.github.josuam.milosmap.Hud.mapOnly(Component.literal(words));
    }

    /** Die Bestätigung, die zuletzt gezeigt wurde. */
    String toasted() { return toast; }

    void drawNotice(GuiGraphicsExtractor g) {
        Component notice = io.github.josuam.milosmap.Hud.mapNotice();
        if (notice == null) return;
        String line = notice.getString().lines().findFirst().orElse("");
        var font = screen.font();
        int left = screen.noticeLeft(), right = coordsAt[0] - 12;
        int room = right - left - 8;
        if (room < 16) return;
        if (font.width(line) > room) line = font.plainSubstrByWidth(line, Math.max(0, room - font.width("…"))) + "…";
        int w = font.width(line) + 8, x = left + (right - left - w) / 2;
        g.fill(x, TOP + 2, x + w, TOP + 14, 0xD0101010);
        g.text(font, line, x + 4, TOP + 4, GuiStyle.WHITE);
    }

    void drawToast(GuiGraphicsExtractor g) {
        // Bestätigungen erscheinen in drawNotice.
    }

    // ----- Unten ---------------------------------------------------------------------------------------------------------

    /** Warum die Karte gerade noch nicht fertig aussieht; leer, wenn nichts zu erklären ist. */
    private String mapState(String viewed) {
        if (SharedMap.active()) {
            String problem = SharedMap.problem();
            if (!SharedMap.live()) return text(problem != null ? problem : "milos_map.screen.syncing");
            if ("milos_map.shared.limit".equals(problem)) return text(problem);
        }
        int loading = terrain.loadingShown();
        return loading > 0 ? Component.translatable("milos_map.screen.loading", loading).getString() : "";
    }

    /** {@code right}: Bis hierher reicht die untere Reihe der Ecke. */
    void drawBottomLine(GuiGraphicsExtractor g, String viewed, int right) {
        var font = screen.font();
        int width = screen.width;
        Component progress = io.github.josuam.milosmap.Hud.progress();
        String statusText = progress == null ? "" : progress.getString();
        Component guide = Guide.line();
        String first = !statusText.isEmpty() ? statusText : ShareClient.inLobby() ? text("milos_map.screen.lobby") : guide != null ? guide.getString() : mapState(viewed);
        int color = !statusText.isEmpty() ? MilosMapClient.rendering ? 0xFFFFD060 : MilosMapClient.renderFailed ? 0xFFE0A0A0 : 0xFFA0D0A0
                : guide != null && !ShareClient.inLobby() ? 0xFFFF9090 : 0xFFB0C0D0;
        String following = marks.following();
        if (following != null) {
            String unlock = text("milos_map.screen.unlock");
            int button = font.width(unlock) + 10;
            String words = font.plainSubstrByWidth(Component.translatable("milos_map.screen.following", following).getString(), Math.max(0, width - button - 40));
            int w = font.width(words) + 10 + button, x = (width - w) / 2;
            unlockLeft = x + w - button;
            unlockRight = x + w;
            GuiStyle.panel(g, x, 30, w, 16);
            g.text(font, words, x + 5, 34, 0xFF80E090);
            GuiStyle.inset(g, unlockLeft, 30, button, 16, false, true);
            g.text(font, unlock, unlockLeft + 5, 34, GuiStyle.WHITE);
        }
        int from = MapSearch.LEFT + MapSearch.WIDTH + 4, room = right - from - 10;
        int y = screen.height - 17;
        // Neben der ausgeklappten Reihe zu eng: eine Reihe höher.
        if (room < 80) {
            y -= 24;
            room = width - from - SidePanel.RAIL - 8;
        }
        first = font.plainSubstrByWidth(first, Math.max(20, room));
        // Eine eigene Zeile: Mini bleibt an, andere Meldungen kommen und gehen. Ohne andere Meldung steht sie ganz unten.
        if (Settings.mini) {
            String mini = font.plainSubstrByWidth(text("milos_map.screen.mini"), Math.max(20, room));
            int at = first.isEmpty() ? y : y - 14;
            g.fill(from, at - 2, from + 8 + font.width(mini), at + 10, 0xB0000000);
            g.outline(from, at - 2, font.width(mini) + 8, 12, 0x60505050);
            g.text(font, mini, from + 4, at, 0xFFFFD060);
        }
        if (!first.isEmpty()) {
            int w = font.width(first) + 8;
            g.fill(from, y - 2, from + w, y + 10, 0xB0000000);
            g.outline(from, y - 2, w, 12, 0x60505050);
            g.text(font, first, from + 4, y, color);
        }
    }

    // ----- Oben rechts ---------------------------------------------------------------------------------------------------

    /** Oben rechts nur kurz: Koordinaten (unter der Maus, sonst deine), Tag oder Nacht und die Uhrzeit. */
    void drawInfo(GuiGraphicsExtractor g, int mx, int my) {
        var font = screen.font();
        Minecraft mc = Minecraft.getInstance();
        boolean onMap = !panel.contains(mx, my) && !screen.search().contains(mx, my);
        // Mit der genauen Mausposition: dieselbe, mit der ein Klick rechnet.
        double[] at = screen.pointed(mc.mouseHandler.getScaledXPos(mc.getWindow()), mc.mouseHandler.getScaledYPos(mc.getWindow()));
        int blockX = (int) Math.floor(at[0]), blockZ = (int) Math.floor(at[1]);
        if ((mx <= 0 && my <= 0 || !onMap) && mc.player != null) {
            blockX = mc.player.getBlockX();
            blockZ = mc.player.getBlockZ();
        }
        String words = "X " + blockX + "  Z " + blockZ;
        if (mc.player != null && (mx <= 0 && my <= 0 || !onMap)) words = "X " + blockX + "  Y " + mc.player.getBlockY() + "  Z " + blockZ;
        ChunkTimes times = MilosMapClient.times();
        String viewed = MilosMapClient.viewedLayer();
        if (!Names.isCut(viewed) && !Names.isCave(viewed) && Names.belowY(viewed) == null)
            words = text("milos_map.screen.surface") + " · " + words;
        if (onMap && times != null && (Settings.seenShown() || Settings.ageView)) {
            // When you saw it is known for your own layer only, never for "with the shared map on top".
            int[] tile = overlays.loadedTimes(times, viewed, Math.floorDiv(blockX, Region.SIZE), Math.floorDiv(blockZ, Region.SIZE));
            int when = tile == null ? 0 : tile[Math.floorMod(blockZ >> 4, ChunkTimes.SIDE) * ChunkTimes.SIDE + Math.floorMod(blockX >> 4, ChunkTimes.SIDE)];
            if (when != 0) words = Component.translatable("milos_map.screen.seen", MilosMapClient.clock(when)).getString() + "  " + words;
        }
        Long ticks = DayNightFeature.ticks(screen);
        String word = ticks == null ? "" : text(DayNightFeature.shownNight(ticks) ? "milosmap_daynight.short.night" : "milosmap_daynight.short.day");
        String time = ticks == null ? "" : DayNightFeature.clock(ticks);
        int w = font.width(words) + 10 + (ticks == null ? 0 : font.width(word) + font.width(time) + 16);
        int x = screen.width - w - 6;
        g.fill(x, TOP, x + w, TOP + 16, 0x90101010);
        g.outline(x, TOP, w, 16, 0x80808080);
        coordsAt[0] = x + 5;
        coordsAt[1] = x + 5 + font.width(words);
        if (jump == null) {
            boolean over = inside(mx, my, coordsAt[0], TOP, coordsAt[1] - coordsAt[0], 16);
            g.text(font, words, x + 5, TOP + 4, over ? 0xFFFFD060 : GuiStyle.WHITE);
        } else {
            jump.setPosition(x + 5, TOP + 4);
            jump.setWidth(coordsAt[1] - coordsAt[0]);
            screen.drawWidget(g, jump);
        }
        dayWord[0] = dayWord[1] = dayClock[0] = dayClock[1] = 0;
        if (ticks == null) return;
        dayWord[0] = x + 13 + font.width(words);
        dayWord[1] = dayWord[0] + font.width(word);
        dayClock[0] = dayWord[1] + 8;
        dayClock[1] = dayClock[0] + font.width(time);
        clockWord(g, word, dayWord, mx, my, DayNightFeature.shownNight(ticks) != DayNightFeature.night(ticks));
        clockWord(g, time, dayClock, mx, my, DayNightFeature.held());
    }

    /** Ein anklickbares Wort der Uhr, durchgestrichen, wenn es nicht zur Zeit im Spiel passt. */
    private void clockWord(GuiGraphicsExtractor g, String word, int[] at, int mx, int my, boolean struck) {
        boolean hovered = mx >= at[0] && mx < at[1] && my >= TOP && my < TOP + 16;
        int color = hovered ? 0xFFFFD060 : struck ? 0xFFA0A0A0 : GuiStyle.WHITE;
        g.text(screen.font(), word, at[0], TOP + 4, color);
        if (struck) g.fill(at[0], TOP + 7, at[1], TOP + 8, color);
    }

    /** Ein Klick oben rechts auf „Tag“/„Nacht“ oder die Uhrzeit. */
    boolean clickClock(double x, double y) {
        if (y < TOP || y >= TOP + 16 || screen.wideWindow()) return false;
        Long ticks = DayNightFeature.ticks(screen);
        if (ticks == null) return false;
        if (x >= dayWord[0] && x < dayWord[1]) DayNightFeature.flip(ticks);
        else if (x >= dayClock[0] && x < dayClock[1]) DayNightFeature.toggleFollow(ticks);
        else return false;
        GuiStyle.clickSound();
        return true;
    }

    // ----- Zu Koordinaten springen ---------------------------------------------------------------------------------------

    /** Beim Neuaufbau des Schirms ist das Feld schon weg. */
    void reset() {
        jump = null;
    }

    /** Ein Klick auf die Koordinaten macht sie zum Eingabefeld, vorbelegt mit der Mitte der Karte. */
    boolean clickCoords(double x, double y) {
        if (jump != null && jump.isMouseOver(x, y)) return false;
        endJump();
        if (y < TOP || y >= TOP + 16 || x < coordsAt[0] || x >= coordsAt[1] || screen.wideWindow()) return false;
        jump = new EditBox(screen.font(), coordsAt[0], TOP + 4, coordsAt[1] - coordsAt[0], 10, Component.translatable("milos_map.screen.jump"));
        jump.setBordered(false);
        jump.setMaxLength(120);
        jump.setValue((int) Math.floor(screen.centerX()) + " ~ " + (int) Math.floor(screen.centerZ()));
        jump.moveCursorToEnd(false);
        jump.setHighlightPos(0);
        screen.addField(jump);
        screen.setFocused(jump);
        GuiStyle.clickSound();
        return true;
    }

    /** Eingabe und Esc im Koordinatenfeld. {@code false}: Die Taste gehört nicht dorthin. */
    boolean keyPressed(KeyEvent e) {
        if (jump == null || screen.getFocused() != jump) return false;
        if (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_NUMPADENTER) {
            jumpTyped();
            return true;
        }
        if (e.key() == InputConstants.KEY_ESCAPE) {
            endJump();
            return true;
        }
        return false;
    }

    private void endJump() {
        if (jump == null) return;
        if (screen.getFocused() == jump) screen.setFocused(null);
        screen.removeField(jump);
        jump = null;
    }

    /** „X Z“ oder „X Y Z“; eine Tilde {@code ~} lässt die Achse, wie sie ist (wie in Minecraft). */
    private void jumpTyped() {
        List<String> found = new ArrayList<>();
        String typed = jump.getValue().trim();
        // Eingefügte Zahlen (auch mit Komma) zuerst, sonst einzeln mit „~“ für „wo ich stehe“.
        for (int number : Coordinates.parse(typed)) found.add(Integer.toString(number));
        if (found.isEmpty()) for (String part : typed.split("[,\\s]+")) {
            if (part.equals("~") || part.matches("-?\\d{1,8}")) found.add(part);
        }
        if (found.size() < 2) return;
        var player = Minecraft.getInstance().player;
        Integer x = axis(found.get(0), player == null ? null : player.getBlockX());
        Integer z = axis(found.get(found.size() - 1), player == null ? null : player.getBlockZ());
        if (x == null || z == null) return;
        screen.centerBeside(x, z);
        endJump();
    }

    private static Integer axis(String word, Integer current) {
        if (word.equals("~")) return current;
        try {
            return Integer.parseInt(word);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
