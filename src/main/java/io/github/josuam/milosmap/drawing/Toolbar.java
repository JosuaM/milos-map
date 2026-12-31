package io.github.josuam.milosmap.drawing;

import io.github.josuam.milosmap.areas.AreaBook;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Members;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Welcher Modus (Malen, Planen), welches Werkzeug und welche Farbe gewählt sind und was die Knöpfe dafür tun. Alles bleibt
 * über Schließen und Neustart; die Gebiete fragen hier, was beim Planen gerade gilt.
 */
public final class Toolbar {
    enum Mode { OFF, PAINT, PLAN }

    enum Tool { NONE, PEN, LINE, RECT, ERASER }

    private static final String MODE = "drawingMode", TOOL = "drawingTool", PLAN_TOOL = "planTool";
    private static final String CORNERS = "planCorners", WAND_LEVEL = "areasWandLevel";

    private static Toolbar self;

    private final DrawingFeature drawing;
    private Mode mode = Mode.OFF;
    private Tool tool = Tool.PEN;
    private PlanTool planTool = PlanTool.AREA;
    /** Der Farbknopf, dessen Auswahl offen ist, sonst {@code null}. */
    private String palette;
    /** Ob die Karte gerade einen Platz für die Werkzeuge hat. */
    private boolean usable;

    Toolbar(DrawingFeature drawing) {
        this.drawing = drawing;
        self = this;
    }

    // ----- Was die Gebiete wissen wollen ---------------------------------------------------------------------------------

    /** Das gewählte Planen-Werkzeug, {@link PlanTool#NONE} außerhalb von Planen. */
    public static PlanTool planTool(MapView view) {
        if (self == null) return PlanTool.NONE;
        self.drawing.look(view);
        return !self.open() || self.mode != Mode.PLAN || self.planTool.team() && !Members.team() ? PlanTool.NONE : self.planTool;
    }

    /** Die Farbe, die ein neues Gebiet oder eine Straße jetzt bekommt, als {@code #rrggbb}. */
    public static String planColor() {
        PlanTool chosen = self == null ? PlanTool.AREA : self.planTool;
        return Colors.of(colorKey(Mode.PLAN, chosen.colored() ? chosen.name() : PlanTool.AREA.name()));
    }

    /** Die Farbe des Werkzeugs „Gebiete“. */
    static String areaColor() {
        return Colors.of(colorKey(Mode.PLAN, PlanTool.AREA.name()));
    }

    /** Planen mit „Gebiete“ öffnen, um an einem Entwurf weiterzuzeichnen. */
    public static void planArea(MapView view) {
        if (self == null) return;
        // Das Fenster, aus dem der Aufruf kommt, hatte die Werkzeuge geschlossen: das zählt nicht mehr.
        DrawingFeature.keepTools();
        self.drawing.look(view);
        if (self.mode != Mode.PLAN) self.enter(Mode.PLAN);
        self.planTool = PlanTool.AREA;
        Settings.setOption(PLAN_TOOL, PlanTool.AREA.name());
    }

    /** Das Werkzeug „Gebiete“ so einstellen, wie ein Entwurf angefangen wurde; eine leere Farbe bleibt, wie sie ist. */
    public static void adopt(boolean stairs, String color) {
        Settings.setOption(CORNERS, stairs ? "2" : null);
        if (color != null && color.matches("#[0-9a-f]{6}")) Settings.setOption(colorKey(Mode.PLAN, PlanTool.AREA.name()), color);
    }

    /** Ob das Werkzeug „Gebiete“ Stufen statt gerader Kanten macht. */
    public static boolean stairs() {
        return "2".equals(Settings.option(CORNERS, "1"));
    }

    /** Die Stufe des Zauberstabs, 0 bis 2. */
    public static int wandLevel() {
        String saved = Settings.option(WAND_LEVEL, "1");
        return saved.equals("0") ? 0 : saved.equals("2") ? 2 : 1;
    }

    /** Ob ein Klick hier den Werkzeugen gehört (auch: irgendwo, solange die Farbauswahl offen ist). */
    public static boolean covers(MapView view, double x, double y) {
        return self != null && (self.palette != null || self.button(view, x, y) != null);
    }

