package io.github.josuam.milosmap.panel;

import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.waypoints.Points;
import io.github.josuam.milosmap.Settings;
import static io.github.josuam.milosmap.SidePanel.GAP;
import static io.github.josuam.milosmap.SidePanel.INNER;
import static io.github.josuam.milosmap.SidePanel.PAD;
import static io.github.josuam.milosmap.SidePanel.ROW;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.GuiStyle;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.SidePanel;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.share.Manage;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;

/**
 * Die Verwaltung für Team und Besitzer über fast den ganzen Schirm, gegliedert wie im Web (bedienmodell §3): Übersicht,
 * Spieler, Gebiete, Welten, Zugang, Protokoll; breit genug in zwei Spalten.
 * Alles geht über die Verwaltungsbefehle des Kartenservers; er prüft das Recht, hier wird nur gezeigt, was man darf.
 */
public final class AdminPanel extends PanelTab {
    private static final int WHITE = GuiStyle.WHITE, MUTED = GuiStyle.MUTED, GOOD = GuiStyle.GOOD, BAD = GuiStyle.BAD;
    private static final int MOST = 200;
    private static final String T = "milosmap_admin.";

    private enum Section { OVERVIEW, PLAYERS, AREAS, WORLDS, ACCESS, LOG }

    private enum Kind { LOCK, PUBLIC, DELETE }

    /** Was das Menü nach dem Aufziehen eines Rechtecks vorgibt. */
    private record Prefill(Kind kind, int[] rect) {}

    private static Prefill prefill;
    /** Der Reiter, dessen Gebiete gerade auf der Karte umrandet werden, sonst {@code null}. */
    private static AdminPanel drawing;

    private SidePanel panel;
    private Section section = saved(Section.class, "admin.section", Section.OVERVIEW);
    private Kind kind = saved(Kind.class, "admin.kind", Kind.LOCK);

    /** Die zuletzt gewählte Seite bleibt über den Neustart. */
    private static <E extends Enum<E>> E saved(Class<E> type, String key, E fallback) {
        String name = Settings.option(key, fallback.name());
        for (E value : type.getEnumConstants()) if (value.name().equals(name)) return value;
        return fallback;
    }
    private JsonObject stand;
    private boolean loading, tried;
    private String status = "";
    private int statusColor = MUTED;
    private String name = "", uuid = "", discord = "", discordName = "", basis = "";
    /** Wer auf Zuordnung wartet und das Protokoll: erst geholt, wenn der Abschnitt offen ist. */
    private List<JsonObject> readers, log;
    private boolean loadingReaders, loadingLog;
    private String logKind = "audit";
    /** Neue Welt und Lobby. */
    private String worldName = "", worldAddress = "", worldKey = "";
    /** Ob zwei Spalten passen, wo die erste beginnt und wo der Abschnitt anfängt. */
    private boolean two;
    private int base, top, firstEnd;
    private String x1 = "", z1 = "", x2 = "", z2 = "", area = "", from = "", to = "";
    /** Ob eine Sperr- oder Löschzone auch die Oberfläche trifft. */
    private boolean surface = true;
    /** Wann der Reiter zuletzt zu sehen war; die Karte kann ihn auch ohne {@link #leave} fallen lassen (Verbindung weg). */
    private long shownAt;
    /**
     * Das öffentliche Gebiet, das gerade bearbeitet wird, sonst {@code null}. Gemerkt wird das Gebiet selbst und nicht seine Nummer:
     * Nummern rücken beim Entfernen auf, und „Speichern“ träfe sonst ein anderes.
     */
    private JsonObject editing;

    public AdminPanel() {
        super("admin", "milosmap_admin.title", "admin");
    }

    @Override
    public boolean available() { return ShareClient.rights() != null; }

    @Override
    public boolean wide() { return true; }

    @Override
    public boolean translucent() { return true; }

    @Override
    public boolean team() { return true; }

    private static boolean owner() { return "besitzer".equals(ShareClient.rights()); }

    /** Vom Menü der Karte: das gezogene Rechteck als Sperrzone, öffentliches Gebiet oder Löschzone. */
    public static void lockZone(int[] rect) { prefill = new Prefill(Kind.LOCK, rect.clone()); }

    public static void publicArea(int[] rect) { prefill = new Prefill(Kind.PUBLIC, rect.clone()); }

    public static void deleteZone(int[] rect) { prefill = new Prefill(Kind.DELETE, rect.clone()); }

    @Override
    public void tick(SidePanel panel) {
        shownAt = System.currentTimeMillis();
        keep();
    }

    private boolean restored;

    /** Die getippten Felder, der Reihe nach wie in {@link #typed}. */
    private static final String[] KEPT = {"name", "uuid", "discord", "discordName", "basis", "worldName", "worldAddress", "x1", "z1", "x2", "z2",
            "area", "from", "to"};

    private String[] typed() {
        return new String[] {name, uuid, discord, discordName, basis, worldName, worldAddress, x1, z1, x2, z2, area, from, to};
    }

    private void restore() {
        if (restored) return;
        restored = true;
        String[] v = typed();
        for (int i = 0; i < KEPT.length; i++) if (v[i].isEmpty()) v[i] = Keep.get("admin." + KEPT[i]);
        name = v[0];
        uuid = v[1];
        discord = v[2];
        discordName = v[3];
        basis = v[4];
        worldName = v[5];
        worldAddress = v[6];
        x1 = v[7];
        z1 = v[8];
        x2 = v[9];
        z2 = v[10];
        area = v[11];
        from = v[12];
        to = v[13];
    }

