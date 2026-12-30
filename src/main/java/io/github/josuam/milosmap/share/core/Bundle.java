package io.github.josuam.milosmap.share.core;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Viele Meldungen in einer Nachricht: Der Kartenserver bezahlt jede Nachricht, gleich wie gross (20 = eine Anfrage am Tag).
 * Aufbau: "MMB1", Laenge u32 (little-endian), die Meldungen als JSON-Liste, danach ein Aenderungsteil oder nichts.
 */
final class Bundle {
    /** Mehr Meldungen in einer Nachricht lehnt der Kartenserver ab (er nimmt 256) und trennt. */
    static final int MAX = 200;

    private Bundle() {}

    static byte[] encode(List<String> messages, byte[] part) {
        byte[] texts = ("[" + String.join(",", messages) + "]").getBytes(StandardCharsets.UTF_8);
        ByteBuffer out = ByteBuffer.allocate(8 + texts.length + part.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        out.put(new byte[] {'M', 'M', 'B', '1'}).putInt(texts.length).put(texts).put(part);
        return out.array();
    }
}
