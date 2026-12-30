package io.github.josuam.milosmap.sharedmap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.share.ShareClient;
import java.net.URI;

/** Was der Kartenserver über sich sagt: wo die Webseite der Karte ihre Daten hat und für welche Welt sie gilt. */
final class SharedSources {
    private record SourcesOf(String about, String world, String server) {}

    private static SourcesOf sourcesOf;
    private static String[] sourcesHere;

    private SharedSources() {}

    /**
     * Where the website of the map keeps its data, from the answer of the map server; only encrypted addresses:
     * {@code {basis, blocks, prefix}} or {@code null}.
     */
    static String[] of(String about) {
        if (about == null || about.isEmpty()) return null;
        // Gefragt wird je Spieltick und Bild, geantwortet hat der Kartenserver aber nur alle paar Minuten.
        SourcesOf of = new SourcesOf(about, ShareClient.currentWorld(), ShareClient.currentServer());
        if (!of.equals(sourcesOf)) {
            sourcesHere = read(about);
            sourcesOf = of;
        }
        return sourcesHere;
    }

    private static String[] read(String about) {
        try {
            JsonObject root = JsonParser.parseString(about).getAsJsonObject();
            JsonObject o = root.getAsJsonObject("ansehen");
            String basis = o.get("basis").getAsString(), blocks = o.get("bloecke").getAsString(), prefix = prefixOf(root);
            return safe(basis) && safe(blocks) && blocks.endsWith(".json") && plainName(prefix)
                    ? new String[] {basis.replaceAll("/+$", ""), blocks, prefix} : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The prefix of the world the shared map is for, as the map server names it ({@code ""} for the main map, also while the
     * server does not say it yet): the world you are in if it is named, else the main world of the map, else the first that
     * is behind your server address.
     */
    private static String prefixOf(JsonObject root) {
        JsonElement welten = root.get("welten");
        if (welten == null || !welten.isJsonArray()) return "";
        String id = ShareClient.currentWorld(), address = ShareClient.currentServer();
        JsonObject chosen = null, plain = null, first = null;
        for (JsonElement e : welten.getAsJsonArray()) {
            if (!e.isJsonObject()) continue;
            JsonObject w = e.getAsJsonObject();
            if (!onAddress(w, address)) continue;
            if (first == null) first = w;
            String kennung = text(w, "kennung");
            if (id != null && !id.isEmpty() && id.equals(kennung)) { chosen = w; break; }
            if (plain == null && text(w, "praefix").isEmpty()) plain = w;
        }
        JsonObject w = chosen != null ? chosen : plain != null ? plain : first;
        return w == null ? "" : text(w, "praefix");
    }

    /** Whether a world of the answer may be behind this server address (same rule as the map server). */
    private static boolean onAddress(JsonObject w, String address) {
        JsonElement list = w.get("adressen");
        if (address == null || list == null || !list.isJsonArray() || list.getAsJsonArray().isEmpty()) return true;
        String here = bare(address);
        for (JsonElement e : list.getAsJsonArray()) {
            String allowed = bare(e.getAsString());
            if (here.equals(allowed) || here.endsWith("." + allowed)) return true;
        }
        return false;
    }

    private static String bare(String address) {
        return address.trim().toLowerCase(java.util.Locale.ROOT).replaceFirst(":\\d{1,5}$", "").replaceFirst("\\.+$", "");
    }

    private static String text(JsonObject object, String field) {
        JsonElement value = object.get(field);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    /** Ob ein Wort des Kartenservers in einem Dateinamen stehen darf, ohne aus dem Ordner herauszuführen. */
    static boolean plainName(String name) {
        return MapStore.folderName(name).equals(name);
    }

    private static boolean safe(String address) {
        URI uri = URI.create(address);
        return "https".equals(uri.getScheme()) || "http".equals(uri.getScheme()) && ("127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost()));
    }
}