    private void keep() {
        if (!restored) return;
        String[] v = typed();
        for (int i = 0; i < KEPT.length; i++) Keep.put("admin." + KEPT[i], v[i]);
    }

    @Override
    public void leave(SidePanel panel) {
        keep();
        drawing = null;
        editing = null;
        readers = log = null;
    }

    @Override
    public void build(SidePanel panel) {
        this.panel = panel;
        shownAt = System.currentTimeMillis();
        restore();
        if (prefill != null) take(prefill);
        drawing = section == Section.AREAS ? this : null;
        if (stand == null && !loading && !tried) load();

        List<Section> sections = new ArrayList<>(List.of(Section.OVERVIEW, Section.PLAYERS, Section.AREAS, Section.WORLDS, Section.ACCESS));
        if (owner()) sections.add(Section.LOG);
        else if (section == Section.LOG) section = Section.OVERVIEW;
        int count = sections.size(), each = Math.min(96, (panel.width() - 2 * PAD - (count - 1) * 3) / count);
        int at = (panel.width() - count * each - (count - 1) * 3) / 2;
        for (Section s : sections) {
            String id = s.name().toLowerCase(Locale.ROOT);
            panel.buttonAt("admin_" + id, null, T + "section." + id, at, each, () -> {
                section = s;
                Settings.setOption("admin.section", s.name());
                editing = null;
                readers = log = null;
                panel.unask();
                panel.rebuild();
            }, null, s == section);
            at += each + 3;
        }
        panel.gap(ROW + GAP);
        two = panel.width() >= 2 * INNER + 3 * PAD;
        base = two ? (panel.width() - 2 * INNER - 3 * PAD) / 2 : (panel.width() - INNER - 2 * PAD) / 2;
        panel.column(base);
        if (!status.isEmpty()) panel.note(status, statusColor);
        panel.divider();
        top = panel.y();
        if (stand == null) {
            panel.note(SidePanel.text(loading ? T + "loading" : T + "not_loaded"));
            if (!loading) panel.button("admin_reload", "refresh", T + "reload", this::reload, null);
            return;
        }
        switch (section) {
            case OVERVIEW -> overview();
            case PLAYERS -> players();
            case AREAS -> areas();
            case WORLDS -> worlds();
            case ACCESS -> access();
            case LOG -> protocol();
        }
        panel.column(0);
    }

    /** Ab hier die zweite Spalte; passt sie nicht daneben, geht es darunter weiter. */
    private void secondColumn() {
        firstEnd = panel.y();
        if (two) {
            panel.moveTo(top);
            panel.column(base + INNER + PAD);
        } else {
            panel.divider();
        }
    }

    /** Nach der zweiten Spalte: die längere zählt fürs Rollen. */
    private void endColumns() {
        panel.moveTo(Math.max(firstEnd, panel.y()));
    }

    // ----- Übersicht ---------------------------------------------------------------------------------------------------------

    private void overview() {
        JsonObject owner = object(stand, "besitzer");
        panel.note(SidePanel.text(T + "owner", owner == null ? "–" : text(owner, "name")), WHITE);
        List<String> team = new ArrayList<>();
        for (JsonObject t : list(stand, "team")) team.add(text(t, "name"));
        panel.note(SidePanel.text(T + "team", team.isEmpty() ? "–" : String.join(", ", team)));
        int players = 0, online = 0, banned = 0;
        for (JsonObject p : list(stand, "spieler")) {
            players++;
            if (flag(p, "online")) online++;
            if (flag(p, "gesperrt")) banned++;
        }
        panel.note(SidePanel.text(T + "counts", players, online, banned));
        panel.note(SidePanel.text(T + "numbers", list(stand, "team").size(), list(stand, "helfer").size(), list(stand, "mitglieder").size()));
        int open = stand.has("offen") ? stand.get("offen").getAsInt() : 0;
        if (open > 0) panel.note(SidePanel.text(T + "open", open), 0xFFFFD060);
        if (!text(stand, "wartet").isEmpty()) {
            panel.note(SidePanel.text(T + "stuck", text(stand, "wartet")), BAD);
            panel.button("admin_continue", "refresh", T + "continue", () -> run(Manage.cmd("weiter")), null);
        }
        panel.button("admin_reload", "refresh", T + "reload", this::reload, null);
        secondColumn();
        panel.heading(T + "changes");
        List<JsonObject> changes = list(stand, "verlauf");
        for (int i = 0; i < Math.min(20, changes.size()); i++) {
            JsonObject c = changes.get(i);
            int x = c.get("x").getAsInt(), z = c.get("z").getAsInt();
            String when = MilosMapClient.clock(c.get("zeit").getAsLong() / 1000);
            panel.button("admin_change" + i, null, when + "  " + text(c, "name") + "  " + x + " " + z, () -> jump(x, z), null);
        }
        if (changes.isEmpty()) panel.note(SidePanel.text(T + "nothing"));
        endColumns();
    }

    // ----- Spieler -----------------------------------------------------------------------------------------------------------

