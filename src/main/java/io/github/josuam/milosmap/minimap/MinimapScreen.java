package io.github.josuam.milosmap.minimap;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.radar.RadarSettings;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Die Einstellungen der Minimap samt Kreaturen und Tasten, in Reitern. Die Minimap bleibt dabei im Spiel zu sehen: mit der
 * Maus an ihren Platz ziehen, mit dem Mausrad darüber näher oder weiter.
 */
public final class MinimapScreen extends CompatScreen {
    private static final int W = 140, H = 20, GAP = 4, WIDE = 2 * W + GAP, ROWS = 7;
    private static final List<String> TABS = List.of("form", "show", "creatures", "lines", "keys");
    private static final List<String> KEYS = List.of("toggle", "settings", "zoom_in", "zoom_out", "enlarge");

    private final Screen back;
    private String tab;
    /** Die Taste, die gerade neu belegt wird. */
    private KeyMapping waiting;
    private boolean sure;
    private boolean dragging;
    private double grabX, grabY;
    private int top, middle;

    public MinimapScreen(Screen back) {
        this(back, "form");
    }

    public MinimapScreen(Screen back, String tab) {
        super(Component.translatable("milosmap_minimap.title"));
        this.back = back;
        this.tab = tab;
    }

    @Override
    protected void init() {
        // Neben die Minimap, damit sie keine Regler verdeckt (solange der Platz reicht).
        int[] map = area();
        int half = WIDE / 2 + 8;
        boolean onRight = map[0] + map[2] / 2 > width / 2;
        middle = onRight ? Math.max(half + 2, Math.min(width / 2, map[0] - half - 4))
                : Math.min(width - half - 2, Math.max(width / 2, map[0] + map[2] + half + 4));
        int left = middle - WIDE / 2, right = left + W + GAP;
        top = Math.max(18, height / 2 - (ROWS * (H + GAP)) / 2);
        int tabWidth = WIDE / TABS.size();
        for (int i = 0; i < TABS.size(); i++) {
            String id = TABS.get(i);
            Button button = addRenderableWidget(Button.builder(Component.translatable("milosmap_minimap.tab." + id), b -> {
                tab = id;
                waiting = null;
                sure = false;
                rebuildWidgets();
            }).bounds(left + i * tabWidth, top, tabWidth - 1, H).build());
            button.active = !id.equals(tab);
        }
        int row = top + H + 2 * GAP;
        switch (tab) {
            case "show" -> show(left, row);
            case "creatures" -> creatures(left, right, row);
            case "lines" -> lines(left, right, row);
            case "keys" -> keys(left, row);
            default -> form(left, right, row);
        }
        int bottom = top + (ROWS - 1) * (H + GAP) + GAP;
        button(left, bottom, W, text("milosmap_minimap." + (sure ? "reset_sure" : "reset")), () -> {
            if (sure) MinimapSettings.reset();
            sure = !sure;
            rebuildWidgets();
        });
        button(right, bottom, W, text("gui.done"), this::onClose);
    }

