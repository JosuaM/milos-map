package io.github.josuam.milosmap.test;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.Messung;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Sender;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * {@code -Pe2e -Pweb -PmapShareLine=<Datei>} (daneben {@code <Datei>.owner}): wie lange es vom gesetzten Block bis zur Webseite dauert.
 * Hört wie die Webseite auf {@code /zusehen} mit und stoppt die Zeit bis zum ersten neuen Teil. Gegen einen Kartenserver auf diesem
 * Rechner, also ohne den Weg durchs Internet und ohne das Zeichnen im Browser. Ergebnis in {@code build/messen/web.json}.
 */
final class WebZeitScene {
    private static final int X = 8512, Z = -18240, RUNDEN = 10;

    private WebZeitScene() {}

    static void run(ClientGameTestContext ctx, Path lineFile) {
        String line, owner;
        try {
            line = Files.readString(lineFile).trim();
            owner = Files.readString(lineFile.resolveSibling(lineFile.getFileName() + ".owner")).trim();
        } catch (IOException e) {
            throw new AssertionError("Cannot read the line file");
        }
        URI map = URI.create(line.substring(0, line.indexOf('#')).replaceAll("/$", ""));
        ShareClient.keeping(false);
        Zuhoerer zuhoerer = new Zuhoerer();
        try (TestSingleplayerContext world = ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> s.setSeed("20261227")).create();
                HttpClient http = HttpClient.newHttpClient()) {
            var server = world.getServer();
            server.runCommand("gamemode spectator @a");
            server.runCommand("tp @a " + X + " 150 " + Z + " -90 60");
            ctx.waitTicks(200);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.save();
            });
            ctx.runOnClient(mc -> ShareClient.share(true, line));
            ctx.waitFor(mc -> ShareClient.state() == Sender.State.CONNECTED && Members.role() != null, 1200);
            String me = ctx.computeOnClient(mc -> mc.getUser().getProfileId().toString().replace("-", ""));
            CaveScene.manage(map, owner, "{\"was\":\"besitzer\",\"uuid\":\"" + me + "\"}");
            ctx.runOnClient(mc -> ShareClient.stop());
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> ShareClient.share(true, line));
            ctx.waitFor(mc -> ShareClient.state() == Sender.State.CONNECTED, 1200);
            WebSocket socket = http.newWebSocketBuilder()
                    .buildAsync(URI.create(map.toString().replaceFirst("^http", "ws") + "/zusehen"), zuhoerer).join();
            ruhe(ctx, zuhoerer, 15);

            List<Long> zeiten = new ArrayList<>();
            for (int runde = 0; runde < RUNDEN; runde++) {
                zuhoerer.teile.clear();
                long start = System.nanoTime();
                server.runCommand("setblock " + (X + runde * 3) + " 130 " + Z + " minecraft:" + (runde % 2 == 0 ? "gold_block" : "diamond_block"));
                for (int tick = 0; zuhoerer.teile.isEmpty() && tick < 600; tick++) ctx.waitTick();
                Long da = zuhoerer.teile.peek();
                if (da == null) throw new AssertionError("Nothing arrived within 30 s, round " + runde);
                zeiten.add((da - start) / 1_000_000);
                System.out.println("[Web] Runde " + runde + ": " + zeiten.getLast() + " ms");
                ruhe(ctx, zuhoerer, 6);
            }
            socket.abort();
            Collections.sort(zeiten);
            JsonObject out = new JsonObject();
            out.addProperty("runden", RUNDEN);
            out.addProperty("web_min_ms", zeiten.getFirst());
            out.addProperty("web_mitte_ms", zeiten.get(zeiten.size() / 2));
            out.addProperty("web_max_ms", zeiten.getLast());
            var bericht = ctx.computeOnClient(mc -> Messung.bericht());
            out.add("senden_antwort_mittel_ms", bericht.get("sync_antwort_avg_ms"));
            write(out);
            System.out.println("[Web] " + out);
        } finally {
            ShareConfig.line = "";
            ShareConfig.enabled = false;
            ShareConfig.save();
        }
    }

    /** Wartet, bis {@code sekunden} lang nichts Neues mehr kam. */
    private static void ruhe(ClientGameTestContext ctx, Zuhoerer zuhoerer, int sekunden) {
        long seit = System.nanoTime(), ende = seit + 120_000_000_000L;
        int zuletzt = zuhoerer.teile.size();
        while (System.nanoTime() - seit < sekunden * 1_000_000_000L && System.nanoTime() < ende) {
            ctx.waitTick();
            if (zuhoerer.teile.size() != zuletzt) {
                zuletzt = zuhoerer.teile.size();
                seit = System.nanoTime();
            }
        }
    }

    private static void write(JsonObject out) {
        Path file = Path.of(System.getProperty("milosmap.webErgebnis"));
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(out), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Merkt sich, wann nach dem Bestand („stand“) neue Teile ankommen; Standorte und Listen sind Text und zählen nicht. */
    private static final class Zuhoerer implements WebSocket.Listener {
        final ConcurrentLinkedQueue<Long> teile = new ConcurrentLinkedQueue<>();
        private final StringBuilder text = new StringBuilder();
        private volatile boolean live;

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                if (text.indexOf("\"stand\"") >= 0) live = true;
                text.setLength(0);
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer data, boolean last) {
            if (last && live) teile.add(System.nanoTime());
            socket.request(1);
            return null;
        }
    }
}