    /** Die linke obere Ecke des Knopfs dieser Kennung, {@code null}: Er ist nicht da. */
    public static int[] button(MapView view, String id) {
        if (self == null) return null;
        for (ToolRail.Button button : self.buttons(view)) if (button.id().equals(id)) return new int[] {button.x(), button.y()};
        return null;
    }

    // ----- Modus ---------------------------------------------------------------------------------------------------------

    /** Ob Malen oder Planen auf der gezeigten Karte offen ist. */
    boolean open() {
        return mode != Mode.OFF && usable;
    }

    Mode mode() {
        return mode;
    }

    Tool tool() {
        return tool;
    }

    void usable(boolean there) {
        usable = there;
    }

    /** Eine neue Karte zeigt die Werkzeuge so, wie sie zuletzt waren. */
    void restore() {
        String saved = Settings.option(MODE, "");
        mode = saved.equals("paint") ? Mode.PAINT : saved.equals("plan") ? Mode.PLAN : Mode.OFF;
        tool = Tool.PEN;
        for (Tool known : List.of(Tool.LINE, Tool.ERASER)) if (Settings.option(TOOL, "").equals(String.valueOf(known.ordinal()))) tool = known;
        planTool = PlanTool.AREA;
        for (PlanTool known : PlanTool.values()) {
            if (known != PlanTool.NONE && known.name().equals(Settings.option(PLAN_TOOL, ""))) planTool = known;
        }
    }

    void enter(Mode next) {
        drawing.abort();
        palette = null;
        mode = next;
        Settings.setOption(MODE, next == Mode.PLAN ? "plan" : "paint");
    }

    /** Werkzeuge weglegen: Was gelöscht wurde, gilt ab jetzt. */
    void leave() {
        drawing.abort();
        palette = null;
        Undo.commit(0);
        Undo.clear();
        mode = Mode.OFF;
        Settings.setOption(MODE, null);
    }

    // ----- Knöpfe --------------------------------------------------------------------------------------------------------

    private static String colorKey(Mode mode, String tool) {
        String name = tool.toLowerCase(Locale.ROOT);
        return (mode == Mode.PLAN ? "plan" : "drawing") + Character.toUpperCase(name.charAt(0)) + name.substring(1) + "Color";
    }

    /** Die Farbe des gewählten Mal-Werkzeugs. */
    String paintColor() {
        return Colors.of(colorKey(Mode.PAINT, tool == Tool.LINE ? Tool.LINE.name() : Tool.PEN.name()));
    }

    private static String toolOf(String colorButton) {
        return colorButton.substring(0, colorButton.indexOf('.'));
    }

    private List<ToolRail.Button> buttons(MapView view) {
        return drawing.ready() ? ToolRail.layout(view, mode, Members.team()) : List.of();
    }

    ToolRail.Button button(MapView view, double x, double y) {
        for (ToolRail.Button button : buttons(view)) if (button.covers(x, y)) return button;
        return null;
    }

