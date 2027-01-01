package io.github.josuam.milosmap.photos;

import com.mojang.blaze3d.platform.InputConstants;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.Compat;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.gallery.BlobImages;
import io.github.josuam.milosmap.mapimage.GpuImage;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Die Bildvorschau zu einer Foto-Meldung ans Team, im Team-Rahmen unten rechts: kurz im Spiel, und solange offen beim
 * Chat, dort anklickbar (Bild groß, Ja, Nein, weg). Die Mod beobachtet nur: Geklickt wird ausschließlich auf ihre Kärtchen.
 */
final class PhotoCard {
    private static final String T = "milosmap_photos.";
    private static final int WIDTH = 156, IMAGE_HEIGHT = 84, PAD = 5, BUTTON = 14, HEIGHT = PAD + 11 + 11 + IMAGE_HEIGHT + 4 + BUTTON + PAD;
    /** So lange steht die Karte ohne offenen Chat da. */
    private static final long HUD_MS = 20_000;

    private static final Deque<String> waiting = new ArrayDeque<>();
    private static String current;
    private static long until;
    private static GpuImage image;
    private static int imageWidth, imageHeight, loads;
    private static boolean failed, sure;

    private PhotoCard() {}

    static void offer(String id) {
        if (!waiting.contains(id) && !id.equals(current)) waiting.add(id);
    }

    /** Das nächste offene Foto nehmen; Erledigtes verschwindet von selbst. */
    static void tick() {
        JsonObject object = current == null ? null : PhotoReview.find(current);
        if (current != null && (object == null || !PhotoReview.pending(object))) close();
        while (current == null && !waiting.isEmpty()) {
            JsonObject next = PhotoReview.find(waiting.pollFirst());
            if (next != null && PhotoReview.pending(next)) show(next);
        }
    }

    private static void show(JsonObject object) {
        current = PhotoReview.id(object);
        until = System.currentTimeMillis() + HUD_MS;
        failed = false;
        sure = false;
        int mine = ++loads;
        BlobImages.load(PhotoReview.blob(object), 320).whenComplete((picture, error) -> Minecraft.getInstance().execute(() -> {
            if (mine != loads) return;
            if (picture == null) failed = true;
            else upload(picture);
        }));
    }

