package io.github.josuam.milosmap.mapscreen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Minecraft 26.4.1: the mouse position comes with the graphics object. */
public abstract class CompatScreen extends Screen {
    protected CompatScreen(Component title) {
        super(title);
    }

    /**
     * Ein Neuaufbau (neuer Stand vom Kartenserver, andere Fenstergröße) nimmt sonst den Fokus: Die nächsten Buchstaben wären
     * Tasten der Karte statt Text im Feld.
     */
    @Override
    protected void rebuildWidgets() {
        EditBox typing = getFocused() instanceof EditBox box ? box : null;
        int before = typing == null ? 0 : sameBefore(typing);
        super.rebuildWidgets();
        if (typing == null || getFocused() instanceof EditBox) return;
        for (GuiEventListener child : children()) {
            if (child instanceof EditBox box && box.getMessage().equals(typing.getMessage()) && before-- == 0) {
                setFocused(box);
                box.setCursorPosition(typing.getCursorPosition());
                box.setHighlightPos(box.getCursorPosition());
                return;
            }
        }
    }

    /** Wie viele Felder mit derselben Beschriftung vor diesem stehen. */
    private int sameBefore(EditBox field) {
        int count = 0;
        for (GuiEventListener child : children()) {
            if (child == field) break;
            if (child instanceof EditBox box && box.getMessage().equals(field.getMessage())) count++;
        }
        return count;
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor g) {
        drawScreen(g, g.mouseX(), g.mouseY());
    }

    protected abstract void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY);

    /** Buttons and other widgets of the screen. Call from {@link #drawScreen}. */
    protected final void drawWidgets(GuiGraphicsExtractor g) {
        super.extractRenderState(g);
    }

    /** A single widget at this place in the drawing order. Call from {@link #drawScreen}. */
    protected final void drawWidget(GuiGraphicsExtractor g, Renderable widget) {
        widget.extractRenderState(g);
    }
}
