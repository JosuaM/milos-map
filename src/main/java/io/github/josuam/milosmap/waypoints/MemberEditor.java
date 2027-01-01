package io.github.josuam.milosmap.waypoints;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.people.People;
import io.github.josuam.milosmap.people.Person;
import io.github.josuam.milosmap.share.Members;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Mitglieder im Seitenfeld, für Wegpunkte und Gebiete: je eine Zeile mit Kopf, Name und Kreuz, darunter ein Feld mit den
 * Treffern zum Getippten. Die Treffer werden je Bild gefragt, so behält das Feld beim Tippen den Fokus.
 */
public final class MemberEditor {
    private static final int FOUND = 3, LINE = 15;
    private String query = "";

    public void clear() {
        query = "";
    }

    public void build(SidePanel panel, String id, List<MemberList.Member> members, Consumer<List<MemberList.Member>> change) {
        boolean roles = Members.has("spielerrollen") || !Members.member();
        panel.heading("milosmap_areas.members");
        for (int i = 0; i < members.size(); i++) {
            int at = i;
            MemberList.Member member = members.get(i);
            panel.row(id + "_member" + i, PAD, INNER - (roles ? 48 : 23), ROW,
                    (g, x, y, w, hovered) -> People.draw(g, panel.font(), new Person(member.id(), member.name()), x + 2, y + 4), null, null);
            if (roles) {
                panel.icon(id + "_role" + i, PAD + INNER - 43, member.owner() ? "admin" : "account",
                        member.owner() ? "milosmap_areas.owner_role" : "milosmap_areas.member_role", () -> {
                    List<MemberList.Member> next = new ArrayList<>(members);
                    next.set(at, new MemberList.Member(member.id(), member.name(), !member.owner()));
                    change.accept(next);
                    panel.rebuild();
                });
            }
            panel.icon(id + "_remove" + i, PAD + INNER - 20, "clear", "milosmap_areas.member_remove", () -> {
                List<MemberList.Member> less = new ArrayList<>(members);
                less.remove(at);
                change.accept(less);
                panel.rebuild();
            });
            panel.gap(ROW);
        }
        if (members.size() >= MemberList.MOST) return;
        panel.textBox("milosmap_areas.member_add", query, 36, value -> query = value);
        for (int i = 0; i < FOUND; i++) {
            int slot = i;
            panel.row(id + "_found" + i, PAD, INNER, LINE, (g, x, y, w, hovered) -> {
                Person person = found(members, slot);
                if (person == null) return;
                g.fill(x, y, x + w, y + LINE - 1, hovered ? 0x60FFFFFF : 0x30FFFFFF);
                People.draw(g, panel.font(), person, x + 3, y + 1);
            }, at -> {
                Person person = found(members, slot);
                if (person == null) return;
                query = "";
                change.accept(MemberList.add(members, new MemberList.Member(MemberList.id(person.uuid()), person.name())));
                panel.rebuild();
            }, null);
            panel.gap(LINE);
        }
        panel.gap(GAP);
    }

    /** Der {@code slot}-te Treffer, der noch nicht dabei ist. */
    private Person found(List<MemberList.Member> members, int slot) {
        if (query.isBlank()) return null;
        int skip = slot;
        for (Person person : People.suggest(query.strip())) {
            if (members.stream().anyMatch(m -> m.name().equalsIgnoreCase(person.name()))) continue;
            if (skip-- == 0) return person;
        }
        return null;
    }

    /** So geht die Liste eines Wegpunkts an den Kartenserver: Ohne {@code gebietssets} nimmt er nur Text mit Kommas. */
    static JsonElement wire(List<MemberList.Member> members) {
        if (Members.has("gebietssets")) return MemberList.json(resolved(members), true);
        return new JsonPrimitive(members.stream().map(MemberList.Member::name).collect(Collectors.joining(", ")));
    }

    /** Ältere Einträge haben nur den Namen: Wo die Suche genau ihn kennt, bekommt er seine UUID. */
    public static List<MemberList.Member> resolved(List<MemberList.Member> members) {
        List<MemberList.Member> out = new ArrayList<>();
        for (MemberList.Member member : members) {
            String id = member.id();
            if (id.isEmpty()) {
                for (Person person : People.suggest(member.name())) {
                    if (person.name().equalsIgnoreCase(member.name())) id = MemberList.id(person.uuid());
                }
            }
            out.add(new MemberList.Member(id, member.name(), member.owner()));
        }
        return out;
    }
}
