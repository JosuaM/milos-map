package io.github.josuam.milosmap.tasks;

import static io.github.josuam.milosmap.SidePanel.GAP;
import static io.github.josuam.milosmap.SidePanel.INNER;
import static io.github.josuam.milosmap.SidePanel.PAD;
import static io.github.josuam.milosmap.SidePanel.ROW;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.josuam.milosmap.GuiStyle;
import io.github.josuam.milosmap.Icons;
import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.PictureViewScreen;
import io.github.josuam.milosmap.SidePanel;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.waypoints.Waypoints;
import java.util.ArrayList;
import java.util.List;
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
        form = false;
        editing = null;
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
        if (editing != null && TaskFeature.helper()) {
            edit(panel);
            return;
        }
        if (form && TaskFeature.helper()) {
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
            String words = t.place()[0] + " " + t.place()[1];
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
        if (!Members.member()) return;
        boolean mine = t.mine(TaskFeature.me());
        boolean release = mine || !t.free();
        boolean claimable = !t.status().equals(Tasks.DONE) && (!release || mine || Members.team());
        if (claimable) {
            panel.halfButton("task_claim", release ? "clear" : "account", T + (release ? "release" : "claim"), () -> {
                TaskFeature.claim(t, panel::rebuild, p -> failed(panel, p));
            }, null, false);
        }
        panel.halfButton("task_check", "check", T + (t.status().equals(Tasks.DONE) ? "reopen" : "check"),
                () -> TaskFeature.check(t, panel::rebuild, p -> failed(panel, p)), null, claimable);
        panel.gap(ROW + GAP);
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
        JsonObject request = Requests.request("aendern", "task", t.object());
        JsonObject data = new JsonObject();
        data.add("material", Tasks.toggled(t, index));
        request.add("daten", data);
        Requests.send(request, answer -> panel.rebuild(), p -> failed(panel, p));
    }

    /** Kategorie, Bauart, Vorlage, Notiz und (wenn der Server das kann) die Personen. */
    private void fields(SidePanel panel) {
        TaskDraft d = draft;
        panel.button("task_category", null, SidePanel.text(T + "form.category",
                SidePanel.text(T + "category." + (d.category.isEmpty() ? "none" : d.category))), () -> {
            d.category = Tasks.CATEGORIES.get((Tasks.CATEGORIES.indexOf(d.category) + 1) % Tasks.CATEGORIES.size());
            panel.rebuild();
        });
        if (d.category.equals("bauen")) {
            panel.button("task_build", null, T + "build." + d.build, () -> {
                d.build = Tasks.BUILDS.get((Tasks.BUILDS.indexOf(d.build) + 1) % Tasks.BUILDS.size());
                panel.rebuild();
            });
            if (!d.build.equals("frei")) panel.textBox(T + "form.template", d.template, Tasks.TEMPLATE, v -> d.template = v);
        }
        panel.textBox(T + "form.notes", d.notes, Tasks.NOTES, v -> d.notes = v);
        if (!Members.has(TaskFeature.FIELDS)) return;
        int most = Tasks.SLOTS;
        panel.slider("task_slots", () -> d.slots == 0 ? SidePanel.text(T + "form.slots.any") : SidePanel.text(T + "form.slots", d.slots),
                d.slots == 0 ? 1 : (d.slots - 1) / (double) most, at -> {
                    int step = (int) Math.round(at * most);
                    d.slots = step >= most ? 0 : step + 1;
                });
    }

    private void form(SidePanel panel) {
        note(panel);
        panel.heading(T + "new");
        panel.textBox(T + "form.title", draft.title, Tasks.TITLE, v -> draft.title = v);
        panel.textBox(T + "form.description", draft.description, Tasks.DESCRIPTION, v -> draft.description = v);
        fields(panel);
        position(panel);
        panel.halfButton("task_save", "check", T + "form.save", () -> save(panel), () -> !sending && !draft.title.isBlank(), false);
        panel.halfButton("task_cancel", "clear", T + "form.cancel", () -> {
            Keep.put(NEW, "");
            form = false;
            status = null;
            TaskFeature.newPlace = null;
            panel.rebuild();
        }, null, true);
        panel.gap(ROW + GAP);
    }

    /** Die Stelle der neuen Aufgabe: beschriftet, mit eigenen Feldern zum Ändern. */
    private void position(SidePanel panel) {
        TaskFeature.Place place = place();
        panel.heading(T + "form.place");
        panel.note(SidePanel.text(T + (draft.place == null ? "form.place.here" : "form.place.chosen")));
        int half = INNER / 2 - 2;
        panel.field(panel.box(T + "form.x", Integer.toString(place.x()), 9, panel.x(PAD), half, v -> move(v, true)));
        panel.field(panel.box(T + "form.z", Integer.toString(place.z()), 9, panel.x(PAD + INNER / 2 + 2), half, v -> move(v, false)));
        panel.gap(ROW + GAP);
        if (draft.place != null) {
            panel.button("task_here_me", "account", T + "form.place.mine", () -> {
                draft.place = null;
                TaskFeature.newPlace = null;
                panel.rebuild();
            });
        }
    }

    private void move(String value, boolean east) {
        TaskFeature.Place old = place();
        try {
            int n = Integer.parseInt(value.strip());
            draft.place = new TaskFeature.Place(old.dimension(), east ? n : old.x(), old.y(), east ? old.z() : n);
        } catch (NumberFormatException e) {
            // Noch beim Tippen ("-" oder leer): die alte Zahl bleibt.
        }
    }

    private TaskFeature.Place editedPlace() {
        if (draft.place != null) return draft.place;
        JsonObject at = editing.object().getAsJsonObject("ort");
        return new TaskFeature.Place(editing.dimension(), editing.place()[0], at.has("y") ? at.get("y").getAsInt() : 64, editing.place()[1]);
    }

    private void moveEdited(String value, boolean east) {
        TaskFeature.Place old = editedPlace();
        try {
            int n = Integer.parseInt(value.strip());
            draft.place = new TaskFeature.Place(old.dimension(), east ? n : old.x(), old.y(), east ? old.z() : n);
        } catch (NumberFormatException e) {
            // Noch beim Tippen: die alte Zahl bleibt.
        }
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
        draft.slots = Math.min(t.slots(), Tasks.SLOTS);
        draft.place = null;
        for (Tasks.Item item : t.material()) draft.material.add(new Tasks.Draft(item.amount(), item.text(), item.done()));
        draft.material.add(new Tasks.Draft("", "", false));
    }

    private void edit(SidePanel panel) {
        note(panel);
        panel.heading(T + "edit");
        panel.textBox(T + "form.title", draft.title, Tasks.TITLE, v -> draft.title = v);
        panel.textBox(T + "form.description", draft.description, Tasks.DESCRIPTION, v -> draft.description = v);
        fields(panel);
        if (editing.place() != null) {
            TaskFeature.Place at = editedPlace();
            panel.heading(T + "form.place");
            int half = INNER / 2 - 2;
            panel.field(panel.box(T + "form.x", Integer.toString(at.x()), 9, panel.x(PAD), half, v -> moveEdited(v, true)));
            panel.field(panel.box(T + "form.z", Integer.toString(at.z()), 9, panel.x(PAD + INNER / 2 + 2), half, v -> moveEdited(v, false)));
            panel.gap(ROW + GAP);
        }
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
        panel.halfButton("task_save", "check", T + "form.apply", () -> apply(panel), () -> !sending && !draft.title.isBlank(), false);
        panel.halfButton("task_cancel", "clear", T + "form.cancel", () -> {
            Keep.put("task.edit." + editing.id(), "");
            editing = null;
            status = null;
        }, null, true);
        panel.gap(ROW + GAP);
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
        if (server) {
            Tasks.putExtra(data, extra, true);
            // Mehr als der Regler zeigt, lässt sich nur auf der Webseite einstellen: nicht überschreiben.
            if (draft.slots != Math.min(editing.slots(), Tasks.SLOTS)) data.addProperty("plaetze", draft.slots);
        }
        if (draft.place != null) {
            JsonObject at = new JsonObject();
            at.addProperty("x", draft.place.x());
            at.addProperty("y", draft.place.y());
            at.addProperty("z", draft.place.z());
            data.add("ort", at);
        }
        request.add("daten", data);
        sending = true;
        String id = editing.id();
        Requests.send(request, answer -> {
            sending = false;
            keepExtra(id, extra, server);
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
        JsonObject request = Requests.request("anlegen", "task");
        JsonObject data = new JsonObject(), at = new JsonObject();
        data.addProperty("titel", draft.title.strip());
        data.addProperty("beschreibung", draft.description.strip());
        data.addProperty("welt", world);
        data.addProperty("dimension", place.dimension());
        at.addProperty("x", place.x());
        at.addProperty("y", place.y());
        at.addProperty("z", place.z());
        data.add("ort", at);
        Tasks.Extra extra = draft.extra();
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
                keepExtra(answer.getAsJsonObject("objekt").get("id").getAsString(), extra, server);
            }
            Keep.put(NEW, "");
            form = false;
            status = null;
            TaskFeature.newPlace = null;
            panel.rebuild();
        }, p -> {
            sending = false;
            failed(panel, p);
        });
    }

    private void failed(SidePanel panel, Component problem) {
        status = problem;
        panel.rebuild();
    }
}
