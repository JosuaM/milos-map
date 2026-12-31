package io.github.josuam.milosmap.panel;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.AutoJoin;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ModLanguage;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.help.HelpFeature;
import io.github.josuam.milosmap.mapscreen.BiomeLayer;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.share.ShareScreen;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.core.Worlds;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.PanelTab;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;

/** Der Reiter „Einstellungen“ samt Höhenschichten. Weitere Abschnitte kommen aus {@code Feature.settings}. */
public final class SettingsPanel extends PanelTab {
    private static final int WHITE = GuiStyle.WHITE, MUTED = GuiStyle.MUTED;

    /** Whether the list of servers to join at the start is open under its button. */
    private boolean serverPickOpen;
    /**
     * Heights on the sliders that do not apply yet: they do when the slider is let go (or the section is left), because every
     * pair of heights the map sees gets a layer of its own.
     */
    private Integer pendingFrom, pendingTo;

    private static final List<String> SECTIONS = List.of("map", "height", "game", "tasks", "general");
    /** Die Suche über den Einstellungen und wonach zuletzt gebaut wurde. */
    private String query = "", built = "";
    private EditBox searchBox;

    public SettingsPanel() {
        super("settings", "milos_map.panel.settings", "settings");
    }

    @Override
    public void leave(SidePanel panel) {
        serverPickOpen = false;
        query = built = "";
        applyHeights();
    }

    @Override
    public void released(SidePanel panel) {
        applyHeights();
    }

    private void applyHeights() {
        if (pendingFrom == null && pendingTo == null) return;
        if (ceiling()) {
            if (pendingTo != null) Settings.netherY = pendingTo;
            // Auch wenn nur „bis“ verschoben wurde: „von“ bleibt darunter.
            Settings.netherFrom = Math.max(0, Math.min(pendingFrom != null ? pendingFrom : Settings.netherFrom, Settings.netherY - 1));
        } else {
            if (pendingTo != null) Settings.sliceTo = pendingTo;
            if (pendingFrom != null) Settings.sliceFrom = Math.min(pendingFrom, Settings.sliceTo - 1);
            if (Settings.sliceTo <= Settings.sliceFrom) Settings.sliceTo = Settings.sliceFrom + 1;
        }
        pendingFrom = pendingTo = null;
        MilosMapClient.pickLayer(null);
        Settings.save();
    }

    private static boolean ceiling() {
        var level = Minecraft.getInstance().level;
        return level != null && level.dimensionType().hasCeiling();
    }

    @Override
    public boolean wide() { return true; }

    @Override
    public boolean translucent() { return true; }

    @Override
    public void tick(SidePanel panel) {
        if (query.equals(built)) return;
        panel.rebuild();
        // Das Feld ist neu: hinein tippt man weiter.
        panel.screen().setFocused(searchBox);
    }

    @Override
    public void build(SidePanel panel) {
        built = query;
        searchBox = panel.box("milos_map.panel.find", query, 40, panel.x((panel.width() - INNER) / 2), INNER, t -> query = t);
        panel.field(searchBox);
        panel.gap(ROW + 2 * GAP);
        // So viele Spalten wie passen; jeder Abschnitt kommt in die bisher kürzeste.
        int columns = Math.max(1, Math.min(SECTIONS.size(), (panel.width() - PAD) / (INNER + PAD)));
        int left = (panel.width() - columns * (INNER + PAD) - PAD) / 2;
        int[] ends = new int[columns];
        Arrays.fill(ends, panel.y());
        boolean any = false;
        for (String section : SECTIONS) {
            if (section.equals("height") && Minecraft.getInstance().level == null) continue;
            int column = 0;
            for (int i = 1; i < columns; i++) if (ends[i] < ends[column]) column = i;
            panel.column(left + column * (INNER + PAD));
            panel.moveTo(ends[column]);
            String title = "milos_map.panel.section." + section;
            boolean whole = SidePanel.text(title).toLowerCase(Locale.ROOT).contains(query.strip().toLowerCase(Locale.ROOT));
            panel.filter(whole ? "" : query);
            int mark = panel.mark();
            panel.heading(title);
            int empty = panel.mark();
            section(panel, section);
            if (panel.mark() == empty) {
                panel.rollback(mark);
                continue;
            }
            any = true;
            panel.gap(2 * GAP);
            ends[column] = panel.y();
        }
        panel.filter("");
        panel.column(0);
        panel.moveTo(Arrays.stream(ends).max().orElse(0));
        if (!any) panel.note(SidePanel.text("milos_map.panel.find_nothing"));
    }

