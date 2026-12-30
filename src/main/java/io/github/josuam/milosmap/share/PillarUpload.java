package io.github.josuam.milosmap.share;

import static io.github.josuam.milosmap.share.PillarWatcher.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PillarStore;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.client.Minecraft;

/** Schickt die aufgezeichneten Chunks ({@link PillarWatcher}) dem Kartenserver, mit dem Rückstand der Ablage. */
final class PillarUpload {
    private record Place(String dim, int cx, int cz) {}
    private record Said(Place place, boolean inside, byte[] packed) {}

    private static final class Message {
        final PillarStore pillars;
        final List<Said> said;
        private boolean lost;

        Message(PillarStore pillars, List<Said> said) {
            this.pillars = pillars;
            this.said = said;
        }

        /** Auf dem Arbeitsfaden, vielleicht erst nach {@link #lose}: Dann gilt sie nicht mehr als angekommen. */
        synchronized void arrived() {
            if (!lost) for (Said s : said) pillars.arrived(s.place.dim, s.place.cx, s.place.cz, s.inside, s.packed);
        }

        synchronized void lose() {
            lost = true;
            for (Said s : said) pillars.lost(s.place.dim, s.place.cx, s.place.cz, s.inside);
        }
    }

    private PillarUpload() {}

    private static final LinkedHashSet<Place> waiting = new LinkedHashSet<>();
    /** Die letzten Nachrichten: Reißt die Leitung ab, weiß niemand, ob sie noch ankamen. */
    private static final ArrayDeque<Message> lastSaid = new ArrayDeque<>();
    private static final int MOST_CHUNKS = 48, MOST_TEXT = 56_000, MOST_PACKED = 24 * 1024;
    private static final long SEND_MS = 6000;
    private static int connection;
    private static long shareAt;
    /** Wird der Rückstand durchgesehen ({@link PillarStore.Backlog}): was auf diesem Rechner liegt und noch nie beim Kartenserver ankam. */
    private static PillarStore.Backlog backlog;
    private static volatile boolean searching;

    /** Ob Räume und Höhlen hinausgehen: du willst es, der Kartenserver nimmt sie, und der Minecraft-Server verbietet die Höhlenansicht nicht. */
    private static boolean sendsInside() { return ShareConfig.caves && CaveWatcher.available(); }

    /** Nichts Neues wartet: die nächsten Gegenden der Ablage ansehen. Was du gerade siehst, geht so immer vor. */
    private static void searchBacklog(Worlds.World scope, boolean caves) {
        PillarStore pillars = store.pillars;
        if (backlog == null || !backlog.of(pillars, MapStore.sharedTag, caves)) backlog = pillars.backlog(caves);
        if (searching || backlog.done() || worker == null) return;
        PillarStore.Backlog from = backlog;
        searching = true;
        worker.execute(() -> {
            try {
                from.next((dim, cx, cz) -> {
                    if (scope.touchesChunk(dim, cx, cz)) synchronized (waiting) { waiting.add(new Place(dim, cx, cz)); }
                });
            } catch (RuntimeException e) {
                MilosMapClient.LOG.warn("Could not look through the recorded blocks", e);
            } finally {
                searching = false;
            }
        });
    }

    /** Die letzten Nachrichten gelten wieder als nicht gesendet, jede bei der Karte, zu der sie gehört. */
    private static void unsure() {
        for (Message m : lastSaid) {
            m.lose();
            synchronized (waiting) { for (Said s : m.said) waiting.add(s.place); }
        }
        lastSaid.clear();
    }

    /**
     * Der Kartenserver hat Säulen fallen lassen: Was zuletzt hinausging, gilt wieder als nicht gesendet, und so lange geht
     * nichts hinaus. Spielthread.
     */
    static void later(int seconds) {
        unsure();
        shareAt = System.currentTimeMillis() + Math.clamp(seconds, 1, 6 * 3600) * 1000L;
    }

    /** Doch nicht gesendet. In einer anderen Welt gelten die Orte nicht mehr; dort sind sie weiter als ungesendet vermerkt. */
    private static void again(PillarStore pillars, List<Place> places) {
        if (store == null || store.pillars != pillars) return;
        synchronized (waiting) { waiting.addAll(places); }
    }