    private static void upload(BufferedImage picture) {
        imageWidth = picture.getWidth();
        imageHeight = picture.getHeight();
        image = GpuImage.smooth(Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "photo_card/" + loads),
                MilosMapClient.MOD_ID + " photo card", imageWidth, imageHeight,
                picture.getRGB(0, 0, imageWidth, imageHeight, null, 0, imageWidth));
    }

    private static void close() {
        current = null;
        loads++;
        if (image != null) image.close();
        image = null;
    }

    static void disconnected() {
        waiting.clear();
        close();
    }

    static void hud(GuiGraphicsExtractor g) {
        if (current != null && System.currentTimeMillis() < until) draw(g, false, -1, -1);
    }

    /** Beim Chat: zeichnen und Klicks annehmen. */
    static void register() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof ChatScreen)) return;
            ScreenEvents.afterExtract(screen).register((s, g) -> {
                var window = mc.getWindow();
                if (current != null) draw(g, true, (int) mc.mouseHandler.getScaledXPos(window), (int) mc.mouseHandler.getScaledYPos(window));
            });
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !clicked(s.width, s.height, event));
        });
    }

    private static int left(int screen) {
        return screen - WIDTH - 6;
    }

    private static int top(int screen) {
        return screen - HEIGHT - 40;
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    /** Die drei Knöpfe nebeneinander: Ja, Nein, weg. */
    private static int[][] buttons(int left, int top) {
        int y = top + HEIGHT - PAD - BUTTON, small = BUTTON, wide = (WIDTH - 2 * PAD - small - 6) / 2;
        return new int[][] {{left + PAD, y, wide}, {left + PAD + wide + 3, y, wide}, {left + WIDTH - PAD - small, y, small}};
    }

    private static void draw(GuiGraphicsExtractor g, boolean chat, int mouseX, int mouseY) {
        JsonObject object = PhotoReview.find(current);
        if (object == null) return;
        Font font = Minecraft.getInstance().font;
        int left = left(g.guiWidth()), top = top(g.guiHeight()), y = top + PAD;
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xE8101418);
        g.fill(left, top, left + 2, top + HEIGHT, GuiStyle.TEAM);
        g.text(font, Component.translatable("milos_map.team.head"), left + PAD, y, GuiStyle.TEAM);
        if (!waiting.isEmpty()) g.text(font, Component.literal("+" + waiting.size()), left + WIDTH - PAD - font.width("+" + waiting.size()), y, GuiStyle.MUTED);
        g.text(font, Component.translatable(T + "request", PhotoReview.name(object)), left + PAD, y + 11, GuiStyle.WHITE);
        int boxTop = y + 22, boxWidth = WIDTH - 2 * PAD;
        if (image != null) {
            double fit = Math.min(boxWidth / (double) imageWidth, IMAGE_HEIGHT / (double) imageHeight);
            int w = (int) (imageWidth * fit), h = (int) (imageHeight * fit);
            Compat.blit(g, image.id, left + PAD + (boxWidth - w) / 2, boxTop + (IMAGE_HEIGHT - h) / 2, w, h, imageWidth, imageHeight);
        } else {
            g.centeredText(font, Component.translatable(failed ? "milosmap_tasks.pictures.failed" : "milosmap_tasks.pictures.loading"),
                    left + WIDTH / 2, boxTop + IMAGE_HEIGHT / 2 - 4, GuiStyle.MUTED);
        }
        int[][] buttons = buttons(left, top);
        if (!chat) {
            g.centeredText(font, Component.translatable(T + "card.hint", Minecraft.getInstance().options.keyChat.getTranslatedKeyMessage()),
                    left + WIDTH / 2, buttons[0][1] + 3, GuiStyle.MUTED);
            return;
        }
        Component[] labels = {sure ? null : PhotoReview.yes(object),
            sure ? Component.translatable("milosmap_photos.sure") : PhotoReview.no(object), Component.literal("×")};
        for (int i = 0; i < buttons.length; i++) {
            if (labels[i] == null) continue;
            int[] b = buttons[i];
            boolean over = inside(mouseX, mouseY, b[0], b[1], b[2], BUTTON);
            g.fill(b[0], b[1], b[0] + b[2], b[1] + BUTTON, over ? 0xFF4A5566 : 0xFF2B3240);
            int color = i == 0 ? 0xFF8BE38B : i == 1 ? 0xFFFFA0A0 : GuiStyle.WHITE;
            // Zu lange Beschriftungen werden schmaler gesetzt, nicht abgeschnitten.
            float scale = Math.min(1, (b[2] - 4) / (float) Math.max(1, font.width(labels[i])));
            g.pose().pushMatrix();
            g.pose().translate(b[0] + b[2] / 2f, b[1] + BUTTON / 2f);
            g.pose().scale(scale, scale);
            g.centeredText(font, labels[i], 0, -4, color);
            g.pose().popMatrix();
        }
    }

    private static boolean clicked(int screenWidth, int screenHeight, MouseButtonEvent event) {
        JsonObject object = current == null ? null : PhotoReview.find(current);
        if (object == null || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int left = left(screenWidth), top = top(screenHeight);
        if (!inside(event.x(), event.y(), left, top, WIDTH, HEIGHT)) return false;
        int[][] buttons = buttons(left, top);
        Consumer<Component> say = PhotoFeature::say;
        if (inside(event.x(), event.y(), buttons[0][0], buttons[0][1], buttons[0][2], BUTTON)) {
            if (sure) sure = false;
            else PhotoReview.allow(object, say, PhotoFeature::problem);
        } else if (inside(event.x(), event.y(), buttons[1][0], buttons[1][1], buttons[1][2], BUTTON)) {
            // Ein wartendes Foto ist mit dem Nein gelöscht: erst der zweite Klick zählt.
            if (PhotoReview.waiting(object) && !sure) sure = true;
            else PhotoReview.deny(object, say, PhotoFeature::problem);
        } else if (inside(event.x(), event.y(), buttons[2][0], buttons[2][1], buttons[2][2], BUTTON)) {
            close();
        } else {
            PhotoFeature.view(null, PhotoReview.blob(object));
        }
        GuiStyle.clickSound();
        return true;
    }
}
