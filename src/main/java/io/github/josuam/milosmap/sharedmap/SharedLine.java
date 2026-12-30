package io.github.josuam.milosmap.sharedmap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.Messung;
import io.github.josuam.milosmap.core.SharedFormat;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.PillarNet;
import io.github.josuam.milosmap.share.core.NetStats;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;

/**
 * Die offene Leitung zum Kartenserver: was sich ändert, solange die Karte offen ist, samt den Orten der Spieler. Alles auf
 * dem Arbeitsfaden; der {@link Listener} läuft auf den Fäden des HTTP-Clients und reicht nur dorthin weiter.
 */
final class SharedLine {
    private static final long PING_MS = 50_000;
    private static final int MOST_TEXT = 4 << 20;

    private final SharedSession session;
    private WebSocket socket;
    private long connectAt, pingedAt, pause = 2000;
    /** When the line last said anything, set by the listener itself: the worker may be busy building for longer. */
    private volatile long heardAt;
    private boolean connecting;
    /**
     * What the map server holds: the layer everybody sees and, on the members' channel, the one for members only. They are
     * complementary; where they overlap, the public one wins.
     */
    final SharedLayer open = new SharedLayer(), hidden = new SharedLayer();
    /** The members' channel the open line was made for, {@code null}: the public line. */
    private Members.Access member;
    /** Von jedem Faden lesbar. */
    volatile List<SharedMap.Player> players = List.of();
    volatile boolean greeted;

    SharedLine(SharedSession session) {
        this.session = session;
    }

    /** Der Ausweis, mit dem die Leitung aufgebaut wurde; {@code null}: die öffentliche. */
    Members.Access member() {
        return member;
    }

    /** Baut die Leitung auf, wenn keine steht, und wechselt Kanal oder Ausweis. */
    void maintain(long now) throws IOException {
        Members.Access access = Members.access();
        if (access != null && !access.map().equals(session.map.map())) access = null; // another map than the one shared to is shown
        if (socket != null && (access != null) != (member != null)) disconnect();
        else if (socket != null && access != null && !access.token().equals(member.token())) {
            // A fresh key before the old one runs out.
            member = access;
            socket.sendText(signIn(access), true);
        }
        if (socket == null && !connecting && now >= connectAt) connect(access);
    }

    /** Every ping is answered. Silence means the line is dead, even if nobody closed it (change of network, sleep). */
    void heartbeat(long now) {
        // Nur ein unbeantworteter Ping zählt: Nach einer Pause, in der keiner ging, ist Stille kein Zeichen.
        if (socket != null && pingedAt > heardAt && now - pingedAt > 25_000) disconnect();
        if (socket != null && now - pingedAt > PING_MS) {
            pingedAt = now;
            socket.sendText("ping", true);
        }
    }

    /** Beendet die Leitung, falls eine steht. */
    void close() {
        if (socket != null) disconnect();
    }

    /** The first message on the members' channel, also to renew the key. */
    private String signIn(Members.Access access) {
        JsonObject what = new JsonObject();
        what.addProperty("kanalToken", access.token());
        what.addProperty("objektformat", 1);
        what.addProperty("objekte", false); // those arrive on the line that sends
        if (open.greeted || open.number > 0) {
            JsonObject from = new JsonObject();
            from.addProperty("oeffentlich", open.state());
            from.addProperty("geschuetzt", hidden.state());
            what.add("kartenAb", from);
        }
        JsonObject message = new JsonObject();
        message.add("anmelden", what);
        return message.toString();
    }

