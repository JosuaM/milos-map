package io.github.josuam.milosmap.waypoints;

import io.github.josuam.milosmap.areas.SetAreas;
import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.panel.CoordinateBoxes;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.photos.PhotoFeature;
import io.github.josuam.milosmap.MapBridge;
import com.google.gson.JsonParseException;
import com.google.gson.Gson;
import io.github.josuam.milosmap.Keep;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.share.Members;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/**
 * Der Reiter „Wegpunkte“: private und geteilte Sets, die Todespunkte und der Verlauf des Gelöschten. Private Punkte bleiben
 * auf diesem Rechner; geteilte liegen auf dem Kartenserver (ändern darf sie das Team).
 */
public final class WaypointPanel extends PanelTab {
    private static final int ONLINE = 0xFF7FD06A;
    private static final List<String> VISIBILITIES = List.of("oeffentlich", "geschuetzt", "teamintern");
    /** Die Auswahl „Geteilt“, solange der Kartenserver noch kein solches Set hat. */
    private static final String SHARED_NEW = "shared:new";
    /** Eine Anfrage zum Speichern läuft: Speichern wartet auf die Antwort, sonst entsteht der Punkt doppelt. */
    private boolean sending;

    /** Was gerade bearbeitet wird. */
    private static final class Form {
        /** {@code null}: ein neuer Punkt. */
        Waypoints.Spot spot;
        String dimension, title = "", x, z, y = "", set = OwnPoints.PRIVATE, category = "", icon = "";
        List<MemberList.Member> people = List.of();
        /** Wo das Formular geöffnet wurde. */
        int fromX, fromZ;
    }

    /** Was vom Formular gemerkt wird (ohne den Punkt selbst). */
    private record Typed(String dimension, int fromX, int fromZ, String title, String x, String y, String z, String set, String category,
            String icon, List<MemberList.Member> people) {}

    private static String key(Form form) {
        if (form.spot == null) return "wp.new";
        return "wp.edit." + (form.spot.server() != null ? form.spot.server().id() : form.dimension + ":" + form.spot.x() + ":" + form.spot.z());
    }

    /** Ein Entwurf, der einen Absturz, eine Trennung oder Schaden überstanden hat. */
    record Ghost(String dimension, int fromX, int fromZ, String title, int x, int z) {}

    private static String ghostText = "";
    private static Ghost ghost;

    static Ghost ghost() {
        String stored = Keep.get("wp.new");
        if (stored.equals(ghostText)) return ghost;
        ghostText = stored;
        ghost = null;
        try {
            Typed typed = new Gson().fromJson(stored, Typed.class);
            if (typed != null) ghost = new Ghost(typed.dimension(), typed.fromX(), typed.fromZ(), typed.title(), Integer.parseInt(typed.x().trim()),
                    Integer.parseInt(typed.z().trim()));
        } catch (JsonParseException | NumberFormatException | NullPointerException e) {
            ghost = null;
        }
        return ghost;
    }

    private void keep() {
        if (form != null) {
            Keep.put(key(form), new Gson().toJson(new Typed(form.dimension, form.fromX, form.fromZ, form.title, form.x, form.y, form.z,
                    form.set, form.category, form.icon, form.people)));
        }
        if (restored) Keep.put("wp.set", newSet);
    }

    private boolean restored;

    /** Holt Angefangenes zurück: an derselben Stelle alles, an einer anderen nur, was nicht zur Stelle gehört. */
    private static void restore(Form form) {
        Typed old;
        try {
            old = new Gson().fromJson(Keep.get(key(form)), Typed.class);
        } catch (JsonParseException e) {
            return;
        }
        if (old == null || old.title() == null) return;
        boolean same = form.dimension.equals(old.dimension()) && form.fromX == old.fromX() && form.fromZ == old.fromZ();
        if (!same && form.spot != null) return;
        form.title = old.title();
        form.set = old.set();
        form.category = old.category();
        form.icon = old.icon();
        if (old.people() != null) form.people = old.people();
        if (same) {
            form.x = old.x();
            form.y = old.y();
            form.z = old.z();
        }
    }

    private record Choice(String id, String name) {}

    private final Set<String> open = new HashSet<>();
    private Form form;
    private boolean history, people, creating;
    /** Das Set, dessen Auswahl zum selbsttätigen Löschen gerade offen ist. */
    private String lifetimeFor;
    /** Für diesen Punkt wird gerade das Xaero-Set gewählt. */
    private String choosing;
    /** Eben eingetragen: die Frage nach dem Live-Aktualisieren. */
    private String asking;
    private String newSet = "";
    private int newVisibility = 1;
    private String seen = "";
    private Component shownError;

    public WaypointPanel() {
        super("waypoints", "milosmap_waypoints.title", "waypoint");
    }

    @Override
    public boolean available() {
        return OwnPointsFeature.points() != null && !ServerRules.blocked(ServerRules.Block.WAYPOINTS);
    }

    private static String now() {
        return Members.objects().revision() + "|" + Members.role() + "|" + OwnPointsFeature.revision() + "|" + Symbols.revision() + "|" + SetAreas.state();
    }

    @Override
    public void tick(SidePanel panel) {
        keep();
        if (Waypoints.pending != null || Waypoints.openSet != null || form == null && choosing == null && !now().equals(seen)
                || form != null && shownError != Waypoints.error) panel.rebuild();
    }

