package io.github.josuam.milosmap.search;

import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * Die Suche ohne Karte: dasselbe Feld unten links wie auf der Karte, dahinter bleibt das Spiel sichtbar. Ein Ort oder
 * eine Base öffnet die Karte dort; ein Spieler seine Mitgliedskarte und, wenn er oder seine Base bekannt ist, die Karte dort.
 */
public final class SearchScreen extends CompatScreen implements MapSearch.Surface {
    private final MapSearch search = new MapSearch(this);
    /** Die Taste, die die Suche öffnete, soll nicht im Feld landen. */
    private boolean swallowChar = true;

    public SearchScreen() {
        super(Component.translatable("key.milos_map.search"));
    }

    public MapSearch search() {
        return search;
    }

    @Override
    protected void init() {
        EditBox field = search.build(font);
        addWidget(field);
        setFocused(field);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Das Spiel bleibt klar zu sehen, ohne Abdunkeln. */
    @Override
    public void extractBackground(GuiGraphicsExtractor g) {}

    @Override
    public void tick() {
        // Eine gehaltene Taste liefert nur beim ersten Druck ein Zeichen: danach darf alles ins Feld.
        swallowChar = false;
        search.tick();
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mx, int my) {
        search.drawBox(g, mx, my);
        drawWidget(g, search.field());
        search.drawList(g, font, mx, my);
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if (swallowChar) {
            swallowChar = false;
            return true;
        }
        return super.charTyped(e);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_NUMPADENTER) {
            search.enter();
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (search.click(e.x(), e.y())) return true;
            if (!search.contains(e.x(), e.y())) {
                onClose();
                return true;
            }
        }
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public Screen screen() {
        return this;
    }

    @Override
    public void jumpTo(String dimension, int x, int z) {
        if (MilosMapClient.store() == null) return;
        MapScreen map = new MapScreen();
        Minecraft.getInstance().setScreenAndShow(map);
        map.jumpTo(dimension, x, z);
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public int[] middle() {
        var player = Minecraft.getInstance().player;
        return player == null ? new int[2] : new int[] {player.getBlockX(), player.getBlockZ()};
    }

    /** Beim Tippen nicht von selbst zur Karte springen. */
    @Override
    public boolean autoJump() {
        return false;
    }
}