    private void players() {
        EditBox[] filled = new EditBox[3];
        panel.textBox(T + "name", name, 16, t -> {
            if (!t.equals(name) && !uuid.isEmpty()) {
                // Discord-ID und Basis stammen vom angeklickten Spieler: nicht auf den nächsten Namen übertragen.
                for (EditBox box : filled) box.setValue("");
                uuid = "";
            }
            name = t;
        });
        JsonObject member = find("mitglieder");
        List<String> is = new ArrayList<>();
        if (member != null) is.add(SidePanel.text(T + "is.member"));
        if (find("helfer") != null) is.add(SidePanel.text(T + "is.helper"));
        if (find("team") != null) is.add(SidePanel.text(T + "is.team"));
        JsonObject known = find("spieler");
        if (known != null && flag(known, "gesperrt")) is.add(SidePanel.text(T + "is.banned"));
        if (!is.isEmpty()) panel.note(String.join(" · ", is), WHITE);
        filled[0] = field("discord", discord, 20, t -> discord = t.trim());
        filled[1] = field("basis", basis, 80, t -> basis = t);
        filled[2] = field("discord_name", discordName, 64, t -> discordName = t);
        panel.button("admin_member_save", "add", T + "member_save", () -> withPlayer(id -> {
            JsonObject c = player("mitglied", id);
            // Nur was ausgefüllt ist, ändert sich; eine leere Discord-ID trennt nicht aus Versehen.
            if (!discord.isEmpty()) c.addProperty("discord", discord);
            if (!basis.isEmpty()) c.addProperty("basis", basis);
            if (!discordName.isEmpty()) c.addProperty("discordName", discordName);
            run(c);
        }), null);
        panel.halfButton("admin_helper_add", null, T + "helper_add", () -> withPlayer(id -> helper(id, true)), null, false, T + "helper_add.tip");
        panel.halfButton("admin_helper_remove", null, T + "helper_remove", () -> withPlayer(id -> helper(id, false)), null, true, T + "helper_remove.tip");
        panel.gap(ROW + GAP);
        if (owner()) {
            panel.halfButton("admin_team_add", null, T + "team_add", () -> withPlayer(id -> run(player("team", id))), null, false, T + "team_add.tip");
            panel.team();
            panel.halfButton("admin_team_remove", null, T + "team_remove", () -> withPlayer(id -> run(player("team_weg", id))), null, true, T + "team_remove.tip");
            panel.team();
            panel.gap(ROW + GAP);
        }
        panel.divider();
        panel.heading(T + "dangerous");
        panel.confirmed("admin_member_remove", "clear", T + "member_remove", () -> withPlayer(id -> run(player("mitglied_weg", id))), T + "member_remove.tip");
        panel.confirmed("admin_ban", "lock", T + "ban", () -> withPlayer(id -> run(player("sperren", id))), T + "ban.tip");
        panel.button("admin_unban", null, T + "unban", () -> withPlayer(id -> run(player("entsperren", id))), null);
        panel.confirmed("admin_revert", "eraser", T + "revert", () -> withPlayer(id -> run(player("zuruecknehmen", id))), T + "revert.tip");
        secondColumn();
        people("team", T + "list.team");
        people("helfer", T + "list.helpers");
        people("mitglieder", T + "list.members");
        List<JsonObject> banned = new ArrayList<>();
        for (JsonObject p : list(stand, "spieler")) if (flag(p, "gesperrt")) banned.add(p);
        people(banned, "banned", T + "list.banned");
        endColumns();
    }

    /** Wie {@code textBox}, gibt das Feld aber zurück, damit es sich leeren lässt, ohne neu aufzubauen. */
    private EditBox field(String key, String value, int most, Consumer<String> changed) {
        EditBox box = panel.box(T + key, value, most, panel.x(PAD), INNER, changed);
        panel.field(box);
        panel.gap(ROW + GAP);
        return box;
    }

    private void people(String field, String heading) {
        people(list(stand, field), field, heading);
    }

    private void people(List<JsonObject> people, String id, String heading) {
        if (people.isEmpty()) return;
        panel.heading(heading);
        for (int i = 0; i < Math.min(MOST, people.size()); i++) {
            JsonObject p = people.get(i);
            String words = text(p, "name") + (text(p, "basis").isEmpty() ? "" : " · " + text(p, "basis"));
            panel.button("admin_" + id + i, null, words.isEmpty() ? text(p, "uuid") : words, () -> {
                name = text(p, "name");
                uuid = text(p, "uuid");
                discord = text(p, "discord");
                basis = text(p, "basis");
                discordName = text(p, "discordName");
                panel.rebuild();
            }, null);
        }
        if (people.size() > MOST) panel.note(SidePanel.text(T + "more", people.size() - MOST));
    }

    /** Der Eintrag dieser Liste zum gewählten oder getippten Spieler, sonst {@code null}. */
    private JsonObject find(String field) {
        for (JsonObject p : list(stand, field)) {
            if (uuid.isEmpty() ? !name.isEmpty() && text(p, "name").equalsIgnoreCase(name) : text(p, "uuid").equals(uuid)) return p;
        }
        return null;
    }