    void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        ToolRail.Button over = null;
        ToolRail.Face told = null;
        for (ToolRail.Button button : buttons(view)) {
            ToolRail.Face face = face(button.id());
            boolean here = button.covers(mouseX, mouseY);
            ToolRail.draw(g, view, button, face, here);
            if (here) {
                over = button;
                told = face;
            }
        }
        int[] open = palette == null ? null : button(view, palette);
        if (open != null) Colors.draw(g, open[0] - 2, open[1], Colors.of(colorKey(mode, toolOf(palette))));
        else if (over != null) ToolRail.tooltip(g, view, over, told.words());
    }

    /** Wie der Knopf dieser Kennung gerade aussieht. */
    private ToolRail.Face face(String id) {
        if (id.endsWith(".color")) {
            String color = Colors.of(colorKey(mode, toolOf(id)));
            return new ToolRail.Face("", color, null, id.equals(palette), false, true, ToolRail.words("color"));
        }
        return switch (id) {
            case "draw" -> symbol("edit", false, "start");
            case "back" -> symbol("back", false, mode == Mode.PLAN ? "plan.back" : "close");
            case "planner" -> symbol("plan", false, "plan.title");
            case "undo" -> new ToolRail.Face("undo", null, null, false, false, !Undo.empty(), ToolRail.words("undo"));
            case "hide" -> symbol(drawing.hidden() ? "hide" : "view", false, drawing.hidden() ? "show" : "hide");
            case "boards" -> {
                String board = DrawingFeature.board();
                String symbol = board.equals(DrawingFeature.LOCAL) ? "lock" : board.isEmpty() ? "people" : "account";
                yield new ToolRail.Face(symbol, null, null, false, false, true, DrawingFeature.boardName());
            }
            case "web" -> symbol(AreaBook.webShown() ? "view" : "hide", false, AreaBook.webShown() ? "plan.web.hide" : "plan.web.show");
            case "corners" -> symbol(stairs() ? "stairs" : "straight", false, stairs() ? "plan.stairs" : "plan.straight");
            case "level" -> new ToolRail.Face("", null, String.valueOf(wandLevel() + 1), false, false, true,
                    SidePanel.text("milosmap_areas.wand.level" + wandLevel()));
            case "line" -> symbol("line", tool == Tool.LINE, "line");
            case "eraser" -> mode == Mode.PLAN ? plan(PlanTool.ERASER) : symbol("eraser", tool == Tool.ERASER, "eraser");
            case "pen" -> mode == Mode.PLAN ? plan(PlanTool.PEN) : symbol("edit", tool == Tool.PEN, "pen");
            default -> plan(PlanTool.valueOf(id.toUpperCase(Locale.ROOT)));
        };
    }

    private static ToolRail.Face symbol(String symbol, boolean chosen, String words) {
        return new ToolRail.Face(symbol, null, null, chosen, false, true, ToolRail.words(words));
    }

    private ToolRail.Face plan(PlanTool wanted) {
        String words = wanted == PlanTool.AREA ? SidePanel.text("milosmap_areas.tool") : wanted == PlanTool.WAND ? SidePanel.text("milosmap_areas.wand")
                : ToolRail.words("plan." + wanted.name().toLowerCase(Locale.ROOT));
        return new ToolRail.Face(wanted.symbol(), null, null, planTool == wanted, wanted.team(), true, words);
    }

    /** Ein Linksklick: {@code true}, wenn er einem Knopf oder der Farbauswahl galt. */
    boolean click(MapView view, double x, double y) {
        if (palette != null) {
            int[] open = button(view, palette);
            String picked = open == null ? null : Colors.at(open[0] - 2, open[1], x, y);
            if (picked != null) {
                GuiStyle.clickSound();
                Settings.setOption(colorKey(mode, toolOf(palette)), picked);
                palette = null;
                return true;
            }
        }
        ToolRail.Button button = button(view, x, y);
        if (button != null) {
            GuiStyle.clickSound();
            press(view, button.id());
            return true;
        }
        // Daneben geklickt: nur die Auswahl zu.
        return closePalette();
    }

    boolean closePalette() {
        if (palette == null) return false;
        palette = null;
        return true;
    }

    private void press(MapView view, String id) {
        String open = palette;
        palette = null;
        if (id.endsWith(".color")) {
            // Die Farbe gehört zum Werkzeug daneben: Es ist damit auch gewählt.
            press(view, toolOf(id));
            palette = id.equals(open) ? null : id;
            return;
        }
        switch (id) {
            case "draw" -> {
                view.closePanel();
                DrawingFeature.keepTools();
                enter(Mode.PAINT);
            }
            case "back" -> {
                if (mode == Mode.PLAN) {
                    view.closePanel();
                    enter(Mode.PAINT);
                } else leave();
            }
            case "planner" -> enter(Mode.PLAN);
            case "undo" -> drawing.undo();
            case "hide" -> drawing.toggleHidden();
            case "boards" -> view.open("boards");
            case "web" -> AreaBook.toggleWeb();
            case "corners" -> Settings.setOption(CORNERS, stairs() ? null : "2");
            case "level" -> Settings.setOption(WAND_LEVEL, String.valueOf((wandLevel() + 1) % 3));
            default -> {
                if (mode == Mode.PLAN) {
                    planTool = PlanTool.valueOf(id.toUpperCase(Locale.ROOT));
                    Settings.setOption(PLAN_TOOL, planTool.name());
                    // Wie man eine Fläche Ecke für Ecke schließt, sieht man dem Werkzeug nicht an.
                    if (planTool == PlanTool.AREA) view.toast(SidePanel.text("milosmap_areas.help"));
                } else {
                    tool = Tool.valueOf(id.toUpperCase(Locale.ROOT));
                    Settings.setOption(TOOL, Integer.toString(tool.ordinal()));
                }
            }
        }
    }
}
