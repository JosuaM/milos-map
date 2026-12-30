package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.Compat;
import io.github.josuam.milosmap.MilosMapClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** The symbols of the map panel: Material Design Icons, drawn by {@code tools/karte/symbole.mjs} in four sizes. */
public final class Icons {
    public static final int SIZE = 12;

    private static final int DELETE = 0xFFFF5555;

    private Icons() {}

    public static void draw(GuiGraphicsExtractor g, String name, int x, int y) {
        // The picture that has exactly as many pixels as the symbol covers on the screen.
        int px = SIZE * Math.max(1, Math.min(4, (int) Math.round((double) Minecraft.getInstance().getWindow().getGuiScale())));
        Identifier id = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "textures/gui/icon/" + name + "_" + px + ".png");
        // Löschen ist überall rot.
        if (name.equals("delete")) Compat.blit(g, id, x, y, SIZE, SIZE, px, px, DELETE);
        else Compat.blit(g, id, x, y, SIZE, SIZE, px, px);
    }

    /** Das Symbol eingefärbt in freier Größe (Bildpunkte der Oberfläche). */
    public static void draw(GuiGraphicsExtractor g, String name, int x, int y, int size, int color) {
        int px = SIZE * Math.max(1, Math.min(4, (int) Math.ceil(size * (double) Minecraft.getInstance().getWindow().getGuiScale() / SIZE)));
        Identifier id = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "textures/gui/icon/" + name + "_" + px + ".png");
        Compat.blit(g, id, x, y, size, size, px, px, color);
    }

    /** Das Symbol eingefärbt (z. B. Team-Orange). */
    public static void draw(GuiGraphicsExtractor g, String name, int x, int y, int color) {
        int px = SIZE * Math.max(1, Math.min(4, (int) Math.round((double) Minecraft.getInstance().getWindow().getGuiScale())));
        Identifier id = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "textures/gui/icon/" + name + "_" + px + ".png");
        Compat.blit(g, id, x, y, SIZE, SIZE, px, px, color);
    }
}
