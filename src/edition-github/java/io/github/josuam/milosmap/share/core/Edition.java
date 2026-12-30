package io.github.josuam.milosmap.share.core;

import java.net.URI;
import java.net.http.HttpClient;

/** Was die Ausgaben der Mod unterscheidet, hier die von GitHub: Adressen dürfen auch aus Verzeichnissen und Zeilen kommen. */
public final class Edition {
    public static final boolean CURSEFORGE = false;
    /** Die öffentliche Liste der Verzeichnisse, die das Projekt pflegt. */
    public static final URI INDEX = URI.create("https://raw.githubusercontent.com/JosuaM/milos-map/main/entdecken.json");
    /** Ein fest eingebautes Verzeichnis statt der Liste; hier keines. */
    public static final String DIRECTORY = null;

    private Edition() {}

    /** Jede Verbindung der Mod entsteht hier. */
    public static HttpClient.Builder client() { return HttpClient.newBuilder(); }

    public static boolean allowed(URI address) { return true; }
}
