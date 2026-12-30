package io.github.josuam.milosmap.tasks;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.josuam.milosmap.panel.CoordinateBoxes;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.gallery.PictureViewScreen;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.waypoints.SymbolPicker;
import io.github.josuam.milosmap.waypoints.Waypoints;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Der Reiter „Aufgaben“: übernommene, offene und auf Wunsch erledigte in einer Liste; Klick springt hin. Helfer und Team
 * legen an. Was im Formular steht, bleibt bis zum Speichern oder Abbrechen erhalten, auch über einen Absturz.
 */
public final class TaskPanel extends PanelTab {
    private static final String T = "milosmap_tasks.";
    private static final int PAGE = 6, LINE = 24;
    private static final String NEW = "task.new";

    private boolean form, open, sending, done;
    /** Die Aufgabe, die gerade bearbeitet wird. */
    private Tasks.Task editing;
    /** Was im offenen Formular steht. */
    private TaskDraft draft = new TaskDraft();
    private int page, seen;
    private final SymbolPicker symbols = new SymbolPicker();
    private Component status;

    public TaskPanel() {
        super("tasks", "milosmap_tasks.title", "tasks");
    }

    @Override
    public boolean available() {
        return Members.role() != null;
    }

    /** Gerade ist die Bildansicht offen. */
    private boolean looking;

    @Override
    public void leave(SidePanel panel) {
        // Die Karte macht nur der Bildansicht Platz: die Aufgabe bleibt aufgeklappt.
        if (looking) {
            looking = false;
            return;
        }
        keep();
        // Ein offenes Formular bleibt offen, bis du speicherst oder zurückgehst, auch wenn die Verbindung kurz wegbricht.
        status = null;
        TaskFeature.selected = "";
        TaskFeature.newPlace = null;
    }

    @Override
    public void tick(SidePanel panel) {
        keep();
        // Beim Anlegen nie neu aufbauen: das Textfeld verlöre die Eingabe.
        if (!form && editing == null && seen != Members.objects().revision()) panel.rebuild();
    }

    private String key() {
        return editing != null ? "task.edit." + editing.id() : form ? NEW : null;
    }

    /** Was im offenen Formular steht, sofort auf die Platte (nur bei Änderungen wird geschrieben). */
    private void keep() {
        String key = key();
        if (key != null) Keep.put(key, new Gson().toJson(draft));
    }

    private static TaskDraft kept(String key) {
        try {
            TaskDraft draft = new Gson().fromJson(Keep.get(key), TaskDraft.class);
            return draft == null || draft.material == null ? null : draft;
        } catch (JsonParseException e) {
            return null;
        }
    }

    @Override
    public void build(SidePanel panel) {
        seen = Members.objects().revision();
        if (TaskFeature.wantsForm) {
            TaskFeature.wantsForm = false;
            startNew();
        }
        // Von der Karte gewählt: aufklappen und auf die richtige Seite blättern.
        Tasks.Task chosen = TaskFeature.tasks().stream().filter(t -> t.id().equals(TaskFeature.selected)).findFirst().orElse(null);
        if (chosen != null && !open) {
            done |= chosen.status().equals(Tasks.DONE);
            open = true;
            page = Math.max(0, listed().indexOf(chosen)) / PAGE;
        }
        if (editing != null) {
            edit(panel);
            return;
        }
        if (form) {
            form(panel);
            return;
        }
        context(panel);
        if (TaskFeature.helper()) {
            panel.button("task_new", "add", T + "new", () -> {
                TaskFeature.newPlace = null;
                startNew();
                panel.rebuild();
            });
        }
        note(panel);
        List<Tasks.Task> list = listed();
        if (list.isEmpty()) panel.note(SidePanel.text(T + "empty"));
        page = Math.max(0, Math.min(page, (list.size() - 1) / PAGE));
        String group = "";
        for (Tasks.Task t : list.subList(page * PAGE, Math.min(list.size(), page * PAGE + PAGE))) {
            if (!t.status().equals(group)) {
                group = t.status();
                panel.heading(T + (group.equals(Tasks.TAKEN) ? "taken" : group.equals(Tasks.DONE) ? "done" : "open"));
            }
            row(panel, t);
        }
        if (list.size() > PAGE) {
            panel.halfButton("task_prev", "less", T + "prev", () -> { page--; panel.rebuild(); }, () -> page > 0, false);
            panel.halfButton("task_next", "more", T + "next", () -> { page++; panel.rebuild(); }, () -> (page + 1) * PAGE < list.size(), true);
            panel.gap(ROW + GAP);
        }
        long finished = TaskFeature.tasks().stream().filter(t -> t.status().equals(Tasks.DONE)).count();
        if (finished > 0) {
            panel.button("task_done", done ? "hide" : "check", SidePanel.text(T + "done.count", finished), () -> {
                done = !done;
                page = 0;
                TaskFeature.selected = "";
                open = false;
                panel.rebuild();
            });
        }
    }

