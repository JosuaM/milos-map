package io.github.josuam.milosmap.waypoints;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.MapPictures;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.share.ShareClient;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * Die eigenen Wegpunkt-Symbole der verbundenen Karte. Ein Punkt trägt nur ein Wort ({@code icon}, etwa {@code dorf}); die
 * Bilder dazu holt die Mod von der Webseite der Karte und merkt sie sich im Ordner der Karte ({@code symbole/}), damit sie auch
 * ohne Verbindung da sind.
 *
 * <p>Wo sie liegen: nennt der Kartenserver {@code ansehen.symbole}, steht dort die Liste
 * {@code {"symbole":{"dorf":{"bild":"village.png"}}}} (Bildadressen relativ zur Liste). Ohne diese Angabe sucht die Mod die
 * Liste als {@code ../icons/symbole.json} neben der Blockliste, und gibt es auch die nicht, nimmt sie die Dateinamen der
 * Insel-Webseite (s26map/icons). Was sich nicht laden lässt, bleibt ein Kreis.
 */
public final class Symbols {
    /** Die Symbole der Insel-Webseite, solange sie keine Liste mitbringt (mapstyle.js). */
    private static final Map<String, String> KNOWN = Map.of("mob", "zombie_head.png", "rakete", "firework_rocket.png",
            "gold", "gold_ingot.png", "schaufel", "shovel.png", "kaktus", "cactus.png", "farm", "hoe_shovel.png",
            "dorf", "village.png", "eis", "ice.png", "end", "ender_eye.png");
    private static final int MOST_LIST = 64 << 10, MOST_PICTURE = 256 << 10, MOST_SIDE = 256, MOST_SYMBOLS = 64;

    /** Nur auf dem Spielthread. */
    private static final Map<String, MapPictures.Picture> LOADED = new HashMap<>();
    private static String source = "", folder = "";
    private static int generation, revision;
    /** Kam gar kein Bild an (Webseite kurz weg), wird dann noch einmal gefragt; 0: nicht nötig. */
    private static long againAt;
    private static final long AGAIN_MS = 300_000;
    /** Nur für den Spieltest: eine Liste auf diesem Rechner statt der des Kartenservers. */
    private static String forTest;

    private Symbols() {}

    public static int revision() { return revision; }

    public static boolean has(String key) {
        return key != null && (LOADED.containsKey(key) || key.equals(AUTO) || !stack(key).isEmpty());
    }

    /** Die automatische Farm: ein Zahnrad. */
    private static final String AUTO = "farm_auto";
    /** Feste Symbole, die es auch ohne die Webseite gibt. */
    private static final Map<String, String> BUILT_IN = Map.of("dorf", "bell", "end", "ender_eye", "farm", "wheat");
    /** Blöcke und Gegenstände als Symbol: {@code mc-<id>}. */
    public static final String ITEM = "mc-";
    private static final Map<String, ItemStack> STACKS = new HashMap<>();

    private static ItemStack stack(String key) {
        return STACKS.computeIfAbsent(key, k -> {
            String path = k.startsWith(ITEM) ? k.substring(ITEM.length()) : BUILT_IN.get(k);
            Identifier id = path == null ? null : Identifier.tryParse("minecraft:" + path);
            return id == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
        });
    }

    public static String name(String key) {
        if (key.startsWith(ITEM) && !stack(key).isEmpty()) return stack(key).getHoverName().getString();
        String lang = "milosmap_waypoints.symbol_name." + key;
        String words = SidePanel.text(lang);
        if (!words.equals(lang)) return words;
        return key.isEmpty() ? "" : Character.toUpperCase(key.charAt(0)) + key.substring(1);
    }

    /** Blöcke und Gegenstände, deren ID oder Name das Getippte enthält; Anfangstreffer zuerst. */
    static List<String> search(String typed, int most) {
        String query = typed.strip().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return List.of();
        List<String> first = new ArrayList<>(), then = new ArrayList<>();
        for (var item : BuiltInRegistries.ITEM) {
            String path = BuiltInRegistries.ITEM.getKey(item).getPath();
            if (path.equals("air") || ITEM.length() + path.length() > 40) continue;
            String words = new ItemStack(item).getHoverName().getString().toLowerCase(Locale.ROOT);
            if (words.startsWith(query) || path.startsWith(query.replace(' ', '_'))) first.add(ITEM + path);
            else if (words.contains(query) || path.contains(query.replace(' ', '_'))) then.add(ITEM + path);
            if (first.size() >= most) break;
        }
        first.addAll(then);
        return first.size() > most ? first.subList(0, most) : first;
    }

    /** Die Namen aller geladenen Symbole, sortiert. */
    public static List<String> keys() {
        java.util.Set<String> all = new java.util.TreeSet<>(LOADED.keySet());
        all.addAll(BUILT_IN.keySet());
        all.add(AUTO);
        List<String> keys = new ArrayList<>(all);
        return keys;
    }

