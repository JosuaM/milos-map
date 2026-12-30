package io.github.josuam.milosmap.panel;

import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.PanelTab;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Der Reiter „Hilfe“: alle Befehle zum Nachlesen, wie {@code /map help}. */
public final class HelpPanel extends PanelTab {
    public HelpPanel() {
        super("help", "milos_map.panel.help", "help");
    }

    @Override
    public void build(SidePanel panel) {
        MutableComponent help = Component.translatable("milos_map.help.all");
        panel.note(help.getString());
    }
}
