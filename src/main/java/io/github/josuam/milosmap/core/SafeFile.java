package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Eine fertig geschriebene Nebendatei an die Stelle der alten setzen. In einem Zug: Ohne {@code ATOMIC_MOVE} löscht Windows erst
 * das Ziel und benennt dann um; ein Absturz dazwischen ließe die Datei fehlen.
 */
public final class SafeFile {
    private SafeFile() {}

    public static void replace(Path temp, Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // Ein Dateisystem, das das nicht kann: wie bisher.
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Für Dateien, ohne die alle anderen wertlos wären: erst sicher auf der Platte, dann umbenennen. */
    public static void replaceDurably(Path temp, Path target) throws IOException {
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        replace(temp, target);
    }
}
