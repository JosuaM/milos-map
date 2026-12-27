package io.github.josuam.milosmap;

import io.github.josuam.milosmap.core.Drafts;
import io.github.josuam.milosmap.core.MapStore;
import java.io.IOException;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Die Entwürfe dieses Servers ({@code drafts.json} neben der Karte). Alles bleibt auf diesem Rechner. */
public final class Keep {
    private static Drafts drafts;
    private static Path at;

    private Keep() {}

    private static synchronized Drafts drafts() {
        MapStore store = MilosMapClient.store();
        Path file = store == null ? FabricLoader.getInstance().getConfigDir().resolve("milos-map-drafts.json")
                : store.root().resolve("drafts.json");
        if (!file.equals(at)) {
            at = file;
            drafts = new Drafts(file);
        }
        return drafts;
    }

    public static String get(String key) {
        return drafts().get(key);
    }

    public static void put(String key, String value) {
        try {
            drafts().put(key, value);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot keep what was typed: {}", e.toString());
        }
    }
}
