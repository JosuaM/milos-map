package io.github.josuam.milosmap.areas;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.Settings;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;
import io.github.josuam.milosmap.drawing.Boards;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Das gewählte Gebiet: Name, Farbe, wer es sieht, wem es gehört, löschen. */
public final class AreaPanel extends PanelTab {
    static final String ID = "area";
    private static final String T = "milosmap_areas.", LAST = "areasVisibility";
    private static final String[] COLORS = {"#ff5555", "#ffaa00", "#ffff55", "#55ff55", "#55ffff", "#5599ff", "#ff55ff", "#ffffff"};

    private String of = "", name = "", owner = "";
    private int seen;
    private String seenId = "";
    private Component status;

    public AreaPanel() {
        super(ID, T + "title", "account");
    }

    static String lastVisibility() {
        String last = Settings.option(LAST, AreaBook.LOCAL);
        if (!AreaBook.shared()) return AreaBook.LOCAL;
        if (last.equals(AreaBook.LOCAL) || last.equals("alle")) return last.equals("alle") ? AreaBook.ALL : AreaBook.LOCAL;
        boolean there = Boards.read(Members.objects().of("board")).stream().anyMatch(b -> b.id().equals(last));
        return there ? last : AreaBook.LOCAL;
    }

    private static Area area() {
        String id = AreaFeature.selected();
        if (id.isEmpty()) return null;
        for (String dimension : List.of("overworld", "nether", "end")) {
            for (Area area : AreaBook.in(dimension)) if (area.id().equals(id)) return area;
        }
        return null;
    }

    @Override
    public boolean available() {
        return !AreaFeature.selected().isEmpty();
    }

    @Override
    public void tick(SidePanel panel) {
        if (seen != Members.objects().revision() || !seenId.equals(AreaFeature.selected())) panel.rebuild();
    }

    @Override
    public void leave(SidePanel panel) {
        status = null;
    }

    @Override
    public void build(SidePanel panel) {
        seen = Members.objects().revision();
        seenId = AreaFeature.selected();
        Area area = area();
        if (area == null) return;
        if (!of.equals(area.id())) {
            of = area.id();
            name = area.name();
            owner = area.assignedName();
            status = null;
        }
        boolean edit = AreaBook.mayEdit(area);
        if (status != null) panel.note(status.getString(), 0xFFFF5555);
        if (!edit) {
            panel.textAt(area::name, () -> GuiStyle.WHITE, PAD, INNER, 2);
            panel.gap(ROW);
            if (!area.assignedName().isEmpty()) panel.note(SidePanel.text(T + "owner", area.assignedName()));
            if (AreaBook.mayShape(area)) panel.note(SidePanel.text(T + "yours"));
            return;
        }
        panel.textBox(T + "name", name, 60, v -> name = v);
        panel.button("area_save", "add", T + "save", () -> {
            if (name.isBlank()) return;
            JsonObject changes = new JsonObject();
            changes.addProperty("name", name.strip());
            change(panel, area, changes);
        });
        colors(panel, area);
        panel.divider();
        visibility(panel, area, AreaBook.LOCAL, "lock", SidePanel.text(T + "local"));
        if (AreaBook.shared()) {
            visibility(panel, area, AreaBook.ALL, "people", SidePanel.text(T + "all"));
            String me = AreaBook.me();
            for (Boards.Board board : Boards.read(Members.objects().of("board"))) {
                if (board.mine(me) || board.id().equals(area.board())) visibility(panel, area, board.id(), "account", board.name());
            }
        }
        if (Members.team() && !area.local()) {
            panel.divider();
            panel.textBox(T + "assign_name", owner, 16, v -> owner = v);
            panel.button("area_assign", "account", T + "assign", () -> assign(panel, area));
            panel.team();
        }
        panel.divider();
        panel.confirmed("area_delete", "delete", T + "delete", () -> AreaBook.delete(area, () -> {
            AreaFeature.select("");
            panel.close();
        }, problem -> failed(panel, problem)));
    }

    private void colors(SidePanel panel, Area area) {
        int step = INNER / COLORS.length;
        panel.row("area_colors", PAD, INNER, ROW, (g, left, top, w, hovered) -> {
            for (int i = 0; i < COLORS.length; i++) {
                int x = left + i * step;
                g.fill(x, top + 2, x + step - 2, top + ROW - 2, AreaBook.color(area).equals(COLORS[i]) ? 0xFFFFFFFF : 0xFF000000);
                g.fill(x + 2, top + 4, x + step - 4, top + ROW - 4, 0xFF000000 | Integer.parseInt(COLORS[i].substring(1), 16));
            }
        }, at -> {
            JsonObject changes = new JsonObject();
            changes.addProperty("farbe", COLORS[Math.max(0, Math.min(COLORS.length - 1, (int) (at * COLORS.length)))]);
            change(panel, area, changes);
        }, null);
        panel.gap(ROW + GAP);
    }

    private void visibility(SidePanel panel, Area area, String value, String symbol, String words) {
        boolean chosen = AreaBook.visibility(area).equals(value);
        panel.row("area_see_" + value, PAD, INNER, ROW, (g, left, top, w, hovered) -> {
            GuiStyle.button(g, left, top, w, ROW, hovered || chosen, true);
            panel.label(g, symbol, words, left, top, w, chosen ? GuiStyle.ACCENT : GuiStyle.WHITE);
        }, at -> {
            if (!chosen) move(panel, area, value);
        }, null);
        panel.gap(ROW + GAP);
    }

    /** Andere Sichtbarkeit: neu anlegen, dann das Alte löschen (der Server ändert die Gruppe eines Gebiets nicht). */
    private void move(SidePanel panel, Area area, String value) {
        Settings.setOption(LAST, value.equals(AreaBook.ALL) ? "alle" : value);
        String dimension = area.object().get("dimension").getAsString();
        AreaBook.create(dimension, value, area.name(), AreaBook.color(area), area.rings(), Members.team() ? area.assignedId() : null, id -> {
            AreaFeature.select(id);
            of = "";
            AreaBook.delete(area, panel::rebuild, problem -> failed(panel, problem));
        }, problem -> failed(panel, problem));
    }

    private void assign(SidePanel panel, Area area) {
        String wanted = owner.strip();
        JsonObject changes = new JsonObject();
        if (wanted.isEmpty()) {
            changes.add("zugewiesen", JsonNull.INSTANCE);
            change(panel, area, changes);
            return;
        }
        var asking = ShareClient.people();
        if (asking == null) {
            failed(panel, Component.translatable("milosmap_inbox.error.nicht_verbunden"));
            return;
        }
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            List<JsonElement> people = new ArrayList<>();
            if (answer != null && answer.has("personen")) answer.getAsJsonArray("personen").forEach(people::add);
            for (JsonElement e : people) {
                JsonObject person = e.getAsJsonObject();
                if (!person.get("name").getAsString().equalsIgnoreCase(wanted)) continue;
                changes.add("zugewiesen", person.get("uuid"));
                change(panel, area, changes);
                return;
            }
            failed(panel, Component.translatable("milosmap_drawing.board.unknown", wanted));
        }));
    }

    private void change(SidePanel panel, Area area, JsonObject changes) {
        AreaBook.change(area, changes, () -> {
            status = null;
            of = "";
            panel.rebuild();
        }, problem -> failed(panel, problem));
    }

    private void failed(SidePanel panel, Component problem) {
        status = problem;
        panel.rebuild();
    }
}
