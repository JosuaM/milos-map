package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.share.core.Maps;
import io.github.josuam.milosmap.share.core.Worlds;
import io.github.josuam.milosmap.update.Updater;
import io.github.josuam.milosmap.share.core.Line;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/**
 * „Verbinden“ (3-Punkte-Menü und {@code /map connect}): die Zeile des Kartenservers, der Vorschlag darunter, der Schalter, die
 * Lage, die neueste Version und alles, was geteilt wird. Team und Mitglieder sehen dasselbe.
 */
public final class ShareScreen extends CompatScreen {
    private static final String T = "milos_map.share.";
    /** So viele der ersten Schalter wirken nur mit einem Kartenserver. */
    private static final int SERVER_OPTIONS = 4;
    private final Screen parent;
    private EditBox field;
    private Button toggle;
    private Component problem;
    /** Was beim letzten Aufbau galt: ändert es sich, wird neu gebaut. */
    private String built = "";
    private boolean offered, sure, details;
    /** Kurze Meldung dort, wo sonst die Lage steht: was der letzte Klick bewirkt hat. */
    private Component told;
    private long toldUntil;
    private int statusY, explainY;
    private static int nextArea;

    public ShareScreen() {
        this(null);
    }

    public ShareScreen(Screen parent) {
        super(Component.translatable("milos_map.share.title"));
        this.parent = parent;
    }

    private int boxWidth() {
        return Math.min(320, width - 20);
    }

    private List<String> statusRows() {
        boolean fresh = told != null && System.currentTimeMillis() < toldUntil;
        List<String> rows = wrap((problem != null ? problem : fresh ? told : ShareClient.status()).getString(), boxWidth());
        // Solange es keine Zeile und keinen Vorschlag gibt: warum die Suche nichts fand.
        if (!offered && ShareConfig.line.isBlank() && problem == null && ShareClient.currentServer() != null) {
            rows.addAll(wrap(Component.translatable("milos_map.discover.state", Discovery.whyText()).getString(), boxWidth()));
        }
        return rows;
    }

    /** Was die Höhe der Seite bestimmt. */
    private String shape() {
        return (Discovery.offer() != null) + " " + statusRows().size() + " " + Updater.newer() + " " + ShareClient.maps().size() + " " + areas().size();
    }

    private static List<Worlds.Area> areas() {
        Worlds.World world = ShareClient.currentMapWorld();
        return world == null ? List.of() : world.areas();
    }

