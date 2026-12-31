package io.github.josuam.milosmap.panel;

import io.github.josuam.milosmap.areas.AreaPanel;
import io.github.josuam.milosmap.drawing.BoardPanel;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.finder.FinderPanel;
import io.github.josuam.milosmap.inbox.InboxPanel;
import io.github.josuam.milosmap.tasks.DeathsPanel;
import io.github.josuam.milosmap.tasks.TaskPanel;
import io.github.josuam.milosmap.trail.TrailPanel;
import io.github.josuam.milosmap.waypoints.WaypointPanel;
import java.util.List;

/** Die Reiter des Kartenschirms in der Reihenfolge der Symbolleiste. */
public final class Tabs {
    private Tabs() {}

    public static List<PanelTab> create() {
        return List.of(new WaypointPanel(), new TaskPanel(), new InboxPanel(), new TrailPanel(), new FinderPanel(), new DeathsPanel(), new BoardPanel(), new AreaPanel(),
                new AdminPanel(),
                new PicturePanel(), new SettingsPanel(), new HelpPanel());
    }
}