    /** Mit der UUID des Spielers: aus den Listen, sonst bei Mojang (dann kann der Kartenserver nicht das falsche Konto treffen). */
    private void withPlayer(Consumer<String> then) {
        if (!uuid.isEmpty()) {
            then.accept(uuid);
            return;
        }
        if (!name.matches("[A-Za-z0-9_]{1,16}")) {
            say(SidePanel.text(T + "need_name"), BAD);
            return;
        }
        List<String> known = new ArrayList<>();
        for (String field : new String[] {"spieler", "mitglieder", "team", "helfer"}) {
            for (JsonObject p : list(stand, field)) {
                if (text(p, "name").equalsIgnoreCase(name) && !known.contains(text(p, "uuid"))) known.add(text(p, "uuid"));
            }
        }
        if (known.size() == 1) {
            then.accept(known.getFirst());
            return;
        }
        if (known.size() > 1) {
            say(SidePanel.text(T + "ambiguous"), BAD);
            return;
        }
        String asked = name;
        say(SidePanel.text(T + "looking_up"), MUTED);
        Manage.uuidOf(asked).whenComplete((id, error) -> Minecraft.getInstance().execute(() -> {
            if (!asked.equals(name)) return;
            if (id == null) say(SidePanel.text(error == null ? T + "unknown" : "milos_map.share.team.failed"), BAD);
            else then.accept(id);
        }));
    }

    private JsonObject player(String was, String id) {
        JsonObject c = Manage.cmd(was);
        c.addProperty("uuid", id);
        if (!name.isEmpty()) c.addProperty("name", name);
        return c;
    }

    private void helper(String id, boolean on) {
        JsonObject c = player("helfer", id);
        c.addProperty("an", on);
        run(c);
    }

    // ----- Gebiete -----------------------------------------------------------------------------------------------------------

    private void take(Prefill p) {
        prefill = null;
        section = Section.AREAS;
        kind = p.kind();
        x1 = Integer.toString(Math.min(p.rect()[0], p.rect()[2]));
        z1 = Integer.toString(Math.min(p.rect()[1], p.rect()[3]));
        x2 = Integer.toString(Math.max(p.rect()[0], p.rect()[2]));
        z2 = Integer.toString(Math.max(p.rect()[1], p.rect()[3]));
        area = from = to = status = "";
        surface = true;
        editing = null;
    }

    private void areas() {
        kindChoice(Kind.LOCK, false);
        kindChoice(Kind.PUBLIC, true);
        panel.gap(ROW + GAP);
        kindChoice(Kind.DELETE, false);
        panel.gap(ROW + GAP);
        panel.note(SidePanel.text(T + "kind." + kind.name().toLowerCase(Locale.ROOT) + ".note"));
        pair("x1", x1, t -> x1 = t, "z1", z1, t -> z1 = t);
        pair("x2", x2, t -> x2 = t, "z2", z2, t -> z2 = t);
        panel.textBox(T + "area_name", area, 60, t -> area = t);
        if (kind != Kind.PUBLIC) {
            panel.toggle("admin_surface", T + "surface", () -> surface, () -> {
                surface = !surface;
                panel.rebuild();
            });
            panel.note(SidePanel.text(T + "height_note"));
        }
        pair("from", from, t -> from = t, "to", to, t -> to = t);
        switch (kind) {
            case LOCK -> panel.button("admin_create", "lock", T + "create_lock", this::createLock, null);
            case PUBLIC -> panel.button("admin_create", "add", editing == null ? T + "create_public" : T + "save_public", this::createPublic, null);
            case DELETE -> panel.confirmed("admin_create", "eraser", T + "create_delete", this::createDelete);
        }
        secondColumn();
        panel.heading(T + "existing");
        switch (kind) {
            case LOCK -> locks();
            case PUBLIC -> publicAreas();
            case DELETE -> deletions();
        }
        endColumns();
    }

    private void kindChoice(Kind k, boolean right) {
        String id = k.name().toLowerCase(Locale.ROOT);
        panel.choice("admin_kind_" + id, T + "kind." + id, k == kind, () -> {
            kind = k;
            Settings.setOption("admin.kind", k.name());
            editing = null;
            panel.unask();
            panel.rebuild();
        }, right);
    }

    private void pair(String leftKey, String left, Consumer<String> leftChanged, String rightKey, String right, Consumer<String> rightChanged) {
        panel.field(panel.box(T + leftKey, left, 9, panel.x(PAD), INNER / 2 - 2, t -> leftChanged.accept(t.trim())));
        panel.field(panel.box(T + rightKey, right, 9, panel.x(PAD + INNER / 2 + 2), INNER / 2 - 2, t -> rightChanged.accept(t.trim())));
        panel.gap(ROW + GAP);
    }

    /** Die gezeigte Dimension; Sperrzonen und Gebiete nennen die Welt daneben. */
    private String dimension() {
        String shown = Points.dimensionOf(panel.screen().layer());
        return shown == null ? Points.OVERWORLD : shown;
    }

    /** Löschzonen kennen keine Welt: der Name der Dimension trägt sie als Vorsatz („event_nether“). */
    private static String plain(String dimension) {
        return dimension.substring(dimension.lastIndexOf('_') + 1);
    }

    /** Die vier Ecken aus den Feldern, oder {@code null} mit Hinweis. */
    private int[] rect() {
        try {
            return new int[] {Integer.parseInt(x1), Integer.parseInt(z1), Integer.parseInt(x2), Integer.parseInt(z2)};
        } catch (NumberFormatException e) {
            say(SidePanel.text(T + "need_corners"), BAD);
            return null;
        }
    }

