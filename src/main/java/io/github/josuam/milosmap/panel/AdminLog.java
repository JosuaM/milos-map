package io.github.josuam.milosmap.panel;

import static io.github.josuam.milosmap.panel.AdminPanel.list;
import static io.github.josuam.milosmap.panel.AdminPanel.object;
import static io.github.josuam.milosmap.panel.AdminPanel.text;
import static io.github.josuam.milosmap.panel.AdminPanel.T;
import static io.github.josuam.milosmap.panel.AdminPanel.WHITE;
import static io.github.josuam.milosmap.panel.AdminPanel.MOST;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Manage;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/** Die Seite „Protokoll“ der Verwaltung (nur Besitzer und Admins). */
final class AdminLog {
    private final AdminPanel tab;
    private List<JsonObject> log;
    private boolean loadingLog;
    private String logKind = "audit";

    AdminLog(AdminPanel tab) {
        this.tab = tab;
    }

    /** Beim Verlassen der Seite: beim nächsten Ansehen neu holen. */
    void forget() {
        log = null;
    }

    void build() {
        tab.panel.choice("admin_log_audit", T + "log.audit", logKind.equals("audit"), () -> chooseLog("audit"), false);
        tab.panel.choice("admin_log_views", T + "log.views", logKind.equals("einsichten"), () -> chooseLog("einsichten"), true);
        tab.panel.gap(ROW + GAP);
        if (log == null) {
            // Ohne Verbindung oder Recht kommt nie eine Antwort: das sagen statt ewig „lädt“.
            tab.panel.note(SidePanel.text(loadLog() ? T + "loading" : "milos_map.share.team.no_right"));
            return;
        }
        for (int i = 0; i < Math.min(MOST, log.size()); i++) {
            JsonObject e = log.get(i);
            String when = e.has("zeit") ? MilosMapClient.clock(e.get("zeit").getAsLong() / 1000) : "";
            if (logKind.equals("audit")) {
                JsonObject who = object(e, "akteur"), target = object(e, "ziel");
                String done = text(e, "was"), key = T + "log." + done;
                String words = SidePanel.text(key);
                tab.panel.note(when + "  " + (who == null ? "Server" : text(who, "name")) + ": " + (words.equals(key) ? done : words)
                        + (target == null ? "" : " " + nameOf(text(target, "uuid"))), WHITE);
            } else {
                JsonObject who = object(e, "wer");
                List<String> whose = new ArrayList<>();
                if (e.has("wessen") && e.get("wessen").isJsonArray()) for (JsonObject p : list(e, "wessen")) whose.add(text(p, "name"));
                tab.panel.note(when + "  " + SidePanel.text(T + (text(e, "art").equals("postfach") ? "log.mail" : "log.trail"),
                        who == null ? "?" : text(who, "name"), whose.isEmpty() ? SidePanel.text(T + "log.everyone") : String.join(", ", whose)), WHITE);
            }
        }
        if (log.isEmpty()) tab.panel.note(SidePanel.text(T + "nothing"));
    }

    private void chooseLog(String which) {
        logKind = which;
        log = null;
        tab.panel.rebuild();
    }

    private String nameOf(String id) {
        if (id.isEmpty()) return "";
        for (String field : new String[] {"mitglieder", "spieler", "team", "helfer"}) {
            for (JsonObject p : list(tab.stand, field)) if (text(p, "uuid").equals(id)) return text(p, "name");
        }
        return id;
    }

    /** {@code false}: Es lässt sich gerade nicht fragen. */
    private boolean loadLog() {
        if (loadingLog) return true;
        String asked = logKind;
        var asking = Manage.ask(Manage.cmd(asked));
        if (asking == null) return false;
        loadingLog = true;
        asking.whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
            loadingLog = false;
            if (asked.equals(logKind)) log = list(answer, asked);
            tab.refresh();
        }));
        return true;
    }
}