    @Override
    public void leave(SidePanel panel) {
        if (form != null && Minecraft.getInstance().level != null && !(panel.screen() instanceof MapScreen map && map.interrupted())) {
            Keep.put(key(form), "");
        } else {
            keep();
        }
        form = null;
        history = false;
        people = false;
        creating = false;
        lifetimeFor = null;
        choosing = null;
        asking = null;
    }

    @Override
    public void build(SidePanel panel) {
        seen = now();
        if (!restored) {
            restored = true;
            newSet = Keep.get("wp.set");
        }
        if (Waypoints.pending != null) {
            edit(Waypoints.pending);
            Waypoints.pending = null;
        }
        if (Waypoints.openSet != null) {
            open.add(Waypoints.openSet);
            form = null;
            history = false;
            Waypoints.openSet = null;
        }
        if (form != null) buildForm(panel);
        else if (history) buildHistory(panel);
        else if (people) buildPeople(panel);
        else if (choosing != null && Waypoints.point(choosing) != null) buildChoice(panel, Waypoints.point(choosing));
        else buildList(panel);
    }

    private void edit(Waypoints.Edit edit) {
        Waypoints.error = null;
        editor.clear();
        choosing = null;
        asking = null;
        history = false;
        form = new Form();
        form.spot = edit.spot();
        form.dimension = edit.dimension();
        form.x = String.valueOf(edit.x());
        form.z = String.valueOf(edit.z());
        form.fromX = edit.x();
        form.fromZ = edit.z();
        Waypoints.Spot spot = edit.spot();
        if (spot == null) {
            Minecraft mc = Minecraft.getInstance();
            // Am eigenen Standort kennt man die Höhe.
            if (mc.player != null && edit.x() == mc.player.getBlockX() && edit.z() == mc.player.getBlockZ()) form.y = String.valueOf(mc.player.getBlockY());
            restore(form);
            return;
        }
        form.title = spot.name();
        form.set = spot.set();
        form.icon = spot.icon();
        form.category = spot.own() != null ? spot.own().category() == null ? "" : spot.own().category() : Marker.categoryOf(spot.server().color());
        if (spot.y() != null) form.y = String.valueOf(spot.y());
        form.people = spot.server() != null ? Places.memberList(spot.server().id()) : spot.own().members();
        restore(form);
    }

    // ----- Liste -------------------------------------------------------------------------------------------------------------

    private static String privateName() {
        return SidePanel.text("milosmap_waypoints.private_set");
    }

    /** Oben „Neues Set“, dann die eigenen und die geteilten Sets als je ein Kasten, unten was alle betrifft. */
    private void buildList(SidePanel panel) {
        OwnPoints own = OwnPointsFeature.points();
        if (creating) buildNewSet(panel, own);
        else {
            panel.button("wp_new_set", "add", "milosmap_waypoints.new_set", () -> {
                creating = true;
                panel.rebuild();
            });
        }
        if (asking != null) buildQuestion(panel);
        panel.heading("milosmap_waypoints.heading.private");
        localSet(panel, own, OwnPoints.PRIVATE, privateName(), null);
        for (OwnPoints.LocalSet set : own.sets()) localSet(panel, own, set.id(), set.name(), set);
        deathSet(panel, own);
        List<Points.Group> groups = Waypoints.groups();
        List<Points.Point> points = Waypoints.points();
        if (!groups.isEmpty()) panel.heading("milosmap_waypoints.heading.shared");
        for (Points.Group group : groups) serverSet(panel, group, points.stream().filter(p -> p.group().equals(group.id())).toList());
        if (SetAreas.count(SetStyles.SHARED) > 0) {
            String id = SetStyles.SHARED;
            header(panel, id, SidePanel.text("milosmap_waypoints.shared_set"), "people", 0, 0, Waypoints.inWorld(id),
                    () -> Waypoints.setInWorld(id, !Waypoints.inWorld(id)), "milosmap_waypoints.origin.server", null, "");
            panel.gap(ROW + GAP);
            if (open.contains(id)) SetAreas.rows(panel, id);
        }
        SetAreas.loose(panel, open);
        panel.note(SidePanel.text("milosmap_waypoints.how_to_add"));
        panel.divider();
        panel.toggle("wp_shown", "milosmap_waypoints.shown", Waypoints::shown, () -> {
            Settings.setOption("waypoints", Waypoints.shown() ? "off" : null);
            panel.rebuild();
        });
        panel.toggle("wp_pictures", "milosmap_waypoints.pictures", PhotoFeature::marksShown, () -> {
            PhotoFeature.toggleMarks();
            panel.rebuild();
        });
        if (!Places.homes(Members.objects().of("waypoint")).isEmpty()) {
            panel.button("wp_people", "people", "milosmap_waypoints.people", () -> {
                people = true;
                panel.rebuild();
            });
        }
        if (!own.history().isEmpty()) {
            panel.button("wp_history", "age", SidePanel.text("milosmap_waypoints.history", own.history().size()), () -> {
                history = true;
                panel.rebuild();
            });
        }
    }

