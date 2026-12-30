package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * „Wie frisch installiert“: Der Befehl merkt es nur vor. Beim nächsten Start, bevor irgendetwas gelesen wird, wandern Karte und
 * Einstellungen in einen Ordner daneben. Gelöscht wird nichts.
 */
public final class FreshStart {
    private static final String MARK = "milosmap-reset-all";
    private static final String ASIDE = "milos-map-zurueckgesetzt-";

    private FreshStart() {}

    public static void ask(Path config) throws IOException {
        Files.createDirectories(config);
        Files.writeString(config.resolve(MARK), "");
    }

    public static void cancel(Path config) throws IOException {
        Files.deleteIfExists(config.resolve(MARK));
    }

    /** Beim Start: {@code null}, wenn nichts vorgemerkt ist, sonst der Ordner, in dem das Alte jetzt liegt. */
    public static Path run(Path game, Path config) throws IOException {
        if (!Files.exists(config.resolve(MARK))) return null;
        Path aside = game.resolve(ASIDE + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")));
        Files.createDirectories(aside.resolve("config"));
        Path data = game.resolve("milos-map");
        if (Files.isDirectory(data)) Files.move(data, aside.resolve("milos-map"));
        List<Path> own = new ArrayList<>();
        try (var files = Files.newDirectoryStream(config)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (!name.equals(MARK) && (name.startsWith("milos-map") || name.startsWith("milosmap"))) own.add(file);
            }
        }
        for (Path file : own) Files.move(file, aside.resolve("config").resolve(file.getFileName()));
        Files.delete(config.resolve(MARK));
        return aside;
    }
}
