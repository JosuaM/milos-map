package io.github.josuam.milosmap.finder;

import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Die Funde als Block-Symbole auf der Karte und, wenn angehakt, an ihrer Stelle in der Welt. Kein Wegpunkt, nur Anzeige; an
 * den Server geht nichts.
 */
final class FinderMarks {
    private static final int MOST = 200, GOLD = 0xFFFFC020;
    /** So nah an der Bildmitte trägt eine Markierung in der Welt Name und Entfernung (Bildpunkte). */
    private static final double AIM = 30;

    private static final Cached<List<FindStore.Find>> MARKED = new Cached<>();

    private FinderMarks() {}

    private static List<FindStore.Find> listed(MapView view) {
        if (!FinderWindow.open() || !(view instanceof MapScreen screen)) return List.of();
        return FinderFeature.boxes(screen.search().text().strip(), FinderWindow.history());
    }

    static void map(GuiGraphicsExtractor g, MapView view) {
        String layer = Names.dimensionOf(view.layer());
        int drawn = 0;
        for (FindStore.Find f : listed(view)) {
            if (!f.dimension().equals(layer)) continue;
            double[] at = view.place(f.x() + 0.5, f.y(), f.z() + 0.5);
            if (at[0] < -8 || at[1] < -8 || at[0] > view.width() + 8 || at[1] > view.height() + 8) continue;
            icon(g, FinderIcons.block(f.block()), (float) at[0], (float) at[1]);
            if (!f.stands()) Icons.draw(g, "clear", (int) at[0] - 3, (int) at[1] - 3, 7, GuiStyle.BAD);
            if (++drawn >= MOST) break;
        }
        FindStore.Find chosen = FinderFeature.chosen;
        if (chosen == null || !chosen.dimension().equals(layer)) return;
        double[] at = view.place(chosen.x() + 0.5, chosen.y(), chosen.z() + 0.5);
        int x = (int) Math.round(at[0]), y = (int) Math.round(at[1]);
        g.outline(x - 8, y - 8, 16, 16, 0xFF000000);
        g.outline(x - 7, y - 7, 14, 14, GOLD);
    }

    /** Der Name unter der Maus, solange sie nicht über dem Fenster steht. */
    static void tooltip(GuiGraphicsExtractor g, MapScreen screen, int mx, int my) {
        if (screen.covered(mx, my) || screen.search().contains(mx, my)) return;
        String layer = Names.dimensionOf(screen.layer());
        int seen = 0;
        for (FindStore.Find f : listed(screen)) {
            if (!f.dimension().equals(layer)) continue;
            double[] at = screen.place(f.x() + 0.5, f.y(), f.z() + 0.5);
            if (Math.abs(at[0] - mx) <= 6 && Math.abs(at[1] - my) <= 6) {
                GuiStyle.tooltip(g, screen.font(), FinderFeature.title(f), mx + 8, my + 8, screen.width(), screen.height());
                return;
            }
            if (++seen >= MOST) return;
        }
    }

    private static void icon(GuiGraphicsExtractor g, ItemStack stack, float x, float y) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(0.75f, 0.75f);
        g.item(stack, -8, -8);
        g.pose().popMatrix();
    }

    static void world(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        FindStore store = FinderFeature.store();
        if (store == null || mc.player == null || mc.level == null) return;
        List<FindStore.Find> marked = MARKED.get(store::marked, store, store.revision());
        if (marked.isEmpty()) return;
        String dimension = FinderFeature.dimension(mc.level);
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        var forward = camera.forwardVector();
        int width = g.guiWidth(), height = g.guiHeight();
        for (FindStore.Find f : marked) {
            if (!f.dimension().equals(dimension)) continue;
            Vec3 at = new Vec3(f.x() + 0.5, f.y() + 0.5, f.z() + 0.5);
            if ((at.x - eye.x) * forward.x() + (at.y - eye.y) * forward.y() + (at.z - eye.z) * forward.z() < 0.2) continue;
            Vec3 screen = mc.gameRenderer.projectPointToScreen(at);
            float x = (float) ((screen.x + 1) / 2 * width), y = (float) ((1 - screen.y) / 2 * height);
            if (x < -20 || y < -20 || x > width + 20 || y > height + 20) continue;
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(0.75f, 0.75f);
            g.outline(-10, -10, 20, 20, GOLD);
            g.item(FinderIcons.block(f.block()), -8, -8);
            g.pose().popMatrix();
            if (Math.hypot(x - width / 2.0, y - height / 2.0) < AIM) label(g, mc.font, f, x, y + 9, mc.player.position().distanceTo(at));
        }
    }

    private static void label(GuiGraphicsExtractor g, Font font, FindStore.Find f, float x, float y, double away) {
        String words = FinderFeature.name(f) + " · " + Math.round(away) + " m";
        int w = font.width(words);
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(0.75f, 0.75f);
        g.fill(-w / 2 - 2, 0, w / 2 + 3, 10, 0x80000000);
        g.text(font, words, -w / 2, 1, 0xFFFFFFFF);
        g.pose().popMatrix();
    }
}
