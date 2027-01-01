package io.github.josuam.milosmap.inbox;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.photos.PhotoFeature;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

/**
 * Das Postfach wie ein Mailprogramm über fast den ganzen Schirm: links die Liste, rechts die Nachricht. Eingang, Gesendet, Schreiben, fürs Team „Alle“ (jede Abfrage dort vermerkt der Server, deshalb erst
 * auf Knopfdruck). Über jeder Liste steht die Suche: alle Wörter in Absender, Empfänger oder Text. Nachrichten sind nicht privat, das steht beim Schreiben.
 */
public final class InboxPanel extends PanelTab {
    private enum View { INBOX, SENT, WRITE, ALL }

    private static final int PEOPLE = 6, LINE = 30, GUTTER = 8;
    private static final String T = "milosmap_inbox.";

    private View view = View.INBOX;
    private int page;
    private String open = "", query = "", draft = "";
    private JsonObject recipient;
    private Component status;
    private List<JsonObject> people, muted, all;
    private boolean loadingPeople, loadingMuted, sending;
    /** Die Suche über der Liste. */
    private String search = "";
    private EditBox searchBox;
    /** Nur beim Team „Alle“: ein Spieler (uuid, name), die Seite danach und ob gerade geladen wird. */
    private JsonObject only;
    private JsonElement more;
    private boolean loading;
    private int run;
    /** So viele Seiten holt ein Druck; danach steht „Mehr laden“ da. */
    private static final int PAGES = 100;
    /** „Löschen“ für mich: erst beim Verlassen (oder beim nächsten) wird es wahr, bis dahin holt „Rückgängig“ sie zurück. */
    private JsonObject hiding;
    /** Namen aus der Personenliste, für Nachrichten, denen der Server keinen mitgegeben hat. */
    private final Map<String, String> names = new HashMap<>();
    private int seen;
    /** Wie viele Zeilen die Liste links gerade fasst, und die Aufteilung der Breite. */
    private int perPage = 5, listWidth, detailAt, detailWidth;

    /** Ein vorbereiteter Text (geteilte Koordinaten): beim nächsten Aufbau steht „Schreiben“ damit offen. */
    private static String prepared;

    public static void compose(String text) {
        prepared = text;
    }

    public InboxPanel() {
        super("inbox", "milosmap_inbox.title", "mail");
    }

    @Override
    public boolean wide() { return true; }

    @Override
    public boolean available() {
        return Members.member();
    }

    @Override
    public void leave(SidePanel panel) {
        hideNow(panel);
        keep();
        people = null;
        muted = null;
        forgetAll();
        only = null;
        search = "";
        open = "";
        status = null;
    }

    private boolean restored;

    /** Text und Empfänger bleiben, bis die Nachricht gesendet ist. */
    private void keep() {
        if (!restored) return;
        Keep.put("mail.text", draft);
        Keep.put("mail.to", recipient == null ? "" : recipient.toString());
    }

    private void restore() {
        if (restored) return;
        restored = true;
        draft = Keep.get("mail.text");
        try {
            if (!Keep.get("mail.to").isEmpty()) recipient = JsonParser.parseString(Keep.get("mail.to")).getAsJsonObject();
        } catch (RuntimeException e) {
            recipient = null;
        }
    }

    private void forgetAll() {
        all = null;
        more = null;
        loading = false;
        run++;
    }

    @Override
    public void tick(SidePanel panel) {
        keep();
        // Beim Schreiben und Suchen nie neu aufbauen: das Textfeld verlöre die Eingabe. Die Liste liest selbst nach.
        if (searchBox != null && searchBox.isFocused()) return;
        if (view != View.WRITE && seen != Members.objects().revision()) panel.rebuild();
    }

    private void go(SidePanel panel, View to) {
        view = to;
        page = 0;
        search = "";
        open = "";
        status = null;
        if (to == View.ALL && all == null && !loading) loadAll(panel);
        else panel.rebuild();
    }