    /** Wofür die Liste gilt, was gerade läuft und wo sie außerdem steht. */
    private void context(SidePanel panel) {
        var world = ShareClient.currentMapWorld();
        panel.note(world == null || world.name() == null || world.name().isBlank() ? SidePanel.text(T + "world.all")
                : SidePanel.text(T + "world", Text.plain(world.name(), 40)));
        Tasks.Event event = TaskFeature.running();
        if (event != null) panel.note(SidePanel.text(T + "event.line", event.name()), GuiStyle.ACCENT);
        panel.toggle("tasks_inventory_here", T + "set.inventory", () -> TaskFeature.option("taskInventory", false),
                () -> TaskFeature.flip("taskInventory", false));
    }

    private List<Tasks.Task> listed() {
        return TaskFeature.tasks().stream().filter(t -> done || !t.status().equals(Tasks.DONE)).toList();
    }

    private void startNew() {
        TaskDraft old = kept(NEW);
        draft = old == null ? new TaskDraft() : old;
        if (TaskFeature.newPlace != null) draft.place = TaskFeature.newPlace;
        else draft.place = null;
        editing = null;
        form = true;
        status = null;
    }

    private void note(SidePanel panel) {
        if (status != null) panel.note(status.getString(), 0xFFFF5555);
    }

    private void row(SidePanel panel, Tasks.Task t) {
        boolean selected = t.id().equals(TaskFeature.selected);
        panel.row("task_" + t.id(), PAD, INNER, LINE, (g, left, top, w, hovered) -> {
            GuiStyle.inset(g, left, top, w, LINE, hovered, selected);
            g.fill(left + 1, top + 1, left + 3, top + LINE - 1, TaskFeature.color(t));
            g.text(panel.font(), panel.font().plainSubstrByWidth(t.title(), w - 10), left + 6, top + 3, GuiStyle.WHITE);
            int x = left + 6;
            for (int i = 0; i < Math.min(3, t.claimers().size()); i++, x += 10) TaskFeature.head(g, t.claimers().get(i).name(), x, top + 13, 8);
            if (x > left + 6) x += 2;
            String words = summary(t);
            g.text(panel.font(), panel.font().plainSubstrByWidth(words, left + w - x - 4), x, top + 13, GuiStyle.MUTED);
        }, at -> {
            TaskFeature.selected = selected ? "" : t.id();
            open = !selected;
            status = null;
            if (!selected && t.place() != null) {
                if (t.dimension() == null) panel.screen().centerBeside(t.place()[0], t.place()[1]);
                else panel.screen().jumpTo(t.dimension(), t.place()[0], t.place()[1]);
            }
            panel.rebuild();
        }, null);
        panel.gap(LINE + 2);
        if (selected) details(panel, t);
    }

