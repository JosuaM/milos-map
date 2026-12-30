package io.github.josuam.milosmap.capture;

import static io.github.josuam.milosmap.MilosMapClient.LOG;
import io.github.josuam.milosmap.MilosMapClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.level.storage.LevelResource;

/** Wie der Ordner der Karte zur aktuellen Welt heißt. Nur Spielfaden. */
public final class WorldFolder {
    private WorldFolder() {}

    private static String rawKey, safeKey;

    /** Folder name of the current world: server address or single-player world name, made safe for file systems. */
    public static String worldKeyOf(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        String raw;
        if (server != null && server.ip != null && !server.ip.isBlank()) {
            raw = "server_" + server.ip.toLowerCase(Locale.ROOT);
        } else if (mc.getSingleplayerServer() != null) {
            // The folder of the save is unique; two worlds may carry the same name.
            Path save = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            raw = "world_" + save.getFileName();
        } else {
            return "";
        }
        // Gefragt wird in jedem Tick und bei jedem geladenen Chunk.
        if (!raw.equals(rawKey)) {
            safeKey = raw.replaceAll("[^A-Za-z0-9_.-]", "_");
            if (raw.startsWith("world_") && !safeKey.equals(raw)) safeKey = ownFolder(safeKey, raw);
            rawKey = raw;
        }
        return safeKey;
    }

    /**
     * Welten, deren Namen sich nur in ersetzten Zeichen unterscheiden („Мир“ und „Дом“), teilten sonst einen Ordner. Der Ordner
     * merkt sich, wem er gehört; die zweite Welt bekommt einen eigenen. Vorhandene Karten bleiben, wo sie sind.
     */
    private static String ownFolder(String folder, String raw) {
        try {
            Path mark = MilosMapClient.dataRoot().resolve(folder).resolve("welt.txt");
            if (!Files.exists(mark)) {
                Files.createDirectories(mark.getParent());
                Files.writeString(mark, raw);
                return folder;
            }
            return Files.readString(mark).equals(raw) ? folder : folder + "_" + Integer.toHexString(raw.hashCode());
        } catch (IOException e) {
            LOG.warn("Cannot tell whose map folder {} is", folder, e);
            return folder;
        }
    }
}
