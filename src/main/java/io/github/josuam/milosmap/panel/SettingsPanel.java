package io.github.josuam.milosmap.panel;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import io.github.josuam.milosmap.AutoJoin;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ModLanguage;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.capture.XaeroTransfer;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.mapscreen.BiomeLayer;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.minimap.MinimapScreen;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import io.github.josuam.milosmap.share.ShareScreen;
import io.github.josuam.milosmap.update.Updater;
import io.github.josuam.milosmap.waypoints.WaypointPanel;
import io.github.josuam.milosmap.xaero.XaeroChoice;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;

/** Einstellungen nach Übersicht, Karte, Minimap, Spiel und Xaero. */
public final class SettingsPanel extends PanelTab {
    private static final int WHITE = GuiStyle.WHITE, MUTED = GuiStyle.MUTED;
    private static final String T = "milos_map.settings.tabs.";
    private static final List<String> TABS = List.of("overview", "look", "info", "minimap", "game", "xaero");
    private String tab = "overview";
    private boolean serverPickOpen;
    private CompletableFuture<XaeroChoice.Sources> scan;
    private XaeroChoice.Sources sources;
    private boolean importing;

    public SettingsPanel() { super("settings", "milos_map.panel.settings", "settings"); }

    @Override public boolean wide() { return true; }
    @Override public boolean translucent() { return true; }

    @Override public void leave(SidePanel panel) {
        scan = null;
        sources = null;
        serverPickOpen = false;
    }

    @Override public void tick(SidePanel panel) {
        if (!tab.equals("xaero")) return;
        if (scan != null && scan.isDone()) {
            sources = scan.isCompletedExceptionally() ? new XaeroChoice.Sources(false, false) : scan.join();
            scan = null;
            panel.rebuild();
        }
        if (importing != XaeroTransfer.running()) panel.rebuild();
    }

    @Override public void build(SidePanel panel) {
        List<String> tabs = new ArrayList<>(TABS);
        if (MilosMapClient.store() == null) tabs.remove("xaero");
        if (!tabs.contains(tab)) tab = "overview";
        int columns = Math.min(tabs.size(), Math.max(2, (panel.width() - 2 * PAD) / 68));
        int gap = 3, cell = (panel.width() - 2 * PAD - (columns - 1) * gap) / columns;
        for (int i = 0; i < tabs.size(); i++) {
            String id = tabs.get(i);
            panel.buttonAt("settings_" + id, null, T + id, PAD + i % columns * (cell + gap), cell,
                    () -> { tab = id; serverPickOpen = false; }, null, tab.equals(id));
            if (i % columns == columns - 1 || i + 1 == tabs.size()) panel.gap(ROW + GAP);
        }
        panel.gap(GAP);
        panel.column(Math.max(0, (panel.width() - INNER) / 2 - PAD));
        switch (tab) {
            case "look" -> look(panel);
            case "info" -> information(panel);
            case "minimap" -> minimap(panel);
            case "game" -> game(panel);
            case "xaero" -> xaero(panel);
            default -> overview(panel);
        }
        panel.column(0);
    }

    private void overview(SidePanel panel) {
        panel.toggle("mod", T + "mod", () -> Settings.enabled, () -> MilosMapClient.setEnabled(!Settings.enabled, false));
        panel.toggle("live", "milos_map.panel.live", () -> Settings.view,
                () -> MilosMapClient.setView(!Settings.view, false, false), "milos_map.panel.live_tip");
        panel.toggle("mini", "milos_map.panel.mini", () -> Settings.mini,
                () -> MilosMapClient.setMini(!Settings.mini), "milos_map.panel.mini_tip");
        if (!ServerRules.blocked(ServerRules.Block.MAP)) {
            panel.button("connect", "share", "milos_map.share.title",
                    () -> Minecraft.getInstance().setScreenAndShow(new ShareScreen(panel.screen())), null);
        }
        String language = ModLanguage.chosen();
        panel.button("language", null, SidePanel.text("milos_map.panel.language",
                SidePanel.text("milos_map.panel.language." + (language.isEmpty() ? "game" : language))),
                () -> ModLanguage.choose(ModLanguage.CHOICES.get((ModLanguage.CHOICES.indexOf(language) + 1) % ModLanguage.CHOICES.size())), null);
        if (Updater.available()) panel.toggle("auto_update", T + "auto_update", Updater::auto, () -> Updater.auto(!Updater.auto(), false));
    }

    private static void look(SidePanel panel) {
        panel.toggle("relief", "milos_map.panel.relief", Settings::relief, () -> Settings.relief(!Settings.relief()), "milos_map.panel.relief_tip");
        panel.toggle("sun_shadows", "milos_map.panel.sun_shadows", Settings::sunShadows, () -> Settings.sunShadows(!Settings.sunShadows()));
        panel.toggle("light", "milos_map.panel.light", () -> Settings.lighting, () -> { Settings.lighting = !Settings.lighting; Settings.save(); });
        features(panel, "look");
    }