    private void buildNewSet(SidePanel panel, OwnPoints own) {
        panel.textBox("milosmap_waypoints.new_set", newSet, 60, value -> newSet = value);
        panel.button("wp_add_local", "lock", "milosmap_waypoints.add_local", () -> {
            if (newSet.isBlank()) return;
            try {
                open.add(own.addSet(newSet.trim()).id());
                newSet = "";
                creating = false;
            } catch (IOException e) {
                failed(e);
            }
            panel.rebuild();
        });
        if (Members.team()) {
            panel.button("wp_visibility", "visible", "milosmap_waypoints.visibility." + VISIBILITIES.get(newVisibility), () -> {
                newVisibility = (newVisibility + 1) % VISIBILITIES.size();
                panel.rebuild();
            });
            panel.team();
            panel.button("wp_add_set", "people", "milosmap_waypoints.add_set", () -> {
                if (newSet.isBlank() || sending) return;
                sending = true; // ein zweiter Klick vor der Antwort legte das Set doppelt an
                Waypoints.send(Points.createGroup(newSet.trim(), VISIBILITIES.get(newVisibility), Members.world()), answer -> {
                    newSet = "";
                    creating = false;
                    panel.rebuild();
                }, () -> sending = false);
            });
            panel.team();
        }
        panel.button("wp_new_cancel", "back", "milosmap_waypoints.cancel", () -> {
            creating = false;
            panel.rebuild();
        });
        panel.divider();
    }

    private static void failed(IOException e) {
        MilosMapClient.LOG.warn("Cannot keep the waypoints: {}", e.toString());
    }

