package io.github.josuam.milosmap.update;

import io.github.josuam.milosmap.Hud;
import io.github.josuam.milosmap.share.core.Edition;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.share.core.Release;
import io.github.josuam.milosmap.share.core.Web;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

/**
 * Neue Fassungen der Mod. Beim Betreten einer Welt und nach dem Verbinden (höchstens alle zehn Minuten) wird im eigenen öffentlichen Mod-Verzeichnis nachgesehen (nirgends sonst, auch
 * nicht bei einer Adresse, die ein Kartenserver nennt). Heruntergeladen wird nur auf Klick, ersetzt wird nach dem Beenden.
 */
public final class Updater {
    private static final String BASE = "https://raw.githubusercontent.com/JosuaM/milos-map/main/download/";
    private static final String PAGE = "https://cc-insel.de/mod/";
    static final String TEMP = ".milosmap-update.tmp";

    private record Offer(String version, String minecraft, String sha256) {
        String file() {
            return "milos-map-" + version + "-mc" + minecraft + ".jar";
        }
    }

    private static volatile Offer offer;
    private static boolean looked;
    private static long askedAt;
    private static volatile boolean known;
    private static final long AGAIN_MS = 600_000, PLAYING_MS = 1_800_000;
    private static volatile boolean busy, done;

    /** {@code /map auto-update}: neue Versionen beim Start selbst holen. Ausgeschaltet, solange man es nicht will. */
    public static boolean available() { return Installer.AVAILABLE; }

    public static boolean auto() { return Installer.AVAILABLE && "on".equals(Settings.option("update.auto", "off")); }

    public static void auto(boolean on) { auto(on, true); }

    public static void auto(boolean on, boolean announce) {
        Settings.setOption("update.auto", on ? "on" : "off");
        if (announce) Hud.notice(Component.translatable(on ? "milos_map.update.auto_on" : "milos_map.update.auto_off"));
        if (on && offer != null && !done) install();
    }

    /** Beim Start von Minecraft: nur mit eingeschaltetem Auto-Update wird schon jetzt nachgesehen. */
    public static synchronized void started() {
        if (auto()) joined();
    }

    private static boolean told;

    private Updater() {}

    /** Beim Betreten einer Welt: beim ersten Mal nachsehen, sonst an eine offene Meldung erinnern. */
    public static synchronized void joined() {
        Path jar = jar();
        if (looked) {
            // Beim Start gab es noch keinen Chat: Was dort passiert ist, steht jetzt da.
            if (auto() && offer != null && !told && Minecraft.getInstance().player != null) {
                told = true;
                if (!done && !busy) say(Component.translatable("milos_map.update.failed"));
                else Hud.notice(Component.translatable(done ? "milos_map.update.ready" : "milos_map.update.loading"));
            }
            return;
        }
        if (!Settings.enabled || jar == null || Boolean.getBoolean("milosmap.test")) return;
        looked = true;
        try {
            // Reste eines abgebrochenen Austauschs.
            Files.deleteIfExists(jar.resolveSibling(TEMP));
            Files.deleteIfExists(jar.resolveSibling(jar.getFileName() + ".old"));
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not clean up after an update: {}", e.toString());
        }
        check();
    }

    /** Nach dem Verbinden: noch einmal nachsehen, falls das letzte Mal länger her ist. */
    public static synchronized void connected() {
        if (offer != null || !Settings.enabled || jar() == null || Boolean.getBoolean("milosmap.test")
                || System.currentTimeMillis() - askedAt < AGAIN_MS) return;
        check();
    }

    /** Jeden Takt: Auch während des Spielens ab und zu nachsehen, die Meldung kommt nur einmal (danach steht sie im Menü). */
    public static void tick() {
        if (System.currentTimeMillis() - askedAt < PLAYING_MS || !looked) return;
        synchronized (Updater.class) {
            if (offer == null && Settings.enabled && jar() != null) check();
            else askedAt = System.currentTimeMillis();
        }
    }

    /** Die neuere Version, die sich installieren lässt, sonst {@code null}. */
    public static String newer() {
        Offer found = offer;
        return found == null ? null : found.version();
    }