    private void form(int left, int right, int row) {
        toggle(left, row, W, "milosmap_minimap.on", MinimapSettings.on(), () -> MinimapSettings.on(!MinimapSettings.on()));
        toggle(right, row, W, "milosmap_minimap.rotate", MinimapSettings.rotate(), () -> MinimapSettings.rotate(!MinimapSettings.rotate()));
        row += H + GAP;
        slider(left, row, W, () -> text("milosmap_minimap.size", MinimapSettings.size()),
                share(MinimapSettings.size(), MinimapSettings.SIZE_LEAST, MinimapSettings.SIZE_MOST),
                v -> MinimapSettings.size(pick(v, MinimapSettings.SIZE_LEAST, MinimapSettings.SIZE_MOST)));
        // Logarithmisch: nah und weit bekommen gleich viel Weg am Regler.
        double span = Math.log(MinimapSettings.ZOOM_MOST / MinimapSettings.ZOOM_LEAST);
        slider(right, row, W, () -> text("milosmap_minimap.zoom", zoomText()), Math.log(MinimapSettings.zoom() / MinimapSettings.ZOOM_LEAST) / span,
                v -> MinimapSettings.zoom(MinimapSettings.ZOOM_LEAST * Math.exp(v * span)));
        row += H + GAP;
        slider(left, row, W, () -> text("milosmap_minimap.round", MinimapSettings.roundness()), MinimapSettings.roundness() / 100.0,
                v -> MinimapSettings.roundness(pick(v, 0, 100)));
        toggle(right, row, W, "milosmap_minimap.compass", MinimapSettings.compass(), () -> MinimapSettings.compass(!MinimapSettings.compass()));
        row += H + GAP;
        toggle(left, row, W, "milosmap_minimap.border", MinimapSettings.border(), () -> MinimapSettings.border(!MinimapSettings.border()));
        slider(right, row, W, () -> text("milosmap_minimap.thickness", MinimapSettings.thickness()),
                share(MinimapSettings.thickness(), 1, MinimapSettings.THICK_MOST),
                v -> MinimapSettings.thickness(pick(v, 1, MinimapSettings.THICK_MOST))).active = MinimapSettings.border();
        row += H + GAP;
        toggle(left, row, W, "milosmap_minimap.grid", MinimapSettings.grid(), () -> MinimapSettings.grid(!MinimapSettings.grid()));
        // Woher der Seed kommt, steht nur hier: die Eingabe per Befehl wäre sonst nicht zu finden.
        toggle(right, row, W, "milosmap_minimap.slime", MinimapSettings.slime(), () -> MinimapSettings.slime(!MinimapSettings.slime()))
                .setTooltip(tip("milosmap_minimap.slime_tip"));
    }

    /** Spielerköpfe, Kreaturen und Wegpunkte untereinander, jeweils mit derselben Wahl. */
    private void show(int left, int row) {
        marks(left, row, "milosmap_minimap.players", MinimapSettings.players(), () -> MinimapSettings.players(next(MinimapSettings.players())));
        row += H + GAP;
        marks(left, row, "milosmap_minimap.creatures", MinimapSettings.creatures(), () -> MinimapSettings.creatures(next(MinimapSettings.creatures())));
        row += H + GAP;
        marks(left, row, "milosmap_minimap.points", MinimapSettings.points(), () -> MinimapSettings.points(next(MinimapSettings.points())));
        row += H + GAP;
        MinimapSettings.Height height = MinimapSettings.height();
        button(left, row, WIDE, text("milosmap_minimap.height", text("milosmap_minimap.height." + height.name().toLowerCase(Locale.ROOT))), () -> {
            MinimapSettings.height(MinimapSettings.Height.values()[(height.ordinal() + 1) % MinimapSettings.Height.values().length]);
            rebuildWidgets();
        }).setTooltip(tip("milosmap_minimap.height_tip"));
        row += H + GAP;
        int[] zooms = MinimapSettings.ROOM_ZOOMS;
        int at = 0;
        while (at < zooms.length - 1 && zooms[at] < MinimapSettings.roomZoom()) at++;
        slider(left, row, WIDE, () -> MinimapSettings.roomZoom() == 0 ? text("milosmap_minimap.room_zoom.off")
                        : text("milosmap_minimap.room_zoom", MinimapSettings.roomZoom()), at / (double) (zooms.length - 1),
                v -> MinimapSettings.roomZoom(zooms[pick(v, 0, zooms.length - 1)]))
                .active = height == MinimapSettings.Height.AUTO;
    }