    @Override
    public void build(SidePanel panel) {
        seen = Members.objects().revision();
        searchBox = null;
        restore();
        if (prepared != null) {
            view = View.WRITE;
            // Ein angefangener Text geht nicht verloren: das Geteilte kommt dahinter.
            String both = draft.isBlank() || draft.contains(prepared) ? prepared : draft + " " + prepared;
            draft = both.length() > Mail.TEXT ? prepared : both;
            recipient = null;
            prepared = null;
        }
        int inner = panel.width() - 2 * PAD;
        listWidth = Math.max(140, Math.min(250, inner * 2 / 5));
        detailAt = PAD + listWidth + GUTTER;
        detailWidth = inner - listWidth - GUTTER;
        // Beim Schreiben gibt es links nichts zu sehen: das Formular steht allein in der Mitte, mit einem Suchfeld.
        if (view == View.WRITE) {
            detailWidth = Math.min(360, inner);
            detailAt = PAD + (inner - detailWidth) / 2;
        }
        toolbar(panel);
        panel.divider();
        int top = panel.y();
        perPage = Math.max(2, (panel.viewHeight() - top - (view == View.WRITE ? 1 : 2) * (ROW + GAP) - 4) / (LINE + 2));
        if (view == View.ALL) moderation(panel);
        else if (view != View.WRITE) {
            if (view == View.INBOX) PhotoFeature.requests(panel, listWidth);
            list(panel, view == View.SENT);
        }
        int leftEnd = panel.y();
        panel.moveTo(top);
        detail(panel);
        panel.moveTo(Math.max(leftEnd, panel.y()));
    }

    private void toolbar(SidePanel panel) {
        boolean team = Members.team();
        int count = team ? 4 : 3, w = Math.min(96, (panel.width() - 2 * PAD - (count - 1) * 4) / count);
        int x = PAD;
        panel.buttonAt("mail_write", "edit", T + "write", x, w, () -> go(panel, View.WRITE), null, view == View.WRITE);
        x += w + 4;
        panel.buttonAt("mail_inbox", "mail", T + "inbox", x, w, () -> go(panel, View.INBOX), null, view == View.INBOX);
        x += w + 4;
        panel.buttonAt("mail_sent", "send", T + "sent", x, w, () -> go(panel, View.SENT), null, view == View.SENT);
        x += w + 4;
        if (team) {
            panel.buttonAt("mail_all", "people", T + "all", x, w, () -> go(panel, View.ALL), null, view == View.ALL);
            panel.team();
        }
        panel.gap(ROW + GAP);
    }

    /** Rechts: die offene Nachricht oder das Schreiben. */
    private void detail(SidePanel panel) {
        if (status != null) {
            int color = status.getStyle().getColor() == null ? GuiStyle.WHITE : 0xFF000000 | status.getStyle().getColor().getValue();
            line(panel, status.getString(), color);
        }
        if (hiding != null && (view == View.INBOX || view == View.SENT)) {
            panel.buttonAt("mail_undo", "undo", T + "undo", detailAt, Math.min(110, detailWidth), () -> {
                hiding = null;
                panel.rebuild();
            }, null, false);
            panel.gap(ROW + GAP);
        }
        if (view == View.WRITE) {
            write(panel);
            return;
        }
        Mail.Message m = chosen();
        if (m == null) {
            line(panel, SidePanel.text(T + "choose"), GuiStyle.MUTED);
            return;
        }
        opened(panel, m, view);
    }

    private Mail.Message chosen() {
        if (open.isEmpty()) return null;
        return source(view).stream().filter(m -> m.id().equals(open)).findFirst().orElse(null);
    }

    /** Text über die rechte Spalte, so viele Zeilen wie er braucht. */
    private void line(SidePanel panel, String words, int color) {
        int lines = Math.max(1, panel.wrap(words, detailWidth).size());
        panel.textAt(() -> words, () -> color, detailAt, detailWidth, lines);
        panel.gap(lines * 10 + GAP);
    }

    private final Map<View, Cached<List<Mail.Message>>> found = new EnumMap<>(View.class);
    private final Cached<List<JsonObject>> matching = new Cached<>();

    private static List<Mail.Message> messages(boolean sent) {
        List<JsonObject> objects = Members.objects().of("inbox");
        return sent ? Mail.sent(objects, InboxFeature.me(), Minecraft.getInstance().getUser().getName())
                : Mail.received(objects, InboxFeature.me());
    }

