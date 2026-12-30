package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Textures;

/** Die gelesenen und verkleinerten Blockbilder einer Welt, gemeinsam für alle Kartenbilder. */
final class BlockTextureStore {
    private static MapStore textureStore;
    private static Textures textureCache;
    private static MapStore textureWarmStore;
    private static int textureWarmSize = -1;

    private BlockTextureStore() {}

    /** Ein neues Seitenbild liegt auf der Platte: gemerktes „gibt es nicht“ gilt nicht mehr. */
    static synchronized void sideStored(MapStore store, String texture) {
        if (textureStore == store && textureCache != null) textureCache.sideStored(texture);
    }

    /** Ein Texturzwischenlager je Welt: sonst lädt und skaliert jedes sichtbare Kartenstück dieselben PNGs erneut. */
    static synchronized Textures texturesFor(MapStore store) {
        if (textureStore != store) {
            textureStore = store;
            textureCache = new Textures(store);
        }
        return textureCache;
    }

    /** {@code null}: Die Welt ist inzwischen verlassen, ein liegengebliebener Vorwärm-Auftrag trägt sie nicht wieder ein. */
    private static synchronized Textures warmFor(MapStore store) {
        return textureWarmStore == store ? texturesFor(store) : null;
    }

    /**
     * Liest und skaliert die Palettenbilder einmal auf dem langsamen Vorwärm-Thread. Sonst macht das erste Detailstück
     * genau beim Öffnen der Karte für Dutzende Texturen dieselbe Arbeit. Neue Paletteneinträge wiederholen den Lauf;
     * schon zwischengelagerte kosten dann fast nichts.
     */
    static synchronized void warmTextures(MapStore store) {
        int size = store.palette.size();
        if (textureWarmStore == store && textureWarmSize == size) return;
        textureWarmStore = store;
        textureWarmSize = size;
        ImageThreads.warmPool().submit(() -> {
            Textures textures = warmFor(store);
            if (textures == null) return;
            for (int id = 1; id < store.palette.size(); id++) {
                if (store.palette.get(id) != null) textures.scaled(id, 2);
            }
        });
    }

    /** Weltwechsel: nichts von den Blockbildern der alten Welt behalten. */
    static synchronized void forget() {
        textureStore = null;
        textureCache = null;
        textureWarmStore = null;
        textureWarmSize = -1;
    }
}
