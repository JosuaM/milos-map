package io.github.josuam.milosmap.share.core;

import static io.github.josuam.milosmap.share.core.SelfTest.*;
import com.google.gson.JsonParser;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** A map server on this computer that does just enough of the protocol: it answers the key and the certificate, and never a part. */
final class FakeServer implements AutoCloseable {
    private final ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
    final CountDownLatch part = new CountDownLatch(1);
    final AtomicInteger connections = new AtomicInteger();
    /** Was der Server sagt: zum Ausweis, und (wenn gesetzt) sobald ein Teil ankommt. */
    volatile String welcome = "{\"ok\":true}", onPart;
    final java.util.concurrent.atomic.AtomicInteger places = new java.util.concurrent.atomic.AtomicInteger();
    /** Everything the mod said, and whether this is a map server that knows protocol 3 only. */
    final List<String> said = new CopyOnWriteArrayList<>();
    volatile boolean old;
    /** Nachrichten mit mehreren Meldungen ({@link Bundle}). */
    final List<String> bundled = new CopyOnWriteArrayList<>();

    /** Womit er den Ausweis ablehnt. */
    volatile String refusal = "Ausweis ungueltig: format";

    FakeServer(boolean refuse) throws IOException {
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    connections.incrementAndGet();
                    new Thread(() -> serve(socket, refuse)).start();
                } catch (IOException e) {
                    return;
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    Line line() {
        return Line.parse("http://127.0.0.1:" + server.getLocalPort() + "/probe/#key");
    }

    private void serve(Socket socket, boolean refuse) {
        try (socket) {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) head.append((char) in.readUnsignedByte());
            String key = head.toString().lines().filter(l -> l.toLowerCase(Locale.ROOT).startsWith("sec-websocket-key:")).findFirst().orElseThrow().substring(18).trim();
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            int texts = 0;
            while (true) {
                int kind = in.readUnsignedByte() & 15;
                int second = in.readUnsignedByte();
                long length = second & 127;
                if (length == 126) length = in.readUnsignedShort();
                else if (length == 127) length = in.readLong();
                byte[] mask = in.readNBytes(4), body = in.readNBytes((int) length);
                for (int i = 0; i < body.length; i++) body[i] ^= mask[i & 3];
                if (kind == 8) return;
                if (kind == 2 && body.length >= 8 && body[0] == 'M' && body[1] == 'M' && body[2] == 'B' && body[3] == '1') {
                    int n = ByteBuffer.wrap(body, 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt();
                    bundled.add(new String(body, 8, n, StandardCharsets.UTF_8));
                    continue;
                }
                if (kind == 2) {
                    part.countDown();
                    if (onPart != null) send(out, 1, onPart.getBytes(StandardCharsets.UTF_8));
                }
                if (kind != 1) continue;
                texts++;
                String text = new String(body, StandardCharsets.UTF_8);
                said.add(text);
                if (texts == 1 && old && text.contains("\"p\":4")) {
                    byte[] reason = "Protokoll: server".getBytes(StandardCharsets.US_ASCII);
                    send(out, 8, ByteBuffer.allocate(2 + reason.length).putShort((short) 4005).put(reason).array());
                } else if (texts == 1) send(out, 1, ("{\"zufall\":\"" + "ab".repeat(32) + "\"}").getBytes(StandardCharsets.UTF_8));
                else if (texts == 2 && refuse) {
                    byte[] reason = refusal.getBytes(StandardCharsets.US_ASCII);
                    send(out, 8, ByteBuffer.allocate(2 + reason.length).putShort((short) 4002).put(reason).array());
                } else if (texts == 2) send(out, 1, welcome.getBytes(StandardCharsets.UTF_8));
                else if (text.startsWith("{\"objekt\":")) {
                    int id = JsonParser.parseString(text).getAsJsonObject().getAsJsonObject("objekt").get("id").getAsInt();
                    send(out, 1, ("{\"objektAntwort\":{\"id\":" + id + ",\"ok\":true}}").getBytes(StandardCharsets.UTF_8));
                } else places.incrementAndGet();
            }
        } catch (Exception e) {
            // the client hung up
        }
    }

    private static void send(OutputStream out, int kind, byte[] payload) throws IOException {
        out.write(0x80 | kind);
        if (payload.length < 126) out.write(payload.length);
        else {
            out.write(126);
            out.write(payload.length >> 8);
            out.write(payload.length & 255);
        }
        out.write(payload);
        out.flush();
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
