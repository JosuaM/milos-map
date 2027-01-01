package io.github.josuam.milosmap.panel;

import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.Settings;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.SidePanel;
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
    static final int WHITE = GuiStyle.WHITE, MUTED = GuiStyle.MUTED, GOOD = GuiStyle.GOOD, BAD = GuiStyle.BAD;
    static final int MOST = 200;
    static final String T = "milosmap_admin.";

    private enum Section { OVERVIEW, PLAYERS, AREAS, WORLDS, ACCESS, LOG }

    private static AdminAreas.Prefill prefill;
    /** Der Reiter, dessen Gebiete gerade auf der Karte umrandet werden, sonst {@code null}. */
    private static AdminPanel drawing;

    SidePanel panel;
    private Section section = saved(Section.class, "admin.section", Section.OVERVIEW);

    /** Die zuletzt gewählte Seite bleibt über den Neustart. */
    static <E extends Enum<E>> E saved(Class<E> type, String key, E fallback) {
        String name = Settings.option(key, fallback.name());
        for (E value : type.getEnumConstants()) if (value.name().equals(name)) return value;
        return fallback;
    }

    private final AdminAreas areas = new AdminAreas(this);
    private final AdminLog protocol = new AdminLog(this);
    JsonObject stand;
    private boolean loading, tried;
    String status = "";
    private int statusColor = MUTED;
    private String name = "", uuid = "", discord = "", discordName = "", basis = "";
    /** Wer auf Zuordnung wartet: erst geholt, wenn der Abschnitt offen ist. */
    private List<JsonObject> readers;
    private JsonObject roster;
    private boolean rosterLoading, rosterTried;
    private int rosterPage;
    private String chosenRole = "";
    private boolean loadingReaders;
    /** Neue Welt und Lobby. */
    private String worldName = "", worldAddress = "", worldKey = "";
    /** Ob zwei Spalten passen, wo die erste beginnt und wo der Abschnitt anfängt. */
    private boolean two;
    private int base, top, firstEnd;
    /** Wann der Reiter zuletzt zu sehen war; die Karte kann ihn auch ohne {@link #leave} fallen lassen (Verbindung weg). */
    private long shownAt;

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
    public static void lockZone(int[] rect) { prefill = new AdminAreas.Prefill(AdminAreas.Kind.LOCK, rect.clone()); }

    public static void publicArea(int[] rect) { prefill = new AdminAreas.Prefill(AdminAreas.Kind.PUBLIC, rect.clone()); }

    public static void deleteZone(int[] rect) { prefill = new AdminAreas.Prefill(AdminAreas.Kind.DELETE, rect.clone()); }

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
        List<String> all = new ArrayList<>(List.of(name, uuid, discord, discordName, basis, worldName, worldAddress));
        all.addAll(List.of(areas.typed()));
        return all.toArray(String[]::new);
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
        areas.restore(java.util.Arrays.copyOfRange(v, 7, v.length));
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
        areas.editing = null;
        readers = null;
        roster = null;
        rosterTried = false;
        protocol.forget();
    }

    @Override
    public void build(SidePanel panel) {
        this.panel = panel;
        shownAt = System.currentTimeMillis();
        restore();
        if (prefill != null) {
            section = Section.AREAS;
            status = "";
            areas.take(prefill);
            prefill = null;
        }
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
                areas.editing = null;
                readers = null;
                protocol.forget();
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
            case AREAS -> areas.build();
            case WORLDS -> worlds();
            case ACCESS -> access();
            case LOG -> protocol.build();
        }
        panel.column(0);
    }

    /** Ab hier die zweite Spalte; passt sie nicht daneben, geht es darunter weiter. */
    void secondColumn() {
        firstEnd = panel.y();
        if (two) {
            panel.moveTo(top);
            panel.column(base + INNER + PAD);
        } else {
            panel.divider();
        }
    }

    /** Nach der zweiten Spalte: die längere zählt fürs Rollen. */
    void endColumns() {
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
        if (!rosterTried) loadRoster(false);
        EditBox[] filled = new EditBox[3];
        panel.textBox(T + "name", name, 16, t -> {
            if (!t.equals(name) && !uuid.isEmpty()) {
                // Discord-ID und Basis stammen vom angeklickten Spieler: nicht auf den nächsten Namen übertragen.
                for (EditBox box : filled) box.setValue("");
                uuid = "";
                chosenRole = "";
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
        if (Members.has("spielerrollen")) {
            List<String> roles = owner() ? List.of("", "mitglied", "helfer", "team") : List.of("", "mitglied", "helfer");
            panel.button("admin_member_role", "people", SidePanel.text(T + "pick_role",
                    SidePanel.text(T + "role." + (chosenRole.isEmpty() ? "keep" : chosenRole))), () ->
                    chosenRole = roles.get((roles.indexOf(chosenRole) + 1) % roles.size()), null);
        }
        panel.button("admin_member_save", "add", T + "member_save", () -> withPlayer(id -> {
            JsonObject c = player("mitglied", id);
            // Nur was ausgefüllt ist, ändert sich; eine leere Discord-ID trennt nicht aus Versehen.
            if (!discord.isEmpty()) c.addProperty("discord", discord);
            if (!basis.isEmpty()) c.addProperty("basis", basis);
            if (!discordName.isEmpty()) c.addProperty("discordName", discordName);
            if (!chosenRole.isEmpty() && Members.has("spielerrollen")) c.addProperty("rolle", chosenRole);
            run(c);
        }), null);
        panel.halfButton("admin_helper_add", null, T + "helper_add", () -> withPlayer(id -> helper(id, true)), null, false, T + "helper_add.tip");
        panel.halfButton("admin_helper_remove", null, T + "helper_remove", () -> withPlayer(id -> helper(id, false)), null, true, T + "helper_remove.tip");
        panel.gap(ROW + GAP);
        if (owner()) {
            // Wer im Team ist, darf alles: erst der zweite Klick trägt ein.
            panel.halfButton("admin_team_add", null, panel.asked("admin_team_add") ? "milos_map.panel.sure" : T + "team_add", () -> {
                if (panel.secondClick("admin_team_add")) withPlayer(id -> run(player("team", id)));
            }, null, false, T + "team_add.tip");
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
        rosterRows();
        List<JsonObject> banned = new ArrayList<>();
        for (JsonObject p : list(stand, "spieler")) if (flag(p, "gesperrt")) banned.add(p);
        people(banned, "banned", T + "list.banned");
        endColumns();
    }

    private void loadRoster(boolean manual) {
        if (rosterLoading) return;
        rosterTried = true;
        var asking = Manage.ask(Manage.cmd(manual && Members.has("spielerrollen") ? "namen_pruefen" : "personen"));
        if (asking == null) return;
        rosterLoading = true;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            rosterLoading = false;
            if (answer != null && !answer.has("fehler")) roster = answer;
            else if (manual) say(SidePanel.text("milos_map.share.team.failed"), BAD);
            refresh();
        }));
    }

    private void rosterRows() {
        panel.button("admin_names_refresh", "refresh", T + "refresh_names", () -> loadRoster(true), () -> !rosterLoading);
        if (roster == null) {
            people("team", T + "list.team");
            people("helfer", T + "list.helpers");
            people("mitglieder", T + "list.members");
            return;
        }
        List<JsonObject> all = list(roster, "personen");
        String query = name.trim().toLowerCase(Locale.ROOT);
        if (!query.isEmpty() && uuid.isEmpty()) {
            var names = all.stream().filter(p -> text(p, "name").toLowerCase(Locale.ROOT).startsWith(query)).limit(4).toList();
            people(names, "suggestions", T + "name_suggestions");
        }
        String id = discord.toLowerCase(Locale.ROOT), tag = discordName.toLowerCase(Locale.ROOT);
        if (!id.isEmpty() || !tag.isEmpty()) {
            list(roster, "discordVorschlaege").stream()
                    .filter(p -> !id.isEmpty() && text(p, "discord").startsWith(id)
                            || !tag.isEmpty() && text(p, "discordName").toLowerCase(Locale.ROOT).startsWith(tag))
                    .limit(3).forEach(p -> panel.button("admin_discord_" + text(p, "discord"), "account", text(p, "discordName"), () -> {
                        discord = text(p, "discord");
                        discordName = text(p, "discordName");
                    }, null));
        }
        int pageSize = Math.max(2, Math.min(10, (panel.viewHeight() - panel.y() - 3 * ROW) / (ROW + GAP)));
        int pages = Math.max(1, (all.size() + pageSize - 1) / pageSize);
        rosterPage = Math.min(rosterPage, pages - 1);
        people(all.subList(rosterPage * pageSize, Math.min(all.size(), (rosterPage + 1) * pageSize)), "roster", T + "list.members");
        if (pages > 1) {
            panel.halfButton("admin_roster_back", "less", (rosterPage + 1) + "/" + pages,
                    () -> rosterPage--, () -> rosterPage > 0, false);
            panel.halfButton("admin_roster_next", "more", SidePanel.text(T + "next_page"),
                    () -> rosterPage++, () -> rosterPage + 1 < pages, true);
            panel.gap(ROW + GAP);
        }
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
                chosenRole = "";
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

    // ----- Gebiete ({@link AdminAreas}) ---------------------------------------------------------------------------------------

    /** Die Welt, in der der Spieler steht, sonst die einzige; {@code null}, wenn das nicht feststeht. */
    JsonObject currentWorld(JsonArray worlds) {
        for (JsonElement e : worlds) {
            JsonObject w = e.getAsJsonObject();
            if (Members.world() != null && w.has("id") && w.get("id").getAsInt() == Members.world()) return w;
        }
        return worlds.size() == 1 ? worlds.get(0).getAsJsonObject() : null;
    }

    JsonArray allWorlds() {
        return stand.has("welten") && stand.get("welten").isJsonArray() ? stand.getAsJsonArray("welten") : new JsonArray();
    }

    void setWorlds(JsonArray worlds) {
        JsonObject c = Manage.cmd("welten_setzen");
        c.add("welten", worlds);
        run(c);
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
            areas.kind = AdminAreas.Kind.PUBLIC;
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
            panel.note(SidePanel.text(loadReaders() ? T + "loading" : "milos_map.share.team.no_right"));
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

    /** {@code false}: Es lässt sich gerade nicht fragen. */
    private boolean loadReaders() {
        if (loadingReaders) return true;
        var asking = Manage.ask(Manage.cmd("webleser"));
        if (asking == null) return false;
        loadingReaders = true;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            loadingReaders = false;
            readers = list(answer, "webleser");
            refresh();
        }));
        return true;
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

    void run(JsonObject command) {
        answered(Manage.ask(command));
    }

    void object(JsonObject request) {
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
            if (section == Section.PLAYERS) loadRoster(false);
        }));
    }

    void say(String words, int color) {
        status = words;
        statusColor = color;
        refresh();
    }

    void refresh() {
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
        tab.areas.outlines(g, view);
    }

    // ----- Lesen aus den Antworten -------------------------------------------------------------------------------------------

    static List<JsonObject> list(JsonObject of, String field) {
        List<JsonObject> list = new ArrayList<>();
        if (of != null && of.has(field) && of.get(field).isJsonArray()) for (JsonElement e : of.getAsJsonArray(field)) list.add(e.getAsJsonObject());
        return list;
    }

    static JsonObject object(JsonObject of, String field) {
        return of.has(field) && of.get(field).isJsonObject() ? of.getAsJsonObject(field) : null;
    }

    static String text(JsonObject of, String field) {
        JsonElement value = of.get(field);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static boolean flag(JsonObject of, String field) {
        JsonElement value = of.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }
}