    private void section(SidePanel panel, String section) {
        switch (section) {
            case "map" -> {
                modSwitches(panel);
                panel.toggle("relief", "milos_map.panel.relief", Settings::relief, () -> Settings.relief(!Settings.relief()),
                        "milos_map.panel.relief_tip");
                panel.toggle("sun_shadows", "milos_map.panel.sun_shadows", Settings::sunShadows, () -> Settings.sunShadows(!Settings.sunShadows()));
                panel.toggle("light", "milos_map.panel.light", () -> Settings.lighting, () -> { Settings.lighting = !Settings.lighting; Settings.save(); },
                        "milos_map.panel.light_tip");
                panel.toggle("biome_names", "milos_map.panel.biome_names", BiomeLayer::names,
                        () -> Settings.setOption("biome_names", BiomeLayer.names() ? null : "on"));
                panel.toggle("biome_borders", "milos_map.panel.biome_borders", BiomeLayer::borders,
                        () -> Settings.setOption("biome_borders", BiomeLayer.borders() ? null : "on"));
                panel.toggle("spawn_light", "milos_map.panel.spawn_light", Settings::spawnLight, () -> Settings.spawnLight(!Settings.spawnLight()),
                        "milos_map.panel.spawn_light_tip");
                panel.toggle("age", "milos_map.panel.age", () -> Settings.ageView, () -> { Settings.ageView = !Settings.ageView; Settings.save(); }, "milos_map.panel.age_tip");
                panel.toggle("seen", "milos_map.panel.seen", Settings::seenShown,
                        () -> Settings.setOption("seen", Settings.seenShown() ? null : "on"), "milos_map.panel.seen_tip");
                features(panel, section);
                if (MilosMapClient.store() != null && !ServerRules.blocked(ServerRules.Block.MAP)) {
                    // Was sonst keinen eigenen Knopf mehr hat: der Verlauf und die Bereiche.
                    panel.button("history", "age", "milosmap_trail.title", () -> panel.screen().open("trail"), null);
                    panel.button("areas", "area", "milos_map.panel.areas", () -> {
                        PicturePanel.askAreas();
                        panel.screen().open("picture");
                    }, null);
                }
            }
            case "height" -> layers(panel);
            case "game" -> {
                panel.toggle("hud", "milos_map.panel.hud", () -> Settings.hud, () -> { Settings.hud = !Settings.hud; Settings.save(); },
                        "milos_map.panel.hud_tip");
                features(panel, section);
            }
            case "tasks" -> features(panel, section);
            default -> general(panel);
        }
    }

    private static void features(SidePanel panel, String section) {
        Features.each(feature -> {
            if (feature.settingsSection().equals(section)) feature.settings(panel);
        });
    }

    private void general(SidePanel panel) {
        if (!Settings.enabled) {
            panel.button("on", "power", "milos_map.panel.on", () -> {
                MilosMapClient.setEnabled(true);
                panel.rebuild();
            }, null);
        }
        share(panel);
        String language = ModLanguage.chosen();
        panel.button("language", null, SidePanel.text("milos_map.panel.language",
                SidePanel.text("milos_map.panel.language." + (language.isEmpty() ? "game" : language))), () -> {
            ModLanguage.choose(ModLanguage.CHOICES.get((ModLanguage.CHOICES.indexOf(language) + 1) % ModLanguage.CHOICES.size()));
            panel.rebuild();
        }, null);
        autoJoin(panel);
        panel.toggle("network", "milos_map.panel.network", () -> Settings.network, () -> { Settings.network = !Settings.network; Settings.save(); },
                "milos_map.panel.network_tip");
        panel.toggle("messung", "milos_map.panel.messung", () -> Settings.messung, () -> { Settings.messung = !Settings.messung; Settings.save(); },
                "milos_map.panel.messung_tip");
        // Der Hilferuf geht an die Mitglieder: ohne verbundene Karte gibt es keine.
        if (!SharedMap.active()) panel.disabled("help_call", "milos_map.panel.help_call", "milos_map.panel.needs_map");
        else panel.toggle("help_call", "milos_map.panel.help_call", HelpFeature::enabled,
                () -> Settings.setOption("help", HelpFeature.enabled() ? "off" : null), "milos_map.panel.help_call_tip");
        features(panel, "general");
        panel.button("defaults", "reset", "milos_map.panel.defaults", () -> {
            Settings.resetToDefaults();
            pendingFrom = pendingTo = null;
            panel.rebuild();
        }, null);
        if (Settings.enabled) {
            panel.confirmed("off", "power", "milos_map.panel.off", () -> {
                MilosMapClient.setEnabled(false);
                panel.screen().onClose();
            });
        }
    }

