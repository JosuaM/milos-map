package io.github.josuam.milosmap.share.core;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Der Nachweis, mit welcher JAR die Mod läuft: SHA-256 über den Zufallswert des Kartenservers und danach die ganze Datei. Der Server
 * rechnet dasselbe mit den veröffentlichten Fassungen nach und kann veränderte abweisen. Ein fest eingebauter Wert nützt darum
 * nichts, der Zufallswert ist jedes Mal ein anderer.
 *
 * <p>Das ist eine Hürde, kein Schloss: Die Mod ist öffentlich, und wer sie umbaut, kann eine Kopie der Original-JAR danebenlegen und
 * über diese rechnen. Was eine veränderte Mod nie bekommen darf, muss der Kartenserver selbst zurückhalten.
 */
public final class Original {
    private Original() {}

    private static Path file;
    private static String version = "";
    private static byte[] jar;

    /** Beim Start: die geladene Datei der Mod. In der Entwicklungsumgebung ist das keine JAR, dann gibt es keinen Nachweis. */
    public static synchronized void use(Path loaded, String itsVersion) {
        file = loaded;
        version = itsVersion;
        jar = null;
    }

    /**
     * Hängt {@code "fassung": {"version": "…", "beweis": "…"}} an die Antwort auf den Zufallswert; ohne lesbare JAR fehlt
     * {@code beweis}. Liest beim ersten Mal die Datei, also nicht auf dem Spielthread aufrufen.
     */
    static synchronized void add(JsonObject answer, String random) {
        if (version.isEmpty()) return;
        JsonObject own = new JsonObject();
        own.addProperty("version", version);
        if (jar == null && file != null && file.toString().endsWith(".jar")) {
            try {
                jar = Files.readAllBytes(file);
            } catch (IOException e) {
                // beim nächsten Verbinden noch einmal
            }
        }
        if (jar != null) own.addProperty("beweis", proof(random, jar));
        answer.add("fassung", own);
    }

    /** 64 Hex-Zeichen: erst der Zufallswert als Text, dann die Datei. */
    static String proof(String random, byte[] content) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(random.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(sha.digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