    private static void information(SidePanel panel) {
        panel.halfToggle("biome_names", "milos_map.panel.biome_names", BiomeLayer::names,
                () -> Settings.setOption("biome_names", BiomeLayer.names() ? null : "on"), false);
        panel.halfToggle("biome_borders", "milos_map.panel.biome_borders", BiomeLayer::borders,
                () -> Settings.setOption("biome_borders", BiomeLayer.borders() ? null : "on"), true);
        panel.gap(ROW + GAP);
        panel.halfToggle("spawn_light", "milos_map.panel.spawn_light", Settings::spawnLight, () -> Settings.spawnLight(!Settings.spawnLight()), false);
        panel.halfToggle("height_ores", T + "ores", SettingsPanel::ores, () -> Settings.setOption("height.ores", ores() ? null : "true"), true);
        panel.gap(ROW + GAP);
        panel.halfToggle("age", "milos_map.panel.age", () -> Settings.ageView, () -> { Settings.ageView = !Settings.ageView; Settings.save(); }, false);
        panel.halfToggle("seen", "milos_map.panel.seen", Settings::seenShown,
                () -> Settings.setOption("seen", Settings.seenShown() ? null : "on"), true);
        panel.gap(ROW + GAP);
        features(panel, "map");
    }

    private static boolean ores() { return Boolean.parseBoolean(Settings.option("height.ores", "false")); }

    private static void minimap(SidePanel panel) {
        panel.toggle("minimap_on", T + "minimap", MinimapSettings::on, () -> MinimapSettings.on(!MinimapSettings.on()));
        panel.button("minimap", "target", "milosmap_minimap.settings",
                () -> Minecraft.getInstance().setScreenAndShow(new MinimapScreen(panel.screen())));
    }

    private void game(SidePanel panel) {
        panel.halfToggle("hud", "milos_map.panel.hud", () -> Settings.hud, () -> { Settings.hud = !Settings.hud; Settings.save(); }, false);
        panel.halfToggle("network", "milos_map.panel.network", () -> Settings.network, () -> { Settings.network = !Settings.network; Settings.save(); }, true);
        panel.gap(ROW + GAP);
        features(panel, "game");
        features(panel, "tasks");
        features(panel, "general");
        autoJoin(panel);
        panel.confirmed("defaults", "reset", "milos_map.panel.defaults", Settings::resetToDefaults);
    }

    private void xaero(SidePanel panel) {
        importing = XaeroTransfer.running();
        if (importing) {
            panel.confirmed("xaero_cancel", "stop", "milos_map.xaero.cancel_question", XaeroTransfer::cancel);
            panel.note(MilosMapClient.renderLine().getString());
        } else {
            if (sources == null && scan == null) scan = XaeroChoice.sources();
            if (sources != null && sources.all()) panel.button("import", "import", "milos_map.xaero.button",
                    () -> XaeroChoice.ask(panel.screen(), sources), null);
            if (sources != null && !sources.all()) panel.note(SidePanel.text("milos_map.xaero.scope.none"));
        }
        WaypointPanel.xaero(panel);
    }

    private static void features(SidePanel panel, String section) {
        Features.each(feature -> {
            if (feature.settingsSection().equals(section)) feature.settings(panel);
        });
    }

    /** „Beim Start verbinden“: einmal nach dem Start auf diesen Server oder in diese Welt; von Haus aus aus. */
    private void autoJoin(SidePanel panel) {
        String chosen = Settings.autojoin.isEmpty() ? SidePanel.text("milos_map.settings.off") : AutoJoin.label(Settings.autojoin);
        int mark = panel.mark();
        panel.button("autojoin", null, SidePanel.text("milos_map.panel.autojoin", chosen), () -> {
            serverPickOpen = !serverPickOpen;
            panel.rebuild();
        }, null);
        if (!serverPickOpen || panel.mark() == mark) return;
        serverRow(panel, "", SidePanel.text("milos_map.settings.off"));
        for (AutoJoin.Server server : AutoJoin.servers()) {
            serverRow(panel, server.address(), AutoJoin.isWorld(server.address()) ? server.name()
                    : server.name().isEmpty() ? server.address() : server.name() + " · " + server.address());
        }
    }

    private void serverRow(SidePanel panel, String address, String name) {
        boolean chosen = Settings.autojoin.equalsIgnoreCase(address);
        panel.row("autojoin_" + address, PAD + 8, INNER - 8, ROW, (g, left, top, w, hovered) -> {
            GuiStyle.inset(g, left, top, w, ROW, hovered, chosen);
            panel.center(g, panel.font().plainSubstrByWidth(name, w - 8), left, top + 6, w, chosen ? WHITE : MUTED);
        }, f -> {
            AutoJoin.set(address);
            serverPickOpen = false;
            panel.rebuild();
        }, null);
        panel.gap(ROW + GAP);
    }

}