    /** Die zweite Zeile: wer, wie viele, was für eine Aufgabe und wie weit das Material ist. */
    private static String summary(Tasks.Task t) {
        List<String> parts = new ArrayList<>();
        if (!t.claimers().isEmpty()) parts.add(t.claimers().size() == 1 ? t.claimers().get(0).name() : "");
        if (t.slots() != 1 && !t.status().equals(Tasks.DONE)) {
            parts.add(t.claimers().size() + "/" + (t.slots() == 0 ? "∞" : String.valueOf(t.slots())));
        }
        Tasks.Extra extra = TaskFeature.extra(t);
        if (!extra.category().isEmpty()) parts.add(SidePanel.text(T + "category." + extra.category()));
        if (!t.material().isEmpty() && !t.status().equals(Tasks.TAKEN)) {
            parts.add(SidePanel.text(T + "material", t.material().stream().filter(Tasks.Item::done).count(), t.material().size()));
        }
        parts.removeIf(String::isEmpty);
        if (parts.isEmpty() && t.place() != null) return t.place()[0] + " " + t.place()[1];
        return String.join(" · ", parts);
    }

    private void details(SidePanel panel, Tasks.Task t) {
        // Die Koordinaten oben; ein Klick kopiert sie.
        if (t.place() != null) {
            JsonObject at3 = t.object().getAsJsonObject("ort");
            String height = at3.has("y") && !at3.get("y").isJsonNull() ? at3.get("y").getAsInt() + " " : "";
            String words = t.place()[0] + " " + height + t.place()[1];
            panel.row("task_coords", PAD, INNER, 14, (g, left, top, w, hovered) -> {
                g.text(panel.font(), words, left + 4, top + 3, hovered ? 0xFFFFD060 : GuiStyle.ACCENT);
                Icons.draw(g, "copy", left + 8 + panel.font().width(words), top + 1);
            }, at -> TaskFeature.copy((MapView) panel.screen(), words), null);
            panel.gap(15);
        }
        if (t.claimers().size() > 1) panel.note(t.names(), GuiStyle.GOOD);
        if (!t.description().isBlank()) panel.note(t.description(), GuiStyle.WHITE);
        Tasks.Extra extra = TaskFeature.extra(t);
        if (extra.category().equals("bauen") && !extra.build().isEmpty()) {
            String words = SidePanel.text(T + "build." + extra.build());
            panel.note(extra.template().isBlank() ? words : words + ": " + extra.template());
        }
        if (!extra.notes().isBlank()) panel.note(SidePanel.text(T + "notes.line", extra.notes()), 0xFFE8E0B0);
        if (!extra.empty() && TaskFeature.local(t)) panel.note(SidePanel.text(T + "local"));
        List<String> pictures = Tasks.pictures(t);
        if (!pictures.isEmpty()) {
            panel.button("task_pictures", "image", SidePanel.text(T + "pictures", pictures.size()), () -> {
                looking = true;
                Minecraft.getInstance().setScreenAndShow(new PictureViewScreen(panel.screen(), pictures));
            });
        }
        for (int i = 0; i < t.material().size(); i++) {
            Tasks.Item item = t.material().get(i);
            int index = i;
            panel.row("task_item" + i, PAD, INNER, 14, (g, left, top, w, hovered) -> {
                g.fill(left + 2, top + 2, left + 11, top + 11, 0xFF000000);
                g.outline(left + 2, top + 2, 9, 9, hovered && TaskFeature.helper() ? GuiStyle.WHITE : 0xFF909090);
                if (item.done()) Icons.draw(g, "check", left + 1, top + 1, GuiStyle.GOOD);
                g.text(panel.font(), panel.font().plainSubstrByWidth(item.words(), w - 16), left + 15, top + 3, item.done() ? GuiStyle.MUTED : GuiStyle.WHITE);
            }, at -> {
                if (TaskFeature.helper()) toggle(panel, t, index);
            }, null);
            panel.gap(14);
        }
        if (TaskFeature.isPrivate(t)) {
            panel.note(SidePanel.text(T + "form.private"));
            panel.confirmed("task_check_" + t.id(), "check", T + (t.status().equals(Tasks.DONE) ? "reopen" : "check"),
                    () -> TaskFeature.check(t, panel::rebuild, p -> failed(panel, p)));
            panel.button("task_edit", "edit", T + "edit", () -> startEdit(t));
            panel.confirmed("task_delete_" + t.id(), "delete", T + "delete", () -> {
                TaskFeature.keepPrivate(t.id(), null);
                panel.rebuild();
            });
            return;
        }
        if (!Members.member()) return;
        boolean mine = t.mine(TaskFeature.me());
        boolean release = mine || !t.free();
        boolean claimable = !t.status().equals(Tasks.DONE) && (!release || mine || Members.team());
        if (claimable) {
            panel.button("task_claim", release ? "clear" : "account", T + (release ? "release" : "claim"),
                    () -> TaskFeature.claim(t, panel::rebuild, p -> failed(panel, p)));
        }
        panel.confirmed("task_check_" + t.id(), "check", T + (t.status().equals(Tasks.DONE) ? "reopen" : "check"),
                () -> TaskFeature.check(t, panel::rebuild, p -> failed(panel, p)));
        if (TaskFeature.helper()) panel.button("task_edit", "edit", T + "edit", () -> startEdit(t));
        if (Members.team()) {
            panel.confirmed("task_delete_" + t.id(), "delete", T + "delete", () -> Requests.send(Requests.request("loeschen", "task", t.object()),
                    answer -> {
                        Keep.put("task.extra." + t.id(), "");
                        Keep.put("task.edit." + t.id(), "");
                        panel.rebuild();
                    }, p -> failed(panel, p)));
        }
    }

