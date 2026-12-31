package io.github.josuam.milosmap.feature;

import com.google.gson.JsonObject;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.core.Sender;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * Ein Teil der Mod, der sich an festen Stellen einhängt, ohne dass dafür gemeinsame Dateien geändert werden. Alle stehen in
 * {@link Features}. Alles außer {@link #init} und {@link #commands} läuft nur, solange die Mod eingeschaltet ist; alles auf
 * dem Spielthread. Die Mod bleibt dabei rein beobachtend: nie Eingaben, Bewegung oder Pakete an den Minecraft-Server.
 */
public interface Feature {
    /** Einmal beim Start des Spiels (Ereignisse anmelden). */
    default void init() {}

    default void tick(Minecraft mc) {}

    /** Befehle unter {@code /map}; Bausteine in {@code commands/Cmd}. Vollständige Teilbäume anhängen. */
    default void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {}

    /** Ein Abschnitt in den Einstellungen. */
    default void settings(SidePanel panel) {}

    /** Unter welcher Überschrift {@link #settings} steht: „map“, „game“, „tasks“ oder „general“. */
    default String settingsSection() { return "general"; }

    /** Einträge im Rechtsklick-Menü der Karte. */
    default void menu(MapMenu menu, MapPoint at, MapView view) {}

    /** Eine Ebene auf der Karte, unter Spielerköpfen und Seitenfeld. */
    default void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {}

    /** Über allem auf der Karte: eigene Knöpfe, Symbole, Hinweise. */
    default void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {}

    /** Liegt hier ein eigener Knopf? Er hat dann Vorrang vor Spielerköpfen darunter. */
    default boolean overButton(MapView view, double x, double y) { return false; }

    /** {@code true}: der Klick gehört dieser Funktion; die Karte bewegt sich dann nicht, Ziehen und Loslassen kommen auch hierher. */
    default boolean mousePressed(MapView view, MouseButtonEvent event) { return false; }

    default void mouseDragged(MapView view, MouseButtonEvent event) {}

    default void mouseReleased(MapView view, MouseButtonEvent event) {}

    default boolean keyPressed(MapView view, KeyEvent event) { return false; }

    /** Ein Linksklick auf die Karte ohne Ziehen; {@code true}: er gehört dieser Funktion. */
    default boolean clicked(MapView view, double x, double y) { return false; }

    /** Im Spiel, ohne offenen Schirm (angepinnte Aufgaben etwa); auch im Mini-Modus. */
    default void hud(GuiGraphicsExtractor g) {}

    /** Ein Kartenserver mit Protokoll 4 hat die Verbindung angenommen. */
    default void connected(Sender.Welcome welcome) {}

    default void disconnected() {}

    /** Die Verbindung wird gleich absichtlich geschlossen: Was noch wartet, jetzt senden. */
    default void stopping() {}

    /** Ein Objekt der Karte wurde neu, geändert oder gelöscht ({@code objektNeu}); {@code Members.objects()} ist schon aktuell. */
    default void object(JsonObject event) {}
}
