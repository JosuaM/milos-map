package io.github.josuam.milosmap.share.core;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Was die Ausgaben der Mod unterscheidet, hier die für CurseForge: Die Mod verbindet sich nur mit den Adressen, die in
 * {@link #HOSTS} stehen. Nennt ein Server oder eine eingefügte Zeile eine andere, kommt keine Verbindung zustande.
 */
public final class Edition {
    public static final boolean CURSEFORGE = true;
    /** Keine nachgeladene Liste: Das Verzeichnis steht fest im Code. */
    public static final URI INDEX = null;
    public static final String DIRECTORY = "https://api.cc-insel.de/entdecken";

    /** Alle Gegenstellen der Mod. Die eigene Maschine steht für die Selbsttests dabei. */
    private static final Set<String> HOSTS = Set.of(
            "cc-insel.de", "api.cc-insel.de", "karte.cc-insel.de", "stats-api.cc-insel.de", "kacheln.cc-insel.de",
            "raw.githubusercontent.com", "server.castcrafter.de",
            "127.0.0.1", "localhost");

    private Edition() {}

    /** Jede Verbindung der Mod entsteht hier, auch WebSockets und Weiterleitungen gehen durch die Prüfung. */
    public static HttpClient.Builder client() { return HttpClient.newBuilder().proxy(new OnlyKnown()); }

    public static boolean allowed(URI address) {
        String host = address.getHost();
        return host != null && HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    /** Bekannte Adressen gehen den gewohnten Weg, alle anderen ins Leere (Port 0: dort kann nichts lauschen). */
    private static final class OnlyKnown extends ProxySelector {
        private static final ProxySelector USUAL = ProxySelector.getDefault();
        private static final List<Proxy> NOWHERE =
                List.of(new Proxy(Proxy.Type.HTTP, new InetSocketAddress(InetAddress.getLoopbackAddress(), 0)));

        @Override
        public List<Proxy> select(URI address) {
            if (!allowed(address)) return NOWHERE;
            return USUAL == null ? List.of(Proxy.NO_PROXY) : USUAL.select(address);
        }

        @Override
        public void connectFailed(URI address, SocketAddress proxy, IOException problem) {
            if (USUAL != null && allowed(address)) USUAL.connectFailed(address, proxy, problem);
        }
    }
}