    private void toggle(SidePanel panel, Tasks.Task t, int index) {
        if (TaskFeature.isPrivate(t)) {
            JsonObject changed = t.object().deepCopy();
            changed.getAsJsonObject("daten").add("material", Tasks.toggled(t, index));
            TaskFeature.keepPrivate(t.id(), changed);
            panel.rebuild();
            return;
        }
        JsonObject request = Requests.request("aendern", "task", t.object());
        JsonObject data = new JsonObject();
        data.add("material", Tasks.toggled(t, index));
        request.add("daten", data);
        Requests.send(request, answer -> panel.rebuild(), p -> failed(panel, p));
    }

    /** Oben wie beim Wegpunkt: Dimension, Name, Koordinaten, für wen, Art, Symbol. */
    private void head(SidePanel panel, TaskFeature.Place at, boolean fresh) {
        if (at.dimension() != null) panel.heading("milosmap_waypoints.dim." + at.dimension());
        panel.textBox(T + "form.title", draft.title, Tasks.TITLE, v -> draft.title = v);
        int third = (INNER - 2 * GAP) / 3;
        EditBox x = panel.box("milosmap_waypoints.x", Integer.toString(at.x()), 9, panel.x(PAD), third, v -> move(v, 0));
        EditBox y = panel.box("milosmap_waypoints.y", draft.y != null ? draft.y : Integer.toString(at.y()), 5, panel.x(PAD + third + GAP), third,
                v -> move(v, 1));
        EditBox z = panel.box("milosmap_waypoints.z", Integer.toString(at.z()), 9, panel.x(PAD + 2 * (third + GAP)), third, v -> move(v, 2));
        CoordinateBoxes.link(x, v -> move(v, 0), y, v -> move(v, 1), z, v -> move(v, 2));
        panel.field(x);
        panel.field(y);
        panel.field(z);
        panel.gap(ROW + GAP);
        if (fresh) {
            panel.button("task_visible", draft.privat ? "lock" : "people", SidePanel.text(T + (draft.privat ? "form.private" : "form.shared")), () -> {
                draft.privat = !draft.privat;
                panel.rebuild();
            });
        } else if (draft.privat) panel.note(SidePanel.text(T + "form.private"));
        panel.button("task_category", null, SidePanel.text(T + "form.category",
                SidePanel.text(T + "category." + (draft.category.isEmpty() ? "none" : draft.category))), () -> {
            List<String> kinds = Members.has(TaskFeature.SYMBOLS) || draft.privat ? Tasks.CATEGORIES : Tasks.CATEGORIES.subList(0, 3);
            draft.category = kinds.get((kinds.indexOf(draft.category) + 1) % kinds.size());
            panel.rebuild();
        });
        symbols.build(panel, "task_symbol", draft.icon, v -> draft.icon = v);
        panel.textBox(T + "form.description", draft.description, Tasks.DESCRIPTION, v -> draft.description = v);
        if (draft.category.equals("bauen")) {
            panel.button("task_build", null, T + "build." + draft.build, () -> {
                draft.build = Tasks.BUILDS.get((Tasks.BUILDS.indexOf(draft.build) + 1) % Tasks.BUILDS.size());
                panel.rebuild();
            });
            if (!draft.build.equals("frei")) panel.textBox(T + "form.template", draft.template, Tasks.TEMPLATE, v -> draft.template = v);
        }
        // Zu lang zum Zusammenlegen: die alte Notiz bleibt ein eigenes Feld, damit nichts verloren geht.
        if (!draft.notes.isEmpty()) panel.textBox(T + "form.notes", draft.notes, Tasks.NOTES, v -> draft.notes = v);
        if (draft.privat || !Members.has(TaskFeature.FIELDS)) return;
        int most = Tasks.SLOTS;
        panel.slider("task_slots", () -> draft.slots == 0 ? SidePanel.text(T + "form.slots.any") : SidePanel.text(T + "form.slots", draft.slots),
                draft.slots == 0 ? 1 : (draft.slots - 1) / (double) most, at2 -> {
                    int step = (int) Math.round(at2 * most);
                    draft.slots = step >= most ? 0 : step + 1;
                });
    }