    private void list(SidePanel panel, boolean sent) {
        rows(panel, sent ? View.SENT : View.INBOX);
        if (!sent) muted(panel);
    }

    /** Alles dieser Ansicht, ungefiltert. */
    private List<Mail.Message> source(View kind) {
        return kind == View.ALL ? all == null ? List.of() : Mail.all(all) : waitingGone(messages(kind == View.SENT));
    }

    /** Was zur Suche passt. Jeder Platz der Liste fragt in jedem Bild: neu gelesen wird nur nach einer Änderung. */
    private List<Mail.Message> found(View kind) {
        return found.computeIfAbsent(kind, k -> new Cached<>()).get(() -> {
            List<Mail.Message> list = source(kind);
            if (search.isBlank()) return list;
            return list.stream().filter(m -> Mail.matches(search, name(m.from()), name(m.to()), m.text())).toList();
        }, Members.objects().revision(), all, all == null ? -1 : all.size(), search, InboxFeature.me(), hiding); // "all" wächst beim Laden
    }

    private static Mail.Message at(List<Mail.Message> list, int index) {
        return index < list.size() ? list.get(index) : null;
    }

    private void searchField(SidePanel panel) {
        searchBox = panel.box(T + "find", search, 64, panel.x(PAD), listWidth, t -> {
            search = t;
            page = 0;
        });
        panel.field(searchBox);
        panel.gap(ROW + GAP);
    }

    /**
     * Feste Plätze statt fester Nachrichten: beim Tippen in der Suche ändert sich die Liste, ohne dass das Fenster neu gebaut
     * wird (das Feld verlöre sonst die Eingabe).
     */
    private void rows(SidePanel panel, View kind) {
        for (Mail.Message m : Mail.all(Members.objects().of("inbox"))) if (!m.from().name().equals("?")) names.put(m.from().id(), m.from().name());
        searchField(panel);
        List<Mail.Message> list = source(kind);
        for (Mail.Message m : list) if (m.from().name().equals("?") || m.to().name().equals("?")) loadPeople();
        page = Math.max(0, Math.min(page, (found(kind).size() - 1) / perPage));
        panel.textAt(() -> found(kind).isEmpty() ? SidePanel.text(T + (search.isBlank() ? "empty" : "nothing")) : "",
                () -> GuiStyle.MUTED, PAD, listWidth, 1);
        List<Mail.Message> shown = found(kind);
        for (int i = 0; i < Math.min(perPage, list.size()); i++) {
            int slot = i;
            Mail.Message first = at(shown, page * perPage + slot);
            panel.row(first == null ? "mail_slot" + slot : "mail_" + first.id(), PAD, listWidth, LINE, (g, left, top, w, hovered) -> {
                Mail.Message m = at(found(kind), page * perPage + slot);
                if (m == null) return;
                boolean unread = kind == View.INBOX && !m.read();
                GuiStyle.inset(g, left, top, w, LINE, hovered, open.equals(m.id()));
                if (unread) g.fill(left + 1, top + 1, left + 3, top + LINE - 1, GuiStyle.ACCENT);
                Mail.Person other = kind == View.SENT ? m.to() : m.from();
                face(g, name(other), left + 6, top + 7, 16);
                String when = when(m.created()) + (kind == View.SENT && m.read() ? " ✓" : "");
                String who = kind == View.ALL ? name(m.from()) + " → " + name(m.to()) : name(other);
                int text = left + 28, room = w - 36 - panel.font().width(when);
                g.text(panel.font(), panel.font().plainSubstrByWidth(who, room), text, top + 5, unread ? GuiStyle.ACCENT : GuiStyle.WHITE);
                g.text(panel.font(), when, left + w - 5 - panel.font().width(when), top + 5, GuiStyle.MUTED);
                g.text(panel.font(), panel.font().plainSubstrByWidth(m.text().replace('\n', ' '), w - 33), text, top + 17,
                        unread ? GuiStyle.WHITE : GuiStyle.MUTED);
            }, at -> {
                Mail.Message m = at(found(kind), page * perPage + slot);
                if (m != null) toggle(panel, m, kind == View.INBOX && !m.read());
            }, null);
            panel.gap(LINE + 2);
        }
        if (list.isEmpty()) panel.gap(10 + GAP);
        if (list.size() > perPage) {
            int half = (listWidth - 4) / 2;
            panel.buttonAt("mail_newer", "less", T + "newer", PAD, half, () -> { page--; panel.rebuild(); }, () -> page > 0, false);
            panel.buttonAt("mail_older", "more", T + "older", PAD + half + 4, half, () -> { page++; panel.rebuild(); },
                    () -> (page + 1) * perPage < found(kind).size(), false);
            panel.gap(ROW + GAP);
        }
    }

