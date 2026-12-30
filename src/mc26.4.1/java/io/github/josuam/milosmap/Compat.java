package io.github.josuam.milosmap;

import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;

/** What differs between the supported Minecraft versions (here: 26.4.1). */
public final class Compat {
    private Compat() {}

    /** Draws a whole texture of the given size into the rectangle. */
    public static void blit(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h, int textureWidth, int textureHeight) {
        g.blit(GuiPipeline.TEXTURED, id, x, y, 0f, 0f, w, h, textureWidth, textureHeight, textureWidth, textureHeight);
    }

    /** The same, multiplied with a colour. */
    public static void blit(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h, int textureWidth, int textureHeight, int color) {
        g.blit(GuiPipeline.TEXTURED, id, x, y, 0f, 0f, w, h, textureWidth, textureHeight, textureWidth, textureHeight, color);
    }

    /** Nimmt der Fläche darunter Farbe weg: je Kanal Ziel mal eins minus Bild mal {@code color} (die Vignette des Spiels). */
    public static void darken(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h, int textureWidth, int textureHeight, int color) {
        g.blit(GuiPipeline.VIGNETTE, id, x, y, 0f, 0f, w, h, textureWidth, textureHeight, textureWidth, textureHeight, color);
    }

    /** Draws one of Minecraft's nine-sliced GUI sprites into the rectangle. */
    public static void sprite(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h) {
        g.blitSprite(GuiPipeline.TEXTURED, id, x, y, w, h);
    }

    static void addHud(Identifier id, Consumer<GuiGraphicsExtractor> draw) {
        HudElementRegistry.addLast(id, draw::accept);
    }
}