    private void form(SidePanel panel) {
        note(panel);
        head(panel, place(), true);
        if (draft.place != null) {
            panel.button("task_here_me", "account", T + "form.place.mine", () -> {
                draft.place = null;
                draft.y = null;
                TaskFeature.newPlace = null;
                panel.rebuild();
            });
        }
        panel.saveRow("task_cancel", () -> {
            Keep.put(NEW, "");
            form = false;
            status = null;
            TaskFeature.newPlace = null;
            panel.rebuild();
        }, "task_save", T + "form.save", () -> save(panel), () -> !sending && !draft.title.isBlank());
    }

    /** {@code axis}: 0 = X, 1 = Y, 2 = Z. */
    private void move(String value, int axis) {
        TaskFeature.Place old = editing != null ? editedPlace() : place();
        if (axis == 1) draft.y = value;
        try {
            int n = Integer.parseInt(value.strip());
            draft.place = new TaskFeature.Place(old.dimension(), axis == 0 ? n : old.x(), axis == 1 ? n : old.y(), axis == 2 ? n : old.z());
        } catch (NumberFormatException e) {
            // Noch beim Tippen ("-" oder leer): die alte Zahl bleibt.
        }
    }

    private TaskFeature.Place editedPlace() {
        if (draft.place != null) return draft.place;
        if (editing.place() == null) return place();
        JsonObject at = editing.object().getAsJsonObject("ort");
        int y = at.has("y") && !at.get("y").isJsonNull() ? at.get("y").getAsInt() : 64;
        return new TaskFeature.Place(editing.dimension(), editing.place()[0], y, editing.place()[1]);
    }

    private void startEdit(Tasks.Task t) {
        editing = t;
        status = null;
        int rev = t.object().has("rev") ? t.object().get("rev").getAsInt() : 0;
        TaskDraft old = kept("task.edit." + t.id());
        // Ein Entwurf zu einem älteren Stand würde fremde Änderungen überschreiben.
        if (old != null && old.rev == rev) {
            draft = old;
            return;
        }
        draft = new TaskDraft();
        draft.rev = rev;
        draft.title = t.title();
        draft.description = t.description().length() > Tasks.DESCRIPTION ? t.description().substring(0, Tasks.DESCRIPTION) : t.description();
        Tasks.Extra extra = TaskFeature.extra(t);
        draft.category = extra.category();
        if (!extra.build().isEmpty()) draft.build = extra.build();
        draft.template = extra.template();
        draft.notes = extra.notes().length() > Tasks.NOTES ? extra.notes().substring(0, Tasks.NOTES) : extra.notes();
        // Ein Textfeld statt zweien.
        String both = (draft.description + (draft.description.isEmpty() || draft.notes.isEmpty() ? "" : " · ") + draft.notes);
        if (both.length() <= Tasks.DESCRIPTION) {
            draft.description = both;
            draft.notes = "";
        }
        draft.icon = TaskFeature.icon(t);
        draft.privat = TaskFeature.isPrivate(t);
        draft.slots = Math.min(t.slots(), Tasks.SLOTS);
        draft.place = null;
        for (Tasks.Item item : t.material()) draft.material.add(new Tasks.Draft(item.amount(), item.text(), item.done()));
        draft.material.add(new Tasks.Draft("", "", false));
    }

