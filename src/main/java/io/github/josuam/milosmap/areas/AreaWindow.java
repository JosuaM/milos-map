package io.github.josuam.milosmap.areas;

import io.github.josuam.milosmap.feature.MapView;

/** Das Fenster rechts mit den Angaben zu einem Gebiet; die Werkzeuge rufen es nach dem Markieren auf. */
final class AreaWindow {
    private AreaWindow() {}

    static void show(MapView view, String areaId) {
        view.open(AreaPanel.ID);
        view.rebuild();
    }
}