    private static void face(GuiGraphicsExtractor g, String name, int x, int y, int size) {
        if (name.equals("?")) return;
        MapBridge.head(g, name, x, y, size);
    }

    private void toggle(SidePanel panel, Mail.Message m, boolean unread) {
        if (view == View.WRITE) {
            view = View.INBOX;
            open = "";
        }
        open = open.equals(m.id()) ? "" : m.id();
        status = null;
        if (unread && !open.isEmpty()) Requests.send(Requests.request("gelesen", "inbox", m.object()), done -> {}, this::failed);
        panel.rebuild();
    }

    private void opened(SidePanel panel, Mail.Message m, View kind) {
        Mail.Person other = kind == View.SENT ? m.to() : m.from();
        panel.row("mail_head", detailAt, detailWidth, 34, (g, left, top, w, hovered) -> {
            face(g, name(other), left, top + 2, 28);
            g.text(panel.font(), panel.font().plainSubstrByWidth(name(other), w - 36), left + 36, top + 6, GuiStyle.WHITE);
            String sub = (kind == View.SENT ? SidePanel.text(T + "to") + " " : "") + (kind == View.ALL ? "→ " + name(m.to()) + " · " : "")
                    + when(m.created());
            g.text(panel.font(), panel.font().plainSubstrByWidth(sub, w - 36), left + 36, top + 19, GuiStyle.MUTED);
            g.fill(left, top + 32, left + w, top + 33, 0xFF404040);
        }, at -> {}, null);
        panel.gap(34 + GAP);
        line(panel, m.text(), GuiStyle.WHITE);
        panel.gap(4);
        int half = Math.min(110, (detailWidth - 4) / 2);
        if (kind == View.ALL) {
            String key = "mail_remove_" + m.id();
            panel.buttonAt(key, "delete", panel.asked(key) ? "milos_map.panel.sure" : T + "remove", detailAt, half * 2 + 4, () -> {
                if (!panel.secondClick(key)) return;
                Requests.send(Requests.request("loeschen", "inbox", m.object()), done -> {
                    if (all != null) all.removeIf(o -> m.id().equals(o.get("id").getAsString()));
                    open = "";
                    panel.rebuild();
                }, this::failed);
            }, null, false);
            panel.team();
            panel.gap(ROW + GAP);
            // Dasselbe je Spieler: nur was von ihm kommt oder an ihn geht (der Server vermerkt auch das).
            onlyButton(panel, "mail_only_from", "sender", m.object(), m.from(), detailAt, half);
            if (!m.to().id().equals(m.from().id())) onlyButton(panel, "mail_only_to", "empfaenger", m.object(), m.to(), detailAt + half + 4, half);
            panel.gap(ROW + GAP);
            return;
        }
        if (kind == View.INBOX) {
            panel.buttonAt("mail_reply", "send", T + "reply", detailAt, half, () -> {
                // Ohne Kennung (Discord-Team) wird der Empfänger aus der Liste gewählt, der Name steht schon im Feld.
                if (m.from().id().isEmpty()) {
                    recipient = null;
                    query = name(m.from());
                } else {
                    JsonObject to = new JsonObject();
                    to.addProperty("uuid", m.from().id());
                    to.addProperty("name", name(m.from()));
                    recipient = to;
                }
                go(panel, View.WRITE);
            }, null, false);
        }
        panel.buttonAt("mail_hide", "delete", T + "hide", kind == View.INBOX ? detailAt + half + 4 : detailAt, half, () -> {
            hideNow(panel);
            hiding = m.object();
            waiting = () -> hideNow(panel);
            open = "";
            panel.rebuild();
        }, null, false);
        panel.gap(ROW + GAP);
        if (kind == View.INBOX && !m.from().id().isEmpty()) {
            panel.buttonAt("mail_mute", "hide", T + "mute", detailAt, half * 2 + 4, () -> mute(panel, m.from().id(), true), null, false);
            panel.gap(ROW + GAP);
        }
    }

