package io.github.josuam.milosmap.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Whether the complete test (all scenes, lobby, robustness) must run: it does on -Pvoll or whenever
 * Minecraft, loader or Fabric API differ from the last fully tested combination. The stamp lives in
 * {@code volltest.stand} next to the build files; a successful full run rewrites it.
 */
public final class Vollstand {
    private Vollstand() {}

    /** Set by MilosMapClientTest; the stamp is only written after ShareClientTest, the last test, passed too. */
    static boolean hauptteilBestanden;

    public static boolean noetig() {
        if (System.getProperty("milosmap.voll") != null) return true;
        String key = System.getProperty("milosmap.vollkey");
        String stand = System.getProperty("milosmap.vollstand");
        if (key == null || stand == null) return true;
        try {
            return !key.equals(Files.readString(Path.of(stand)).strip());
        } catch (IOException e) {
            return true;
        }
    }

    public static void vermerken() {
        try {
            Files.writeString(Path.of(System.getProperty("milosmap.vollstand")), System.getProperty("milosmap.vollkey"));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