    private void creatures(int left, int right, int row) {
        toggle(left, row, W, "milosmap_radar.on", RadarSettings.on(), () -> RadarSettings.on(!RadarSettings.on()));
        button(right, row, W, Component.translatable(RadarSettings.heads() ? "milosmap_radar.style.heads" : "milosmap_radar.style.dots"), () -> {
            RadarSettings.heads(!RadarSettings.heads());
            rebuildWidgets();
        });
        row += H + GAP;
        int column = 0;
        for (RadarSettings.Kind kind : RadarSettings.Kind.values()) {
            String key = "milosmap_radar." + kind.key();
            boolean forbidden = RadarSettings.forbidden(kind);
            Button button = button(column == 0 ? left : right, row, W, forbidden
                            ? Component.translatable(key, Component.translatable("milosmap_radar.forbidden"))
                            : Component.translatable(key, onOff(RadarSettings.shows(kind))),
                    () -> {
                        RadarSettings.shows(kind, !RadarSettings.shows(kind));
                        rebuildWidgets();
                    });
            button.active = !forbidden;
            if (++column == 2) {
                column = 0;
                row += H + GAP;
            }
        }
        slider(left, row, W, () -> text("milosmap_radar.size", RadarSettings.size()),
                share(RadarSettings.size(), RadarSettings.SIZE_LEAST, RadarSettings.SIZE_MOST),
                v -> RadarSettings.size(pick(v, RadarSettings.SIZE_LEAST, RadarSettings.SIZE_MOST)));
        int[] steps = RadarSettings.HEIGHTS;
        int at = 0;
        while (at < steps.length - 1 && steps[at] != RadarSettings.height()) at++;
        slider(right, row, W, () -> RadarSettings.height() == 0 ? Component.translatable("milosmap_radar.height.all")
                        : text("milosmap_radar.height", RadarSettings.height()), at / (double) (steps.length - 1),
                v -> RadarSettings.height(steps[pick(v, 0, steps.length - 1)]));
        row += H + GAP;
        toggle(left, row, W, "milosmap_radar.map", RadarSettings.onMap(), () -> RadarSettings.onMap(!RadarSettings.onMap()));
        toggle(right, row, W, "milosmap_radar.levels", RadarSettings.levels(), () -> RadarSettings.levels(!RadarSettings.levels()));
    }

    /** Was unter der Minimap steht und wie es aussieht. */
    private void lines(int left, int right, int row) {
        toggle(left, row, W, "milosmap_minimap.coords", MinimapSettings.coords(), () -> MinimapSettings.coords(!MinimapSettings.coords()));
        toggle(right, row, W, "milosmap_minimap.biome", MinimapSettings.biome(), () -> MinimapSettings.biome(!MinimapSettings.biome()));
        row += H + GAP;
        toggle(left, row, W, "milosmap_minimap.light", MinimapSettings.light(), () -> MinimapSettings.light(!MinimapSettings.light()))
                .setTooltip(tip("milosmap_minimap.light_tip"));
        toggle(right, row, W, "milosmap_minimap.clock", MinimapSettings.clock(), () -> MinimapSettings.clock(!MinimapSettings.clock()));
        row += H + GAP;
        slider(left, row, W, () -> text("milosmap_minimap.text", MinimapSettings.text()),
                share(MinimapSettings.text(), MinimapSettings.TEXT_LEAST, MinimapSettings.TEXT_MOST),
                v -> MinimapSettings.text(pick(v, MinimapSettings.TEXT_LEAST, MinimapSettings.TEXT_MOST)));
        toggle(right, row, W, "milosmap_minimap.box", MinimapSettings.box(), () -> MinimapSettings.box(!MinimapSettings.box()));
        row += H + GAP;
        toggle(left, row, W, "milosmap_minimap.time", MinimapSettings.realTime(), () -> MinimapSettings.realTime(!MinimapSettings.realTime()));
    }

    private void keys(int left, int row) {
        for (String name : KEYS) {
            KeyMapping key = KeyMapping.get("key.milosmap_minimap." + name);
            if (key == null) continue;
            Component value = key == waiting ? Component.translatable("milosmap_minimap.key_press")
                    : key.isUnbound() ? Component.translatable("milosmap_minimap.key_none") : key.getTranslatedKeyMessage();
            button(left, row, WIDE, Component.translatable("milosmap_minimap.key_line", Component.translatable(key.getName()), value), () -> {
                waiting = key;
                rebuildWidgets();
            });
            row += H + GAP;
        }
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (waiting == null) return super.keyPressed(e);
        bind(e.key() == InputConstants.KEY_ESCAPE ? InputConstants.UNKNOWN : InputConstants.getKey(e));
        return true;
    }

    private void bind(InputConstants.Key key) {
        Minecraft mc = Minecraft.getInstance();
        waiting.setKey(key);
        waiting = null;
        KeyMapping.resetMapping();
        mc.options.save();
        MilosMapClient.LOG.info("Minimap key changed");
        rebuildWidgets();
    }