    private static void corners(JsonObject into, int[] r) {
        into.addProperty("x1", r[0]);
        into.addProperty("z1", r[1]);
        into.addProperty("x2", r[2]);
        into.addProperty("z2", r[3]);
    }

    private void createLock() {
        int[] r = rect();
        if (r == null) return;
        JsonObject data = new JsonObject();
        if (Members.world() != null) data.addProperty("welt", Members.world());
        data.addProperty("dimension", dimension());
        if (!area.isBlank()) data.addProperty("name", area.strip());
        corners(data, r);
        if (!limits(data)) return;
        JsonObject request = new JsonObject();
        request.addProperty("aktion", "anlegen");
        request.addProperty("typ", "zone");
        request.add("daten", data);
        object(request);
    }

    /** Die Höhe aus den beiden Feldern, leer für alle Höhen. {@code false} mit Hinweis, wenn nur eine Zahl stimmt. */
    private boolean height(JsonObject into) {
        if (from.isEmpty() && to.isEmpty()) return true;
        try {
            int low = Integer.parseInt(from), high = Integer.parseInt(to);
            JsonObject height = new JsonObject();
            height.addProperty("von", Math.min(low, high));
            height.addProperty("bis", Math.max(low, high));
            into.add("hoehe", height);
            return true;
        } catch (NumberFormatException e) {
            say(SidePanel.text(T + "need_height"), BAD);
            return false;
        }
    }

    /** Was eine Sperr- oder Löschzone trifft: Höhe, und ob die Oberfläche stehen bleibt. */
    private boolean limits(JsonObject into) {
        if (!surface) into.addProperty("oberflaeche", false);
        return height(into);
    }

    /** Für die Liste der Zonen: was von der ganzen Höhe abweicht. */
    private static String limitWords(JsonObject zone) {
        JsonObject height = object(zone, "hoehe");
        String words = height == null ? "" : " Y " + text(height, "von") + ".." + text(height, "bis");
        return zone.has("oberflaeche") && !zone.get("oberflaeche").getAsBoolean() ? words + " " + SidePanel.text(T + "below_only") : words;
    }

    private void locks() {
        List<JsonObject> zones = Members.objects().of("zone");
        for (int i = 0; i < zones.size(); i++) {
            JsonObject zone = zones.get(i);
            JsonObject d = object(zone, "daten");
            if (d == null) continue;
            row("lock" + i, text(d, "name") + limitWords(d), text(zone, "dimension"), d, () -> {
                JsonObject request = new JsonObject();
                request.addProperty("aktion", "loeschen");
                request.addProperty("typ", "zone");
                request.add("objektId", zone.get("id"));
                request.add("rev", zone.get("rev"));
                object(request);
            });
        }
        if (zones.isEmpty()) panel.note(SidePanel.text(T + "nothing"));
    }

    private void createDelete() {
        int[] r = rect();
        if (r == null) return;
        JsonObject c = Manage.cmd("ausblenden");
        String shown = panel.screen().serverDimension();
        c.addProperty("dim", shown == null ? dimension() : shown);
        if (!area.isBlank()) c.addProperty("name", area.strip());
        corners(c, r);
        if (!limits(c)) return;
        run(c);
    }

    private void deletions() {
        List<JsonObject> zones = list(stand, "gebiete");
        for (int i = 0; i < zones.size(); i++) {
            JsonObject zone = zones.get(i);
            row("delete" + i, text(zone, "name") + limitWords(zone), text(zone, "dim"), zone, () -> {
                JsonObject c = Manage.cmd("einblenden");
                c.add("id", zone.get("id"));
                c.add("gebiet", zone.get("id"));
                run(c);
            });
        }
        if (zones.isEmpty()) panel.note(SidePanel.text(T + "nothing"));
    }

    /** Die Welt, in der der Spieler steht, sonst die einzige; {@code null}, wenn das nicht feststeht. */
    private JsonObject currentWorld(JsonArray worlds) {
        for (JsonElement e : worlds) {
            JsonObject w = e.getAsJsonObject();
            if (Members.world() != null && w.has("id") && w.get("id").getAsInt() == Members.world()) return w;
        }
        return worlds.size() == 1 ? worlds.get(0).getAsJsonObject() : null;
    }

    private JsonArray allWorlds() {
        return stand.has("welten") && stand.get("welten").isJsonArray() ? stand.getAsJsonArray("welten") : new JsonArray();
    }

    private void createPublic() {
        int[] r = rect();
        if (r == null) return;
        JsonArray worlds = allWorlds().deepCopy();
        JsonObject world = currentWorld(worlds);
        if (world == null) {
            say(SidePanel.text(T + "no_world"), BAD);
            return;
        }
        JsonArray areas = world.getAsJsonArray("gebiete");
        JsonObject a = new JsonObject();
        a.addProperty("name", area.isBlank() ? SidePanel.text(T + "area_default", areas.size() + 1) : area.strip());
        int old = editing == null ? -1 : areas.asList().indexOf(editing);
        a.addProperty("dim", old >= 0 ? text(editing, "dim") : dimension());
        corners(a, r);
        if (!height(a)) return;
        if (old >= 0) areas.set(old, a);
        else areas.add(a);
        editing = null;
        setWorlds(worlds);
    }

