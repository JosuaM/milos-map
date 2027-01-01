package io.github.josuam.milosmap.panel;

import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.PanelTab;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Der Reiter „Hilfe“: alle Befehle zum Nachlesen, wie {@code /map help}. */
public final class HelpPanel extends PanelTab {
    private String topic = "start";

    public HelpPanel() {
        super("help", "milos_map.panel.help", "help");
    }

    @Override
    public void build(SidePanel panel) {
        for (String id : new String[]{"start", "map", "sets", "xaero", "commands"}) {
            panel.button("help_" + id, "help", "milos_map.help.topic." + id, () -> {
                topic = id;
                panel.rebuild();
            });
        }
        if (topic.equals("commands")) {
            panel.note(Component.translatable("milos_map.help.all").getString());
            return;
        }
        panel.note(Component.translatable("milos_map.help.tip." + topic).getString());
        if (topic.equals("start") || topic.equals("xaero")) {
            panel.button("help_settings", "settings", "milos_map.panel.settings", () -> panel.show("settings"));
        }
    }
}
