package io.github.josuam.milosmap.gallery;

import io.github.josuam.milosmap.MapPictures;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.SafeFile;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Die Projekte der Galerie auf der Webseite der verbundenen Karte, frisch gelesen. Die Adresse nennt der Kartenserver
 * ({@code ansehen.galerie}, sonst neben seiner Blockliste); die Mod selbst kennt keine. Gelesen wird wie die Webseite selbst:
 * die Liste der Alben aus {@code galerie.html}, je Album Titel und Bilder aus seiner Seite. Nichts hier läuft auf dem Spielthread.
 */
public final class WebGallery {
    private static final int MOST_PAGE = 512 << 10, MOST_PICTURE = 16 << 20, MOST_ALBUMS = 40, MOST_IMAGES = 300;
    private static final long FRESH_MS = 86_400_000L;

    /** Ein Projekt. {@code pictures}: die Bilder, {@code previews}: dazu die kleinen Vorschauen. */
    record Album(String id, String date, String title, String text, List<URI> pictures, List<URI> previews) {}

    private static final Pattern LIST = Pattern.compile("ALBEN\\s*=\\s*\\[(.*?)\\]\\s*;", Pattern.DOTALL);
    /** Der Seitenname wird auch zum Ordnernamen: nie mit Punkt am Anfang ({@code ..} führte aus dem Zwischenspeicher). */
    private static final Pattern ENTRY = Pattern.compile("\\[\\s*\"([a-z0-9_-][a-z0-9._-]{0,59})\"\\s*,\\s*\"([^\"]{0,80})\"\\s*\\]");
    private static final Pattern TITLE = Pattern.compile("<h1[^>]*>(.*?)</h1>", Pattern.DOTALL);
    private static final Pattern TEXT = Pattern.compile("class=\"top-text\".*?<p[^>]*>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern IMAGES = Pattern.compile("<script[^>]*?data-bilder=\"([^\"]{1,200})\"[^>]*?data-anzahl=\"(\\d{1,4})\"");

    private WebGallery() {}