    private void publicAreas() {
        JsonObject world = currentWorld(allWorlds());
        if (world == null) {
            panel.note(SidePanel.text(T + "no_world"));
            return;
        }
        panel.note(text(world, "name"), WHITE);
        JsonArray areas = world.getAsJsonArray("gebiete");
        for (int i = 0; i < areas.size(); i++) {
            int at = i;
            JsonObject a = areas.get(i).getAsJsonObject();
            row("public" + i, text(a, "name"), text(a, "dim"), a, () -> {
                JsonArray worlds = allWorlds().deepCopy();
                currentWorld(worlds).getAsJsonArray("gebiete").remove(at);
                if (a.equals(editing)) editing = null;
                setWorlds(worlds);
            });
            panel.button("admin_edit" + i, "edit", T + "edit", () -> {
                editing = a;
                area = text(a, "name");
                x1 = a.get("x1").getAsString();
                z1 = a.get("z1").getAsString();
                x2 = a.get("x2").getAsString();
                z2 = a.get("z2").getAsString();
                JsonObject height = object(a, "hoehe");
                from = height == null ? "" : height.get("von").getAsString();
                to = height == null ? "" : height.get("bis").getAsString();
                panel.rebuild();
            }, null);
        }
        if (areas.isEmpty()) panel.note(SidePanel.text(T + "nothing"));
    }

    private void setWorlds(JsonArray worlds) {
        JsonObject c = Manage.cmd("welten_setzen");
        c.add("welten", worlds);
        run(c);
    }

    /** Eine Zeile der vorhandenen Gebiete: hinspringen, darunter entfernen (mit Rückfrage). */
    private void row(String id, String label, String dimension, JsonObject corners, Runnable remove) {
        int ax = corners.get("x1").getAsInt(), az = corners.get("z1").getAsInt(), bx = corners.get("x2").getAsInt(), bz = corners.get("z2").getAsInt();
        String words = (label.isBlank() ? ax + " " + az + label : label) + (plain(dimension).equals(dimension()) ? "" : " (" + dimension + ")");
        panel.button("admin_go_" + id, "rect", words, () -> panel.screen().jumpTo(plain(dimension), (ax + bx) / 2, (az + bz) / 2), null);
        panel.confirmed("admin_remove_" + id, "clear", T + "remove", remove);
    }

    // ----- Welten und Zugang -------------------------------------------------------------------------------------------------

    private void worlds() {
        JsonArray worlds = allWorlds();
        JsonObject current = currentWorld(worlds);
        for (int i = 0; i < worlds.size(); i++) {
            int at = i;
            JsonObject w = worlds.get(i).getAsJsonObject();
            List<String> addresses = new ArrayList<>();
            for (JsonElement a : w.getAsJsonArray("adressen")) addresses.add(a.getAsString());
            boolean here = current != null && current.get("id").equals(w.get("id"));
            panel.note(SidePanel.text(T + "world", text(w, "name"), w.getAsJsonArray("gebiete").size()), here ? GOOD : WHITE);
            panel.note(String.join(", ", addresses));
            String key = text(w, "kennung");
            if (owner() && !key.isEmpty() && !addresses.isEmpty()) {
                panel.toggle("admin_world_auto" + i, T + "world_auto", () -> flag(w, "entdecken"), () -> {
                    JsonObject c = Manage.cmd("entdecken");
                    c.addProperty("adresse", addresses.getFirst());
                    c.addProperty("kennung", key);
                    c.addProperty("an", !flag(w, "entdecken"));
                    run(c);
                });
                panel.team();
            }
            panel.confirmed("admin_world_remove" + i, "clear", T + "world_remove", () -> {
                JsonArray rest = allWorlds().deepCopy();
                rest.remove(at);
                setWorlds(rest);
            });
        }
        if (worlds.isEmpty()) panel.note(SidePanel.text(T + "nothing"));
        panel.button("admin_areas_of", "rect", T + "areas_of", () -> {
            section = Section.AREAS;
            kind = Kind.PUBLIC;
            panel.rebuild();
        }, null);
        secondColumn();
        // Server und Kennung der Welt, in der du stehst, sind schon eingetragen.
        if (worldAddress.isEmpty() && ShareClient.currentServer() != null) worldAddress = ShareClient.currentServer();
        if (worldKey.isEmpty() && ShareClient.currentWorld() != null) worldKey = ShareClient.currentWorld();
        panel.heading(T + "world_new");
        field("world_name", worldName, 60, t -> worldName = t);
        field("world_address", worldAddress, 100, t -> worldAddress = t.trim());
        field("world_key", worldKey, 120, t -> worldKey = t.trim());
        panel.button("admin_world_add", "add", T + "world_add", () -> {
            if (worldName.isBlank() || worldAddress.isBlank()) {
                say(SidePanel.text(T + "world_need"), BAD);
                return;
            }
            JsonArray all = allWorlds().deepCopy();
            JsonObject w = new JsonObject();
            w.addProperty("name", worldName.strip());
            // Jede weitere Welt bekommt ihren eigenen Platz auf dem Server, damit sie sich nicht unter die erste mischt.
            w.addProperty("praefix", all.isEmpty() ? "" : "w" + prefix());
            w.addProperty("kennung", worldKey);
            JsonArray addresses = new JsonArray();
            addresses.add(worldAddress);
            w.add("adressen", addresses);
            w.add("gebiete", new JsonArray());
            all.add(w);
            worldName = "";
            setWorlds(all);
        }, null);
        panel.note(SidePanel.text(T + "lobby_note"));
        panel.confirmed("admin_lobby", "lock", T + "lobby", () -> {
            if (worldAddress.isBlank() || worldKey.isBlank()) {
                say(SidePanel.text(T + "world_need"), BAD);
                return;
            }
            JsonObject c = Manage.cmd("lobby");
            c.addProperty("adresse", worldAddress);
            c.addProperty("kennung", worldKey);
            run(c);
        });
        endColumns();
    }

