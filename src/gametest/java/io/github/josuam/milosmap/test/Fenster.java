package io.github.josuam.milosmap.test;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Die Fenstergröße für eine Szene. Unter Vulkan bleibt sie, wie sie ist: Das Testwerkzeug täuscht die Bildfläche nur vor, und der
 * Wechsel reißt dort die Grafikkarte mit (VK_ERROR_DEVICE_LOST, auch ohne Zutun der Mod; echtes Ziehen am Fenster tut das nicht).
 */
final class Fenster {
    private Fenster() {}

    static void size(ClientGameTestContext ctx, int width, int height) {
        if (ctx.computeOnClient(mc -> RenderSystem.getDevice().getDeviceInfo().backendName().contains("Vulkan"))) return;
        ctx.getInput().resizeWindow(width, height);
    }
}
