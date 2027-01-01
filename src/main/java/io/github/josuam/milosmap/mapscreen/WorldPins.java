package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.Settings;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

/** Kleine, auf die Spielwelt projizierte Zeichen für Kartenobjekte. */
public final class WorldPins {
    private WorldPins() {}

    private static String key(String kind, String id) {
        return "world." + kind + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean visible(String kind, String id, boolean own) {
        return "on".equals(Settings.option(key(kind, id), own ? "on" : "off"));
    }

    public static void flip(String kind, String id, boolean own) {
        Settings.setOption(key(kind, id), visible(kind, id, own) ? "off" : "on");
    }

    public static void draw(GuiGraphicsExtractor g, Vec3 at, String icon, int color) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var camera = mc.gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        var forward = camera.forwardVector();
        if ((at.x - eye.x) * forward.x() + (at.y - eye.y) * forward.y() + (at.z - eye.z) * forward.z() < 0.2) return;
        Vec3 point = mc.gameRenderer.projectPointToScreen(at);
        int x = (int) ((point.x + 1) * g.guiWidth() / 2), y = (int) ((1 - point.y) * g.guiHeight() / 2);
        if (x < -12 || y < -12 || x > g.guiWidth() + 12 || y > g.guiHeight() + 12) return;
        Icons.draw(g, icon, x - 5, y - 5, 12, 0xFF101010);
        Icons.draw(g, icon, x - 6, y - 6, 12, color);
    }
}