    /** Was noch auf „Rückgängig“ wartet, falls die Verbindung vor dem Verlassen der Ansicht geschlossen wird (Spielende). */
    private static Runnable waiting;

    public static void sendHidden() {
        if (waiting != null) waiting.run();
    }

    private void hideNow(SidePanel panel) {
        waiting = null;
        if (hiding == null) return;
        JsonObject gone = hiding;
        hiding = null;
        Requests.send(Requests.request("ausblenden", "inbox", gone), done -> panel.rebuild(), this::failed);
    }

    /** Die Nachrichten dieser Ansicht ohne die, die gerade auf „Rückgängig“ wartet. */
    private List<Mail.Message> waitingGone(List<Mail.Message> list) {
        if (hiding == null) return list;
        String id = hiding.get("id").getAsString();
        return list.stream().filter(m -> !m.id().equals(id)).toList();
    }

    private void muted(SidePanel panel) {
        if (muted == null) {
            loadMuted(panel, null, false);
            return;
        }
        if (muted.isEmpty()) return;
        panel.textAt(() -> SidePanel.text(T + "muted"), () -> GuiStyle.MUTED, PAD, listWidth, 1);
        panel.gap(12);
        for (JsonObject person : muted) {
            String id = person.get("uuid").getAsString(), name = Text.plain(person.get("name").getAsString(), 32);
            panel.row("mail_muted_" + id, PAD, listWidth - 24, ROW,
                    (g, left, top, w, hovered) -> g.text(panel.font(), name, left + 4, top + 6, GuiStyle.WHITE), at -> {}, null);
            panel.icon("mail_unmute_" + id, PAD + listWidth - 20, "clear", T + "unmute", () -> mute(panel, id, false));
            panel.gap(ROW + GAP);
        }
    }

    private void mute(SidePanel panel, String id, boolean on) {
        loadMuted(panel, id, on);
    }

    /** Ohne {@code id} nur die Liste. */
    private void loadMuted(SidePanel panel, String id, boolean on) {
        if (id == null && loadingMuted) return;
        loadingMuted = true;
        JsonObject request = Requests.request("stumm", "inbox");
        if (id != null) {
            JsonObject data = new JsonObject();
            data.addProperty("uuid", id);
            data.addProperty("an", on);
            request.add("daten", data);
        }
        Requests.send(request, answer -> {
            loadingMuted = false;
            List<JsonObject> list = new ArrayList<>();
            if (answer.has("stumm")) for (JsonElement e : answer.getAsJsonArray("stumm")) list.add(e.getAsJsonObject());
            muted = list;
            panel.rebuild();
        }, problem -> {
            loadingMuted = false;
            muted = new ArrayList<>();
            if (id != null) failed(problem);
            panel.rebuild();
        });
    }

