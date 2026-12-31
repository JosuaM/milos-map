package io.github.josuam.milosmap.drawing;

import io.github.josuam.milosmap.core.MapStore;
import java.nio.file.Path;
import java.io.IOException;
import net.minecraft.ChatFormatting;
import io.github.josuam.milosmap.inbox.Mail;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.Cached;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Zeichnen auf der Karte (sichtbar nur, wenn die Werkzeuge offen sind oder das Auge an ist): freie Striche, Linien und Rechtecke in Farben, für alle mit derselben Karte. Der Knopf steht in der
 * Spalte rechts, die Werkzeuge klappen nach links aus; ein Strich wächst schon während des Ziehens bei allen ({@link Live}). Löschen: eigene, das Team alle.
 * Radiertes lässt sich zurückholen: Erst wenn die Werkzeuge weggelegt werden (oder nach {@value #UNDO_MS} ms), erfährt es der Kartenserver.
 *
 * <p>Gezeichnet wird bei allen, in einer Gruppe oder nur bei mir ({@link LocalStrokes}, geht auch ohne Verbindung). Jeder
 * Strich liegt sofort auf der Platte, bis der Kartenserver ihn bestätigt; so geht nichts verloren.
 */
public final class DrawingFeature implements Feature {
    private enum Tool { NONE, PEN, LINE, RECT, ERASER }

    /** Ein fertiger Strich: Blöcke {x, z}. */
    record Stroke(String id, String form, int color, int width, List<int[]> points, JsonObject object) {}

    private static final String SHOWN = "drawingShown", COLOR = "drawingColor", TOOL = "drawingTool";
    private static final String[] COLORS = {"#ff5555", "#ffaa00", "#ffff55", "#55ff55", "#55ffff", "#5599ff", "#ff55ff", "#ffffff"};
    private static final int BUTTON = 20, STEP = 22, MOST_POINTS = 600, REACH = 6;
    /** Die Strichdicken in Bildschirmpunkten der Spieloberfläche, in Mod und Webseite gleich gezählt. */
    private static final int[] WIDTHS = {2, 4, 6};
    private static final String WIDTH = "drawingWidth", BOARD = "drawingBoard", EVERY = "drawingAllGroups";
    /** „Nur ich“. */
    static final String LOCAL = "lokal";
    /** So heißt die Zusatzfunktion des Kartenservers für Gruppen. */
    static final String GROUPS = "gruppen";
    /** So lange nach dem letzten Radieren gilt „Rückgängig“. */
    private static final long UNDO_MS = 30_000;
    /** So oft wird ein Strich beim Ziehen gesichert. */
    private static final long SAVE_MS = 1000;

    /** So oft geht ein Strich während des Ziehens an den Server, und erst, wenn länger als {@link #LIVE_AFTER} gezogen wird. */
    private static final long LIVE_MS = 500, LIVE_AFTER = 300;
    /** Höchstens so viele Punkte je gewachsenem Strich (der Server nimmt 2000, je Anfrage 500). */
    private static final int LIVE_MOST = 1800, LIVE_CHUNK = 500;

    /** Ein Strich, der beim Server wächst. */
    private static final class Live {
        String form, id;
        int rev, sent;
        boolean busy, failed, finishing;
        int color, width;
        /** Die Sicherung in der eigenen Ablage. */
        String kept;
        long at;
        /** Alle Punkte des Strichs, sobald er losgelassen ist; vorher {@code null}. */
        List<int[]> points;
        /** Die Linie, wie sie zuletzt beim Server ankam. */
        String last = "";
        Stroke preview;
    }

    private Live live;
    private long pressedAt;

    private static DrawingFeature self;

    public DrawingFeature() {
        self = this;
    }

    private boolean open, palette;
    private Tool tool = Tool.NONE;
    private int color = saved(COLOR, COLORS.length);
    private static boolean closeWanted, reopenWanted;
    private int width = saved(WIDTH, WIDTHS.length);
    /** Der Strich, der gerade gezogen wird, in der eigenen Ablage. */
    private String wip;
    private long wipAt;
    /** Fremde Gruppen, für die das Schreiben bestätigt ist. */
    private final Set<String> allowed = new HashSet<>();
    private String asked = "";
    /** Eigene Ablage-Einträge, die gerade unterwegs zum Server sind. */
    private final Set<String> flying = new HashSet<>();
    private static LocalStrokes local;
    private static Path localAt;
    private MapView shownIn;
    /** Was gerade gezogen wird, in Blöcken. */
    private final List<double[]> current = new ArrayList<>();
    private boolean drawing, erasing;
    /** Die Ebene, auf der der Strich begann. */
    private String drawnOn = "";
    /**
     * Für wen er begann: Dimension, Welt und Gruppe, {@code null} nur bei mir. Gilt bis zum Schluss: wird die Gruppe beim
     * Ziehen ungültig, darf der Strich nicht bei allen landen (dort heißt „keine Gruppe“ nämlich „alle“).
     */
    private JsonObject drawnFor;
    /** Gesendet, aber noch nicht vom Server bestätigt: bleibt sichtbar. */
    private final List<Stroke> pending = new ArrayList<>();
    private final Set<String> deleting = new HashSet<>();
    /** Was ein Zug mit dem Radierer genommen hat: eigene Ablage-Einträge und Striche beim Server, die noch niemand gelöscht hat. */
    private record Erased(List<JsonObject> local, List<Stroke> server) {}
    private final List<Erased> erased = new ArrayList<>();
    /** Der laufende Zug, {@code null}: Er hat noch nichts genommen. */
    private Erased erasingNow;
    private long erasedAt;

    private static int saved(String key, int most) {
        try {
            return Math.max(0, Math.min(most - 1, Integer.parseInt(Settings.option(key, "0"))));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Der freie Platz neben den Werkzeugen (für das Gebiet-Werkzeug), {@code null}, solange sie zu sind. */
    public static int[] extraButton(MapView view) {
        return self != null && self.open ? place(view, self.buttons()) : null;
    }

    /** Ob Malen oder Planen offen ist und die Spalte rechts übernimmt: Deren übrige Knöpfe weichen dann. */
    public static boolean takesRail() {
        return false;
    }

    public static boolean toolChosen() {
        return self != null && self.tool != Tool.NONE;
    }

    /** Die Werkzeuge bleiben offen, keines ist gewählt. */
    public static void noTool() {
        if (self == null) return;
        self.tool = Tool.NONE;
        self.palette = false;
    }

    /** Die gewählte Zeichenfarbe als {@code #rrggbb}. */
    public static String chosenColor() {
        return COLORS[saved(COLOR, COLORS.length)];
    }

    /** Schließt die Werkzeuge (ein Fenster der Karte geht auf). */
    public static void closeTools() {
        closeWanted = true;
    }

    public static void reopenTools() {
        reopenWanted = true;
    }

    private static LocalStrokes local() {
        MapStore store = MilosMapClient.store();
        if (store == null) return null;
        Path file = store.root().resolve(LocalStrokes.FILE);
        if (!file.equals(localAt)) {
            localAt = file;
            local = new LocalStrokes(file);
        }
        return local;
    }

    static String me() {
        return Mail.key(Minecraft.getInstance().getUser().getProfileId().toString());
    }

    static boolean allGroups() {
        return "on".equals(Settings.option(EVERY, "off"));
    }

    static void allGroups(boolean on) {
        Settings.setOption(EVERY, on ? "on" : null);
    }

    static void choose(String board) {
        Settings.setOption(BOARD, board.isEmpty() ? null : board);
    }

    private static Boards.Board group(String id) {
        return Boards.read(Members.objects().of("board")).stream().filter(b -> b.id().equals(id)).findFirst().orElse(null);
    }

    /**
     * Worauf gerade gezeichnet wird: {@code ""} bei allen, {@link #LOCAL} nur bei mir, sonst eine Gruppe. Ist die gewählte
     * Gruppe nicht mehr da (ausgeladen, anderer Server), gilt „nur ich“: nie versehentlich bei allen.
     */
    static String board() {
        if (!Members.member()) return LOCAL;
        String chosen = Settings.option(BOARD, "");
        if (chosen.isEmpty() || chosen.equals(LOCAL)) return chosen;
        Boards.Board board = Members.has(GROUPS) ? group(chosen) : null;
        return board != null && (board.mine(me()) || Members.team()) ? chosen : LOCAL;
    }

    private static boolean hidden() {
        return !"on".equals(Settings.option(SHOWN, "off"));
    }

    /** Wer eine neue Karte öffnet, beginnt ohne Werkzeug. */
    private void look(MapView view) {
        if (closeWanted) {
            closeWanted = false;
            stop();
        }
        if (view != shownIn) {
            stop();
            shownIn = view;
            reopenWanted = false;
        }
        if (reopenWanted) {
            reopenWanted = false;
            startTools();
        }
    }

    private void startTools() {
        open = true;
        Tool last = Tool.values()[saved(TOOL, Tool.values().length)];
        tool = last == Tool.NONE ? Tool.PEN : last;
    }

    /** Legt die Werkzeuge weg. Was schon bei den anderen wächst, bleibt und wird geschlossen: offen stünde es dort für immer. */
    private void stop() {
        if (drawing) release();
        forget();
        open = palette = drawing = erasing = false;
        tool = Tool.NONE;
        current.clear();
    }

    // ----- Die Striche -------------------------------------------------------------------------------------------------------

    static Stroke stroke(JsonObject object) {
        try {
            JsonObject data = object.getAsJsonObject("daten");
            List<int[]> points = new ArrayList<>();
            for (JsonElement e : data.getAsJsonArray("punkte")) {
                JsonArray p = e.getAsJsonArray();
                points.add(new int[] {p.get(0).getAsInt(), p.get(1).getAsInt()});
            }
            String colour = data.get("farbe").getAsString();
            int argb = colour.matches("#[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(colour.substring(1), 16) : 0xFFFFFFFF;
            return points.isEmpty() ? null : new Stroke(object.get("id").getAsString(), data.get("form").getAsString(), argb,
                    Math.max(1, Math.min(12, data.get("breite").getAsInt())), points, object);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean here(JsonObject object, String dimension) {
        JsonElement world = object.get("welt"), own = object.get("dimension");
        if (own == null || own.isJsonNull() || !own.getAsString().equals(dimension)) return false;
        return world == null || world.isJsonNull() || Objects.equals(world.getAsInt(), Members.world());
    }

    private List<Stroke> strokes(MapView view) {
        String dimension = Points.dimensionOf(view.layer());
        List<Stroke> list = new ArrayList<>();
        if (dimension == null) return list;
        String board = board();
        LocalStrokes own = local();
        if (own != null) {
            for (Stroke stroke : ownSaved.get(() -> readOwn(own, dimension), own.revision(), dimension, System.identityHashCode(own))) {
                if (!flying.contains(stroke.id) && !stroke.id.equals(wip)) list.add(stroke);
            }
        }
        if (!Members.member()) return list;
        // Bei „nur ich“ bleibt das zu sehen, was alle gezeichnet haben.
        String shown = board.equals(LOCAL) ? "" : board;
        for (Stroke stroke : saved.get(() -> read(dimension), Members.objects().revision(), dimension, Members.world())) {
            if (!deleting.contains(stroke.id) && boardOf(stroke.object).equals(shown)) list.add(stroke);
        }
        for (Stroke stroke : pending) if (here(stroke.object, dimension) && boardOf(stroke.object).equals(shown)) list.add(stroke);
        return list;
    }

    private static String boardOf(JsonObject object) {
        JsonObject data = object.has("daten") ? object.getAsJsonObject("daten") : object;
        return data.has("board") && data.get("board").isJsonPrimitive() ? data.get("board").getAsString() : "";
    }

    private final Cached<List<Stroke>> ownSaved = new Cached<>();

    private static List<Stroke> readOwn(LocalStrokes own, String dimension) {
        List<Stroke> list = new ArrayList<>();
        for (JsonObject object : own.all()) {
            Stroke stroke = dimension.equals(object.get("dimension").getAsString()) ? stroke(object) : null;
            if (stroke != null) list.add(stroke);
        }
        return list;
    }

    /** Ein Strich in der Form der eigenen Ablage. */
    private JsonObject entry(String dimension, String form, List<int[]> points) {
        JsonObject object = new JsonObject(), data = new JsonObject();
        object.addProperty("dimension", dimension);
        data.addProperty("form", form);
        data.addProperty("farbe", COLORS[color]);
        data.addProperty("breite", WIDTHS[width]);
        data.add("punkte", points(points));
        object.add("daten", data);
        return object;
    }

    /** Sofort auf die Platte; {@code null}, wenn das nicht geht. */
    private String keepOwn(String id, String dimension, String form, List<int[]> points) {
        LocalStrokes own = local();
        if (own == null || dimension == null || points.isEmpty()) return null;
        String key = id == null ? LocalStrokes.newId() : id;
        try {
            own.put(key, entry(dimension, form, points));
            return key;
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot keep the drawing: {}", e.toString());
            return null;
        }
    }

    private void dropOwn(String id) {
        LocalStrokes own = local();
        if (own == null || id == null) return;
        flying.remove(id);
        try {
            own.remove(id);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot remove the drawing: {}", e.toString());
        }
    }

    private final Cached<List<Stroke>> saved = new Cached<>();

    private List<Stroke> read(String dimension) {
        List<Stroke> list = new ArrayList<>();
        for (JsonObject object : Members.objects().of("drawing")) {
            if (!here(object, dimension)) continue;
            Stroke stroke = stroke(object);
            if (stroke != null) list.add(stroke);
        }
        return list;
    }

    /** Ob etwas von diesen Punkten im Bild liegen kann. */
    private static boolean visible(MapView view, List<int[]> points) {
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        for (int[] p : points) {
            left = Math.min(left, p[0]);
            right = Math.max(right, p[0]);
            top = Math.min(top, p[1]);
            bottom = Math.max(bottom, p[1]);
        }
        // Ringsum ein Bild mehr: Auf der räumlichen Karte rückt Tiefes vom Rand herein.
        int w = view.width(), h = view.height();
        return view.screenX(right + 1) >= -w && view.screenX(left) <= 2 * w && view.screenZ(bottom + 1) >= -h && view.screenZ(top) <= 2 * h;
    }

    /** Die Ecken in Bildpunkten, bei Rechtecken rundherum. Punkte, die weniger als zwei Bildpunkte weiter liegen, braucht niemand. */
    private static List<double[]> corners(MapView view, String form, List<int[]> points) {
        List<int[]> blocks = points;
        if (form.equals("rechteck") && points.size() == 2) {
            int[] a = points.get(0), b = points.get(1);
            blocks = List.of(a, new int[] {b[0], a[1]}, b, new int[] {a[0], b[1]}, a);
        }
        List<double[]> screen = new ArrayList<>(blocks.size());
        double[] last = null;
        for (int i = 0; i < blocks.size(); i++) {
            int[] p = blocks.get(i);
            double[] at = view.place(p[0] + 0.5, p[1] + 0.5);
            double x = at[0], y = at[1];
            if (last != null && i < blocks.size() - 1 && Math.abs(x - last[0]) < 2 && Math.abs(y - last[1]) < 2) continue;
            screen.add(last = new double[] {x, y});
        }
        return screen;
    }

    private static void path(Quads quads, MapView view, List<double[]> path, int width, int color) {
        if (path.size() == 1) segment(quads, view, path.get(0), path.get(0), width, color);
        for (int i = 1; i < path.size(); i++) segment(quads, view, path.get(i - 1), path.get(i), width, color);
    }

    public static void segment(Quads quads, MapView view, double[] a, double[] b, int width, int color) {
        if (a[0] < 0 && b[0] < 0 || a[1] < 0 && b[1] < 0 || a[0] > view.width() && b[0] > view.width()
                || a[1] > view.height() && b[1] > view.height()) return;
        quads.line(a[0], a[1], b[0], b[1], width, color);
    }

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        look(view);
        if (hidden() && tool == Tool.NONE) return;
        Quads quads = new Quads(g);
        for (Stroke s : strokes(view)) if (visible(view, s.points)) path(quads, view, corners(view, s.form, s.points), s.width, s.color);
        if (drawing && !current.isEmpty()) path(quads, view, corners(view, form(), blocks()), WIDTHS[width], argb(color));
        quads.draw(g);
    }

    // ----- Die Werkzeuge -----------------------------------------------------------------------------------------------------

    private static int argb(int index) {
        return 0xFF000000 | Integer.parseInt(COLORS[index].substring(1), 16);
    }

    private static final String[] NAMES = {"close", "pen", "line", "rect", "eraser", "color", "hide", "width", "board", "undo"};

    /** „Rückgängig“ steht nur da, solange es etwas zurückzuholen gibt. */
    private int buttons() {
        return !open ? 1 : erased.isEmpty() ? NAMES.length - 1 : NAMES.length;
    }

    /** Die linke obere Ecke von Knopf {@code i}: die Spalte rechts, die Werkzeuge links daneben. */
    private static int[] place(MapView view, int i) {
        int[] rail = view.rail("draw");
        return rail == null ? null : new int[] {rail[0] - i * STEP, rail[1]};
    }

    /** Welcher Knopf unter dem Zeiger liegt, {@code -1} keiner. */
    private int button(MapView view, double x, double y) {
        if (local() == null) return -1;
        for (int i = 0; i < buttons(); i++) {
            int[] at = place(view, i);
            if (at != null && x >= at[0] && x < at[0] + BUTTON && y >= at[1] && y < at[1] + BUTTON) return i;
        }
        return -1;
    }

    /** Die Farben stehen über dem Farbknopf, ganz im Bild. */
    private int[] palette(MapView view) {
        int[] at = place(view, 5);
        return at == null ? null : new int[] {Math.min(at[0], view.width() - SidePanel.RAIL - COLORS.length * 16 - 4), at[1] - 18};
    }

    private int swatch(MapView view, double x, double y) {
        if (!palette) return -1;
        int[] at = palette(view);
        if (at == null || y < at[1] || y >= at[1] + 16 || x < at[0]) return -1;
        int index = (int) ((x - at[0]) / 16);
        return index < COLORS.length && (x - at[0]) % 16 < 14 ? index : -1;
    }

    @Override
    public void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        look(view);
        if (local() == null) return;
        int over = button(view, mouseX, mouseY);
        for (int i = 0; i < buttons(); i++) {
            int[] at = place(view, i);
            if (at == null) continue;
            boolean chosen = open && (i == 0 || i >= 1 && i <= 4 && tool.ordinal() == i);
            String symbol = i == 0 ? "edit" : switch (i) {
                case 1 -> "edit";
                case 2 -> "line";
                case 3 -> "rect";
                case 4 -> "eraser";
                case 5, 7 -> "";
                case 8 -> board().equals(LOCAL) ? "lock" : board().isEmpty() ? "people" : "account";
                case 9 -> "undo";
                default -> hidden() ? "hide" : "view";
            };
            if (i == 7) {
                // Die Strichdicke als Strich in der gewählten Farbe.
                GuiStyle.button(g, at[0], at[1], BUTTON, BUTTON, over == i, true);
                g.fill(at[0] + 4, at[1] + 10 - WIDTHS[width] / 2, at[0] + 16, at[1] + 10 - WIDTHS[width] / 2 + WIDTHS[width], argb(color));
            } else if (symbol.isEmpty()) {
                GuiStyle.button(g, at[0], at[1], BUTTON, BUTTON, over == i || palette, true);
                g.fill(at[0] + 5, at[1] + 5, at[0] + 15, at[1] + 15, argb(color));
            } else GuiStyle.iconButton(g, at[0], at[1], symbol, over == i, chosen);
        }
        int[] colours = palette ? palette(view) : null;
        if (colours != null) {
            for (int i = 0; i < COLORS.length; i++) {
                int x = colours[0] + i * 16, y = colours[1] + 1;
                g.fill(x - 1, y - 1, x + 15, y + 15, i == color ? 0xFFFFFFFF : 0xFF000000);
                g.fill(x + 1, y + 1, x + 13, y + 13, argb(i));
            }
        }
        if (over >= 0 && !(palette && over == 5)) {
            String name = over == 0 ? open ? "close" : "start" : over == 6 ? hidden() ? "show" : "hide" : NAMES[over];
            String words = over == 8 ? boardName() : Component.translatable("milosmap_drawing." + name).getString();
            // Über der Knopfreihe (und über den Farben), nie darunter oder auf den Nachbarknöpfen.
            int[] at = place(view, over);
            GuiStyle.tooltip(g, view.font(), words, at[0] + BUTTON / 2 - view.font().width(words) / 2 - 4, at[1] - (palette ? 36 : 17),
                    view.width(), view.height());
        }
    }

    private static String boardName() {
        String board = board();
        if (board.equals(LOCAL)) return SidePanel.text("milosmap_drawing.board.local");
        Boards.Board group = board.isEmpty() ? null : group(board);
        return group == null ? SidePanel.text("milosmap_drawing.board.all") : group.name();
    }

    private void press(MapView view, int index) {
        if (!open) {
            view.closePanel();
            closeWanted = false;
            startTools();
            return;
        }
        boolean was = palette;
        palette = false;
        switch (index) {
            case 0 -> {
                open = false;
                tool = Tool.NONE;
            }
            case 1 -> tool = Tool.PEN;
            case 2 -> tool = Tool.LINE;
            case 3 -> tool = Tool.RECT;
            case 4 -> tool = Tool.ERASER;
            case 5 -> palette = !was;
            case 7 -> {
                width = (width + 1) % WIDTHS.length;
                Settings.setOption(WIDTH, Integer.toString(width));
            }
            case 8 -> view.open("boards");
            case 9 -> undo();
            default -> Settings.setOption(SHOWN, hidden() ? "on" : null);
        }
        if (tool != Tool.NONE) Settings.setOption(TOOL, Integer.toString(tool.ordinal()));
    }

    // ----- Maus und Tasten ---------------------------------------------------------------------------------------------------

    @Override
    public boolean overButton(MapView view, double x, double y) {
        return button(view, x, y) >= 0 || swatch(view, x, y) >= 0;
    }

    @Override
    public boolean mousePressed(MapView view, MouseButtonEvent event) {
        look(view);
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int swatch = swatch(view, event.x(), event.y());
        if (swatch >= 0) {
            GuiStyle.clickSound();
            color = swatch;
            Settings.setOption(COLOR, Integer.toString(color));
            palette = false;
            if (tool == Tool.ERASER) tool = Tool.PEN;
            return true;
        }
        int button = button(view, event.x(), event.y());
        if (button >= 0) {
            GuiStyle.clickSound();
            press(view, button);
            return true;
        }
        if (tool == Tool.NONE || Points.dimensionOf(view.layer()) == null) return false;
        palette = false;
        if (foreign()) {
            // Ohne Einladung: erst fragen, der zweite Klick schreibt.
            if (!asked.equals(board())) {
                asked = board();
                view.toast(SidePanel.text("milosmap_drawing.board.foreign", boardName()));
                return true;
            }
            allowed.add(asked);
        }
        if (tool == Tool.ERASER) {
            erasing = true;
            erasingNow = null;
            erase(view, event.x(), event.y());
        } else {
            drawnOn = view.layer();
            String board = board();
            drawnFor = board.equals(LOCAL) ? null : preview(Points.dimensionOf(drawnOn), board);
            begin(view.pointed(event.x(), event.y()));
        }
        return true;
    }

    private boolean foreign() {
        String board = board();
        if (board.isEmpty() || board.equals(LOCAL) || allowed.contains(board)) return false;
        Boards.Board group = group(board);
        return group != null && !group.mine(me());
    }

    @Override
    public void mouseDragged(MapView view, MouseButtonEvent event) {
        if (erasing) erase(view, event.x(), event.y());
        if (!drawing || current.isEmpty()) return;
        double[] to = view.pointed(event.x(), event.y());
        double[] last = current.get(current.size() - 1);
        if (tool != Tool.PEN && current.size() > 1) current.set(current.size() - 1, to);
        else if (tool != Tool.PEN || Math.hypot(view.screenX(to[0]) - view.screenX(last[0]), view.screenZ(to[1]) - view.screenZ(last[1])) >= 2)
            current.add(to);
        // Mehr Punkte nimmt der Kartenserver nicht je Strich: hier schließen und am selben Punkt weiterzeichnen.
        if (tool == Tool.PEN && drawnFor != null && current.size() >= LIVE_MOST) {
            release();
            begin(to);
        }
        grow();
    }

    /** Ein neuer Strich beginnt an diesem Punkt. */
    private void begin(double[] at) {
        drawing = true;
        live = null;
        pressedAt = System.currentTimeMillis();
        current.clear();
        current.add(at);
        wip = null;
        wipAt = pressedAt;
    }

    @Override
    public void tick(Minecraft mc) {
        // Auch mitten im Ziehen gesichert: ein Absturz nimmt höchstens die letzte Sekunde.
        if (drawing && System.currentTimeMillis() - wipAt >= SAVE_MS) {
            wipAt = System.currentTimeMillis();
            List<int[]> points = tool == Tool.PEN ? blocks(LIVE_MOST) : blocks();
            wip = keepOwn(wip, Points.dimensionOf(drawnOn), form(), points);
        }
        if (!erased.isEmpty() && (mc.gui.screen() != shownIn || System.currentTimeMillis() - erasedAt >= UNDO_MS)) forget();
        // Die Karte ging mitten im Strich zu.
        if (drawing && mc.gui.screen() != shownIn) stop();
        // Auch beim Stillhalten kommt an, was noch fehlt.
        else if (drawing && live != null) grow();
    }

    /** Schickt den Strich, der gerade gezogen wird, in Abständen an den Server. */
    private void grow() {
        long now = System.currentTimeMillis();
        if (!drawing || drawnFor == null || now - pressedAt < LIVE_AFTER) return;
        List<int[]> points = drawn();
        if (points.size() < 2) return;
        if (live == null) start(points);
        else if (!live.busy && !live.failed && live.id != null && now - live.at >= LIVE_MS) push(live, points, false);
    }

    /** Die Punkte des laufenden Strichs: beim Stift alle, sonst Anfang und Ende. */
    private List<int[]> drawn() {
        if (tool != Tool.PEN) return blocks();
        List<int[]> points = blocks(Integer.MAX_VALUE);
        return points.size() > LIVE_MOST ? points.subList(0, LIVE_MOST) : points;
    }

    private void start(List<int[]> points) {
        Live line = live = new Live();
        line.form = form();
        line.color = color;
        line.width = width;
        List<int[]> first = points.size() > LIVE_CHUNK ? points.subList(0, LIVE_CHUNK) : points;
        line.sent = first.size();
        line.last = points(first).toString();
        line.busy = true;
        line.at = System.currentTimeMillis();
        JsonObject data = data(drawnFor, line.form, line.color, line.width, first);
        data.addProperty("zustand", "offen");
        JsonObject request = Requests.request("anlegen", "drawing");
        request.add("daten", data);
        Requests.send(request, answer -> {
            line.busy = false;
            JsonObject object = answer.getAsJsonObject("objekt");
            if (object == null) line.failed = true;
            else {
                line.id = object.get("id").getAsString();
                line.rev = object.get("rev").getAsInt();
            }
            if (line.finishing) finish(line);
        }, problem -> {
            line.busy = false;
            line.failed = true;
            if (line.finishing) finish(line);
        });
    }

    /** Was seit dem letzten Mal dazukam (Stift) oder die neue Lage (Linie, Rechteck). */
    private void push(Live line, List<int[]> points, boolean done) {
        JsonObject request = Requests.request(line.form.equals("freihand") ? "fortschreiben" : "aendern", "drawing");
        request.addProperty("objektId", line.id);
        JsonObject data = new JsonObject();
        boolean last = done;
        int sent = line.sent;
        if (line.form.equals("freihand")) {
            List<int[]> more = points.subList(Math.min(line.sent, points.size()), Math.min(points.size(), line.sent + LIVE_CHUNK));
            if (more.isEmpty() && !done) return;
            data.add("punkte", points(more));
            sent = line.sent + more.size();
            last = done && sent >= points.size();
            if (last) data.addProperty("fertig", true);
        } else {
            JsonArray both = points(points);
            if (both.toString().equals(line.last) && !done) return;
            line.last = both.toString();
            request.addProperty("rev", line.rev);
            data.add("punkte", both);
            if (done) data.addProperty("zustand", "fertig");
        }
        request.add("daten", data);
        line.busy = true;
        line.at = System.currentTimeMillis();
        int now = sent;
        boolean closed = last;
        Requests.send(request, answer -> {
            line.busy = false;
            line.sent = now;
            if (answer.has("rev")) line.rev = answer.get("rev").getAsInt();
            if (closed) keep(line);
            else if (line.finishing) finish(line);
        }, problem -> {
            line.busy = false;
            line.failed = true;
            if (line.finishing) {
                pending.remove(line.preview);
                lost(line.kept, problem);
            }
        });
    }

    /** Losgelassen: den Rest senden und den Strich schließen; kam er nie an, als Ganzes anlegen wie ein kurzer. */
    private void finish(Live line) {
        if (line.busy) return;
        if (line.points.isEmpty()) {
            // Zurück auf den Anfang gezogen: das Angefangene wieder wegnehmen.
            if (line.id != null) {
                JsonObject request = Requests.request("loeschen", "drawing");
                request.addProperty("objektId", line.id);
                request.addProperty("rev", line.rev);
                Requests.send(request, answer -> {}, DrawingFeature::say);
            }
            return;
        }
        if (line.id == null) {
            pending.remove(line.preview);
            // Farbe, Dicke und Gruppe wie beim Loslassen, auch wenn inzwischen anderes gewählt ist.
            send(line.preview.object.deepCopy(), line.form, line.color, line.width, line.points, line.kept);
            return;
        }
        // Auch nach einem Fehler beim Wachsen den Rest noch einmal senden: sonst fehlte er, ohne dass es jemand sagt.
        push(line, line.points, true);
    }

    /** Die eigene Kopie auf den letzten Stand bringen: der Server antwortet beim Fortschreiben nur mit der Nummer. */
    private void keep(Live line) {
        pending.remove(line.preview);
        dropOwn(line.kept);
        for (JsonObject object : Members.objects().of("drawing")) {
            if (!line.id.equals(object.get("id").getAsString())) continue;
            JsonObject copy = object.deepCopy();
            copy.getAsJsonObject("daten").add("punkte", points(line.points));
            copy.getAsJsonObject("daten").addProperty("zustand", "fertig");
            copy.addProperty("rev", line.rev);
            Requests.keep(copy);
            return;
        }
    }

    @Override
    public void mouseReleased(MapView view, MouseButtonEvent event) {
        erasing = false;
        if (!drawing) return;
        release();
    }

    /** Der Strich ist fertig (losgelassen oder abgebrochen). */
    private void release() {
        List<int[]> points = live == null ? blocks() : drawn();
        drawing = false;
        String dimension = Points.dimensionOf(drawnOn);
        String form = live == null ? form() : live.form;
        current.clear();
        Live line = live;
        live = null;
        // Eine Linie oder ein Rechteck ohne Ausdehnung war nur ein Klick.
        boolean whole = !points.isEmpty() && (form.equals("freihand") || points.size() == 2);
        String kept = wip;
        wip = null;
        if (whole && dimension != null) kept = keepOwn(kept, dimension, form, points);
        else dropOwn(kept);
        if (line == null) {
            // „Nur ich“: die eigene Ablage ist der Strich.
            if (dimension != null && whole && drawnFor != null) send(drawnFor, form, color, width, points, kept);
            return;
        }
        line.finishing = true;
        line.points = whole ? List.copyOf(points) : List.of();
        line.preview = new Stroke("", form, argb(line.color), WIDTHS[line.width], line.points, drawnFor);
        line.kept = whole ? kept : null;
        if (whole) {
            pending.add(line.preview);
            if (kept != null) flying.add(kept);
        }
        finish(line);
    }

    /** Der Server nahm den Strich nicht: er bleibt nur bei mir. */
    private void lost(String kept, Component problem) {
        if (kept != null) flying.remove(kept);
        say(problem);
        if (kept != null) MilosMapClient.chat(MilosMapClient.prefixed(Component.translatable("milosmap_drawing.kept")));
    }

    private static JsonObject preview(String dimension, String board) {
        JsonObject preview = new JsonObject();
        preview.addProperty("dimension", dimension);
        Integer world = Members.world();
        if (world != null) preview.addProperty("welt", world);
        if (!board.isEmpty()) preview.addProperty("board", board);
        return preview;
    }

    private String form() {
        return switch (tool) {
            case LINE -> "linie";
            case RECT -> "rechteck";
            default -> "freihand";
        };
    }

    /** Die gezogenen Stellen als Blöcke, ohne Wiederholungen und höchstens so viele, wie ein Strich tragen soll. */
    private List<int[]> blocks() {
        return blocks(MOST_POINTS);
    }

    private List<int[]> blocks(int most) {
        List<int[]> points = new ArrayList<>();
        int step = current.size() <= most ? 1 : (current.size() + most - 1) / most;
        for (int i = 0; i < current.size(); i++) {
            if (i % step != 0 && i != current.size() - 1) continue;
            int x = (int) Math.floor(current.get(i)[0]), z = (int) Math.floor(current.get(i)[1]);
            if (points.isEmpty() || points.get(points.size() - 1)[0] != x || points.get(points.size() - 1)[1] != z) points.add(new int[] {x, z});
        }
        return points;
    }

    private static JsonArray points(List<int[]> points) {
        JsonArray list = new JsonArray();
        for (int[] p : points) {
            JsonArray pair = new JsonArray();
            pair.add(p[0]);
            pair.add(p[1]);
            list.add(pair);
        }
        return list;
    }

    /** {@code base}: Dimension, Welt und Gruppe ({@link #drawnFor}). */
    private static JsonObject data(JsonObject base, String form, int color, int width, List<int[]> points) {
        JsonObject data = base.deepCopy();
        data.addProperty("form", form);
        data.addProperty("farbe", COLORS[color].toLowerCase(Locale.ROOT));
        data.addProperty("breite", WIDTHS[width]);
        data.add("punkte", points(points));
        return data;
    }

    private void send(JsonObject base, String form, int color, int width, List<int[]> points, String kept) {
        Stroke waiting = new Stroke("", form, argb(color), WIDTHS[width], points, base);
        pending.add(waiting);
        if (kept != null) flying.add(kept);
        JsonObject request = Requests.request("anlegen", "drawing");
        request.add("daten", data(base, form, color, width, points));
        Requests.send(request, answer -> {
            pending.remove(waiting);
            dropOwn(kept);
        }, problem -> {
            pending.remove(waiting);
            lost(kept, problem);
        });
    }

    private void erase(MapView view, double x, double y) {
        boolean team = Members.team();
        String me = Mail.key(Minecraft.getInstance().getUser().getProfileId().toString());
        for (Stroke s : strokes(view)) {
            if (s.id.startsWith(LocalStrokes.PREFIX)) {
                if (!touches(corners(view, s.form, s.points), x, y)) continue;
                taken().local.add(s.object);
                dropOwn(s.id);
                continue;
            }
            if (s.id.isEmpty() || !team && !owner(s.object).equals(me) || !touches(corners(view, s.form, s.points), x, y)) continue;
            taken().server.add(s);
            deleting.add(s.id);
        }
    }

    /** Der Schritt, in den das gerade Radierte gehört. */
    private Erased taken() {
        erasedAt = System.currentTimeMillis();
        if (erasingNow == null) erased.add(erasingNow = new Erased(new ArrayList<>(), new ArrayList<>()));
        return erasingNow;
    }

    /** Holt zurück, was der letzte Zug mit dem Radierer genommen hat. */
    private void undo() {
        if (erased.isEmpty()) return;
        Erased step = erased.remove(erased.size() - 1);
        erasingNow = null;
        LocalStrokes own = local();
        for (JsonObject object : step.local) {
            if (own == null) break;
            try {
                own.put(object.get("id").getAsString(), object);
            } catch (IOException e) {
                MilosMapClient.LOG.warn("Cannot bring back the drawing: {}", e.toString());
            }
        }
        for (Stroke s : step.server) deleting.remove(s.id);
    }

    /** Ab jetzt gilt das Radierte: Die Striche beim Server werden gelöscht. */
    private void forget() {
        for (Erased step : erased) {
            for (Stroke s : step.server) {
                Requests.send(Requests.request("loeschen", "drawing", s.object), answer -> deleting.remove(s.id), problem -> {
                    deleting.remove(s.id);
                    say(problem);
                });
            }
        }
        erased.clear();
        erasingNow = null;
    }

    private static String owner(JsonObject object) {
        try {
            return object.getAsJsonObject("erstelltVon").get("id").getAsString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static boolean touches(List<double[]> path, double x, double y) {
        for (int i = 0; i < path.size(); i++) {
            double[] a = path.get(i), b = path.get(Math.min(path.size() - 1, i + 1));
            double dx = b[0] - a[0], dy = b[1] - a[1], length = dx * dx + dy * dy;
            double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / length));
            if (Math.hypot(x - a[0] - t * dx, y - a[1] - t * dy) <= REACH) return true;
        }
        return false;
    }

    private static void say(Component problem) {
        MilosMapClient.chat(MilosMapClient.prefixed(problem.copy().withStyle(ChatFormatting.RED)));
    }

    @Override
    public boolean keyPressed(MapView view, KeyEvent event) {
        look(view);
        if (!open || event.key() != InputConstants.KEY_ESCAPE) return false;
        stop();
        return true;
    }

    @Override
    public void stopping() {
        forget();
    }

    @Override
    public void disconnected() {
        live = null;
        pending.clear();
        erased.clear();
        erasingNow = null;
        deleting.clear();
        flying.clear();
        allowed.clear();
        asked = "";
        wip = null;
    }
}
