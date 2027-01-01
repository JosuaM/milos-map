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
import io.github.josuam.milosmap.waypoints.OwnPoints;
import io.github.josuam.milosmap.waypoints.Marker;
import io.github.josuam.milosmap.waypoints.MemberEditor;
import io.github.josuam.milosmap.waypoints.SetStyles;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.chat.Component;

/** Eine Spielerliste und ein Set je Gebiet. Erst „Speichern“ übernimmt alle Felder gemeinsam. */
public final class AreaPanel extends PanelTab {
    static final String ID = "area";
    private static final String T = "milosmap_areas.", LAST = "areasVisibility";
    private static final String[] COLORS = {"#ff5555", "#ffaa00", "#ffff55", "#55ff55", "#55ffff", "#5599ff", "#ff55ff", "#ffffff"};

    private String of = "", name = "", target = "";
    private JsonObject changes = new JsonObject();
    private List<MemberList.Member> players = List.of();
    private boolean sending;
    private static final String LAST_SET = "areasLastSet";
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

    static String lastSet(String visibility) {
        SetStyles.Style style = SetStyles.of(Settings.option(LAST_SET, ""));
        if (visibility.equals(AreaBook.LOCAL)) return style != null && !style.shared() ? style.id() : OwnPoints.PRIVATE;
        return style != null && style.shared() && Members.has(AreaBook.SETS) ? style.id() : "";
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
        of = "";
        setsOpen = false;
        members.clear();
    }

    @Override
    public void build(SidePanel panel) {
        seen = Members.objects().revision();
        seenId = AreaFeature.selected();
        Area area = AreaBook.find(seenId);
        if (area == null) return;
        panel.toggle("area_world", "milos_map.world_pin", () -> io.github.josuam.milosmap.mapscreen.WorldPins.visible("area", area.id(), area.local()), () -> {
            io.github.josuam.milosmap.mapscreen.WorldPins.flip("area", area.id(), area.local());
            panel.rebuild();
        });
        if (!of.equals(area.id())) {
            of = area.id();
            name = area.name();
            changes = new JsonObject();
            players = area.players();
            target = AreaBook.visibility(area);
            status = null;
            setsOpen = false;
            members.clear();
        }
        if (!AreaBook.mayEdit(area)) {
            readOnly(panel, area);
            return;
        }
        Area fresh = preview(area);
        panel.textBox(T + "name", name, 60, v -> name = v);
        boolean rich = area.local() || Members.has(AreaBook.SETS);
        boolean manage = AreaBook.mayManage(area);
        if (manage && rich) setRow(panel, fresh);
        form(panel, fresh, rich);
        if (fresh.status().isEmpty()) colors(panel, fresh);
        if (rich && manage) members.build(panel, "area", players, list -> players = list);
        else showPlayers(panel, area);
        if (status != null) panel.note(status.getString(), 0xFFFF8080);
        panel.saveRow("area_back", panel::close, "area_save", T + (sending ? "saving" : "save"),
                () -> save(panel, area), () -> !sending);
        if (!AreaBook.mayDelete(area)) return;
        panel.confirmed("area_delete", "delete", T + "delete", () -> {
            if (sending) return;
            AreaBook.delete(area, () -> {
                AreaFeature.select("");
                panel.close();
            }, problem -> failed(panel, problem));
        });
    }

    private Area preview(Area area) {
        JsonObject copy = area.object().deepCopy();
        changes.entrySet().forEach(e -> copy.getAsJsonObject("daten").add(e.getKey(), e.getValue()));
        return Area.read(copy);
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
        showPlayers(panel, area);
        if (AreaBook.mayShape(area)) panel.note(SidePanel.text(T + "yours"));
    }

    private void showPlayers(SidePanel panel, Area area) {
        int i = 0;
        for (MemberList.Member member : area.players()) {
            panel.row("area_member" + i++, PAD, INNER, 15, (g, x, y, w, hovered) -> {
                People.draw(g, panel.font(), new Person(member.id(), member.name()), x + 2, y + 1);
                if (member.owner()) io.github.josuam.milosmap.mapscreen.Icons.draw(g, "admin", x + w - 16, y + 1);
            }, null, null);
            panel.gap(15);
        }
    }