    private void write(SidePanel panel) {
        line(panel, SidePanel.text(T + "not_private"), GuiStyle.MUTED);
        if (recipient == null) {
            loadPeople();
            panel.field(panel.box(T + "search", query, 32, panel.x(detailAt), detailWidth, t -> query = t));
            panel.gap(ROW + GAP);
            for (int i = 0; i < PEOPLE; i++) person(panel, i);
            return;
        }
        String name = Text.plain(recipient.get("name").getAsString(), 32);
        panel.row("mail_to", detailAt, detailWidth - 24, ROW, (g, left, top, w, hovered) -> {
            face(g, name, left, top + 2, 16);
            g.text(panel.font(), SidePanel.text(T + "to") + " " + name, left + 22, top + 6, GuiStyle.ACCENT);
        }, at -> {}, null);
        panel.icon("mail_change", detailAt + detailWidth - 20, "clear", T + "change", () -> {
            recipient = null;
            panel.rebuild();
        });
        panel.gap(ROW + GAP);
        panel.field(panel.box(T + "text", draft, Mail.TEXT, panel.x(detailAt), detailWidth, t -> draft = t));
        panel.gap(ROW + GAP);
        panel.textAt(() -> draft.length() + "/" + Mail.TEXT + (Members.helper() ? "" : " · "
                        + Component.translatable(T + "left", Mail.left(Members.objects().of("inbox"), InboxFeature.me(), System.currentTimeMillis())).getString()),
                () -> GuiStyle.MUTED, detailAt, detailWidth, 1);
        panel.gap(10 + GAP);
        panel.buttonAt("mail_send", "send", T + "send", detailAt, Math.min(120, detailWidth), () -> send(panel),
                () -> !sending && !draft.isBlank(), false);
        panel.gap(ROW + GAP);
        // Passt der Text nicht ins Feld, steht er darunter noch einmal ganz.
        panel.textAt(() -> panel.font().width(draft) > detailWidth - 8 ? draft : "", () -> GuiStyle.WHITE, detailAt, detailWidth, 8);
        panel.gap(80);
    }

    private void send(SidePanel panel) {
        JsonObject request = Requests.request("anlegen", "inbox");
        JsonObject data = new JsonObject();
        data.addProperty("empfaenger", recipient.get("uuid").getAsString());
        data.addProperty("text", draft.strip());
        request.add("daten", data);
        sending = true;
        Requests.send(request, done -> {
            sending = false;
            draft = "";
            keep(); // auch wenn das Feld inzwischen zu ist: sonst stünde der gesendete Text beim nächsten Start wieder da
            status = Component.translatable(T + "was_sent").withStyle(ChatFormatting.GREEN);
            panel.rebuild();
        }, problem -> {
            sending = false;
            failed(problem);
            panel.rebuild();
        });
    }

    private String name(Mail.Person person) {
        if (!person.name().equals("?")) return person.name();
        if (person.id().equals(InboxFeature.me())) return Minecraft.getInstance().getUser().getName();
        return names.getOrDefault(person.id(), "?");
    }