    private static String prefix() {
        StringBuilder random = new StringBuilder();
        for (int i = 0; i < 6; i++) random.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
        return random.toString();
    }

    private void access() {
        if (owner()) {
            panel.note(SidePanel.text(T + "discover_note"));
            panel.halfButton("admin_discover_on", null, T + "discover_on", () -> {
                Manage.discover(true);
                say(SidePanel.text(T + "in_chat"), MUTED);
            }, null, false);
            panel.team();
            panel.halfButton("admin_discover_off", null, T + "discover_off", () -> {
                Manage.discover(false);
                say(SidePanel.text(T + "in_chat"), MUTED);
            }, null, true);
            panel.gap(ROW + GAP);
            panel.divider();
            panel.heading(T + "dangerous");
            panel.note(SidePanel.text(T + "key_note"));
            panel.confirmed("admin_key", "lock", T + "new_key", () -> {
                Manage.key();
                say(SidePanel.text(T + "in_chat"), MUTED);
            });
            panel.team();
            secondColumn();
        } else {
            firstEnd = panel.y();
        }
        panel.heading(T + "waiting");
        if (readers == null) {
            loadReaders();
            panel.note(SidePanel.text(T + "loading"));
        } else {
            int shown = 0;
            for (JsonObject r : readers) {
                if (text(r, "status").equals("eingetragen")) continue;
                boolean refused = text(r, "status").equals("abgelehnt");
                String id = text(r, "discord"), called = text(r, "name").isEmpty() ? id : text(r, "name");
                panel.note(refused ? SidePanel.text(T + "refused", called) : called, refused ? MUTED : WHITE);
                panel.halfButton("admin_assign" + shown, null, T + "assign", () -> {
                    discord = id;
                    discordName = text(r, "name");
                    name = uuid = basis = "";
                    section = Section.PLAYERS;
                    panel.rebuild();
                }, null, false);
                panel.halfButton("admin_refuse" + shown, null, T + (refused ? "unrefuse" : "refuse"), () -> {
                    JsonObject c = Manage.cmd("webleser_ablehnen");
                    c.addProperty("discord", id);
                    c.addProperty("an", !refused);
                    readers = null;
                    run(c);
                }, null, true);
                panel.gap(ROW + GAP);
                shown++;
            }
            if (shown == 0) panel.note(SidePanel.text(T + "nothing"));
        }
        endColumns();
    }

