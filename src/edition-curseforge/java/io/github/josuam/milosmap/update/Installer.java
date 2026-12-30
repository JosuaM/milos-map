package io.github.josuam.milosmap.update;

import java.io.IOException;
import java.nio.file.Path;

/** CurseForge-Ausgabe: Die Mod lädt und ersetzt sich nie selbst, das macht die CurseForge-App. */
final class Installer {
    static final boolean AVAILABLE = false;

    private Installer() {}

    static void install(Path jar, String file, String sha256, String running) throws IOException, InterruptedException {
        throw new IOException("updates come from CurseForge");
    }
}
