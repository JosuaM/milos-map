package io.github.josuam.milosmap.share.core;

import java.io.ByteArrayOutputStream;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;

/** Collects what arrives from the map server, whole messages only, as {@link Event}s. */
final class Inbox implements WebSocket.Listener {
    /** A message from the server, or the end of the connection ({@code text} is then the reason). */
    record Event(int closeCode, String text) {}

    private final LinkedBlockingQueue<Event> events;
    private final StringBuilder text = new StringBuilder();
    private final ByteArrayOutputStream ignored = new ByteArrayOutputStream(0);

    Inbox(LinkedBlockingQueue<Event> events) {
        this.events = events;
    }

    @Override
    public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
        NetStats.down(data.length());
        if (text.length() < 1 << 20) text.append(data);
        if (last) {
            events.add(new Event(0, text.toString()));
            text.setLength(0);
        }
        socket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer data, boolean last) {
        NetStats.down(data.remaining());
        ignored.reset();
        socket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
        events.add(new Event(statusCode, reason));
        return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable error) {
        events.add(new Event(1006, String.valueOf(error)));
    }
}