    private void edit(SidePanel panel) {
        note(panel);
        head(panel, editedPlace(), false);
        panel.heading(T + "form.material");
        int amount = 46;
        for (Tasks.Draft d : draft.material) {
            panel.field(panel.box(T + "form.amount", d.amount, Tasks.AMOUNT, panel.x(PAD), amount, v -> d.amount = v));
            panel.field(panel.box(T + "form.item", d.text, Tasks.ITEM, panel.x(PAD + amount + 2), INNER - amount - 2, v -> d.text = v));
            panel.gap(ROW + GAP);
        }
        if (draft.material.size() < Tasks.MATERIALS) {
            panel.button("task_more_material", "add", T + "form.more_material", () -> draft.material.add(new Tasks.Draft("", "", false)));
        }
        panel.saveRow("task_cancel", () -> {
            Keep.put("task.edit." + editing.id(), "");
            editing = null;
            status = null;
            panel.rebuild();
        }, "task_save", T + "form.apply", () -> apply(panel), () -> !sending && !draft.title.isBlank());
    }

    /** Ohne die Felder auf dem Server bleiben sie hier liegen, mit ihnen braucht es die eigene Ablage nicht mehr. */
    private static void keepExtra(String id, Tasks.Extra extra, boolean server) {
        Keep.put("task.extra." + id, server || extra.empty() ? "" : new Gson().toJson(extra));
    }

    private void apply(SidePanel panel) {
        JsonObject request = Requests.request("aendern", "task", editing.object());
        JsonObject data = new JsonObject();
        data.addProperty("titel", draft.title.strip());
        data.addProperty("beschreibung", draft.description.strip());
        data.add("material", Tasks.material(draft.material));
        Tasks.Extra extra = draft.extra();
        boolean server = Members.has(TaskFeature.FIELDS);
        if (TaskFeature.isPrivate(editing)) {
            JsonObject changed = editing.object().deepCopy();
            changed.add("ort", at(editedPlace()));
            changed.add("daten", privateData(editing.status(), Tasks.material(draft.material)));
            TaskFeature.keepPrivate(editing.id(), changed);
            Keep.put("task.edit." + editing.id(), "");
            editing = null;
            panel.rebuild();
            return;
        }
        boolean symbols = Members.has(TaskFeature.SYMBOLS);
        if (symbols) {
            if (draft.icon.isEmpty()) data.add("icon", com.google.gson.JsonNull.INSTANCE);
            else data.addProperty("icon", draft.icon);
        }
        if (server) {
            Tasks.putExtra(data, extra, true);
            // Mehr als der Regler zeigt, lässt sich nur auf der Webseite einstellen: nicht überschreiben.
            if (draft.slots != Math.min(editing.slots(), Tasks.SLOTS)) data.addProperty("plaetze", draft.slots);
        }
        if (draft.place != null) data.add("ort", at(draft.place));
        request.add("daten", data);
        sending = true;
        String id = editing.id(), icon = draft.icon;
        Requests.send(request, answer -> {
            sending = false;
            keepExtra(id, extra, server);
            Keep.put("task.icon." + id, symbols ? "" : icon);
            Keep.put("task.edit." + id, "");
            editing = null;
            status = null;
            panel.rebuild();
        }, p -> {
            sending = false;
            // Jemand anderes war schneller: mit dem neuen Stand weiter, das Geschriebene bleibt.
            if (editing != null) {
                editing = TaskFeature.tasks().stream().filter(t -> t.id().equals(id)).findFirst().orElse(null);
                if (editing != null && editing.object().has("rev")) draft.rev = editing.object().get("rev").getAsInt();
            }
            failed(panel, p);
        });
    }