    /** Ob das Nachsehen geklappt hat (nur dann darf „aktuell“ dastehen). */
    public static boolean known() { return known; }

    private static void check() {
        askedAt = System.currentTimeMillis();
        CompletableFuture.runAsync(() -> {
            try {
                JsonObject info = JsonParser.parseString(new String(get("fassung.json", 4096, 30), StandardCharsets.UTF_8)).getAsJsonObject();
                Offer found = new Offer(info.get("version").getAsString(), info.get("minecraft").getAsString(), info.get("sha256").getAsString());
                if (!found.version().matches("[0-9]{1,6}(\\.[0-9]{1,6}){0,3}") || !found.sha256().matches("[0-9a-f]{64}")) return;
                known = true;
                if (!found.minecraft().equals(version("minecraft")) || !new Release(found.version(), null).newerThan(version(MilosMapClient.MOD_ID))) return;
                offer = found;
                if (auto()) {
                    install();
                    return;
                }
                if (!Installer.AVAILABLE) {
                    Hud.important(Component.translatable("milos_map.update.curseforge", found.version()));
                    return;
                }
                Hud.important(Component.translatable("milos_map.update.found", found.version()).append(" ")
                        .append(Component.translatable("milos_map.update.button").withStyle(style -> style
                                .withColor(ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent.RunCommand("/map update")))));
            } catch (IOException | RuntimeException e) {
                MilosMapClient.LOG.info("No update check: {}", e.toString());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** {@code /map update}. */
    public static synchronized void install() {
        Offer wanted = offer;
        Path jar = jar();
        if (wanted == null || jar == null) {
            Hud.notice(Component.translatable("milos_map.update.none"));
            return;
        }
        if (!Installer.AVAILABLE) {
            say(Component.translatable("milos_map.update.curseforge", wanted.version()));
            return;
        }
        if (busy || done) {
            Hud.notice(Component.translatable(done ? "milos_map.update.ready" : "milos_map.update.loading"));
            return;
        }
        busy = true;
        Hud.notice(Component.translatable("milos_map.update.loading"));
        CompletableFuture.runAsync(() -> {
            Path temp = jar.resolveSibling(TEMP);
            try {
                Installer.install(jar, wanted.file(), wanted.sha256(), version(MilosMapClient.MOD_ID));
                done = true;
                if (Minecraft.getInstance().player != null) told = true;
                Hud.notice(Component.translatable("milos_map.update.ready"));
            } catch (IOException | RuntimeException e) {
                MilosMapClient.LOG.warn("Update failed: {}", e.toString());
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // wird beim nächsten Start weggeräumt
                }
                say(Component.translatable("milos_map.update.failed").append(" ")
                        .append(Component.literal(PAGE).withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true)
                                .withClickEvent(new ClickEvent.OpenUrl(URI.create(PAGE))))));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                busy = false;
            }
        });
    }

    static byte[] get(String path, int most, long seconds) throws IOException, InterruptedException {
        try (HttpClient http = Edition.client().connectTimeout(Duration.ofSeconds(15)).build()) {
            HttpResponse<byte[]> response = Web.get(http, HttpRequest.newBuilder(URI.create(BASE + path)).build(), most, seconds);
            if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
            return response.body();
        }
    }

    /** Die JAR, aus der diese Mod läuft; {@code null}, wenn es keine einzelne Datei ist (Entwicklung). */
    private static Path jar() {
        ModContainer mod = FabricLoader.getInstance().getModContainer(MilosMapClient.MOD_ID).orElse(null);
        if (mod == null || mod.getOrigin().getKind() != ModOrigin.Kind.PATH) return null;
        for (Path path : mod.getOrigin().getPaths()) {
            if (path.getFileName().toString().endsWith(".jar") && Files.isRegularFile(path)) return path;
        }
        return null;
    }

    private static String version(String mod) {
        return FabricLoader.getInstance().getModContainer(mod).map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("");
    }

    private static void say(Component message) {
        MilosMapClient.chat(MilosMapClient.prefixed(message));
    }
}