    private static MinimapSettings.Marks next(MinimapSettings.Marks marks) {
        return MinimapSettings.Marks.values()[(marks.ordinal() + 1) % MinimapSettings.Marks.values().length];
    }

    private static String zoomText() {
        return new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(MinimapSettings.zoom()) + "×";
    }

    private static Component text(String key, Object... args) {
        return Component.translatable(key, args);
    }

    private static Component onOff(boolean on) {
        return Component.translatable(on ? "options.on" : "options.off");
    }

    private static Tooltip tip(String key) {
        return Tooltip.create(Component.translatable(key));
    }

    private static double share(int value, int least, int most) {
        return (value - least) / (double) (most - least);
    }

    private static int pick(double share, int least, int most) {
        return least + (int) Math.round(share * (most - least));
    }

    private Button button(int x, int y, int w, Component words, Runnable action) {
        return addRenderableWidget(Button.builder(words, b -> action.run()).bounds(x, y, w, H).build());
    }

    private Button toggle(int x, int y, int w, String key, boolean on, Runnable flip) {
        return button(x, y, w, Component.translatable(key, onOff(on)), () -> {
            flip.run();
            rebuildWidgets();
        });
    }

    private void marks(int x, int y, String key, MinimapSettings.Marks value, Runnable change) {
        button(x, y, WIDE, text(key, text("milosmap_minimap.marks." + value.name().toLowerCase(Locale.ROOT))), () -> {
            change.run();
            rebuildWidgets();
        });
    }

    private AbstractSliderButton slider(int x, int y, int w, Supplier<Component> words, double start, DoubleConsumer change) {
        return addRenderableWidget(new AbstractSliderButton(x, y, w, H, words.get(), start) {
            @Override
            protected void updateMessage() {
                setMessage(words.get());
            }

            @Override
            protected void applyValue() {
                change.accept(value);
            }
        });
    }

    private int[] area() {
        return MinimapRenderer.area(width, height);
    }

    private boolean over(double x, double y) {
        int[] a = area();
        return x >= a[0] && x < a[0] + a[2] && y >= a[1] && y < a[1] + a[2];
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (waiting != null) {
            bind(InputConstants.Type.MOUSE.getOrCreate(e.button()));
            return true;
        }
        // Erst die Knöpfe: eine große Karte liegt sonst über der Knopfspalte und schluckt deren Klicks.
        if (super.mouseClicked(e, doubleClick)) return true;
        if (MinimapSettings.on() && over(e.x(), e.y())) {
            int[] a = area();
            dragging = true;
            grabX = e.x() - a[0];
            grabY = e.y() - a[1];
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (!dragging) return super.mouseDragged(e, dx, dy);
        int size = area()[2], extra = MinimapRenderer.extra();
        MinimapSettings.place((e.x() - grabX - 4) / Math.max(1, width - size - 8), (e.y() - grabY - 4) / Math.max(1, height - size - extra - 8));
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        boolean moved = dragging;
        if (dragging) MinimapSettings.savePlace();
        dragging = false;
        boolean taken = super.mouseReleased(e);
        // Nach dem Loslassen rückt das Fenster nach: beim Ziehen der Karte wie beim Schieben eines Reglers.
        if (moved || getFocused() instanceof AbstractSliderButton) rebuildWidgets();
        return taken;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || !MinimapSettings.on() || !over(x, y)) return super.mouseScrolled(x, y, horizontal, vertical);
        MinimapSettings.zoom(MinimapSettings.zoom() * Math.pow(1.1, vertical));
        rebuildWidgets();
        return true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        // Kein Weichzeichner: man stellt ein, was man im Spiel sieht.
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        GuiStyle.glass(g, middle - WIDE / 2 - 8, top - 16, WIDE + 16, ROWS * (H + GAP) + 24);
        g.centeredText(font, title.getString(), middle, top - 11, GuiStyle.WHITE);
        drawWidgets(g);
        if (MinimapSettings.on() && MinimapRenderer.available()) {
            MinimapRenderer.draw(g);
            int[] a = area();
            if (over(mouseX, mouseY) || dragging) g.outline(a[0] - 2, a[1] - 2, a[2] + 4, a[2] + 4, GuiStyle.WHITE);
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