    /**
     * Die Kopfzeile eines Sets: Pfeil (auf oder zu), Zeichen, Name. Ganz rechts steht in jedem Set an derselben Stelle das Auge
     * („im Spiel“), links davon bleiben {@code extra} Pixel frei.
     */
    private void header(SidePanel panel, String id, String name, String symbol, int count, int extra, boolean world, Runnable flip, String tip,
            Integer color, String tint) {
        boolean expanded = open.contains(id);
        boolean sorts = !Waypoints.DEATHS_SET.equals(id), off = SetStyles.hidden(id);
        String words = name + " (" + (count + (sorts ? SetAreas.count(id) : 0)) + ")";
        if (sorts) SetStyleRows.shown(panel, id, PAD + INNER - 43);
        panel.row("wp_set_" + name, PAD, INNER - (sorts ? 46 : 23) - extra, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered || expanded, true);
            Icons.draw(g, expanded ? "down" : "more", x + 3, y + 4);
            Icons.draw(g, symbol, x + 16, y + 4);
            int dot = Marker.color(null, tint, "", 0);
            if (dot != 0) Marker.dot(g, x + w - 8, y + ROW / 2, 2, dot, 0xFF101010);
            g.text(panel.font(), panel.font().plainSubstrByWidth(words, w - (dot != 0 ? 48 : 36)), x + 32, y + 6, off ? GuiStyle.MUTED : color == null ? GuiStyle.WHITE : color);
        }, at -> {
            if (!open.remove(id)) open.add(id);
            lifetimeFor = null;
            panel.rebuild();
        }, tip);
        panel.row("wp_active_" + name, PAD + INNER - 20, 20, ROW, (g, x, y, w, hovered) ->
                GuiStyle.iconButton(g, x, y, world ? "view" : "hide", hovered, world), at -> {
            flip.run();
            panel.rebuild();
        }, world ? "milosmap_waypoints.world_on_tip" : "milosmap_waypoints.world_off_tip");
    }

    private void localSet(SidePanel panel, OwnPoints own, String id, String name, OwnPoints.LocalSet set) {
        List<OwnPoints.Own> points = own.all().stream().filter(p -> !p.death() && p.setId().equals(id)).toList();
        int mark = panel.mark(), top = panel.y();
        header(panel, id, name, "lock", points.size(), 0, Waypoints.inWorld(id), () -> Waypoints.setInWorld(id, !Waypoints.inWorld(id)),
                "milosmap_waypoints.origin.local", null, own.color(id));
        panel.gap(ROW + GAP);
        if (open.contains(id)) localContent(panel, own, id, set, points);
        panel.card(mark, top, open.contains(id));
    }

    private void localContent(SidePanel panel, OwnPoints own, String id, OwnPoints.LocalSet set, List<OwnPoints.Own> points) {
        if (points.isEmpty() && SetAreas.count(id) == 0) panel.note(SidePanel.text("milosmap_waypoints.empty"));
        for (OwnPoints.Own point : points) {
            Waypoints.Spot spot = spotOf(point);
            row(panel, spot, point.dimension(), point.dimension().equals(shownDimension(panel)), 2);
            panel.icon("wp_edit_" + point.name(), PAD + INNER - 43, "edit", "milosmap_waypoints.menu.edit", () -> {
                edit(new Waypoints.Edit(spot, point.dimension(), point.x(), point.z()));
                panel.rebuild();
            });
            panel.icon("wp_delete_" + point.name(), PAD + INNER - 20, "delete", "milosmap_waypoints.menu.delete",
                    () -> Waypoints.delete(spot, panel.screen()));
            panel.gap(ROW + GAP);
        }
        SetAreas.rows(panel, id);
        PointVisibility.height(panel, id);
        keyToggle(panel, id);
        setColor(panel, id, own.color(id), chosen -> {
            SetAreas.recolor(id, own.color(id), chosen);
            try {
                own.color(id, chosen);
            } catch (IOException e) {
                failed(e);
            }
        });
        SetStyleRows.build(panel, id);
        if (set == null) return;
        long left = set.hours() <= 0 ? 0 : hoursLeft(set.until());
        lifetime(panel, "wp_lifetime", id, left, hours -> {
            try {
                own.lifetime(id, hours, System.currentTimeMillis());
            } catch (IOException e) {
                failed(e);
            }
        }, false);
        panel.confirmed("wp_delete_set_" + id, "delete", "milosmap_waypoints.delete_set", () -> {
            try {
                own.removeSet(id);
            } catch (IOException e) {
                failed(e);
            }
            panel.rebuild();
        });
    }

    private static Waypoints.Spot spotOf(OwnPoints.Own p) {
        return new Waypoints.Spot(p.name(), p.x(), p.y(), p.z(), Waypoints.color(p),
                p.icon() == null ? "" : p.icon(), p.death(), p.death() ? "" : p.setId(), null, p);
    }

    private static long hoursLeft(long until) {
        return Math.max(1, (until - System.currentTimeMillis() + 3_599_999) / 3_600_000);
    }

    /**
     * „Selbst löschen“: erst die Auswahl aufklappen, dann die Dauer, und eine Dauer erst beim zweiten Klick. Sonst wäre ein Set
     * samt Punkten mit einem verirrten Klick zum Löschen vorgemerkt.
     */
    private void lifetime(SidePanel panel, String buttonId, String setId, long left, IntConsumer choose, boolean team) {
        String words = left == 0 ? SidePanel.text("milosmap_waypoints.lifetime.never") : SidePanel.text("milosmap_waypoints.lifetime.left", left);
        panel.button(buttonId, "age", words, () -> {
            lifetimeFor = setId.equals(lifetimeFor) ? null : setId;
            panel.unask();
            panel.rebuild();
        });
        if (team) panel.team();
        if (!setId.equals(lifetimeFor)) return;
        panel.note(SidePanel.text(team ? "milosmap_waypoints.lifetime.warn_shared" : "milosmap_waypoints.lifetime.warn"));
        for (int hours : OwnPoints.LIFETIMES) {
            Runnable set = () -> {
                lifetimeFor = null;
                choose.accept(hours);
                panel.rebuild();
            };
            String key = "milosmap_waypoints.lifetime.set_" + hours, id = buttonId + "_" + hours;
            if (hours == 0) panel.button(id, "check", key, set);
            else panel.confirmed(id, "age", key, set);
            if (team) panel.team();
        }
    }

    /** Laufzeit eines geteilten Sets (nur Team, auch der Server lässt nur das Team; das Standard-Set „Geteilt“ bleibt immer). */
    private void sharedLifetime(SidePanel panel, Points.Group group) {
        long left = group.until() <= 0 ? 0 : hoursLeft(group.until());
        if (!Members.team() || isShared(group)) {
            if (left > 0) panel.note(SidePanel.text("milosmap_waypoints.lifetime.left", left));
            return;
        }
        lifetime(panel, "wp_lifetime_" + group.id(), group.id(), left,
                hours -> Waypoints.send(Points.lifetime(group, hours, System.currentTimeMillis()), answer -> panel.rebuild()), true);
    }

    /** Die Farbe aller Punkte des Sets ohne eigene Farbe; ein Klick nimmt die nächste. */
    private static void setColor(SidePanel panel, String id, String color, Consumer<String> choose) {
        cycle(panel, "wp_color_" + id, Marker.SET_COLORS, color, "milosmap_waypoints.set_color", choose,
                value -> SidePanel.text("milosmap_waypoints.color." + Marker.SET_COLORS.indexOf(value)), Marker.color(null, color, "", 0), "");
    }

    private static void keyToggle(SidePanel panel, String id) {
        Component key = Waypoints.setKeyName();
        String words = key == null ? SidePanel.text("milosmap_waypoints.key_set_unbound")
                : SidePanel.text("milosmap_waypoints.key_set", key.getString());
        panel.toggle("wp_key_" + id, words, () -> id.equals(Settings.option(Waypoints.KEY_SET, OwnPoints.PRIVATE)), () -> {
            Settings.setOption(Waypoints.KEY_SET, id);
            panel.rebuild();
        }, "milosmap_waypoints.key_set_tip");
    }

    private static void row(SidePanel panel, Waypoints.Spot spot, String dimension, boolean here, int buttons) {
        if (!spot.death()) PointVisibility.buttons(panel, spot, buttons);
        panel.row("wp_point_" + spot.name(), PAD + 8, INNER - 8 - buttons * 23 - (spot.death() ? 0 : 57), ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered, here);
            if (spot.death()) Icons.draw(g, "grave", x + 4, y + 4);
            else Marker.draw(g, x + 11, y + 10, 3, spot.color(), spot.icon(), false);
            g.text(panel.font(), panel.font().plainSubstrByWidth(spot.name(), w - 26), x + 22, y + 6, here ? GuiStyle.WHITE : 0xFF909090);
        }, at -> {
            if (here) panel.screen().centerBeside(spot.x() + 0.5, spot.z() + 0.5);
            else panel.screen().jumpTo(dimension, spot.x(), spot.z());
        }, Waypoints.words(spot));
    }

    private void deathSet(SidePanel panel, OwnPoints own) {
        List<OwnPoints.Own> deaths = new ArrayList<>(own.all().stream().filter(OwnPoints.Own::death).toList());
        if (deaths.isEmpty()) return;
        int mark = panel.mark(), top = panel.y();
        header(panel, Waypoints.DEATHS_SET, SidePanel.text("milosmap_waypoints.deaths_set"), "grave", deaths.size(), 0, Settings.deathsInWorld, () -> {
            Settings.deathsInWorld = !Settings.deathsInWorld;
            Settings.save();
        }, null, null, "");
        panel.gap(ROW + GAP);
        if (open.contains(Waypoints.DEATHS_SET)) deathContent(panel, deaths);
        panel.card(mark, top, open.contains(Waypoints.DEATHS_SET));
    }

    private void deathContent(SidePanel panel, List<OwnPoints.Own> deaths) {
        keyToggle(panel, Waypoints.DEATHS_SET);
        for (OwnPoints.Own death : deaths.reversed()) {
            Waypoints.Spot spot = spotOf(death);
            row(panel, spot, death.dimension(), death.dimension().equals(shownDimension(panel)), 1);
            panel.icon("wp_delete_death", PAD + INNER - 20, "delete", "milosmap_waypoints.menu.delete",
                    () -> Waypoints.delete(spot, panel.screen()));
            panel.gap(ROW + GAP);
        }
    }

    public static void xaero(SidePanel panel) {
        if (Waypoints.minimap().world() == null) return;
        for (Points.Group group : Waypoints.groups()) {
            panel.button("wp_fetch_" + group.name(), "import", SidePanel.text("milosmap_waypoints.fetch_group", group.name()),
                    () -> Waypoints.fetch(group, false));
        }
    }

    private void serverSet(SidePanel panel, Points.Group group, List<Points.Point> points) {
        boolean xaero = Waypoints.minimap().world() != null;
        XaeroState.Scope fetched = xaero ? Waypoints.fetched() : null;
        Boolean live = fetched == null ? null : fetched.groups.get(group.id());
        int mark = panel.mark(), top = panel.y();
        header(panel, group.id(), group.name(), live == null ? "people" : live ? "refresh" : "check", points.size(), 0,
                Waypoints.inWorld(group.id()), () -> Waypoints.setInWorld(group.id(), !Waypoints.inWorld(group.id())),
                live == null ? "milosmap_waypoints.origin.server" : live ? "milosmap_waypoints.state.live" : "milosmap_waypoints.state.fetched",
                live == null ? null : ONLINE, group.color());
        panel.gap(ROW + GAP);
        if (open.contains(group.id())) serverContent(panel, group, points, xaero, fetched);
        panel.card(mark, top, open.contains(group.id()));
    }

    private void serverContent(SidePanel panel, Points.Group group, List<Points.Point> points, boolean xaero, XaeroState.Scope fetched) {
        panel.note(SidePanel.text("milosmap_waypoints.visibility." + group.visibility()));
        if (points.isEmpty() && SetAreas.count(group.id()) == 0) panel.note(SidePanel.text("milosmap_waypoints.empty"));
        String shownIn = shownDimension(panel);
        boolean team = Members.team();
        for (Points.Point point : points) {
            boolean here = shownIn != null && point.at(shownIn) != null;
            String dimension = here ? shownIn : point.all().keySet().stream().findFirst().orElse(null);
            if (dimension == null) continue;
            Points.Pos pos = point.at(dimension);
            Waypoints.Spot spot = new Waypoints.Spot(point.title(), pos.x(), pos.y(), pos.z(), Waypoints.color(point), point.icon(), false,
                    group.id(), point, null);
            boolean edit = Places.editable(point.id());
            row(panel, spot, dimension, here, (xaero ? 1 : 0) + (edit ? 1 : 0));
            if (xaero) {
                panel.icon("wp_xaero_" + point.title(), PAD + INNER - (edit ? 43 : 20), "import", "milosmap_waypoints.menu.xaero", () -> {
                    choosing = point.id();
                    panel.rebuild();
                });
            }
            if (edit) {
                panel.icon("wp_edit_" + point.title(), PAD + INNER - 20, "edit", "milosmap_waypoints.menu.edit", () -> {
                    edit(new Waypoints.Edit(spot, dimension, pos.x(), pos.z()));
                    panel.rebuild();
                });
            }
            panel.gap(ROW + GAP);
        }
        SetAreas.rows(panel, group.id());
        PointVisibility.height(panel, group.id());
        keyToggle(panel, group.id());
        if (team) {
            setColor(panel, group.id(), group.color(), chosen -> {
                SetAreas.recolor(group.id(), group.color(), chosen);
                JsonObject data = new JsonObject();
                if (chosen.isEmpty()) data.add("farbe", JsonNull.INSTANCE);
                else data.addProperty("farbe", chosen);
                Waypoints.send(Points.change("waypoint_set", group.id(), group.rev(), data), answer -> panel.rebuild());
            });
            panel.team();
        }
        SetStyleRows.build(panel, group.id());
        sharedLifetime(panel, group);
        if (xaero && fetched != null && fetched.groups.containsKey(group.id())) {
            panel.toggle("wp_live", "milosmap_waypoints.live.toggle", () -> fetched.groups.getOrDefault(group.id(), false), () -> {
                Waypoints.live("set", group.id(), !fetched.groups.getOrDefault(group.id(), false));
                panel.rebuild();
            });
            panel.button("wp_reset", "reset", "milosmap_waypoints.reset", () -> Waypoints.fetch(group, true));
        }
        if (Members.team()) {
            panel.confirmed("wp_delete_set_" + group.id(), "delete", "milosmap_waypoints.delete_set",
                    () -> Waypoints.send(Points.delete("waypoint_set", group.id(), group.rev()), answer -> {
                        for (Points.Point point : points) Waypoints.remember(point, group, Waypoints.dimension());
                        panel.rebuild();
                    }));
            panel.team();
        }
    }

    private static String shownDimension(SidePanel panel) {
        return Points.dimensionOf(((MapView) panel.screen()).layer());
    }

    // ----- Mitglieder ----------------------------------------------------------------------------------------------------

    /** Wer wo seine Base hat; ein Klick holt den Punkt in die Mitte. */
    private void buildPeople(SidePanel panel) {
        panel.button("wp_people_back", "back", "milosmap_waypoints.cancel", () -> {
            people = false;
            panel.rebuild();
        });
        panel.heading("milosmap_waypoints.people_heading");
        String shownIn = shownDimension(panel);
        for (Places.Home home : Places.homes(Members.objects().of("waypoint"))) {
            Points.Point point = Waypoints.point(home.point());
            if (point == null) continue;
            boolean here = shownIn != null && point.at(shownIn) != null;
            String dimension = here ? shownIn : point.all().keySet().stream().findFirst().orElse(null);
            if (dimension == null) continue;
            Points.Pos pos = point.at(dimension);
            panel.row("wp_home_" + home.name(), PAD, INNER, ROW, (g, x, y, w, hovered) -> {
                GuiStyle.button(g, x, y, w, ROW, hovered, true);
                MapBridge.head(g, home.name(), x + 5, y + 4, 12);
                String words = home.name().equals(point.title()) ? home.name() : home.name() + " · " + point.title();
                g.text(panel.font(), panel.font().plainSubstrByWidth(words, w - 26), x + 22, y + 6, GuiStyle.WHITE);
            }, at -> panel.screen().jumpTo(dimension, pos.x(), pos.z()), null);
            panel.gap(ROW + GAP);
        }
    }

    // ----- Verlauf -----------------------------------------------------------------------------------------------------------

    private void buildHistory(SidePanel panel) {
        OwnPoints own = OwnPointsFeature.points();
        panel.button("wp_history_back", "back", "milosmap_waypoints.cancel", () -> {
            history = false;
            panel.rebuild();
        });
        if (own.history().isEmpty()) panel.note(SidePanel.text("milosmap_waypoints.history_empty"));
        int i = 0;
        for (OwnPoints.Gone gone : own.history()) {
            OwnPoints.Own p = gone.point();
            boolean server = gone.server() != null;
            String setName = gone.setName() == null ? privateName() : gone.setName();
            panel.row("wp_gone_" + i, PAD, INNER - 23, 22, (g, x, y, w, hovered) -> {
                GuiStyle.inset(g, x, y, w, 22, hovered, false);
                g.text(panel.font(), panel.font().plainSubstrByWidth(p.name(), w - 8), x + 4, y + 3, GuiStyle.WHITE);
                g.text(panel.font(), panel.font().plainSubstrByWidth(p.x() + " " + p.y() + " " + p.z() + " · " + setName, w - 8),
                        x + 4, y + 13, GuiStyle.MUTED);
            }, at -> {}, null);
            // Geteilte legt nur das Team wieder an, und nur solange ihr Set noch da ist.
            if (!server || Members.team() && Waypoints.group(gone.server()) != null) {
                panel.icon("wp_restore_" + i, PAD + INNER - 20, "reset", "milosmap_waypoints.restore", () -> restore(panel, gone));
            }
            panel.gap(25);
            i++;
        }
    }

    private void restore(SidePanel panel, OwnPoints.Gone gone) {
        OwnPoints own = OwnPointsFeature.points();
        OwnPoints.Own p = gone.point();
        if (gone.server() == null) {
            try {
                own.restore(gone);
            } catch (IOException e) {
                failed(e);
            }
            panel.rebuild();
            return;
        }
        Waypoints.send(Points.createPoint(gone.server(), p.name(), p.dimension(), new Points.Pos(p.x(), p.y(), p.z()), gone.color(), p.icon()),
                answer -> {
                    try {
                        own.forget(gone);
                    } catch (IOException e) {
                        failed(e);
                    }
                    panel.rebuild();
                });
    }

    // ----- Xaero -------------------------------------------------------------------------------------------------------------

    private void buildChoice(SidePanel panel, Points.Point point) {
        panel.note(SidePanel.text("milosmap_waypoints.which_set", point.title()));
        int i = 0;
        for (String set : Waypoints.xaeroSets()) {
            panel.button("wp_into_" + i++, "folder", Component.translatable(set).getString(), () -> {
                Waypoints.put(point.id(), set);
                choosing = null;
                asking = point.id();
                panel.rebuild();
            });
        }
        panel.button("wp_cancel", "back", "milosmap_waypoints.cancel", () -> {
            choosing = null;
            panel.rebuild();
        });
    }

    private void buildQuestion(SidePanel panel) {
        String id = asking;
        panel.note(SidePanel.text("milosmap_waypoints.live.point"), GuiStyle.WHITE);
        panel.choice("wp_live_yes", "milosmap_waypoints.yes", false, () -> answer(panel, id, true), false);
        panel.choice("wp_live_no", "milosmap_waypoints.no", false, () -> answer(panel, id, false), true);
        panel.gap(ROW + GAP);
        panel.divider();
    }

    private void answer(SidePanel panel, String id, boolean yes) {
        Waypoints.live("point", id, yes);
        asking = null;
        panel.rebuild();
    }

    // ----- Bearbeiten --------------------------------------------------------------------------------------------------------

    /** „Geteilt“ unter beiden Sprachen, damit nicht zwei solche Sets entstehen. */
    private static boolean isShared(Points.Group group) {
        return group.name().equalsIgnoreCase("Geteilt") || group.name().equalsIgnoreCase("Shared");
    }

    /** Wohin ein Punkt kann: ein neuer privat (vorgewählt) oder geteilt, ein privater nur in private Sets. */
    private static List<Choice> choices(Form form) {
        List<Choice> choices = new ArrayList<>();
        choices.add(new Choice(OwnPoints.PRIVATE, privateName()));
        for (OwnPoints.LocalSet set : OwnPointsFeature.points().sets()) choices.add(new Choice(set.id(), set.name()));
        if (form.spot == null && Members.team()) {
            List<Points.Group> groups = Waypoints.groups();
            Points.Group shared = groups.stream().filter(WaypointPanel::isShared).findFirst().orElse(null);
            choices.add(shared == null ? new Choice(SHARED_NEW, SidePanel.text("milosmap_waypoints.shared_set"))
                    : new Choice(shared.id(), shared.name()));
            for (Points.Group group : groups) if (group != shared) choices.add(new Choice(group.id(), group.name()));
        }
        return choices;
    }

    private final SymbolPicker symbols = new SymbolPicker();
    private final MemberEditor editor = new MemberEditor();

    private void buildForm(SidePanel panel) {
        Form form = this.form;
        Points.Point point = form.spot == null || form.spot.server() == null ? null : Waypoints.point(form.spot.server().id());
        if (form.spot != null && form.spot.server() != null && (point == null || !Places.editable(point.id()))) {
            this.form = null;
            buildList(panel);
            return;
        }
        panel.heading("milosmap_waypoints.dim." + form.dimension);
        panel.textBox("milosmap_waypoints.name", form.title, 80, value -> form.title = value);
        int third = (INNER - 2 * GAP) / 3;
        EditBox x = panel.box("milosmap_waypoints.x", form.x, 9, panel.x(PAD), third, value -> form.x = value);
        EditBox y = panel.box("milosmap_waypoints.y", form.y, 5, panel.x(PAD + third + GAP), third, value -> form.y = value);
        EditBox z = panel.box("milosmap_waypoints.z", form.z, 9, panel.x(PAD + 2 * (third + GAP)), third, value -> form.z = value);
        CoordinateBoxes.link(x, value -> form.x = value, y, value -> form.y = value, z, value -> form.z = value);
        panel.field(x);
        panel.field(y);
        panel.field(z);
        panel.gap(ROW + GAP);
        if (point == null) {
            List<Choice> choices = choices(form);
            Choice chosen = choices.stream().filter(c -> c.id().equals(form.set)).findFirst().orElse(choices.getFirst());
            form.set = chosen.id();
            // Ohne Kartenserver und eigene Sets gibt es nichts zu wählen.
            if (choices.size() > 1) panel.button("wp_form_set", form.set.startsWith(OwnPoints.PRIVATE) ? "lock" : "people", chosen.name(), () -> {
                form.set = choices.get((choices.indexOf(chosen) + 1) % choices.size()).id();
                panel.rebuild();
            });
        } else {
            Points.Group group = Waypoints.group(point.group());
            if (group != null) panel.note(SidePanel.text("milosmap_waypoints.in_set", group.name()));
        }
        cycle(panel, "wp_form_category", Marker.CATEGORIES, form.category, "milosmap_waypoints.category",
                value -> form.category = value, value -> value.isEmpty() ? SidePanel.text("milosmap_waypoints.category.none")
                        : SidePanel.text("milosmap_waypoints.category." + value), Marker.categoryColor(form.category), "");
        symbols.build(panel, "wp_form_icon", form.icon, value -> form.icon = value);
        if (point == null || Places.manage(point.id())) editor.build(panel, "wp_form", form.people, list -> form.people = list);
        shownError = Waypoints.error;
        if (shownError != null) panel.note(shownError.getString(), 0xFFFF8080);
        panel.saveRow("wp_cancel", () -> close(panel), "wp_save", "milosmap_waypoints.save", () -> save(panel), null);
        if (form.spot != null && (point == null || Places.manage(point.id()))) {
            Waypoints.Spot spot = form.spot;
            panel.divider();
            panel.confirmed("wp_delete", "delete", "milosmap_waypoints.menu.delete", () -> {
                Keep.put(key(this.form), "");
                this.form = null;
                Waypoints.delete(spot, panel.screen());
                panel.rebuild();
            });
        }
    }

    private static void cycle(SidePanel panel, String id, List<String> values, String value, String key, Consumer<String> set,
            java.util.function.Function<String, String> words, int color, String icon) {
        String label = SidePanel.text(key, words.apply(value));
        panel.row(id, PAD, INNER, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered, true);
            if (color != 0 || Symbols.has(icon)) Marker.draw(g, x + 11, y + 10, 3, color, icon, false);
            g.text(panel.font(), panel.font().plainSubstrByWidth(label, w - 26), x + 22, y + 6, GuiStyle.WHITE);
        }, at -> {
            set.accept(values.get((values.indexOf(value) + 1) % values.size()));
            panel.rebuild();
        }, null);
        panel.gap(ROW + GAP);
    }

    private void close(SidePanel panel) {
        if (form != null) Keep.put(key(form), "");
        form = null;
        panel.rebuild();
    }

    private static Integer number(String words) {
        try {
            return Integer.valueOf(words.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void save(SidePanel panel) {
        Form form = this.form;
        if (sending) return;
        Integer x = number(form.x), z = number(form.z), y = number(form.y);
        if (x == null || z == null || y == null && !form.y.isBlank()) {
            Waypoints.error = Component.translatable("milosmap_waypoints.error.numbers");
            return;
        }
        if (form.set.startsWith(OwnPoints.PRIVATE) && (form.spot == null || form.spot.own() != null)) {
            saveOwn(panel, x, y, z);
            return;
        }
        // Ohne Namen heißt der Punkt „Wegpunkt“: Speichern tut immer etwas.
        String title = form.title.isBlank() ? SidePanel.text("milosmap_waypoints.default_name") : form.title.trim();
        Points.Pos pos = new Points.Pos(x, y, z);
        String color = form.category.isEmpty() ? "" : Marker.hex(Marker.categoryColor(form.category));
        if (form.spot == null) {
            if (!SHARED_NEW.equals(form.set)) create(panel, form.set, title, pos, color);
            else {
                sending = true;
                Waypoints.send(Points.createGroup(SidePanel.text("milosmap_waypoints.shared_set"), "geschuetzt", Members.world()),
                        answer -> create(panel, answer.getAsJsonObject("objekt").get("id").getAsString(), title, pos, color),
                        () -> sending = false);
            }
            return;
        }
        Points.Point point = Waypoints.point(form.spot.server().id());
        if (point == null) return;
        JsonObject data = pos.equals(point.at(form.dimension)) ? new JsonObject() : Points.moved(point, form.dimension, pos);
        if (!title.equals(point.title())) data.addProperty("titel", title);
        if (!form.category.equals(Marker.categoryOf(point.color()))) {
            if (color.isEmpty()) data.add("farbe", JsonNull.INSTANCE);
            else data.addProperty("farbe", color);
        }
        if (!form.icon.equals(point.icon())) {
            if (form.icon.isEmpty()) data.add("icon", JsonNull.INSTANCE);
            else data.addProperty("icon", form.icon);
        }
        if (Places.manage(point.id()) && !form.people.equals(Places.memberList(point.id()))) data.add("mitglieder", MemberEditor.wire(form.people));
        if (data.size() == 0) close(panel);
        else {
            sending = true;
            Waypoints.send(Points.change("waypoint", point.id(), point.rev(), data), answer -> close(panel), () -> sending = false);
        }
    }

    private void saveOwn(SidePanel panel, int x, Integer height, int z) {
        Form form = this.form;
        OwnPoints own = OwnPointsFeature.points();
        Minecraft mc = Minecraft.getInstance();
        int y = height != null ? height : mc.player == null ? 64 : mc.player.getBlockY();
        String title = Text.plain(form.title, 32);
        try {
            if (form.spot == null) {
                OwnPoints.Own added = own.add(title, SidePanel.text("milosmap_waypoints.own.point"), form.dimension, x, y, z, form.set,
                        form.category, form.icon);
                if (!form.people.isEmpty()) own.people(added, form.people);
            } else {
                OwnPoints.Own old = form.spot.own();
                own.replace(old, new OwnPoints.Own(title.isBlank() ? old.name() : title, form.dimension, x, y, z, old.death(),
                        OwnPoints.PRIVATE.equals(form.set) ? null : form.set, form.category, form.icon,
                        form.people.isEmpty() ? null : form.people));
            }
            open.add(form.set);
            close(panel);
        } catch (IOException e) {
            Waypoints.error = Component.translatable("milosmap_waypoints.own.failed");
        }
    }

    private void create(SidePanel panel, String group, String title, Points.Pos pos, String color) {
        Form form = this.form;
        if (form == null) return;
        JsonObject request = Points.createPoint(group, title, form.dimension, pos, color, form.icon);
        if (!form.people.isEmpty()) request.getAsJsonObject("daten").add("mitglieder", MemberEditor.wire(form.people));
        sending = true;
        Waypoints.send(request, answer -> {
            Keep.put("wp.new", "");
            open.add(group);
            close(panel);
        }, () -> sending = false);
    }
}
