package io.github.josuam.milosmap;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Keeps the key you chose for the map. The game stores keys per profile, so a new or updated profile of a launcher would fall
 * back to K; the choice is therefore also noted next to the profiles and put back when the game starts.
 */
public final class KeyMemory {
    private static String known;

    private KeyMemory() {}

    private static Path file() {
        Path game = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
        Path parent = game.getParent();
        boolean shared = parent != null && parent.getFileName() != null && parent.getFileName().toString().matches("(?i)profiles|instances");
        return (shared ? parent : game.resolve("config")).resolve("milos-map-key.txt");
    }

    /** Puts the remembered key back; without one, a key other than K is remembered from now on. */
    public static void restore(Minecraft mc, KeyMapping key) {
        try {
            Path file = file();
            if (Files.isRegularFile(file)) {
                String name = Files.readString(file, StandardCharsets.UTF_8).strip();
                if (!name.equals(key.saveString())) {
                    key.setKey(InputConstants.getKey(name));
                    KeyMapping.resetMapping();
                    mc.options.save();
                }
            } else if (!key.isDefault()) {
                write(key.saveString());
            }
        } catch (IOException | RuntimeException e) {
            MilosMapClient.LOG.warn("Could not restore the map key", e);
        }
        known = key.saveString();
    }

    /**
     * Seit 0.46.0 ist nur noch „Karte öffnen“ vorbelegt. Wer noch die alten Vorgaben gespeichert hat, bekommt sie einmal
     * freigeräumt; selbst gewählte Tasten bleiben.
     */
    static void unbindOldDefaults(Minecraft mc) {
        if ("done".equals(Settings.option("keys.unbound", ""))) return;
        Map<String, String> old = Map.of("key.milos_map.search", "key.keyboard.j", "key.milosmap_waypoints.add", "key.keyboard.j",
                "key.milosmap_minimap.toggle", "key.keyboard.n", "key.milosmap_minimap.zoom_in", "key.keyboard.up",
                "key.milosmap_minimap.zoom_out", "key.keyboard.down", "key.milosmap_minimap.enlarge", "key.keyboard.h");
        boolean changed = false;
        for (KeyMapping mapping : mc.options.keyMappings) {
            if (mapping.saveString().equals(old.get(mapping.getName()))) {
                mapping.setKey(InputConstants.UNKNOWN);
                changed = true;
            }
        }
        if (changed) {
            KeyMapping.resetMapping();
            mc.options.save();
        }
        Settings.setOption("keys.unbound", "done");
    }

    /** Called every tick: a changed key is noted right away. */
    static void watch(KeyMapping key) {
        if (known == null || key.saveString().equals(known)) return;
        known = key.saveString();
        try {
            write(known);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not note the map key", e);
        }
    }

    private static void write(String name) throws IOException {
        Path file = file();
        Files.createDirectories(file.getParent());
        Files.writeString(file, name, StandardCharsets.UTF_8);
    }
}
