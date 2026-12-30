package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.Messung;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.inbox.InboxPanel;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.share.core.Line;
import io.github.josuam.milosmap.share.core.Outbox;
import io.github.josuam.milosmap.share.core.Release;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Worlds;
import io.github.josuam.milosmap.update.Updater;
import com.google.gson.JsonObject;
import java.util.Objects;
import net.minecraft.client.Minecraft;

/**
 * Die laufende Verbindung zum Kartenserver: aufbauen, beenden, was er zurückmeldet, und was noch zu senden ist. Verändert
 * nur auf dem Spielfaden; die Netzfäden lesen {@link #sender}, um zu wissen, ob sie noch zählen.
 */
final class ShareConnection {
    /**
     * How fast the surroundings catch up with the map, per {@link ShareConfig#tempo}: columns of the background lane per
     * second, the least time between two parts that carry them, the tokens that must be free for such a part, and the
     * milliseconds per token.
     */
    static final int[][] TEMPO = {
            {Outbox.BACKGROUND_PER_SECOND, 1500, 4, 1100},
            {3000, 600, 3, 500},
            {8000, 250, 2, 220},
    };
    private static final long KEEP_EVERY_MS = 120_000;
    /** How long the sender gets to hand back the part that was on its way. */
    private static final long CLOSE_WAIT_MS = 1000;

    private static final Outbox outbox = new Outbox();
    /** Changed on the game thread only; the connection thread reads it to tell whether it still counts. */
    private static volatile Sender sender;
    private static Sender.State state;
    private static int sentColumns;
    private static long lastMillis = -1;
    /** The world of the map the connection sends from, {@code null} while there is no connection. */
    private static Worlds.World sharing;
    /** The map {@link #sharing} belongs to. */
    private static String sharingMap = "";
    private static String sharingWorld;
    /** The map server refused this address and world although its list allowed them: wait for a new list. */
    private static boolean refusedHere;
    private static long keepAt;

    private ShareConnection() {}

    static Outbox outbox() {
        return outbox;
    }

    static Sender sender() {
        return sender;
    }

    /** What the sender last reported, {@code null} while there is none. */
    static Sender.State state() {
        return state;
    }

    static int sentColumns() {
        return sentColumns;
    }

    static long lastMillis() {
        return lastMillis;
    }

    static Worlds.World sharing() {
        return sharing;
    }

    static String sharingMap() {
        return sharingMap;
    }

    static String sharingWorld() {
        return sharingWorld;
    }

    static boolean refusedHere() {
        return refusedHere;
    }

    /** A new world or a new list of the map server: a refusal from before no longer counts. */
    static void allowAgain() {
        refusedHere = false;
    }

    /** Whether the connection sends from somewhere else than the world and map you are in now. */
    static boolean elsewhere(Worlds.World here, String map) {
        return !here.equals(sharing) || !map.equals(sharingMap) || !Objects.equals(Whereabouts.world(), sharingWorld);
    }

    static void start(Line line, String address, Worlds.World here, String map) {
        state = null;
        sentColumns = 0;
        lastMillis = -1;
        outbox.clear();
        sharing = here;
        sharingMap = map;
        sharingWorld = Whereabouts.world();
        KeptWaiting.restore(outbox, map, here);
        keepAt = System.currentTimeMillis() + KEEP_EVERY_MS;
        Sender[] self = new Sender[1];
        self[0] = new Sender(line, address, sharingWorld, Whereabouts.serverIp(), outbox, PlayerIdentity::now, new Sender.Listener() {
            @Override
            public void state(Sender.State now, String detail) {
                Minecraft.getInstance().execute(() -> { if (sender == self[0]) changed(now, detail); });
            }

            @Override
            public void sent(int columns, long millis) {
                MilosMapClient.LOG.debug("Sent {} changed column(s), {} ms after the change", columns, millis);
                Minecraft.getInstance().execute(() -> {
                    if (sender != self[0]) return;
                    Messung.sync(columns, millis);
                    if (millis >= 0) {
                        lastMillis = millis;
                    }
                    sentColumns += columns;
                });
            }

            @Override
            public void release(Release newest) {
                Minecraft.getInstance().execute(() -> { if (sender == self[0]) VersionNotice.announced(newest); });
            }

            @Override
            public void welcome(Sender.Welcome more) {
                if (sender == self[0]) Members.welcomed(more);
            }

            @Override
            public void object(JsonObject event) {
                if (sender == self[0]) Members.event(event);
            }

            @Override
            public void sync(JsonObject answer) {
                Minecraft.getInstance().execute(() -> { if (sender == self[0]) MapSync.answer(answer); });
            }

            @Override
            public void rights(String right) {
                Minecraft.getInstance().execute(() -> { if (sender == self[0]) ShareRights.confirmed(line, right); });
            }

            @Override
            public void pillarsLater(int seconds) {
                Minecraft.getInstance().execute(() -> { if (sender == self[0]) PillarWatcher.later(seconds); });
            }
        });
        self[0].positions(ShareConfig.position);
        sender = self[0];
        ChangeWatcher.watch(outbox, here);
        tempo();
        Messung.connecting();
        sender.start();
    }

    /**
     * Ends the connection. What was waiting is put aside first, with what was only just noticed and the part that was on its
     * way. The next tick starts again if this world belongs on the map.
     */
    static void stop() {
        if (sender != null) {
            ChangeWatcher.flush();
            Features.each(Feature::stopping);
            InboxPanel.sendHidden();
            Members.stopping(sender);
            sender.close(CLOSE_WAIT_MS);
            keep(false);
        }
        sender = null;
        sharing = null;
        sharingMap = "";
        sharingWorld = null;
        state = null;
        ChangeWatcher.watch(null, null);
        MapSync.reset();
        outbox.clear();
        Members.forget();
    }

    private static void keep(boolean later) {
        KeptWaiting.keep(later, outbox, sharingMap, sharing);
    }

    /** Every tick while sharing: what waits is put aside now and then, in the background. */
    static void keepNowAndThen() {
        if (System.currentTimeMillis() >= keepAt) {
            keepAt = System.currentTimeMillis() + KEEP_EVERY_MS;
            keep(true);
        }
    }

    /** The chosen tempo of the surroundings, on the outbox and on the running sender. */
    static void tempo() {
        int[] t = TEMPO[Math.max(0, Math.min(TEMPO.length - 1, ShareConfig.tempo))];
        outbox.backgroundPerSecond(t[0]);
        if (sender != null) sender.backgroundPace(t[1], t[2], t[3]);
    }

    private static void changed(Sender.State now, String detail) {
        state = now;
        Diagnostics.note(now.name());
        MilosMapClient.LOG.info("Map sharing: {} ({})", now, detail);
        switch (now) {
            case CONNECTED -> {
                Messung.connected();
                Updater.connected();
            }
            case CONNECTING, UNREACHABLE, MAP_FULL, REFUSED_DATA, NO_CERTIFICATE, CERTIFICATE_EXPIRED, TOO_MANY -> {}
            case AREAS_CHANGED -> {
                stop();
                MapDirectory.askSoon();
            }
            case WRONG_WORLD -> {
                stop();
                refusedHere = true;
                MapDirectory.askSoon();
            }
            default -> {
                // Trying again would not help: nothing more is collected until the player connects again. What already waits
                // stays and is put aside, for a newer mod or another line.
                ChangeWatcher.watch(null, null);
            }
        }
    }
}
