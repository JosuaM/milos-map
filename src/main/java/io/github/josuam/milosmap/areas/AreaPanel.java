package io.github.josuam.milosmap.areas;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.Settings;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;
import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.drawing.Boards;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.people.People;
import io.github.josuam.milosmap.people.Person;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.waypoints.Marker;
import io.github.josuam.milosmap.waypoints.MemberEditor;
import io.github.josuam.milosmap.waypoints.SetStyles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Das gewählte Gebiet, rechts wie die Wegpunkt-Sets: Name, Besitzer, Art, Status, Einrichtung, Set, Farbe, Mitglieder, wer es
 * sieht, wem es zugewiesen ist, löschen. Wer nicht ändern darf, liest nur.
 */
public final class AreaPanel extends PanelTab {
    static final String ID = "area";
    private static final String T = "milosmap_areas.", LAST = "areasVisibility";
    private static final String[] COLORS = {"#ff5555", "#ffaa00", "#ffff55", "#55ff55", "#55ffff", "#5599ff", "#ff55ff", "#ffffff"};

    private String of = "", name = "", owner = "", assignee = "";
    private final MemberEditor members = new MemberEditor();
    private boolean setsOpen;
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
        setsOpen = false;
        members.clear();
    }

    @Override
    public void build(SidePanel panel) {
        seen = Members.objects().revision();
        seenId = AreaFeature.selected();
        Area area = AreaBook.find(seenId);
        if (area == null) return;
        if (!of.equals(area.id())) {
            of = area.id();
            name = area.name();
            owner = area.owner();
            assignee = area.assignedName();
            status = null;
            setsOpen = false;
            members.clear();
        }
        if (status != null) panel.note(status.getString(), 0xFFFF5555);
        if (!AreaBook.mayEdit(area)) {
            readOnly(panel, area);
            return;
        }
        panel.textBox(T + "name", name, 60, v -> name = v);
        panel.textBox(T + "owner_hint", owner, 80, v -> owner = v);
        panel.button("area_save", "check", T + "save", () -> saveTexts(panel, area));
        // Was ein älterer Kartenserver nicht speichert, wird bei geteilten Gebieten nicht angeboten.
        boolean rich = area.local() || Members.has(AreaBook.SETS);
        form(panel, area, rich);
        if (rich) setRow(panel, area);
        if (area.status().isEmpty()) colors(panel, area);
        if (rich) {
            members.build(panel, "area", area.members(), list -> {
                JsonObject changes = new JsonObject();
                changes.add("mitglieder", MemberList.json(MemberEditor.resolved(list), !area.local()));
                change(panel, area, changes);
            });
        }
        if (area.group() == AreaRules.Group.FREE) visibilities(panel, area);
        if (Members.team() && !area.local()) {
            panel.divider();
            panel.textBox(T + "assign_name", assignee, 16, v -> assignee = v);
            panel.button("area_assign", "account", T + "assign", () -> assign(panel, area));
            panel.team();
        }
        if (!AreaBook.mayDelete(area)) return;
        panel.divider();
        panel.confirmed("area_delete", "delete", T + "delete", () -> AreaBook.delete(area, () -> {
            AreaFeature.select("");
            panel.close();
        }, problem -> failed(panel, problem)));
    }

    private void readOnly(SidePanel panel, Area area) {
        panel.textAt(area::name, () -> GuiStyle.WHITE, PAD, INNER, 2);
        if (!area.name().isEmpty()) panel.gap(ROW);
        if (!area.art().equals(AreaRules.FREE_ART)) panel.note(SidePanel.text(T + "art." + area.art()));
        if (!area.status().isEmpty()) {
            panel.note(SidePanel.text(T + "status." + area.status()), 0xFF000000 | AreaRules.statusColor(area.status()));
        }
        if (!area.furnishing().isEmpty()) panel.note(SidePanel.text(T + "furnishing", SidePanel.text(T + "furnishing." + area.furnishing())));
        SetStyles.Style set = SetStyles.of(area.set());
        if (set != null) panel.note(SidePanel.text(T + "set", set.name()));
        if (!area.owner().isEmpty()) panel.note(SidePanel.text(T + "owner", area.owner()));
        for (int i = 0; i < area.members().size(); i++) {
            MemberList.Member member = area.members().get(i);
            panel.row("area_member" + i, PAD, INNER, 15,
                    (g, x, y, w, hovered) -> People.draw(g, panel.font(), new Person(member.id(), member.name()), x + 2, y + 1), null, null);
            panel.gap(15);
        }
        if (!area.assignedName().isEmpty()) panel.note(SidePanel.text(T + "assigned", area.assignedName()));
        if (AreaBook.mayShape(area)) panel.note(SidePanel.text(T + "yours"));
    }

    private void saveTexts(SidePanel panel, Area area) {
        JsonObject changes = new JsonObject();
        // Ein freies Gebiet braucht einen Namen; Häuser des Dorfplans dürfen ohne sein.
        if (!name.isBlank() || area.group() == AreaRules.Group.PLAN) {
            if (!name.strip().equals(area.name())) changes.addProperty("name", name.strip());
        }
        if (!owner.strip().equals(area.owner())) changes.addProperty("besitzer", owner.strip());
        if (changes.size() > 0) change(panel, area, changes);
    }

    /** Art, Status und Einrichtung. */
    private void form(SidePanel panel, Area area, boolean rich) {
        if (area.group() == AreaRules.Group.PLAN || rich && area.group() == AreaRules.Group.FREE) {
            List<String> arts = area.group() == AreaRules.Group.PLAN
                    ? AreaRules.ARTS.stream().filter(a -> !a.equals(AreaRules.FREE_ART)).toList() : AreaRules.ARTS;
            int state = AreaRules.statusColor(area.status());
            AreaWindow.arts(panel, arts, area.art(), state >= 0 ? state : 0xCFD6E0, art -> set(panel, area, "art", art));
        }
        AreaWindow.status(panel, area.status(), value -> {
            // Nur ablegen lässt sich ein Status bei Gebieten auf diesem PC; der Kartenserver kennt kein „ohne“.
            if (!value.equals(area.status())) set(panel, area, "zustand", value);
            else if (area.local()) {
                JsonObject changes = new JsonObject();
                changes.add("zustand", JsonNull.INSTANCE);
                change(panel, area, changes);
            }
        });
        panel.note(SidePanel.text(area.status().isEmpty() ? T + "status.none" : T + "status." + area.status()),
                area.status().isEmpty() ? GuiStyle.MUTED : 0xFF000000 | AreaRules.statusColor(area.status()));
        if (!AreaRules.furnished(area.art())) return;
        List<String> steps = AreaRules.FURNISHING;
        String next = area.furnishing().equals(steps.getLast()) ? "" : steps.get(steps.indexOf(area.furnishing()) + 1);
        String words = SidePanel.text(T + "furnishing",
                SidePanel.text(T + "furnishing." + (area.furnishing().isEmpty() ? "none" : area.furnishing())));
        int color = AreaRules.furnishingColor(area.furnishing());
        panel.row("area_furnishing", PAD, INNER, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered, true);
            if (color >= 0) Marker.dot(g, x + 10, y + ROW / 2, 3, 0xFF000000 | color, 0xFF101010);
            g.text(panel.font(), panel.font().plainSubstrByWidth(words, w - 26), x + 20, y + 6, GuiStyle.WHITE);
        }, at -> set(panel, area, "einrichtung", next), null);
        panel.gap(ROW + GAP);
    }

    private void setRow(SidePanel panel, Area area) {
        SetStyles.Style chosen = SetStyles.of(area.set());
        setButton(panel, "area_set", chosen, SidePanel.text(T + "set", chosen == null ? SidePanel.text(T + "set_none") : chosen.name()),
                setsOpen, () -> {
                    setsOpen = !setsOpen;
                    panel.rebuild();
                });
        if (!setsOpen) return;
        setButton(panel, "area_set_none", null, SidePanel.text(T + "set_none"), chosen == null, () -> choose(panel, area, null));
        for (SetStyles.Style set : SetStyles.all()) {
            // Ein geteiltes Gebiet kann nur in ein Set, das auch die anderen haben.
            if (area.local() || set.shared()) {
                setButton(panel, "area_set_" + set.id(), set, set.name(), chosen != null && chosen.id().equals(set.id()),
                        () -> choose(panel, area, set));
            }
        }
        panel.divider();
    }

    private static void setButton(SidePanel panel, String id, SetStyles.Style set, String words, boolean marked, Runnable action) {
        int dot = set == null ? 0 : Marker.color(null, set.color(), "", 0);
        panel.row(id, PAD, INNER, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered || marked, true);
            if (dot != 0) Marker.dot(g, x + 10, y + ROW / 2, 3, dot, 0xFF101010);
            g.text(panel.font(), panel.font().plainSubstrByWidth(words, w - 26), x + 20, y + 6, marked ? GuiStyle.ACCENT : GuiStyle.WHITE);
        }, at -> action.run(), null);
        panel.gap(ROW + GAP);
    }

    /** Ein anderes Set: Hat es eine Farbe, übernimmt das Gebiet sie. */
    private void choose(SidePanel panel, Area area, SetStyles.Style set) {
        setsOpen = false;
        JsonObject changes = new JsonObject();
        changes.addProperty("set", set == null ? "" : set.id());
        if (set != null && set.color().matches("#[0-9a-fA-F]{6}")) changes.addProperty("farbe", set.color());
        change(panel, area, changes);
    }

    /** Die Farbe des Gebiets; mit einem Set zeigt das erste Feld (mit Strich) dessen Farbe. */
    private void colors(SidePanel panel, Area area) {
        SetStyles.Style set = SetStyles.of(area.set());
        List<String> choices = new ArrayList<>();
        if (set != null && set.color().matches("#[0-9a-fA-F]{6}")) choices.add("");
        choices.addAll(List.of(COLORS));
        int step = INNER / choices.size();
        panel.row("area_colors", PAD, step * choices.size(), ROW, (g, left, top, w, hovered) -> {
            for (int i = 0; i < choices.size(); i++) {
                String value = choices.get(i);
                int x = left + i * step;
                String shown = value.isEmpty() ? set.color() : value;
                g.fill(x, top + 2, x + step - 2, top + ROW - 2, AreaBook.color(area).equalsIgnoreCase(shown) ? 0xFFFFFFFF : 0xFF000000);
                g.fill(x + 2, top + 4, x + step - 4, top + ROW - 4, 0xFF000000 | Integer.parseInt(shown.substring(1), 16));
                if (value.isEmpty()) g.fill(x + 4, top + ROW / 2 - 1, x + step - 6, top + ROW / 2 + 1, 0xFF000000);
            }
        }, at -> {
            String value = choices.get(Math.max(0, Math.min(choices.size() - 1, (int) (at * choices.size()))));
            JsonObject changes = new JsonObject();
            changes.addProperty("farbe", value.isEmpty() ? set.color() : value);
            change(panel, area, changes);
        }, null);
        panel.gap(ROW + GAP);
    }

    private void visibilities(SidePanel panel, Area area) {
        panel.divider();
        visibility(panel, area, AreaBook.LOCAL, "lock", SidePanel.text(T + "local"));
        if (!AreaBook.shared()) return;
        visibility(panel, area, AreaBook.ALL, "people", SidePanel.text(T + "all"));
        String me = AreaBook.me();
        for (Boards.Board board : Boards.read(Members.objects().of("board"))) {
            if (board.mine(me) || board.id().equals(area.board())) visibility(panel, area, board.id(), "account", board.name());
        }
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
        AreaBook.copy(area, value, Members.team() ? area.assignedId() : null, id -> {
            AreaFeature.select(id);
            of = "";
            AreaBook.delete(area, panel::rebuild, problem -> failed(panel, problem));
        }, problem -> failed(panel, problem));
    }

    private void assign(SidePanel panel, Area area) {
        String wanted = assignee.strip();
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

    private void set(SidePanel panel, Area area, String field, String value) {
        JsonObject changes = new JsonObject();
        changes.addProperty(field, value);
        change(panel, area, changes);
    }

    private void change(SidePanel panel, Area area, JsonObject changes) {
        AreaBook.change(area, changes, () -> changed(panel), problem -> failed(panel, problem));
    }

    private void changed(SidePanel panel) {
        status = null;
        panel.rebuild();
    }

    private void failed(SidePanel panel, Component problem) {
        status = problem;
        panel.rebuild();
    }
}