    private void save(SidePanel panel, Area area) {
        if (sending) return;
        if (name.isBlank() && area.group() != AreaRules.Group.PLAN) {
            failed(panel, Component.translatable(T + "missing_name"));
            return;
        }
        if (!name.strip().equals(area.name())) changes.addProperty("name", name.strip());
        else changes.remove("name");
        boolean moving = !target.equals(AreaBook.visibility(area));
        boolean local = target.equals(AreaBook.LOCAL);
        if (moving && (!AreaBook.mayDelete(area) || !AreaBook.shared())) {
            failed(panel, Component.translatable("milosmap_inbox.error.nicht_verbunden"));
            return;
        }
        JsonObject patch = changes.deepCopy();
        if (!players.equals(area.players()) || moving && !players.isEmpty()) {
            List<MemberList.Member> resolved = MemberEditor.resolved(players);
            if (!local && resolved.stream().anyMatch(m -> m.id().isEmpty())) {
                failed(panel, Component.translatable(T + "unknown_member"));
                return;
            }
            patch.add("mitglieder", MemberList.json(resolved, !local));
            if (!area.owner().isEmpty()) patch.addProperty("besitzer", "");
            if (!area.assignedId().isEmpty() && !moving && Members.team()) patch.add("zugewiesen", JsonNull.INSTANCE);
        }
        if (patch.size() == 0) {
            saved(panel, area.id());
            return;
        }
        sending = true;
        panel.rebuild();
        if (!moving) {
            AreaBook.change(area, patch, () -> saved(panel, area.id()), problem -> failed(panel, problem));
            return;
        }
        JsonObject copy = area.object().deepCopy();
        patch.entrySet().forEach(e -> copy.getAsJsonObject("daten").add(e.getKey(), e.getValue()));
        AreaBook.copy(Area.read(copy), target, null, id -> AreaBook.delete(area, () -> saved(panel, id), problem -> {
            saved(panel, id);
            failed(panel, Component.translatable(T + "move_error"));
        }), problem -> failed(panel, problem));
    }

    private void saved(SidePanel panel, String id) {
        sending = false;
        Area area = AreaBook.find(id);
        if (area == null) { panel.rebuild(); return; }
        String visibility = AreaBook.visibility(area);
        SetStyles.Style set = SetStyles.of(area.displaySet());
        String label = set == null ? SidePanel.text(T + "public_set") : set.name();
        if (area.group() == AreaRules.Group.FREE && AreaBook.mayManage(area)) {
            Settings.setOption(LAST, visibility.equals(AreaBook.ALL) ? "alle" : visibility);
            Settings.setOption(LAST_SET, area.displaySet());
        }
        panel.screen().toast(SidePanel.text(T + "saved", label));
        if (of.equals(AreaFeature.selected()) && !of.isEmpty()) {
            AreaFeature.select(id);
            of = "";
        }
        status = null;
        panel.rebuild();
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
            set(panel, area, "zustand", value.equals(area.status()) ? "" : value);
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
        boolean local = target.equals(AreaBook.LOCAL);
        SetStyles.Style chosen = SetStyles.of(changes.has("set") ? area.set() : area.displaySet());
        String label = chosen != null ? chosen.name() : SidePanel.text(T + "public_set");
        if (!local && !target.equals(AreaBook.ALL)) {
            String id = target;
            String group = Boards.read(Members.objects().of("board")).stream().filter(b -> b.id().equals(id))
                    .map(Boards.Board::name).findFirst().orElse(id);
            label = SidePanel.text(T + "group", group);
        }
        panel.button("area_set", local ? "lock" : "people", SidePanel.text(T + "set", label), () -> {
            setsOpen = !setsOpen;
            panel.rebuild();
        });
        if (!setsOpen) return;
        boolean move = area.group() == AreaRules.Group.FREE && AreaBook.mayDelete(area);
        boolean shared = AreaBook.shared() && Members.has(AreaBook.SETS);
        for (SetStyles.Style set : SetStyles.all()) {
            if (set.shared() && !shared || !move && set.shared() == area.local()) continue;
            String visibility = set.shared() ? (move ? AreaBook.ALL : AreaBook.visibility(area)) : AreaBook.LOCAL;
            setButton(panel, "area_set_" + set.id(), set, set.name(), chosen != null && chosen.id().equals(set.id()),
                    () -> choose(panel, set, visibility));
        }
        if (move && shared) {
            setButton(panel, "area_set_public", null, SidePanel.text(T + "public_set"), !local && chosen == null && target.isEmpty(),
                    () -> choose(panel, null, AreaBook.ALL));
            for (Boards.Board board : Boards.read(Members.objects().of("board"))) {
                if (board.mine(AreaBook.me()) || board.id().equals(area.board())) {
                    setButton(panel, "area_group_" + board.id(), null, SidePanel.text(T + "group", board.name()),
                            target.equals(board.id()), () -> choose(panel, null, board.id()));
                }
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
    private void choose(SidePanel panel, SetStyles.Style set, String visibility) {
        target = visibility;
        setsOpen = false;
        changes.addProperty("set", set == null ? "" : set.id());
        if (set != null && set.color().matches("#[0-9a-fA-F]{6}")) changes.addProperty("farbe", set.color());
        panel.rebuild();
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
            changes.addProperty("farbe", value.isEmpty() ? set.color() : value);
            panel.rebuild();
        }, null);
        panel.gap(ROW + GAP);
    }

    private void set(SidePanel panel, Area area, String field, String value) {
        changes.addProperty(field, value);
        panel.rebuild();
    }

    private void failed(SidePanel panel, Component problem) {
        sending = false;
        status = problem;
        panel.screen().toast(problem.getString());
        panel.rebuild();
    }
}