    @Override
    protected void init() {
        offered = Discovery.offer() != null;
        built = shape();
        int w = boxWidth(), x = (width - w) / 2;
        List<Button.Builder> options = options();
        int status = Math.min(statusRows().size(), Math.max(2, (height - 216) / 10));
        List<String> explain = wrap(Component.translatable(T + "explain").getString(), w);
        int used = 12 + 24 + (offered ? 24 : 0) + 24 + status * 10 + 4 + (options.size() + 1) / 2 * 22 + 34;
        boolean explained = details && height - used > explain.size() * 10 + 12;
        int y = Math.max(2, (height - used - (explained ? explain.size() * 10 + 6 : 0)) / 2) + 12;
        explainY = explained ? y : -1;
        if (explained) y += explain.size() * 10 + 6;

        String typed = field == null ? "" : field.getValue();
        field = new EditBox(font, x, y, w, 20, Component.translatable(T + "field"));
        field.setMaxLength(512);
        field.setValue(typed);
        hideKey(field);
        Line saved = Line.parse(ShareConfig.line);
        field.setHint(saved == null ? Component.translatable(T + "field.empty")
                : Component.translatable(T + "field.saved", saved.label()));
        addRenderableWidget(field);
        y += 24;
        String[] offer = Discovery.offer();
        if (offer != null) {
            addRenderableWidget(Button.builder(primary(Component.translatable("milos_map.discover.website", offer[2])), b -> {
                Discovery.join(offer[0], offer[1]);
                onClose();
            }).bounds(x, y, w, 20).build());
            y += 24;
        }
        toggle = addRenderableWidget(Button.builder(label(), b -> flip()).bounds(x, y, w - 122, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(T + "what"), b -> {
            details = !details;
            rebuildWidgets();
        }).bounds(x + w - 120, y, 120, 20).tooltip(Tooltip.create(Component.translatable(T + "explain"))).build());
        y += 24;
        statusY = y;
        y += status * 10 + 4;
        for (int i = 0; i < options.size(); i++) {
            Button button = addRenderableWidget(options.get(i).bounds(x + (i % 2) * (w / 2 + 1), y + i / 2 * 22, w / 2 - 1, 20).build());
            // Standort, Höhlen, Tempo und Gebietsrahmen gibt es erst mit einem Kartenserver.
            if (i < SERVER_OPTIONS && ShareConfig.line.isBlank()) button.active = false;
        }
        int bottom = Math.min(height - 22, y + (options.size() + 1) / 2 * 22 + 4);
        String newer = Edition.CURSEFORGE ? null : Updater.newer(); // CurseForge: kein Knopf, die App aktualisiert
        if (newer != null) {
            addRenderableWidget(Button.builder(Component.translatable(T + "update", newer), b -> Updater.install()).bounds(x, bottom, w / 2 - 1, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable(T + "done"), b -> onClose())
                .bounds(newer != null ? x + w / 2 + 1 : width / 2 - 60, bottom, newer != null ? w / 2 - 1 : 120, 20).build());
    }

    /** Die kleinen Schalter, zwei nebeneinander. */
    private List<Button.Builder> options() {
        List<Button.Builder> options = new ArrayList<>();
        options.add(option(state("position", ShareConfig.position), () -> ShareClient.showPosition(!ShareConfig.position)).tooltip(tip("position")));
        options.add(option(state("caves", ShareConfig.caves), () -> {
            ShareConfig.caves = !ShareConfig.caves;
            ShareConfig.save();
        }).tooltip(tip("caves")));
        options.add(option(Component.translatable("milos_map.panel.tempo", Component.translatable("milos_map.panel.tempo." + ShareConfig.tempo)),
                ShareClient::cycleTempo).tooltip(tip("tempo")));
        options.add(option(state("areas", MapScreen.areaFrames()), () -> Settings.setOption("areas.frames", MapScreen.areaFrames() ? null : "on")).tooltip(tip("areas")));
        options.add(option(state("live", Settings.view), () -> {
            boolean on = !Settings.view;
            MilosMapClient.setView(on, false);
            tell(Component.translatable(on ? "milos_map.msg.view_on" : "milos_map.msg.view_off"));
        }).tooltip(tip("live")));
        options.add(option(state("mini", Settings.mini), () -> MilosMapClient.setMini(!Settings.mini)).tooltip(tip("mini")));
        if (Minecraft.getInstance().getCurrentServer() != null) {
            boolean own = MilosMapClient.worldKey().startsWith(io.github.josuam.milosmap.core.Worlds.OTHER);
            options.add(option(state("own_world", own), () -> {
                MilosMapClient.chooseWorld(!own);
                tell(Component.translatable(!own ? "milos_map.msg.world_own" : "milos_map.msg.world_main"));
            }).tooltip(tip("own_world")));
        }
        List<Maps.Entry> maps = ShareClient.maps();
        if (maps.size() > 1) {
            String pick = ShareConfig.mapPick;
            int at = -1;
            for (int i = 0; i < maps.size(); i++) if (maps.get(i).id().equals(pick)) at = i;
            int next = at + 1;
            Component name = at < 0 ? Component.translatable("milos_map.panel.map_auto") : Component.literal(maps.get(at).name());
            options.add(option(Component.translatable("milos_map.panel.map", name),
                    () -> ShareClient.pickMap(next < maps.size() ? maps.get(next).id() : "")));
        }
        if (!areas().isEmpty() && MilosMapClient.store() != null) options.add(option(Component.translatable(T + "show_area"), this::showArea));
        Button.Builder reset = Button.builder(Component.translatable(sure ? "milos_map.panel.sure" : "milos_map.panel.reset_share"), b -> {
            if (!sure) {
                sure = true;
            } else {
                sure = false;
                MilosMapClient.reset();
            }
            rebuildWidgets();
        });
        options.add(reset);
        return options;
    }

    private Button.Builder option(Component words, Runnable action) {
        return Button.builder(words, b -> {
            sure = false;
            action.run();
            if (Minecraft.getInstance().gui.screen() == this) rebuildWidgets();
        });
    }

    private static Tooltip tip(String key) {
        return Tooltip.create(Component.translatable(T + "tip." + key));
    }

    private static Component state(String key, boolean on) {
        return Component.translatable(T + "opt." + key, Component.translatable(T + (on ? "opt.on" : "opt.off")));
    }

    /** Auf der Karte zum nächsten Gebiet des Kartenservers springen; dabei werden die Rahmen sichtbar. */
    private void showArea() {
        List<Worlds.Area> areas = areas();
        if (areas.isEmpty()) return;
        Settings.setOption("areas.frames", "on");
        MapScreen map = parent instanceof MapScreen open ? open : new MapScreen();
        Minecraft.getInstance().setScreenAndShow(map);
        map.useLiveArea(areas.get(Math.floorMod(nextArea++, areas.size())));
    }

    /** Der Vorschlag kommt vielleicht erst, während die Seite offen ist; auch die Lage ändert sich. */
    @Override
    public void tick() {
        if (!built.equals(shape())) rebuildWidgets();
    }

    /** The key behind the # stays unreadable, also on a stream or a screenshot. */
    public static void hideKey(EditBox field) {
        field.addFormatter((visible, offset) -> {
            int hash = field.getValue().indexOf('#');
            StringBuilder shown = new StringBuilder(visible);
            for (int i = 0; i < shown.length(); i++) if (hash >= 0 && offset + i > hash) shown.setCharAt(i, '*');
            return FormattedCharSequence.forward(shown.toString(), Style.EMPTY);
        });
    }

    private Component label() {
        if (ShareConfig.enabled) return Component.translatable(T + "on");
        Line saved = Line.parse(ShareConfig.line);
        Component words = saved == null ? Component.translatable(T + "off") : Component.translatable(T + "off_to", saved.label());
        // Mit einem Vorschlag darüber ist der die Hauptsache, sonst dieser Knopf.
        return Discovery.offer() == null ? primary(words) : words;
    }

    private static Component primary(Component words) {
        return Component.literal("▶ ").append(words).withStyle(ChatFormatting.GREEN);
    }

    private void tell(Component words) {
        told = words;
        toldUntil = System.currentTimeMillis() + 4000;
    }

    /** The switch (public for the game test). */
    public void flip() {
        boolean on = !ShareConfig.enabled;
        problem = ShareClient.share(on, field.getValue());
        if (problem != null) return;
        if (on) {
            field.setValue("");
            field.setHint(Component.translatable("milos_map.share.field.saved", Line.parse(ShareConfig.line).label()));
        }
        toggle.setMessage(label());
    }

    /** Puts text into the field, as pasting does (for the game test). */
    public void paste(String text) {
        field.setValue(text);
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(0, 0, width, height, 0xC00E1216);
        int w = boxWidth(), x = (width - w) / 2;
        g.centeredText(font, title.getString(), width / 2, Math.max(2, (explainY >= 0 ? explainY : field.getY()) - 12), 0xFFFFFFFF);
        if (explainY >= 0) lines(g, wrap(Component.translatable(T + "explain").getString(), w), x, explainY, 0xFF9FB0C0, 20);
        drawWidgets(g);
        int most = Math.max(2, (height - 216) / 10);
        lines(g, statusRows(), x, statusY, problem != null ? 0xFFE0A0A0 : ShareClient.working() ? 0xFF8FD694 : 0xFFE0D0A0, most);
        // Die Version: erst nach dem Nachsehen steht „aktuell“ da.
        String announced = ShareClient.announcedVersion();
        String version = Updater.newer() != null ? "" : announced != null ? Component.translatable(T + "newer", announced).getString()
                : Updater.known() ? Component.translatable(T + "current", Diagnostics.version(MilosMapClient.MOD_ID)).getString() : "";
        if (!version.isEmpty()) g.text(font, version, width - font.width(version) - 4, height - 11, announced != null ? 0xFFFFD060 : 0xFF808890);
    }

    private void lines(GuiGraphicsExtractor g, List<String> rows, int x, int y, int color, int most) {
        for (int i = 0; i < Math.min(most, rows.size()); i++) g.text(font, rows.get(i), x, y + i * 10, color);
    }

    private List<String> wrap(String text, int w) {
        List<String> rows = new ArrayList<>();
        StringBuilder row = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!row.isEmpty() && font.width(row + " " + word) > w) {
                rows.add(row.toString());
                row.setLength(0);
            }
            if (!row.isEmpty()) row.append(' ');
            row.append(word);
        }
        if (!row.isEmpty()) rows.add(row.toString());
        return rows;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
