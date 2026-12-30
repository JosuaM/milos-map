package io.github.josuam.milosmap.report;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.commands.Cmd;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.share.Diagnostics;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Der Fehlerbericht: {@code /map report} und der Knopf in den Einstellungen. Beide zeigen erst, was gesendet wird. */
public final class ReportFeature implements Feature {
    /** Der Chat schließt sich nach dem Befehl und nähme einen sofort geöffneten Schirm mit: erst im nächsten Tick. */
    private boolean asked;
    private Component problem;

    @Override
    public void tick(Minecraft mc) {
        Inquiries.tick(mc);
    }

    @Override
    public void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!asked) return;
            asked = false;
            open(mc.gui.screen());
        });
    }

    /** Wartet eine Antwort, zeigt sich zuerst der Verlauf; von dort geht es auch zu einem neuen Bericht. */
    public static void open(Screen parent) {
        Minecraft.getInstance().setScreenAndShow(Inquiries.unread() > 0 ? new InquiryScreen(parent) : new ReportScreen(parent));
    }

    /** Gleich nach dem Senden gibt es kurz keinen neuen Bericht; eine Antwort lässt sich trotzdem lesen. */
    private static Component blocked() {
        return Inquiries.unread() > 0 ? null : Diagnostics.blocked();
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(Cmd.leaf("report", ctx -> {
            Component blocked = blocked();
            if (blocked != null) Diagnostics.chat(blocked);
            else asked = true;
            return 1;
        }));
    }

    @Override
    public void settings(SidePanel panel) {
        panel.button("report", "alert", "milos_map.diagnostics.button", () -> {
            problem = blocked();
            if (problem != null) panel.rebuild();
            else open(Minecraft.getInstance().gui.screen());
        });
        if (problem == null) return;
        Component shown = problem;
        panel.paragraph(shown::getString, () -> shown.getStyle().getColor() == null
                ? 0xFFFFFFFF : 0xFF000000 | shown.getStyle().getColor().getValue(), 3);
    }
}