    /** Verbinden und Teilen, mit dem Punkt für den Zustand der Verbindung. */
    private static void share(SidePanel panel) {
        if (ServerRules.blocked(ServerRules.Block.MAP)) return;
        int mark = panel.mark();
        panel.button("connect", "share", "milos_map.share.title",
                () -> Minecraft.getInstance().setScreenAndShow(new ShareScreen(panel.screen())), null);
        if (panel.mark() == mark) return; // von der Suche in den Einstellungen ausgeblendet
        panel.gap(-ROW - GAP);
        panel.row("connect_dot", PAD + INNER - ROW, ROW, ROW, (g, left, top, w, hovered) -> GuiStyle.connectionDot(g, left, top), null, null);
        panel.gap(ROW + GAP);
    }

    /** Ob die Mod hier überhaupt eine Karte führt, wie sparsam und für welche Welt. */
    private void modSwitches(SidePanel panel) {
        panel.toggle("live", "milos_map.panel.live", () -> Settings.view, () -> {
            boolean on = !Settings.view;
            MilosMapClient.setView(on, false);
            // Ohne Karte gibt es auf diesem Schirm nichts mehr zu zeigen.
            if (!on) panel.screen().onClose();
        }, "milos_map.panel.live_tip");
        panel.toggle("mini", "milos_map.panel.mini", () -> Settings.mini, () -> {
            MilosMapClient.setMini(!Settings.mini);
            panel.rebuild();
        }, "milos_map.panel.mini_tip");
        if (Minecraft.getInstance().getCurrentServer() == null) return;
        panel.toggle("own_world", "milos_map.panel.own_world", () -> MilosMapClient.worldKey().startsWith(Worlds.OTHER), () -> {
            MilosMapClient.chooseWorld(!MilosMapClient.worldKey().startsWith(Worlds.OTHER));
            // Die offene Karte ist die der bisherigen Welt.
            panel.screen().onClose();
        }, "milos_map.panel.own_world_tip");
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

    private void layers(SidePanel panel) {
        boolean ceiling = ceiling();
        // Where you are: the roof or what is below it; without a ceiling the surface or a slice between two heights.
        boolean roof = Names.isRoof(MilosMapClient.viewedLayer());
        boolean lower = ceiling ? !roof : Settings.slice;
        panel.note(SidePanel.text("milos_map.panel.height_note"));
        panel.choice("upper", ceiling ? "milos_map.panel.roof" : "milos_map.panel.surface_view",
                ceiling ? roof : !Settings.slice, () -> choose(panel, ceiling, false), false);
        panel.choice("lower", ceiling ? "milos_map.panel.below" : "milos_map.panel.slice",
                lower, () -> choose(panel, ceiling, true), true);
        panel.gap(ROW + GAP);
        if (lower) {
            var level = Minecraft.getInstance().level;
            int bottom = ceiling || level == null ? 0 : level.getMinY();
            int top = ceiling || level == null ? 127 : level.getMinY() + level.getHeight() - 1;
            heightSlider(panel, "nether_y", "milos_map.panel.height_to", () -> pendingTo != null ? pendingTo : ceiling ? Settings.netherY : Settings.sliceTo,
                    bottom + 5, top, v -> pendingTo = v);
            heightSlider(panel, "height_from", "milos_map.panel.height_from", () -> pendingFrom != null ? pendingFrom : ceiling ? Settings.netherFrom : Settings.sliceFrom,
                    bottom, top - 1, v -> pendingFrom = v);
        }
    }

    private void choose(SidePanel panel, boolean ceiling, boolean lower) {
        if (ceiling) {
            var level = Minecraft.getInstance().level;
            String dim = level.dimension().identifier().toString();
            String wanted = lower ? Names.rangeLayer(dim, Settings.netherFrom <= 0 ? null : Settings.netherFrom, Settings.netherY)
                    : Names.roofLayer(dim);
            // Die Ebene, auf der du stehst, folgt dir wieder; die andere bleibt, bis du wechselst.
            MilosMapClient.pickLayer(wanted.equals(MilosMapClient.currentLayer()) ? null : wanted);
        } else {
            Settings.slice = lower;
            Settings.save();
            MilosMapClient.pickLayer(null);
        }
        panel.rebuild();
    }

    private void heightSlider(SidePanel panel, String id, String key, IntSupplier shown, int least, int most, IntConsumer change) {
        int span = Math.max(1, most - least);
        panel.slider(id, () -> SidePanel.text(key, shown.getAsInt()), (shown.getAsInt() - least) / (double) span, f -> change.accept(least + (int) Math.round(f * span)));
    }
}
