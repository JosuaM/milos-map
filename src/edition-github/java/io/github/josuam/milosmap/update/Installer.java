package io.github.josuam.milosmap.update;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** GitHub-Ausgabe: lädt die neue Version aus dem eigenen Mod-Verzeichnis und tauscht die JAR nach dem Beenden aus. */
final class Installer {
    static final boolean AVAILABLE = true;
    private static final int MOST_BYTES = 32 << 20;

    private Installer() {}

    /** @param running die laufende Version, um sie im Dateinamen durch die neue zu ersetzen */
    static void install(Path jar, String file, String sha256, String running) throws IOException, InterruptedException {
        Path temp = jar.resolveSibling(Updater.TEMP);
        Files.write(temp, Updater.get("alle/" + file, MOST_BYTES, 300));
        if (!Swap.sha256(temp).equals(sha256)) throw new IOException("checksum does not match");
        // Steht die alte Version im Dateinamen, bekommt die neue ihren; sonst bleibt der Name, wie er ist.
        String name = jar.getFileName().toString().contains(running) ? file : jar.getFileName().toString();
        startSwap(jar, temp, jar.resolveSibling(name), sha256);
    }

    /** Das kleine Austausch-Programm in einen eigenen Ordner legen und starten; es wartet, bis das Spiel beendet ist. */
    private static void startSwap(Path old, Path download, Path target, String sha256) throws IOException {
        Path folder = Files.createTempDirectory("milosmap-update");
        String resource = Swap.class.getName().replace('.', '/') + ".class";
        Path file = folder.resolve(resource);
        Files.createDirectories(file.getParent());
        try (InputStream in = Swap.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) throw new IOException("helper is missing");
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "javaw.exe" : "java");
        new ProcessBuilder(List.of(java.toString(), "-cp", folder.toString(), Swap.class.getName(), Long.toString(ProcessHandle.current().pid()),
                old.toAbsolutePath().toString(), download.toAbsolutePath().toString(), target.toAbsolutePath().toString(), sha256))
                .directory(folder.getParent().toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }
}