    /** Die Seite mit allen Alben, {@code null}, solange der Kartenserver nichts nennt. */
    static URI sourceOf(String about) {
        try {
            JsonObject view = JsonParser.parseString(about).getAsJsonObject().getAsJsonObject("ansehen");
            JsonElement named = view.get("galerie");
            URI address = named != null && named.isJsonPrimitive() ? URI.create(named.getAsString())
                    : URI.create(view.get("bloecke").getAsString()).resolve("../../seiten/galerie.html");
            return allowed(address) ? address : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean allowed(URI address) {
        String host = address.getHost();
        return "https".equals(address.getScheme()) && host != null
                || "http".equals(address.getScheme()) && ("localhost".equals(host) || "127.0.0.1".equals(host));
    }

    /** Alle Alben; ein Album, das sich nicht lesen lässt, fehlt. */
    static List<Album> load(URI source) throws IOException, InterruptedException {
        List<Album> albums = new ArrayList<>();
        for (String[] entry : entries(page(source))) {
            URI address = source.resolve(entry[0] + ".html");
            try {
                Album album = album(entry[0], entry[1], page(address), address);
                if (album != null) albums.add(album);
            } catch (IOException e) {
                MilosMapClient.LOG.info("Album {} not readable: {}", entry[0], e.toString());
            }
        }
        if (albums.isEmpty()) throw new IOException("no albums at " + source);
        return albums;
    }

    private static String page(URI address) throws IOException, InterruptedException {
        byte[] bytes = MapPictures.fetch(address, MOST_PAGE);
        if (bytes == null) throw new IOException("not reachable: " + address);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** Seitenname und Datum je Album, in der Reihenfolge der Webseite. */
    static List<String[]> entries(String html) {
        List<String[]> found = new ArrayList<>();
        Matcher list = LIST.matcher(html);
        if (!list.find()) return found;
        Matcher entry = ENTRY.matcher(list.group(1));
        while (found.size() < MOST_ALBUMS && entry.find()) found.add(new String[] {entry.group(1), entry.group(2)});
        return found;
    }

    static Album album(String id, String date, String html, URI address) {
        Matcher title = TITLE.matcher(html), images = IMAGES.matcher(html), text = TEXT.matcher(html);
        if (!title.find() || !images.find()) return null;
        List<URI> pictures = new ArrayList<>(), previews = new ArrayList<>();
        String base = images.group(1), up = base.startsWith("../") ? "../" : "";
        for (int i = 1; i <= Math.min(MOST_IMAGES, Integer.parseInt(images.group(2))); i++) {
            URI picture = resolve(address, base + i + ".webp"), preview = resolve(address, up + "vorschau/" + base.substring(up.length()) + i + ".webp");
            if (picture == null || preview == null) return null;
            pictures.add(picture);
            previews.add(preview);
        }
        return new Album(id, date, words(title.group(1)), text.find() ? words(text.group(1)) : "", pictures, previews);
    }

    private static URI resolve(URI page, String path) {
        try {
            URI found = page.resolve(path.replace(" ", "%20"));
            return allowed(found) ? found : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String words(String html) {
        return html.replaceAll("<[^>]*>", "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replaceAll("\\s+", " ").trim();
    }

    /** Das Bild als PNG nach {@code file}; was heute schon geholt wurde, bleibt. */
    static void fetch(URI address, Path file) throws IOException, InterruptedException {
        boolean there = Files.isRegularFile(file);
        if (there && System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < FRESH_MS) return;
        byte[] bytes = MapPictures.fetch(address, MOST_PICTURE);
        BufferedImage image = bytes == null ? null : ImageIO.read(new ByteArrayInputStream(bytes));
        if (image == null) {
            if (there) return; // ohne Netz gilt, was da ist
            throw new IOException("not reachable: " + address);
        }
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "bild", ".tmp");
        ImageIO.write(image, "png", temp.toFile());
        SafeFile.replace(temp, file);
        // Die Vorschau eines früheren Stands passt nicht mehr.
        Files.deleteIfExists(Previews.file(file));
    }

    /** Ohne Netz und ohne Spiel prüfbar (Teil von {@code ./gradlew selfTest}). */
    public static void selfTest() {
        List<String[]> list = entries("<script>const ALBEN = [[\"oneblock\", \"21. Februar – 1. März 2026\"], [\"skyblock\", \"2024\"]];\n</script>");
        require(list.size() == 2 && list.getFirst()[0].equals("oneblock"), "albums");
        require(entries("const ALBEN = [[\"..\", \"x\"], [\".\", \"y\"]];").isEmpty(), "album names stay in their folder");
        Album album = album("oneblock", "2026", "<div class=\"top-text\">\n<h1>OneBlock &amp; Co</h1>\n<p>7 Tage.</p></div>"
                + "<script src=\"../assets/galerie.js\" data-bilder=\"../oneblock - webp/onebloc\" data-anzahl=\"2\" defer></script>",
                URI.create("https://example.org/seiten/oneblock.html"));
        require(album != null && album.title().equals("OneBlock & Co") && album.text().equals("7 Tage."), "title and text: " + album);
        require(album.pictures().get(1).toString().equals("https://example.org/oneblock%20-%20webp/onebloc2.webp"), "picture: " + album.pictures());
        require(album.previews().get(0).toString().equals("https://example.org/vorschau/oneblock%20-%20webp/onebloc1.webp"), "preview: " + album.previews());
        require(sourceOf("{\"ansehen\":{\"bloecke\":\"https://example.org/s26map/bloecke/bloecke.json\"}}").toString()
                .equals("https://example.org/seiten/galerie.html") && sourceOf("{}") == null, "source");
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalStateException("Web gallery: " + what);
    }
}
