package io.github.josuam.milosmap.report;

import io.github.josuam.milosmap.share.core.Edition;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.Drafts;
import io.github.josuam.milosmap.share.Diagnostics;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Rückfragen zu gesendeten Fehlerberichten. Je Bericht merkt sich die Mod den Schlüssel, den der Kartenserver beim Senden gibt,
 * sieht damit nach Antworten und schreibt zurück. Nur mit unserem Kartenserver, nie mit dem Minecraft-Server; wer nie einen
 * Bericht gesendet hat, fragt nirgends nach. Alles auf dem Spielthread.
 */
public final class Inquiries {
    public static final int TEXT_CHARS = 1000;
    private static final String HOST = "api.cc-insel.de";
    private static final int KEEP = 10, MESSAGES = 60;
    private static final long KEEP_MS = Duration.ofDays(90).toMillis();
    private static final long POLL_NANOS = Duration.ofMinutes(3).toNanos();
    private static final HttpClient HTTP = Edition.client().connectTimeout(Duration.ofSeconds(5)).build();

    public record Message(boolean developer, String text, long time) {}

    /** Ein gesendeter Bericht mit seinem Verlauf. */
    public static final class Inquiry {
        String id, key, to, note;
        long sentAt;
        /** So viele Nachrichten des Entwicklers wurden schon gesehen. */
        int seen;
        /** Der Kartenserver kennt den Verlauf nicht mehr: bleibt zum Nachlesen. */
        boolean closed;
        List<Message> messages = new ArrayList<>();
        private transient int announced;

        public String note() { return note == null ? "" : note; }

        public long sentAt() { return sentAt; }

        public boolean closed() { return closed; }

        public List<Message> messages() { return messages; }

        int fromDeveloper() { return (int) messages.stream().filter(Message::developer).count(); }

        public boolean unread() { return fromDeveloper() > seen; }
    }

    private static List<Inquiry> list;
    private static long nextPoll;
    private static boolean polling;
    /** Nur im Spieltest: erfundene Verläufe, nichts wird gespeichert oder abgefragt. */
    private static boolean preview;

