package io.github.josuam.milosmap.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.drawing.Toolbar;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Was mehrere Szenen an der Bedienung der Karte brauchen. */
final class Werkzeug {
    private Werkzeug() {}

    /** Die Karte merkt sich, was offen war; jede Szene fängt wieder mit leerer Karte an. */
    static void frisch(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            for (String key : new String[] {"map.panel", "map.more", "map.height.open", "map.view", "drawingMode", "drawingTool", "planTool"}) {
                Settings.setOption(key, null);
            }
        });
    }

    /** Klickt den Knopf dieser Kennung; ist das Malen noch zu, wird es erst geöffnet. */
    static void klick(ClientGameTestContext ctx, String id) {
        if (!id.equals("draw") && ctx.computeOnClient(mc -> Toolbar.button((MapScreen) mc.gui.screen(), "draw") != null)) druecke(ctx, "draw");
        druecke(ctx, id);
    }

    /** Farbe {@code i} des gerade offenen Farbfelds, das zu diesem Werkzeug gehört. */
    static void farbe(ClientGameTestContext ctx, String id, int i) {
        klick(ctx, id + ".color");
        int[] at = stelle(ctx, id + ".color");
        // Die Reihe endet links neben dem Farbfeld: neun Farben zu je 14 Punkten.
        klickAn(ctx, at[0] - 2 - (9 * 14 + 2) + 2 + i * 14 + 6, at[1] + 9);
    }

    static int[] stelle(ClientGameTestContext ctx, String id) {
        int[] at = ctx.computeOnClient(mc -> Toolbar.button((MapScreen) mc.gui.screen(), id));
        if (at == null) throw new AssertionError("No tool button " + id);
        return at;
    }

    private static void druecke(ClientGameTestContext ctx, String id) {
        int[] at = stelle(ctx, id);
        klickAn(ctx, at[0] + 10, at[1] + 10);
    }

    private static void klickAn(ClientGameTestContext ctx, double x, double y) {
        double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(x * scale, y * scale);
        ctx.waitTicks(2);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(5);
    }
}