    public static void draw(GuiGraphicsExtractor g, String key, int x, int y, int size) {
        MapPictures.Picture picture = LOADED.get(key);
        if (picture != null) {
            picture.draw(g, x, y, size, size);
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(size / (float) (key.equals(AUTO) ? Icons.SIZE : 16), size / (float) (key.equals(AUTO) ? Icons.SIZE : 16));
        if (key.equals(AUTO)) Icons.draw(g, "settings", 0, 0);
        else g.item(stack(key), 0, 0);
        g.pose().popMatrix();
    }

    /** Je Sekunde: eine andere Karte oder Quelle lädt neu. */
    static void tick() {
        MapStore store = MilosMapClient.store();
        String here = store == null ? "" : store.root().resolve("symbole").toString();
        String from = here.isEmpty() ? "" : forTest != null ? forTest : sourceOf(ShareClient.mapAbout());
        boolean changed = !here.equals(folder);
        boolean again = againAt != 0 && System.currentTimeMillis() >= againAt;
        if (!changed && (from.isEmpty() || from.equals(source) && !again)) return;
        againAt = 0;
        if (changed) {
            LOADED.values().forEach(MapPictures.Picture::close);
            LOADED.clear();
            revision++;
        }
        folder = here;
        source = from;
        int mine = ++generation;
        if (here.isEmpty()) return;
        Thread thread = new Thread(() -> load(mine, Path.of(here), from), "milosmap-symbole");
        thread.setDaemon(true);
        thread.start();
    }

    /** Eine Datei der Webseite neben den Symbolen ({@code fotos/…}); {@code null}, wenn keine Adresse bekannt ist. */
    public static URI site(String path) {
        if (source.isEmpty()) return null;
        URI address = URI.create(source).resolve("../" + path);
        return allowed(address) ? address : null;
    }

    public static void useForTest(String list) {
        forTest = list;
        source = "";
        tick();
    }

    /** Die Adresse der Liste aus der Antwort des Kartenservers; {@code ""}, wenn er keine nennt. */
    static String sourceOf(String about) {
        try {
            JsonObject view = JsonParser.parseString(about).getAsJsonObject().getAsJsonObject("ansehen");
            JsonElement named = view.get("symbole");
            String address = named != null && named.isJsonPrimitive() ? named.getAsString()
                    : URI.create(view.get("bloecke").getAsString()).resolve("../icons/symbole.json").toString();
            return allowed(URI.create(address)) ? address : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static boolean allowed(URI address) {
        String host = address.getHost();
        return "https".equals(address.getScheme()) && host != null
                || "http".equals(address.getScheme()) && ("localhost".equals(host) || "127.0.0.1".equals(host));
    }

    /** Erst, was schon auf der Platte liegt; dann holen, was die Quelle nennt. */
    private static void load(int mine, Path dir, String from) {
        try {
            if (Files.isDirectory(dir)) {
                try (var files = Files.list(dir)) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".png")).limit(MOST_SYMBOLS).toList()) {
                        String name = file.getFileName().toString();
                        show(mine, name.substring(0, name.length() - 4), Files.readAllBytes(file));
                    }
                }
            }
            if (from.isEmpty()) return;
            URI list = URI.create(from);
            Map<String, URI> wanted = new LinkedHashMap<>();
            byte[] answer = fetch(list, MOST_LIST);
            if (answer != null) wanted.putAll(parse(new String(answer, StandardCharsets.UTF_8), list));
            if (wanted.isEmpty()) KNOWN.forEach((key, file) -> wanted.put(key, list.resolve(file)));
            Files.createDirectories(dir);
            int came = 0;
            for (var entry : wanted.entrySet()) {
                byte[] bytes = fetch(entry.getValue(), MOST_PICTURE);
                if (bytes == null) continue;
                came++;
                if (show(mine, entry.getKey(), bytes)) Files.write(dir.resolve(entry.getKey() + ".png"), bytes);
            }
            if (came == 0) Minecraft.getInstance().execute(() -> { if (mine == generation) againAt = System.currentTimeMillis() + AGAIN_MS; });
        } catch (Exception e) {
            MilosMapClient.LOG.warn("Cannot load the waypoint symbols: {}", e.toString());
        }
    }

    /** Die Liste lesen; Unbrauchbares fällt weg. */
    static Map<String, URI> parse(String text, URI list) {
        Map<String, URI> found = new LinkedHashMap<>();
        try {
            for (var entry : JsonParser.parseString(text).getAsJsonObject().getAsJsonObject("symbole").entrySet()) {
                if (found.size() >= MOST_SYMBOLS || !entry.getKey().matches("[a-z0-9_-]{1,40}")) continue;
                URI picture = list.resolve(entry.getValue().getAsJsonObject().get("bild").getAsString());
                if (allowed(picture)) found.put(entry.getKey(), picture);
            }
        } catch (RuntimeException e) {
            // Keine Liste, wie die Mod sie kennt.
        }
        return found;
    }

    private static byte[] fetch(URI address, int most) throws InterruptedException {
        return MapPictures.fetch(address, most);
    }

    /** Liest das PNG (auf dem Ladefaden) und legt es auf dem Spielthread auf die Grafikkarte. */
    private static boolean show(int mine, String key, byte[] bytes) {
        if (!key.matches("[a-z0-9_-]{1,40}") || bytes.length < 24 || bytes[1] != 'P' || bytes[2] != 'N' || bytes[3] != 'G') return false;
        // Die Maße stehen vorn im PNG: erst prüfen, ein winziges Bild mit riesigen Maßen bräuchte sonst Gigabytes.
        var header = java.nio.ByteBuffer.wrap(bytes);
        if (header.getInt(16) < 1 || header.getInt(16) > MOST_SIDE || header.getInt(20) < 1 || header.getInt(20) > MOST_SIDE) return false;
        try (NativeImage image = NativeImage.read(bytes)) {
            int w = image.getWidth(), h = image.getHeight();
            int[] argb = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) argb[y * w + x] = image.getPixel(x, y);
            Minecraft.getInstance().execute(() -> {
                if (mine != generation) return;
                MapPictures.Picture old = LOADED.put(key, MapPictures.picture("symbol/" + key + "_" + mine + "_" + revision, w, h, argb));
                if (old != null) old.close();
                revision++;
            });
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