    private void loadPeople() {
        if (people != null || loadingPeople) return;
        var asking = ShareClient.people();
        if (asking == null) return;
        loadingPeople = true;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            loadingPeople = false;
            List<JsonObject> list = new ArrayList<>();
            if (answer != null && answer.has("personen")) for (JsonElement e : answer.getAsJsonArray("personen")) list.add(e.getAsJsonObject());
            for (JsonObject p : list) {
                String name = Text.plain(p.get("name").getAsString(), 32);
                if (!name.isBlank()) names.put(Mail.key(p.get("uuid").getAsString()), name);
            }
            list.removeIf(p -> Mail.key(p.get("uuid").getAsString()).equals(InboxFeature.me()) || p.get("name").getAsString().isBlank());
            list.sort(Comparator.comparing((JsonObject p) -> !p.has("online") || !p.get("online").getAsBoolean())
                    .thenComparing(p -> p.get("name").getAsString().toLowerCase(Locale.ROOT)));
            people = list;
        }));
    }

    /** Die passenden Empfänger zum Getippten. */
    private List<JsonObject> matches() {
        if (people == null) return List.of();
        return matching.get(() -> {
            String q = query.strip().toLowerCase(Locale.ROOT);
            return people.stream().filter(p -> p.get("name").getAsString().toLowerCase(Locale.ROOT).contains(q)).toList();
        }, people, query);
    }

    private void person(SidePanel panel, int index) {
        panel.row("mail_person" + index, detailAt, detailWidth, ROW, (g, left, top, w, hovered) -> {
            List<JsonObject> list = matches();
            if (index >= list.size()) return;
            JsonObject person = list.get(index);
            GuiStyle.button(g, left, top, w, ROW, hovered, true);
            boolean online = person.has("online") && person.get("online").getAsBoolean();
            String name = Text.plain(person.get("name").getAsString(), 32);
            face(g, name, left + 4, top + 4, 12);
            if (online) g.fill(left + 13, top + 13, left + 17, top + 17, 0xFF40E060);
            g.text(panel.font(), panel.font().plainSubstrByWidth(name, w - 26), left + 22, top + 6, GuiStyle.WHITE);
        }, at -> {
            List<JsonObject> list = matches();
            if (index >= list.size()) return;
            recipient = list.get(index);
            status = null;
            panel.rebuild();
        }, null);
        panel.gap(ROW + 1);
    }

    private void onlyButton(SidePanel panel, String id, String side, JsonObject object, Mail.Person person, int offset, int w) {
        if (person.id().isEmpty()) return;
        String name = name(person);
        panel.buttonAt(id, "people", Component.translatable(T + "only", name).getString(), offset, w, () -> {
            only = new JsonObject();
            // Die Kennung so, wie der Server sie führt.
            only.addProperty("uuid", object.getAsJsonObject("daten").getAsJsonObject(side).get("id").getAsString());
            only.addProperty("name", name);
            loadAll(panel);
        }, null, false);
    }

    private void moderation(SidePanel panel) {
        int lines = Math.max(1, panel.wrap(SidePanel.text(T + "logged"), listWidth).size());
        panel.textAt(() -> SidePanel.text(T + "logged"), () -> GuiStyle.TEAM, PAD, listWidth, lines);
        panel.gap(lines * 10 + GAP);
        if (only != null) {
            panel.buttonAt("mail_everyone", "clear", Component.translatable(T + "only", only.get("name").getAsString()).getString(), PAD, listWidth, () -> {
                only = null;
                loadAll(panel);
            }, () -> !loading, false);
            panel.team();
            panel.gap(ROW + GAP);
        }
        if (all == null) {
            panel.buttonAt("mail_load", "refresh", T + "load_all", PAD, listWidth, () -> loadAll(panel), () -> !loading, false);
            panel.team();
            panel.gap(ROW + GAP);
            return;
        }
        if (loading) {
            panel.textAt(() -> Component.translatable(T + "loading", all == null ? 0 : all.size()).getString(), () -> GuiStyle.MUTED, PAD, listWidth, 1);
            panel.gap(10 + GAP);
            return;
        }
        rows(panel, View.ALL);
        if (more != null) {
            panel.buttonAt("mail_more", "refresh", T + "load_more", PAD, listWidth, () -> {
                loading = true;
                loadPage(panel, more, 0, run);
                panel.rebuild();
            }, null, false);
            panel.gap(ROW + GAP);
        }
    }

    /** Alle Seiten, eine nach der anderen. */
    private void loadAll(SidePanel panel) {
        forgetAll();
        all = new ArrayList<>();
        loading = true;
        open = "";
        page = 0;
        status = null;
        loadPage(panel, null, 0, run);
        panel.rebuild();
    }

    private void loadPage(SidePanel panel, JsonElement after, int pages, int asked) {
        JsonObject request = Requests.request("lesen", "inbox");
        JsonObject filter = new JsonObject();
        filter.addProperty("moderation", true);
        if (only != null) filter.addProperty("spieler", only.get("uuid").getAsString());
        if (after != null) filter.add("nach", after);
        request.add("filter", filter);
        Requests.send(request, answer -> {
            if (asked != run) return;
            if (answer.has("objekte")) for (JsonElement e : answer.getAsJsonArray("objekte")) all.add(e.getAsJsonObject());
            more = answer.has("weiter") && !answer.get("weiter").isJsonNull() ? answer.get("weiter") : null;
            if (more != null && pages + 1 < PAGES) {
                loadPage(panel, more, pages + 1, asked);
                return;
            }
            loading = false;
            panel.rebuild();
        }, problem -> {
            // Was schon da ist, bleibt; „Mehr laden“ setzt dort fort.
            if (asked != run) return;
            loading = false;
            if (all.isEmpty()) all = null;
            failed(problem);
            panel.rebuild();
        });
    }

    private void failed(Component problem) {
        status = problem.copy().withStyle(ChatFormatting.RED);
    }

    private static String when(long at) {
        var time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault());
        return time.format(DateTimeFormatter.ofPattern(time.toLocalDate().equals(LocalDate.now()) ? "HH:mm" : "dd.MM. HH:mm"));
    }
}
