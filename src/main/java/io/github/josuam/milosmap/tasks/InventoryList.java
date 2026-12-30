package io.github.josuam.milosmap.tasks;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.tasks.mixin.ContainerAccessor;
import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Die Aufgabenliste links neben dem Inventar: „Ich mach das“, Spielerkopf, Kästchen zum Abhaken; Löschen nur fürs Team hinter
 * einem Rechtsklick. Klicks auf die Liste bleiben bei ihr und erreichen das Inventar nicht, sie legen also auch nichts ab.
 */
public final class InventoryList {
    private static final int ROW = 24, HEAD = 15, MOST_WIDTH = 130, LEAST_WIDTH = 70, MOST = 7, SHOWN = 240, TIP = 170, HIDE = 14;

    /** Die Aufgabe, deren Löschen bzw. Abhaken auf den zweiten Klick wartet. */
    private static String armed = "", checking = "";
    private static boolean pressed;

    private InventoryList() {}

    /** Gezeigt, wenn eingeschaltet oder ein Event läuft. */
    static boolean wanted() {
        return Members.role() != null && (TaskFeature.option("taskInventory", false) || TaskFeature.running() != null);
    }

    static void register() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen)) return;
            armed = "";
            checking = "";
            pressed = false;
            ScreenEvents.afterExtract(screen).register((s, g) -> {
                var window = mc.getWindow();
                draw(s, g, (int) mc.mouseHandler.getScaledXPos(window), (int) mc.mouseHandler.getScaledYPos(window));
            });
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !click(s, event));
            ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> {
                boolean ours = pressed;
                pressed = false;
                return !ours;
            });
        });
    }

    /** {x, y, Breite, Zeilen} oder {@code null}: kein Platz, Rezeptbuch offen, nicht gewollt. */
    private static int[] area(Screen screen) {
        if (!Settings.enabled || !wanted()) return null;
        ContainerAccessor inventory = (ContainerAccessor) screen;
        int left = inventory.milosMap$left();
        // Ist das Rezeptbuch offen, steht das Inventar nicht mehr in der Mitte und links ist belegt.
        if (left != (screen.width - inventory.milosMap$width()) / 2) return null;
        int width = Math.min(MOST_WIDTH, left - 8);
        if (width < LEAST_WIDTH) return null;
        int rows = Math.min(MOST, shown().size());
        int height = HEAD + Math.max(1, rows) * ROW;
        return new int[] {left - width - 4, Math.max(2, (screen.height - height) / 2), width, rows};
    }

    private static List<Tasks.Task> shown() {
        return TaskFeature.tasks().stream().filter(t -> !t.status().equals(Tasks.DONE)).toList();
    }

    private static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean active) {
        g.fill(x, y, x + w, y + h, active ? 0xF4101010 : 0x90101010);
        g.outline(x, y, w, h, active ? 0xFFA0A0A0 : 0x80808080);
    }

    /** Wie auf der Karte: dunkle, durchscheinende Kästchen, je Aufgabe eines. Namen und Beschreibung erst unter der Maus. */
    private static void draw(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int[] a = area(screen);
        if (a == null) return;
        Minecraft mc = Minecraft.getInstance();
        List<Tasks.Task> list = shown();
        int x = a[0], y = a[1], w = a[2];
        Tasks.Event event = TaskFeature.running();
        String head = event == null ? Component.translatable("milosmap_tasks.title").getString()
                : Component.translatable("milosmap_tasks.event.line", event.name()).getString();
        box(g, x, y, w, HEAD - 1, false);
        g.text(mc.font, mc.font.plainSubstrByWidth(head, w - (event == null ? 22 : 10)), x + 5, y + 3, event == null ? GuiStyle.WHITE : GuiStyle.ACCENT);
        // Ohne Event steht die Liste nur wegen des Schalters da: Er lässt sich gleich hier ausschalten.
        if (event == null) Icons.draw(g, "hide", x + w - HIDE, y + 1);
        if (list.isEmpty()) g.text(mc.font, Component.translatable("milosmap_tasks.empty_short").getString(), x + 5, y + HEAD + 4, GuiStyle.MUTED);
        String tip = null;
        for (int i = 0; i < a[3]; i++) {
            Tasks.Task t = list.get(i);
            int top = y + HEAD + i * ROW;
            boolean row = over(mouseX, mouseY, x, top, w, ROW - 1);
            box(g, x, top, w, ROW - 1, row);
            // Kästchen; nach dem ersten Klick rot mit „?“, erst der zweite hakt ab.
            boolean sure = checking.equals(t.id());
            g.fill(x + 4, top + 2, x + 13, top + 11, 0xFF000000);
            g.outline(x + 4, top + 2, 9, 9, sure ? 0xFFFF5555 : over(mouseX, mouseY, x + 2, top, 13, 13) ? GuiStyle.WHITE : 0xFF909090);
            if (sure) g.text(mc.font, "?", x + 6, top + 3, 0xFFFF5555);
            g.text(mc.font, mc.font.plainSubstrByWidth(t.title(), w - 22), x + 17, top + 3, GuiStyle.WHITE);
            int heads = x + 17;
            for (int c = 0; c < Math.min(5, t.claimers().size()); c++, heads += 10) TaskFeature.head(g, t.claimers().get(c).name(), heads, top + 13, 8);
            if (armed.equals(t.id())) {
                Icons.draw(g, "delete", x + w - 15, top + 11);
            } else if (claimable(t) && !t.mine(TaskFeature.me())) {
                Icons.draw(g, "account", x + w - 15, top + 11);
            }
            if (!row) continue;
            if (sure) tip = Component.translatable("milosmap_tasks.inventory.sure").getString();
            else if (over(mouseX, mouseY, x + w - 17, top + 10, 15, 13) && armed.equals(t.id())) tip = Component.translatable("milosmap_tasks.delete").getString();
            else if (over(mouseX, mouseY, x + w - 17, top + 10, 15, 13) && claimable(t) && !t.mine(TaskFeature.me())) {
                tip = Component.translatable("milosmap_tasks.claim").getString();
            } else tip = about(t);
        }
        if (event == null && over(mouseX, mouseY, x + w - HIDE, y, HIDE, HEAD - 1)) tip = Component.translatable("milosmap_tasks.inventory.hide").getString();
        if (tip != null) tooltip(g, mc.font, tip, mouseX + 10, mouseY + 6, screen.width, screen.height);
    }

    /** Mehrzeilig: Zeilenumbrüche zählen, lange Zeilen brechen um. */
    private static void tooltip(GuiGraphicsExtractor g, Font font, String words, int x, int y, int width, int height) {
        List<FormattedCharSequence> lines = font.split(Component.literal(words), TIP);
        int w = lines.stream().mapToInt(font::width).max().orElse(0) + 8, h = lines.size() * 10 + 6;
        int left = Math.max(2, Math.min(x, width - w - 2)), top = Math.max(2, Math.min(y, height - h - 2));
        box(g, left, top, w, h, true);
        for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), left + 4, top + 4 + i * 10, GuiStyle.WHITE);
    }

    /** Titel, wer daran arbeitet, die Beschreibung (gekürzt) und was ein Klick bringt. */
    private static String about(Tasks.Task t) {
        StringBuilder words = new StringBuilder(t.title());
        if (!t.claimers().isEmpty()) words.append('\n').append(t.names());
        String description = t.description().strip();
        if (!description.isEmpty()) words.append('\n').append(description.length() > SHOWN ? description.substring(0, SHOWN) + " …" : description);
        return words.append('\n').append(Component.translatable("milosmap_tasks.inventory.more").getString()).toString();
    }

    private static boolean claimable(Tasks.Task t) {
        return Members.member() && !TaskFeature.isPrivate(t) && t.free();
    }

    private static boolean over(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /** {@code true}: Der Klick gehört der Liste. */
    private static boolean click(Screen screen, MouseButtonEvent event) {
        int[] a = area(screen);
        if (a == null) return false;
        int x = a[0], y = a[1], w = a[2], height = HEAD + Math.max(1, a[3]) * ROW;
        if (!over(event.x(), event.y(), x, y, w, height)) return false;
        pressed = true;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && TaskFeature.running() == null && over(event.x(), event.y(), x + w - HIDE, y, HIDE, HEAD - 1)) {
            GuiStyle.clickSound();
            TaskFeature.flip("taskInventory", false);
            return true;
        }
        int index = (int) Math.floor((event.y() - y - HEAD) / ROW);
        // Mit etwas am Mauszeiger passiert nichts.
        if (index < 0 || index >= a[3] || !((AbstractContainerScreen<?>) screen).getMenu().getCarried().isEmpty()) return true;
        Tasks.Task t = shown().get(index);
        int top = y + HEAD + index * ROW;
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            armed = Members.team() && !armed.equals(t.id()) ? t.id() : "";
            return true;
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return true;
        boolean wasArmed = armed.equals(t.id()), wasChecking = checking.equals(t.id());
        armed = "";
        checking = "";
        GuiStyle.clickSound();
        if (over(event.x(), event.y(), x + 2, top, 13, 13)) {
            if (!Members.member() && !TaskFeature.isPrivate(t)) return true;
            if (wasChecking) TaskFeature.check(t, () -> {}, InventoryList::say);
            else checking = t.id();
        } else if (over(event.x(), event.y(), x + w - 17, top + 10, 15, 13) && (wasArmed && Members.team() || claimable(t))) {
            if (wasArmed && Members.team()) {
                Requests.send(Requests.request("loeschen", "task", t.object()), answer -> {}, InventoryList::say);
            } else TaskFeature.claim(t, () -> {}, InventoryList::say);
        } else {
            // Alles Weitere (ganze Beschreibung, Bilder, Material) zeigt die Karte.
            MapScreen map = new MapScreen();
            Minecraft.getInstance().setScreenAndShow(map);
            TaskFeature.show(map, t.id());
        }
        return true;
    }

    private static void say(Component problem) {
        TaskFeature.say(problem, ChatFormatting.RED);
    }
}