    /** Ab und zu eine Nachricht mit neuen Chunks. {@code scope}: was der Kartenserver nimmt, ohne die Sperrzonen. Spielthread. */
    static void share(Sender sender, Worlds.World scope) {
        long now = System.currentTimeMillis();
        int open = sender.pillars();
        if (open == 0 || store == null) return;
        // Eine neue Verbindung (andere Karte, anderer Server) erbt keine Pause der alten: ihr Server sagt es selbst, wenn sie gilt.
        if (open != connection) {
            connection = open;
            shareAt = 0;
            unsure();
        }
        if (now < shareAt) return;
        shareAt = now + SEND_MS;
        boolean caves = sendsInside();
        List<Place> places = new ArrayList<>();
        synchronized (waiting) {
            String dim = null;
            for (Iterator<Place> it = waiting.iterator(); it.hasNext() && places.size() < MOST_CHUNKS;) {
                Place p = it.next();
                if (dim != null && !p.dim.equals(dim)) continue;
                it.remove();
                if (!scope.touchesChunk(p.dim, p.cx, p.cz)) continue;
                dim = p.dim;
                places.add(p);
            }
        }
        if (places.isEmpty()) {
            searchBacklog(scope, caves);
            return;
        }
        PillarStore pillars = store.pillars;
        String dim = places.get(0).dim;
        Runnable pack = () -> {
            JsonArray chunks = new JsonArray();
            List<Said> said = new ArrayList<>();
            List<Place> later = new ArrayList<>();
            int size = 0;
            Place ask = null;
            for (Place p : places) {
                if (caves && !pillars.settled(p.dim, p.cx, p.cz)) {
                    if (ask == null) ask = p;
                    later.add(p);
                    continue;
                }
                byte[] out = unsent(pillars, p, false), in = caves ? unsent(pillars, p, true) : null;
                String outside = text(out), inside = text(in);
                if (outside.isEmpty() && inside.isEmpty()) continue;
                if (size > 0 && size + outside.length() + inside.length() > MOST_TEXT) {
                    later.add(p); // mit der nächsten Nachricht
                    continue;
                }
                if (!outside.isEmpty() && outside.length() + inside.length() > MOST_TEXT) { // zu groß für eine Nachricht: innen kommt mit der nächsten
                    later.add(p);
                    inside = "";
                }
                size += outside.length() + inside.length() + 24;
                JsonArray entry = new JsonArray();
                entry.add(p.cx);
                entry.add(p.cz);
                entry.add(outside);
                entry.add(inside);
                chunks.add(entry);
                if (!outside.isEmpty()) said.add(new Said(p, false, out));
                if (!inside.isEmpty()) said.add(new Said(p, true, in));
            }
            if (ask != null) {
                Place first = ask;
                Minecraft.getInstance().execute(() -> { if (store != null && store.pillars == pillars) PillarNet.ask(store, first.dim, first.cx >> 3, first.cz >> 3); });
            }
            if (chunks.isEmpty()) {
                Minecraft.getInstance().execute(() -> again(pillars, later));
                return;
            }
            JsonObject body = new JsonObject(), message = new JsonObject();
            body.addProperty("d", dim);
            body.add("c", chunks);
            body.addProperty("antwort", true); // lässt der Kartenserver etwas fallen, sagt er es
            message.add("saeulen", body);
            String text = message.toString();
            Minecraft.getInstance().execute(() -> {
                // Hat der Minecraft-Server die Höhlenansicht inzwischen verboten, geht auch das schon Gepackte nicht mehr hinaus.
                if (sender.pillars() != open || store == null || store.pillars != pillars || caves && !sendsInside()) {
                    again(pillars, places);
                    return;
                }
                again(pillars, later);
                sender.sayPillars(text);
                // Nicht auf dem Spielthread: Die Ablage schreibt vielleicht gerade auf eine langsame Platte.
                Message sent = new Message(pillars, said);
                worker.execute(sent::arrived);
                lastSaid.add(sent);
                if (lastSaid.size() > 4) lastSaid.removeFirst();
            });
        };
        if (worker != null) worker.execute(pack);
        else synchronized (waiting) { waiting.addAll(places); }
    }

    private static byte[] unsent(PillarStore pillars, Place p, boolean inside) {
        byte[] packed = pillars.unsent(p.dim, p.cx, p.cz, inside);
        return packed == null || packed.length > MOST_PACKED ? null : packed;
    }

    private static String text(byte[] packed) { return packed == null ? "" : Base64.getEncoder().encodeToString(packed); }

    /** Ein Chunk, der neu in der Ablage liegt. Vom Arbeitsfaden. */
    static void queue(String dim, int cx, int cz) {
        synchronized (waiting) {
            if (waiting.size() < 20_000) waiting.add(new Place(dim, cx, cz));
        }
    }

    /** Die Welt ist zu: was hinausging, gilt als unsicher, was wartet, fällt weg. Spielthread. */
    static void forget() {
        unsure();
        synchronized (waiting) { waiting.clear(); }
    }

    /** Den Rückstand von vorn durchsehen. Spielthread. */
    static void lookThroughAgain() {
        backlog = null;
    }
}