    private void loadReaders() {
        if (loadingReaders) return;
        var asking = Manage.ask(Manage.cmd("webleser"));
        if (asking == null) return;
        loadingReaders = true;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            loadingReaders = false;
            readers = list(answer, "webleser");
            refresh();
        }));
    }

    // ----- Protokoll (nur Besitzer und Admins) -------------------------------------------------------------------------------

    private void protocol() {
        panel.choice("admin_log_audit", T + "log.audit", logKind.equals("audit"), () -> chooseLog("audit"), false);
        panel.choice("admin_log_views", T + "log.views", logKind.equals("einsichten"), () -> chooseLog("einsichten"), true);
        panel.gap(ROW + GAP);
        if (log == null) {
            loadLog();
            panel.note(SidePanel.text(T + "loading"));
            return;
        }
        for (int i = 0; i < Math.min(MOST, log.size()); i++) {
            JsonObject e = log.get(i);
            String when = e.has("zeit") ? MilosMapClient.clock(e.get("zeit").getAsLong() / 1000) : "";
            if (logKind.equals("audit")) {
                JsonObject who = object(e, "akteur"), target = object(e, "ziel");
                String done = text(e, "was"), key = T + "log." + done;
                String words = SidePanel.text(key);
                panel.note(when + "  " + (who == null ? "Server" : text(who, "name")) + ": " + (words.equals(key) ? done : words)
                        + (target == null ? "" : " " + nameOf(text(target, "uuid"))), WHITE);
            } else {
                JsonObject who = object(e, "wer");
                List<String> whose = new ArrayList<>();
                if (e.has("wessen") && e.get("wessen").isJsonArray()) for (JsonObject p : list(e, "wessen")) whose.add(text(p, "name"));
                panel.note(when + "  " + SidePanel.text(T + (text(e, "art").equals("postfach") ? "log.mail" : "log.trail"),
                        who == null ? "?" : text(who, "name"), whose.isEmpty() ? SidePanel.text(T + "log.everyone") : String.join(", ", whose)), WHITE);
            }
        }
        if (log.isEmpty()) panel.note(SidePanel.text(T + "nothing"));
    }

    private void chooseLog(String which) {
        logKind = which;
        log = null;
        panel.rebuild();
    }

    private String nameOf(String id) {
        if (id.isEmpty()) return "";
        for (String field : new String[] {"mitglieder", "spieler", "team", "helfer"}) {
            for (JsonObject p : list(stand, field)) if (text(p, "uuid").equals(id)) return text(p, "name");
        }
        return id;
    }

    private void loadLog() {
        if (loadingLog) return;
        String asked = logKind;
        var asking = Manage.ask(Manage.cmd(asked));
        if (asking == null) return;
        loadingLog = true;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            loadingLog = false;
            if (asked.equals(logKind)) log = list(answer, asked);
            refresh();
        }));
    }

    // ----- Fragen und Antworten ----------------------------------------------------------------------------------------------

    private void reload() {
        stand = null;
        tried = false;
        status = "";
        load();
        panel.rebuild();
    }

    private void load() {
        CompletableFuture<JsonObject> asking = Manage.ask(Manage.cmd("stand"));
        tried = true;
        if (asking == null) return;
        loading = true;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            loading = false;
            if (answer != null && !answer.has("fehler")) stand = answer;
            else {
                status = SidePanel.text("milos_map.share.team.failed");
                statusColor = BAD;
            }
            refresh();
        }));
    }

    private void run(JsonObject command) {
        answered(Manage.ask(command));
    }

    private void object(JsonObject request) {
        answered(ShareClient.object(request));
    }

    private void answered(CompletableFuture<JsonObject> asking) {
        if (asking == null) {
            say(SidePanel.text("milos_map.share.team.no_right"), BAD);
            return;
        }
        say(SidePanel.text(T + "working"), MUTED);
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            boolean good = error == null && answer != null && !answer.has("fehler") && (!answer.has("ok") || answer.get("ok").getAsBoolean());
            if (good) {
                status = SidePanel.text(T + "saved");
                statusColor = GOOD;
            } else {
                status = answer != null && answer.has("fehler")
                        ? SidePanel.text("milos_map.share.team.error", text(answer, "fehler"))
                        : SidePanel.text("milos_map.share.team.failed");
                statusColor = BAD;
            }
            refresh();
            // Der neue Stand kommt nach; bis dahin bleibt der alte sichtbar.
            tried = false;
            load();
        }));
    }

    private void say(String words, int color) {
        status = words;
        statusColor = color;
        refresh();
    }

    private void refresh() {
        if (Minecraft.getInstance().gui.screen() == panel.screen()) panel.rebuild();
    }

    private void jump(double x, double z) {
        panel.screen().centerOn(x, z);
    }

    // ----- Die Gebiete auf der Karte -----------------------------------------------------------------------------------------

    /** Umrandet, solange „Gebiete“ offen ist: öffentliche grün, Sperrzonen orange, Löschzonen rot. */
    public static void outlines(GuiGraphicsExtractor g, MapView view) {
        AdminPanel tab = drawing;
        if (tab == null || tab.stand == null || tab.panel == null || System.currentTimeMillis() - tab.shownAt > 500) return;
        String shown = Points.dimensionOf(view.layer());
        JsonObject world = tab.currentWorld(tab.allWorlds());
        if (world != null) for (JsonElement e : world.getAsJsonArray("gebiete")) outline(g, view, shown, e.getAsJsonObject(), "dim", e.getAsJsonObject(), 0xFF40E060);
        for (JsonObject zone : Members.objects().of("zone")) {
            JsonObject d = object(zone, "daten");
            JsonElement own = zone.get("welt");
            boolean elsewhere = Members.world() != null && own != null && !own.isJsonNull() && own.getAsInt() != Members.world();
            if (d != null && !elsewhere) outline(g, view, shown, zone, "dimension", d, 0xFFFFA030);
        }
        for (JsonObject zone : list(tab.stand, "gebiete")) outline(g, view, view.serverDimension(), zone, "dim", zone, 0xFFFF4040);
    }

    private static void outline(GuiGraphicsExtractor g, MapView view, String shown, JsonObject of, String key, JsonObject c, int color) {
        if (shown != null && !shown.equals(text(of, key))) return;
        int left = (int) view.screenX(Math.min(c.get("x1").getAsInt(), c.get("x2").getAsInt()));
        int top = (int) view.screenZ(Math.min(c.get("z1").getAsInt(), c.get("z2").getAsInt()));
        int right = (int) view.screenX(Math.max(c.get("x1").getAsInt(), c.get("x2").getAsInt()) + 1);
        int bottom = (int) view.screenZ(Math.max(c.get("z1").getAsInt(), c.get("z2").getAsInt()) + 1);
        if (right < 0 || bottom < 0 || left > view.width() || top > view.height()) return;
        g.outline(left, top, Math.max(2, right - left), Math.max(2, bottom - top), color);
    }

    // ----- Lesen aus den Antworten -------------------------------------------------------------------------------------------

    private static List<JsonObject> list(JsonObject of, String field) {
        List<JsonObject> list = new ArrayList<>();
        if (of != null && of.has(field) && of.get(field).isJsonArray()) for (JsonElement e : of.getAsJsonArray(field)) list.add(e.getAsJsonObject());
        return list;
    }

    private static JsonObject object(JsonObject of, String field) {
        return of.has(field) && of.get(field).isJsonObject() ? of.getAsJsonObject(field) : null;
    }

    private static String text(JsonObject of, String field) {
        JsonElement value = of.get(field);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static boolean flag(JsonObject of, String field) {
        JsonElement value = of.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }
}
