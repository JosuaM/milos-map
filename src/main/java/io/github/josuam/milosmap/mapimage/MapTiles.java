package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.Guide;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.MapStore;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** Welche Kacheln es zur gezeigten Ebene gibt: im Hintergrund auf der Platte gesucht. */
public final class MapTiles {
    /** Die zuletzt gefundenen Kacheln: beim nächsten Öffnen ist die Karte schon im ersten Bild da, nicht erst nach dem Suchen. */
    private static String keptFor = "";
    private static List<int[]> keptRegions = List.of();
    private static Set<String> keptShared = Set.of();
    private static List<String> keptLayers = List.of();

    private List<int[]> regions = List.of();
    /** Map tiles that hold shared-map data ("rx/rz"): only they get the website's overview image underneath. */
    private Set<String> shared = Set.of();
    private String listedLayer = "";
    private long lastListing;
    private int listedBuilds;
    /** A folder search for the tiles is already running in the background. */
    private boolean listingRunning;
    /** Die Ebenen mit Kacheln, aus derselben Suche: je Bild nachzusehen las in jedem Bild alle Ordner. */
    private List<String> recordedLayers = List.of();

    /** Die Kacheln der gezeigten Ebene ({@code rx}, {@code rz}). */
    public List<int[]> regions() { return regions; }

    /** Ob diese Kachel Daten der gemeinsamen Karte enthält. */
    public boolean shared(int rx, int rz) { return shared.contains(rx + "/" + rz); }

    public List<String> recordedLayers() { return recordedLayers; }

    /** Beim Öffnen: was zuletzt für diese Ebene gefunden wurde, steht sofort da. */
    public void restore() {
        if (regions.isEmpty() && keptFor.equals(listKey(SharedMap.shown(MilosMapClient.viewedLayer())))) {
            regions = keptRegions;
            shared = keptShared;
            recordedLayers = keptLayers;
        }
    }

    /** Die Kacheln der alten Dimension liegen hier woanders. */
    public void forget() {
        regions = List.of();
        shared = Set.of();
    }

    /** Beim nächsten Mal wird gleich neu gesucht. */
    public void invalidate() {
        lastListing = 0;
    }

    /** Sucht gleich, wenn zuletzt eine andere Ebene gesucht wurde. */
    public void listIfOther(String layer) {
        if (!layer.equals(listedLayer)) list();
    }

    /** Sucht die Kacheln der gezeigten Ebene, alle zwei Sekunden und nach jeder Änderung gleich. */
    public void list() {
        long now = System.currentTimeMillis();
        String layer = SharedMap.shown(MilosMapClient.viewedLayer());
        if ((now - lastListing > 2000 || listedBuilds != SharedMap.builds() || !layer.equals(listedLayer)) && !listingRunning) {
            listedBuilds = SharedMap.builds();
            lastListing = now;
            listedLayer = layer;
            MapStore store = MilosMapClient.store();
            if (store != null) {
                // The folder search reads the disk and no longer belongs on the game thread: it stuttered the open map.
                listingRunning = true;
                String own = MilosMapClient.viewedLayer();
                // Der Schlüssel gleich jetzt: nach einem Weltwechsel während der Suche gehörte er sonst zur neuen Welt.
                String key = listKey(layer);
                Guide.WORKER.submit(() -> search(store, layer, own, key));
            }
        }
    }

    /** Läuft im Hintergrund; das Ergebnis geht zurück auf den Spielfaden. */
    private void search(MapStore store, String layer, String own, String key) {
        try {
            List<int[]> list = store.regions(layer);
            Set<String> found = new HashSet<>();
            if (layer.endsWith(MapStore.SHARED)) {
                for (int[] r : store.regions(MapStore.sharedLayer(own))) found.add(r[0] + "/" + r[1]);
            }
            List<String> recorded = store.layers();
            Minecraft.getInstance().execute(() -> {
                listingRunning = false;
                recordedLayers = recorded;
                // Inzwischen eine andere Ebene gewählt: deren Suche folgt gleich.
                if (layer.equals(SharedMap.shown(MilosMapClient.viewedLayer()))) {
                    regions = list;
                    shared = found;
                }
                keptFor = key;
                keptRegions = list;
                keptShared = found;
                keptLayers = recorded;
            });
        } catch (RuntimeException e) {
            // Ein beim Lesen geänderter Ordner: die nächste Suche beginnt neu, statt nie mehr.
            MilosMapClient.LOG.warn("Could not list the map tiles", e);
            Minecraft.getInstance().execute(() -> listingRunning = false);
        }
    }

    private static String listKey(String layer) {
        return MilosMapClient.worldKey() + "|" + layer;
    }
}