    /** Vom Rechtsklick auf der Karte, sonst wo der Spieler steht (nicht, was die Karte gerade zeigt). */
    private TaskFeature.Place place() {
        if (draft.place != null) return draft.place;
        var player = Minecraft.getInstance().player;
        return player == null ? new TaskFeature.Place(null, 0, 64, 0)
                : new TaskFeature.Place(Waypoints.dimension(), player.getBlockX(), player.getBlockY(), player.getBlockZ());
    }

    private void save(SidePanel panel) {
        TaskFeature.Place place = place();
        Integer world = Members.world();
        if (place.dimension() == null || world == null) {
            failed(panel, Component.translatable(T + "event.no_world").withStyle(ChatFormatting.RED));
            return;
        }
        if (draft.privat) {
            JsonObject task = new JsonObject();
            String id = TaskFeature.newPrivateId();
            task.addProperty("id", id);
            task.addProperty("welt", world);
            task.addProperty("dimension", place.dimension());
            task.add("ort", at(place));
            task.addProperty("erstelltAm", java.time.Instant.now().toString());
            task.add("daten", privateData(Tasks.OPEN, new com.google.gson.JsonArray()));
            TaskFeature.keepPrivate(id, task);
            done(panel);
            return;
        }
        JsonObject request = Requests.request("anlegen", "task");
        JsonObject data = new JsonObject();
        data.addProperty("titel", draft.title.strip());
        data.addProperty("beschreibung", draft.description.strip());
        data.addProperty("welt", world);
        data.addProperty("dimension", place.dimension());
        data.add("ort", at(place));
        Tasks.Extra extra = draft.extra();
        boolean symbols = Members.has(TaskFeature.SYMBOLS);
        String icon = draft.icon;
        if (symbols && !icon.isEmpty()) data.addProperty("icon", icon);
        boolean server = Members.has(TaskFeature.FIELDS);
        if (server) {
            Tasks.putExtra(data, extra, false);
            data.addProperty("plaetze", draft.slots);
        }
        Tasks.Event event = TaskFeature.running();
        if (event != null) {
            data.addProperty("bereich", "event");
            data.addProperty("event", event.id());
        }
        request.add("daten", data);
        sending = true;
        Requests.send(request, answer -> {
            sending = false;
            if (answer.has("objekt") && answer.get("objekt").isJsonObject() && answer.getAsJsonObject("objekt").has("id")) {
                String id = answer.getAsJsonObject("objekt").get("id").getAsString();
                keepExtra(id, extra, server);
                if (!symbols) Keep.put("task.icon." + id, icon);
            }
            done(panel);
        }, p -> {
            sending = false;
            failed(panel, p);
        });
    }

    private void done(SidePanel panel) {
        Keep.put(NEW, "");
        form = false;
        status = null;
        TaskFeature.newPlace = null;
        panel.rebuild();
    }

    private static JsonObject at(TaskFeature.Place place) {
        JsonObject at = new JsonObject();
        at.addProperty("x", place.x());
        at.addProperty("y", place.y());
        at.addProperty("z", place.z());
        return at;
    }

    private JsonObject privateData(String state, com.google.gson.JsonArray material) {
        JsonObject data = new JsonObject();
        data.addProperty("titel", draft.title.strip());
        data.addProperty("beschreibung", draft.description.strip());
        data.addProperty("status", state);
        data.add("material", material);
        Tasks.putExtra(data, draft.extra(), false);
        data.addProperty("icon", draft.icon);
        return data;
    }

    private void failed(SidePanel panel, Component problem) {
        status = problem;
        panel.rebuild();
    }
}