    private Inquiries() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("milos-map-rueckfragen.json");
    }

    /** Neueste zuerst. */
    public static List<Inquiry> all() {
        if (list == null) {
            list = new ArrayList<>();
            try {
                if (Files.isRegularFile(file())) {
                    List<Inquiry> kept = new Gson().fromJson(Files.readString(file(), StandardCharsets.UTF_8),
                            new TypeToken<List<Inquiry>>() {}.getType());
                    long old = System.currentTimeMillis() - KEEP_MS;
                    for (Inquiry inquiry : kept) {
                        if (inquiry == null || inquiry.messages == null || !valid(inquiry.id, inquiry.key, inquiry.to)) continue;
                        long last = inquiry.messages.isEmpty() ? inquiry.sentAt : inquiry.messages.getLast().time();
                        if (last > old) list.add(inquiry);
                    }
                }
            } catch (IOException | RuntimeException e) {
                MilosMapClient.LOG.warn("Cannot read the report replies: {}", e.toString());
            }
        }
        return list;
    }

    public static int unread() {
        return (int) all().stream().filter(Inquiry::unread).count();
    }

    private static boolean valid(String id, String key, String to) {
        if (id == null || key == null || to == null || !id.matches("[0-9a-f-]{36}") || !key.matches("[0-9a-f]{64}")) return false;
        try {
            URI uri = URI.create(to);
            return "https".equals(uri.getScheme()) && HOST.equals(uri.getHost()) && uri.getQuery() == null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Aus der Antwort auf einen gesendeten Bericht. {@code false}: kein Rückweg (älterer Server, unlesbar). */
    static boolean add(URI to, String answer, String note) {
        try {
            JsonObject data = JsonParser.parseString(answer).getAsJsonObject();
            String id = data.get("id").getAsString(), key = data.get("antwort").getAsString();
            if (!valid(id, key, to.toString())) return false;
            Inquiry inquiry = new Inquiry();
            inquiry.id = id;
            inquiry.key = key;
            inquiry.to = to.toString();
            inquiry.note = note;
            inquiry.sentAt = System.currentTimeMillis();
            all().addFirst(inquiry);
            while (list.size() > KEEP) list.removeLast();
            save();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void save() {
        if (preview) return;
        try {
            Drafts.write(file(), new Gson().toJson(list));
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot keep the report replies: {}", e.toString());
        }
    }

    static void read(Inquiry inquiry) {
        int count = inquiry.fromDeveloper();
        if (inquiry.seen == count) return;
        inquiry.seen = count;
        save();
    }

    static void tick(Minecraft mc) {
        if (mc.player == null || all().isEmpty()) return;
        if (System.nanoTime() - nextPoll >= 0) refresh();
        for (Inquiry inquiry : list) {
            int count = inquiry.fromDeveloper();
            if (count > inquiry.seen && count > inquiry.announced) {
                inquiry.announced = count;
                Diagnostics.chat(Component.translatable("milosmap_report.reply.chat"));
            }
        }
    }

    /** Nach neuen Nachrichten sehen. */
    static void refresh() {
        if (preview || polling || all().isEmpty()) return;
        polling = true;
        nextPoll = System.nanoTime() + POLL_NANOS;
        Minecraft mc = Minecraft.getInstance();
        CompletableFuture<?>[] asked = list.stream().filter(i -> !i.closed)
                .map(i -> request(i, null).thenAccept(response -> mc.execute(() -> take(i, response))))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(asked).whenComplete((done, error) -> mc.execute(() -> polling = false));
    }

    /** Schreibt zurück; {@code result} bekommt {@code null} bei Erfolg, sonst den Grund. */
    static void write(Inquiry inquiry, String text, Consumer<Component> result) {
        Minecraft mc = Minecraft.getInstance();
        JsonObject data = new JsonObject();
        data.addProperty("text", Cleaner.secrets(text, System.getProperty("user.name")));
        request(inquiry, data.toString()).thenAccept(response -> mc.execute(() -> {
            take(inquiry, response);
            int status = response == null ? 0 : response.statusCode();
            result.accept(status == 201 ? null : Component.translatable(inquiry.closed ? "milosmap_report.reply.closed"
                    : status == 429 ? "milosmap_report.reply.wait" : "milosmap_report.reply.failed"));
        }));
    }

    private static CompletableFuture<HttpResponse<String>> request(Inquiry inquiry, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(inquiry.to + "?verlauf=" + inquiry.id))
                .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + inquiry.key);
        if (body != null) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return HTTP.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString()).handle((response, error) -> response);
    }

    private static void take(Inquiry inquiry, HttpResponse<String> response) {
        if (response == null) return;
        if (response.statusCode() == 401 || response.statusCode() == 404) {
            inquiry.closed = true;
            save();
            return;
        }
        try {
            List<Message> messages = new ArrayList<>();
            for (JsonElement element : JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("nachrichten")) {
                JsonObject m = element.getAsJsonObject();
                // Ohne Formatzeichen: Der Text steht so da, wie er getippt wurde.
                String text = m.get("text").getAsString().replace("§", "");
                messages.add(new Message("entwickler".equals(m.get("von").getAsString()),
                        text.length() <= TEXT_CHARS ? text : text.substring(0, TEXT_CHARS), m.get("zeit").getAsLong()));
                if (messages.size() > MESSAGES) messages.removeFirst();
            }
            // Eine leere Liste ersetzt nichts, was schon da ist.
            if (messages.isEmpty() || messages.equals(inquiry.messages)) return;
            inquiry.messages = messages;
            save();
        } catch (RuntimeException e) {
            // Unerwartete Antwort: beim nächsten Mal wieder.
        }
    }

    /** Nur für den Spieltest: ein erfundener Verlauf; {@code null} räumt ihn wieder weg. */
    public static void preview(List<Message> messages) {
        preview = messages != null;
        list = null;
        if (messages == null) return;
        Inquiry inquiry = new Inquiry();
        inquiry.id = "00000000-0000-0000-0000-000000000000";
        inquiry.note = "Die Karte bleibt nach dem Weltwechsel schwarz.";
        inquiry.sentAt = System.currentTimeMillis() - 3_600_000;
        inquiry.messages = new ArrayList<>(messages);
        list = new ArrayList<>(List.of(inquiry));
    }
}