    private void connect(Members.Access access) throws IOException {
        connectAt = System.currentTimeMillis() + pause;
        pause = Math.min(120_000, pause * 2);
        if (!session.downloads.count()) return;
        String from = open.epoch == 0 && open.number == 0 ? "" : "?ab=" + open.state();
        URI address = URI.create(session.map.socket().toString().replaceAll("/senden$", access == null ? "/zusehen" + from : "/mitglieder"));
        member = access;
        pingedAt = System.currentTimeMillis();
        connecting = true;
        Messung.watching();
        session.downloads.client().newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15)).buildAsync(address, new Listener()).whenComplete((ws, failure) -> SharedMap.submit(() -> {
            connecting = false;
            if (failure != null) { SharedMap.problem = "milos_map.shared.unreachable"; return; }
            if (!session.current()) { ws.abort(); return; }
            socket = ws;
            heardAt = System.currentTimeMillis();
            if (access != null) ws.sendText(signIn(access), true);
            ws.request(1);
        }));
    }

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder text = new StringBuilder();
        private final ByteArrayOutputStream binary = new ByteArrayOutputStream();

        @Override
        public void onOpen(WebSocket ws) {
            // Messages are asked for once the line is taken over (see connect).
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            heardAt = System.currentTimeMillis();
            text.append(data);
            NetStats.down(data.length());
            if (last) {
                String message = text.toString();
                text.setLength(0);
                SharedMap.submit(() -> session.safely(() -> heard(message)));
            }
            more(ws, text.length(), MOST_TEXT);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
            heardAt = System.currentTimeMillis();
            NetStats.down(data.remaining());
            byte[] bytes = new byte[data.remaining()];
            data.get(bytes);
            binary.writeBytes(bytes);
            if (last) {
                byte[] message = binary.toByteArray();
                binary.reset();
                SharedMap.submit(() -> session.safely(() -> changed(message)));
            }
            more(ws, binary.size(), SharedDownloads.MOST_BYTES);
            return null;
        }

        /** A message that grows beyond all bounds ends the line, instead of leaving it open without ever reading on. */
        private void more(WebSocket ws, int held, int most) {
            if (held < most) {
                ws.request(1);
                return;
            }
            ws.abort();
            SharedMap.submit(() -> lost(ws));
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
            SharedMap.submit(() -> lost(ws));
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            SharedMap.submit(() -> lost(ws));
        }
    }

    private void lost(WebSocket ws) {
        if (socket != ws) return;
        socket = null;
        PillarNet.lost();
        gone();
    }

    private void disconnect() {
        socket.abort();
        socket = null;
        gone();
        connectAt = 0;
        pause = 2000;
    }

    /** Ohne Leitung weiß niemand mehr, wo die Spieler sind und was in den Kacheln steckt. */
    private void gone() {
        players = List.of();
        SharedMap.TRACKS.clear();
        greeted = false;
        open.greeted = hidden.greeted = false;
        session.news();
    }

    private void heard(String message) {
        if (!session.current()) return;
        if (message.equals("pong")) return;
        Messung.watched();
        JsonObject m = JsonParser.parseString(message).getAsJsonObject();
        if (m.has("orte")) places(m);
        if (m.has("saeulen")) {
            PillarNet.note(session.store, m.getAsJsonObject("saeulen"), false, false);
            return;
        }
        if (m.has("kartenbestand")) {
            JsonObject layers = m.getAsJsonObject("kartenbestand").getAsJsonObject("schichten");
            open.apply(layers.getAsJsonObject("oeffentlich"));
            if (layers.has("geschuetzt")) hidden.apply(layers.getAsJsonObject("geschuetzt"));
        } else if (m.has("kartenstand")) {
            JsonObject note = m.getAsJsonObject("kartenstand");
            (note.get("schicht").getAsString().equals("geschuetzt") ? hidden : open).apply(note);
        } else if (m.has("e")) {
            open.apply(m);
        } else {
            return;
        }
        greeted = true;
        session.news();
        pause = 2000;
        SharedMap.problem = null;
    }

    /** Wo die Spieler gerade sind. */
    private void places(JsonObject m) {
        List<SharedMap.Player> list = new ArrayList<>();
        JsonArray places = m.getAsJsonArray("orte");
        JsonArray ages = m.has("alter") ? m.getAsJsonArray("alter") : null;
        if (ages != null) SharedMap.exactPlaces = true;
        long now = System.currentTimeMillis();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < places.size(); i++) {
            JsonArray p = places.get(i).getAsJsonArray();
            boolean afk = p.size() >= 5 && p.get(4).getAsBoolean();
            double x = p.get(2).getAsDouble(), z = p.get(3).getAsDouble();
            // Ganze Zahlen sind eine Blockstelle (ältere Fassungen): gezeichnet wird die Blockmitte.
            if (x == Math.floor(x) && z == Math.floor(z)) { x += 0.5; z += 0.5; }
            SharedMap.Player player = new SharedMap.Player(p.get(0).getAsString(), p.get(1).getAsString(), x, z, afk);
            long age = ages != null && i < ages.size() ? Math.max(0, ages.get(i).getAsLong()) : 0;
            SharedMap.TRACKS.heard(player.name(), player.dimension(), x, z, now - age);
            names.add(player.name());
            list.add(player);
        }
        SharedMap.TRACKS.keep(names);
        players = List.copyOf(list);
    }

    /** Eine Änderung an der Karte selbst. */
    private void changed(byte[] message) throws IOException {
        if (!session.current() || message.length < 8 || !session.assets.loaded()) return;
        // Public line: [number, little-endian][part]. Members' channel: [layer][number, little-endian][part].
        SharedLayer into = open;
        int nr, from = 4;
        if (member == null) nr = SharedFormat.number(message, 0);
        else {
            if (message[0] == 2) into = hidden;
            nr = SharedFormat.number(message, 1);
            from = 5;
        }
        SharedFormat.Part part = SharedFormat.part(message, from, message.length - from);
        session.palette.learn(part.named());
        into.parts.put(nr, part);
        into.number = Math.max(into.number, nr);
        session.news();
        session.tiles.apply(part);
    }
}
