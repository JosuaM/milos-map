package io.github.josuam.milosmap.drawing;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.Keep;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Worauf gezeichnet wird: nur bei mir, bei allen oder in einer Gruppe. Gruppen anlegen und Leute ein- und ausladen geht
 * nur mit einem Kartenserver, der sie kennt. Kein eigener Knopf in der Spalte: erreichbar aus den Zeichenwerkzeugen.
 */
public final class BoardPanel extends PanelTab {
    private static final String T = "milosmap_drawing.";

    private String name, invite;
    private int seen;
    private Component status;

    public BoardPanel() {
        super("boards", "milosmap_drawing.boards", "people");
    }

    @Override
    public boolean available() {
        // Gruppen gibt es erst mit dem Kartenserver; ohne ihn bleibt die Leiste, wie sie war.
        return MilosMapClient.store() != null && Members.member();
    }

    private void keep() {
        if (name == null) return;
        Keep.put("board.name", name);
        Keep.put("board.invite", invite);
    }

    @Override
    public void tick(SidePanel panel) {
        keep();
        if (seen != Members.objects().revision()) panel.rebuild();
    }

    @Override
    public void leave(SidePanel panel) {
        keep();
        status = null;
    }

    @Override
    public void build(SidePanel panel) {
        if (name == null) {
            name = Keep.get("board.name");
            invite = Keep.get("board.invite");
        }
        seen = Members.objects().revision();
        String current = DrawingFeature.board();
        choice(panel, "board_local", "lock", SidePanel.text(T + "board.local"), current.equals(DrawingFeature.LOCAL), DrawingFeature.LOCAL, false);
        if (!Members.member()) return;
        choice(panel, "board_all", "people", SidePanel.text(T + "board.all"), current.isEmpty(), "", false);
        if (!Members.has(DrawingFeature.GROUPS)) return;
        String me = DrawingFeature.me();
        for (Boards.Board board : Boards.read(Members.objects().of("board"))) {
            boolean mine = board.mine(me);
            // Das Team kann überall hin, sieht fremde Gruppen aber erst auf Wunsch.
            if (!mine && !(Members.team() && DrawingFeature.allGroups())) continue;
            boolean chosen = current.equals(board.id());
            choice(panel, "board_" + board.id(), mine ? "account" : "admin", board.name(), chosen, board.id(), !mine);
            if (chosen) members(panel, board, me);
        }
        if (Members.team()) {
            panel.toggle("board_every", T + "board.every", DrawingFeature::allGroups, () -> {
                DrawingFeature.allGroups(!DrawingFeature.allGroups());
                panel.rebuild();
            });
            panel.team();
        }
        panel.divider();
        if (status != null) panel.note(status.getString(), 0xFFFF5555);
        panel.textBox(T + "board.name", name, 40, v -> name = v);
        panel.button("board_new", "add", T + "board.new", () -> {
            if (name.isBlank()) {
                failed(panel, Component.translatable(T + "board.noname"));
                return;
            }
            JsonObject request = Requests.request("anlegen", "board");
            JsonObject data = new JsonObject();
            data.addProperty("name", name.strip());
            if (Members.world() != null) data.addProperty("welt", Members.world());
            request.add("daten", data);
            Requests.send(request, answer -> {
                name = "";
                keep();
                status = null;
                if (answer.has("objekt")) DrawingFeature.choose(answer.getAsJsonObject("objekt").get("id").getAsString());
                panel.rebuild();
            }, p -> failed(panel, p));
        });
    }

    /** Die Gruppe wählen; ein zweiter Klick geht zurück zum Zeichnen. */
    private void choice(SidePanel panel, String id, String symbol, String words, boolean chosen, String board, boolean foreign) {
        panel.row(id, PAD, INNER, ROW, (g, left, top, w, hovered) -> {
            GuiStyle.button(g, left, top, w, ROW, hovered || chosen, true);
            panel.label(g, symbol, words, left, top, w, chosen ? GuiStyle.ACCENT : foreign ? GuiStyle.TEAM : GuiStyle.WHITE);
        }, at -> {
            DrawingFeature.choose(board);
            if (chosen || board.isEmpty() || board.equals(DrawingFeature.LOCAL)) {
                panel.close();
                DrawingFeature.reopenTools();
            } else panel.rebuild();
        }, null);
        panel.gap(ROW + GAP);
    }

    private void members(SidePanel panel, Boards.Board board, String me) {
        boolean manage = board.leader().equals(me) || Members.team();
        for (Boards.Person person : board.members()) {
            if (person.id().equals(board.leader())) continue;
            panel.textAt(person::name, () -> GuiStyle.MUTED, PAD + 10, INNER - 36, 1);
            if (manage || person.id().equals(me)) {
                panel.icon("board_out_" + person.name(), PAD + INNER - 20, "clear", T + "board.remove", () -> send(panel, board, "ausladen", person.id()));
                panel.gap(ROW + GAP);
            } else panel.gap(12);
        }
        if (!manage) return;
        panel.textBox(T + "board.invite_name", invite, 16, v -> invite = v);
        panel.button("board_invite", "add", T + "board.invite", () -> invite(panel, board));
        panel.confirmed("board_delete_" + board.id(), "delete", T + "board.delete",
                () -> Requests.send(Requests.request("loeschen", "board", board.object()), answer -> {
                    DrawingFeature.choose(DrawingFeature.LOCAL);
                    panel.rebuild();
                }, p -> failed(panel, p)));
    }

    private void invite(SidePanel panel, Boards.Board board) {
        String wanted = invite.strip();
        var asking = ShareClient.people();
        if (wanted.isEmpty()) return;
        if (asking == null) {
            failed(panel, Component.translatable("milosmap_inbox.error.nicht_verbunden"));
            return;
        }
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            if (answer != null && answer.has("personen")) {
                for (JsonElement e : answer.getAsJsonArray("personen")) {
                    JsonObject person = e.getAsJsonObject();
                    if (!person.get("name").getAsString().equalsIgnoreCase(wanted)) continue;
                    invite = "";
                    keep();
                    send(panel, board, "einladen", person.get("uuid").getAsString());
                    return;
                }
            }
            failed(panel, Component.translatable(T + "board.unknown", wanted));
        }));
    }

    private void send(SidePanel panel, Boards.Board board, String action, String uuid) {
        JsonObject request = Requests.request(action, "board", board.object());
        JsonObject data = new JsonObject();
        data.addProperty("uuid", uuid);
        request.add("daten", data);
        Requests.send(request, answer -> {
            status = null;
            panel.rebuild();
        }, p -> failed(panel, p));
    }

    private void failed(SidePanel panel, Component problem) {
        status = problem;
        panel.rebuild();
    }
}
