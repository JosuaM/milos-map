package io.github.josuam.milosmap.sharedmap;

import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.SafeFile;
import io.github.josuam.milosmap.core.SharedFormat;
import io.github.josuam.milosmap.share.core.NetStats;
import io.github.josuam.milosmap.share.core.Web;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Herunterladen und Zwischenspeicher der gemeinsamen Karte: Dateien mit Fassung, die Übersichtsbilder und die Tageszählung der
 * Anfragen an den Kartenserver. Alles auf dem Arbeitsfaden, außer {@link #overview}.
 */
final class SharedDownloads {
    /** Files fetched at the same time, like a browser does. */
    static final int MOST_AT_ONCE = 16;
    /** Bleibt eine Leitung mitten in einer Datei stehen, wird ihr Platz nach so vielen Sekunden wieder frei. */
    private static final int MOST_SECONDS = 60;
    /** Größer wird weder eine Datei noch eine Nachricht der Leitung. */
    static final int MOST_BYTES = 8 << 20;
    /** So lange wird nach einem Fehlschlag nicht noch einmal gefragt. */
    static final long FAILED_MS = 30_000;

    private final Path cache;
    private HttpClient http;
    /** Files on their way, by the place they will be kept at; and those that just could not be had. */
    private final Map<Path, CompletableFuture<HttpResponse<byte[]>>> fetching = new LinkedHashMap<>();
    private final Map<Path, Long> failed = new HashMap<>();
    /** Overview images of the website (one per map tile of 512 blocks): "dimension/rx_rz" → file on disk. */
    private final Map<String, Path> overviews = new ConcurrentHashMap<>();
    private final Map<String, String> overviewSeen = new HashMap<>();
    private final Map<Path, String> overviewFetching = new HashMap<>();
    /** Der Tag, an dem die erlaubte Zahl der Anfragen erreicht ist. */
    private String usedUp;

    SharedDownloads(Path cache) {
        this.cache = cache;
    }

    HttpClient client() {
        if (http == null) http = Edition.client().connectTimeout(Duration.ofSeconds(15)).build();
        return http;
    }

    void shutdown() {
        if (http != null) http.shutdown();
    }

    /** Where a file of the website that keeps its name lies. */
    Path cached(String name) {
        return cache.resolve(name);
    }

    /** Where a file with a version is kept. */
    Path kept(String name, String version) {
        return cache.resolve(name + "." + version + ".bin");
    }

    /** Ob diese Datei eben nicht zu bekommen war. */
    boolean failedFor(String name, String version) {
        return failed.containsKey(kept(name, version));
    }

    /** Wie viele Dateien gerade unterwegs sind. */
    int busy() {
        return fetching.size();
    }

    /** Counts a request of today; {@code false} once the limit of the day is reached. */
    boolean count() throws IOException {
        Path file = MilosMapClient.dataRoot().resolve("shared-cache").resolve("today.txt");
        String today = LocalDate.now().toString();
        if (today.equals(usedUp)) { // schon festgestellt: nicht für jede Kachel erneut nachlesen
            SharedMap.problem = "milos_map.shared.limit";
            return false;
        }
        int used = 0;
        try {
            String[] line = Files.readString(file).trim().split(" ");
            if (line[0].equals(today)) used = Integer.parseInt(line[1]);
        } catch (IOException | RuntimeException e) {
            // First request today.
        }
        if (used >= SharedMap.DAILY_REQUESTS) {
            usedUp = today;
            SharedMap.problem = "milos_map.shared.limit";
            return false;
        }
        write(file, (today + " " + (used + 1)).getBytes(StandardCharsets.UTF_8));
        return true;
    }

    /** One file of the website, fetched at once; {@code null} if there is nothing to be had. */
    byte[] get(String address, int most) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(20)).build();
        HttpResponse<byte[]> response = null;
        HttpRequest stored = stored(request);
        if (stored != null) {
            try {
                response = Web.get(client(), stored, most, MOST_SECONDS);
            } catch (IOException e) {
                // Dann die alte Adresse.
            }
        }
        if (response == null || response.statusCode() != 200) response = Web.get(client(), request, most, MOST_SECONDS);
        if (response.statusCode() != 200) {
            SharedMap.problem = "milos_map.shared.unreachable";
            return null;
        }
        NetStats.down(response.body().length);
        return response.body();
    }

    /**
     * A file with a version: from disk if this version is there. Otherwise it is asked for without waiting (several at
     * once) and {@code false} until {@link #collect} has put it on disk. {@code counted}: a request to the map server.
     */
    boolean present(String name, String version, String address, boolean counted, String key) throws IOException {
        Path file = kept(name, version);
        if (Files.isRegularFile(file)) return true;
        if (fetching.containsKey(file) || fetching.size() >= MOST_AT_ONCE) return false;
        Long wait = failed.get(file);
        if (wait != null && System.currentTimeMillis() < wait) return false;
        if (counted && !count()) return false;
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(20));
        if (key != null) request.header("Authorization", "Bearer " + key); // never in the address
        if (counted) request.header("Accept-Encoding", "br"); // Kacheln des Kartenservers: gepackt ein Bruchteil
        fetching.put(file, fetch(request.build()));
        return false;
    }

    /** One file in the background: never more than {@link #MOST_BYTES}, and given up for good after {@link #MOST_SECONDS}. */
    private CompletableFuture<HttpResponse<byte[]>> fetch(HttpRequest request) {
        HttpRequest stored = stored(request);
        var going = new AtomicReference<>(send(stored == null ? request : stored));
        CompletableFuture<HttpResponse<byte[]>> answer = stored == null ? going.get().copy() : going.get()
                .handle((response, failure) -> {
                    if (response != null && response.statusCode() == 200) return CompletableFuture.completedFuture(response);
                    going.set(send(request));
                    return going.get();
                }).thenCompose(next -> next);
        // A copy gets the deadline: completing the original would leave the download running.
        return answer.orTimeout(MOST_SECONDS, TimeUnit.SECONDS).whenComplete((response, failure) -> going.get().cancel(true));
    }

    private CompletableFuture<HttpResponse<byte[]>> send(HttpRequest request) {
        return client().sendAsync(request, HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), MOST_BYTES));
    }

    /** Dieselbe Anfrage an den öffentlichen Kachelspeicher, oder {@code null}. Nie mit Schlüssel. */
    private static HttpRequest stored(HttpRequest request) {
        URI address = Web.store(request.uri());
        if (address == null || request.headers().firstValue("Authorization").isPresent()) return null;
        return HttpRequest.newBuilder(address).timeout(request.timeout().orElse(Duration.ofSeconds(20))).build();
    }

    /**
     * A kept file that cannot be read (damaged, or an answer that was none, like the sign-in page of a hotspot) would
     * stop the whole shared map for ever: it is deleted and asked for again after a pause. Always {@code false}.
     */
    boolean damaged(Path file) throws IOException {
        Files.deleteIfExists(file);
        failed.put(file, System.currentTimeMillis() + FAILED_MS);
        SharedMap.problem = "milos_map.shared.unreachable";
        MilosMapClient.LOG.warn("Shared map: damaged file {}", file);
        return false;
    }

    /** Puts what has arrived on disk, instead of the older versions of the same file; {@code arrived} läuft je Antwort. */
    void collect(Runnable arrived) throws IOException {
        for (var it = fetching.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (!entry.getValue().isDone()) continue;
            it.remove();
            arrived.run();
            Path file = entry.getKey();
            String overview = overviewFetching.remove(file);
            HttpResponse<byte[]> response = entry.getValue().exceptionally(failure -> null).join();
            if (response == null || response.statusCode() != 200) {
                SharedMap.problem = "milos_map.shared.unreachable";
                failed.put(file, System.currentTimeMillis() + FAILED_MS);
                continue;
            }
            NetStats.down(response.body().length);
            byte[] body = response.body();
            if (response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("br")) {
                try {
                    body = SharedFormat.fromBrotli(body);
                } catch (IOException e) {
                    damaged(file);
                    continue;
                }
            }
            keep(file, body);
            if (overview != null) overviews.put(overview, file);
        }
    }

    /** Legt eine Datei mit Fassung ab und nimmt ihre älteren Fassungen weg. */
    private static void keep(Path file, byte[] body) throws IOException {
        Path folder = file.getParent();
        if (Files.isDirectory(folder)) {
            String start = file.getFileName().toString().substring(0, file.getFileName().toString().indexOf('.') + 1);
            try (var older = Files.newDirectoryStream(folder, start + "*")) {
                for (Path old : older) Files.deleteIfExists(old);
            }
        }
        write(file, body);
    }

    // ----- Bündel (Setup) ------------------------------------------------------------------------------------------------

    /**
     * Eine fehlende Datei. Für die Webseite mit {@code address}; für ein Bündel mit Schicht ({@code kind} "g" oder "o"), Kachel
     * ("dimension/x_z"), Epoche und Stand. {@code place}: die Gegend, die sie mit auffüllt.
     */
    record Wanted(String name, String version, String address, String kind, String tile, long epoch, int stand, String place) {}

    /** Die Antwort auf ein Bündel. */
    record Bundle(List<Wanted> files) {
        static final Bundle UNKNOWN = new Bundle(List.of()), FAILED = new Bundle(List.of());
    }

    /** So viele Kacheln in einem Aufruf (der Kartenserver nimmt nicht mehr). */
    private static final int PER_BUNDLE = 48;
    private CompletableFuture<HttpResponse<byte[]>> bundle;
    private List<Wanted> asked;

    /**
     * Holt die nächsten Kacheln aus {@code waiting} in einem Aufruf. {@code null}: noch unterwegs (oder das Tagesbudget ist
     * aufgebraucht). Was angekommen ist, liegt dann auf der Platte und ist aus {@code waiting} genommen.
     */
    Bundle bundle(URI address, String key, Deque<Wanted> waiting) throws IOException {
        if (bundle == null) {
            if (!count()) return null;
            asked = new ArrayList<>();
            StringBuilder body = new StringBuilder("{\"kacheln\":[");
            for (Wanted w : waiting) {
                int cut = w.tile().indexOf('/');
                if (!asked.isEmpty()) body.append(',');
                body.append("[\"").append(w.kind()).append("\",\"").append(w.tile(), 0, cut).append("\",\"")
                        .append(w.tile().substring(cut + 1)).append("\",").append(w.epoch()).append(',').append(w.stand()).append(']');
                asked.add(w);
                if (asked.size() >= PER_BUNDLE) break;
            }
            HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(40))
                    .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.append("]}").toString())).build();
            bundle = send(request).orTimeout(MOST_SECONDS, TimeUnit.SECONDS);
            return null;
        }
        if (!bundle.isDone()) return null;
        HttpResponse<byte[]> response = bundle.exceptionally(failure -> null).join();
        bundle = null;
        if (response == null) return Bundle.FAILED;
        int status = response.statusCode();
        if (status == 404 || status == 405) return Bundle.UNKNOWN;
        if (status != 200) return Bundle.FAILED;
        NetStats.down(response.body().length);
        ByteBuffer in = ByteBuffer.wrap(response.body()).order(ByteOrder.LITTLE_ENDIAN);
        List<Wanted> arrived = new ArrayList<>();
        Set<Wanted> answered = new HashSet<>();
        for (Wanted w : asked) {
            if (in.remaining() < 5) break; // Der Rest kommt im nächsten Bündel.
            int art = in.get(), length = in.getInt();
            if (length < 0 || length > in.remaining()) return Bundle.FAILED;
            byte[] file = new byte[length];
            in.get(file);
            answered.add(w);
            if (art == 0) continue; // Inzwischen neu gebaut: die nächste Meldung nennt den neuen Stand.
            if (art == 2) file = SharedFormat.fromBrotli(file);
            keep(kept(w.name(), w.version()), file);
            arrived.add(w);
        }
        if (answered.isEmpty()) return Bundle.FAILED;
        waiting.removeIf(answered::contains);
        return new Bundle(arrived);
    }

    // ----- Übersichtsbilder ----------------------------------------------------------------------------------------------

    /** Das Übersichtsbild zu "dimension/rx_rz", falls es da ist. Von jedem Faden aus. */
    Path overview(String key) {
        return overviews.get(key);
    }

    /**
     * Makes sure the overview image of a map tile is on disk and known to {@link #overview}; asks for it once if not.
     * Like the other files of the website it does not count towards the daily limit. {@code hash}: its version, empty or
     * {@code null} if there is none.
     */
    void ensureOverview(String basis, String dimension, int rx, int rz, String hash) {
        String key = dimension + "/" + rx + "_" + rz;
        if (hash == null || hash.isEmpty()) {
            overviews.remove(key);
            return;
        }
        if (!hash.equals(overviewSeen.get(key))) {
            overviewSeen.put(key, hash);
            overviews.remove(key); // a new version: the old picture is dropped until the new one is here
        } else if (overviews.containsKey(key)) {
            return;
        }
        long now = System.currentTimeMillis();
        Path file = cache.resolve("overview/" + dimension + "/" + rx + "_" + rz + "." + hash + ".bin");
        if (Files.isRegularFile(file)) {
            overviews.put(key, file);
            return;
        }
        if (fetching.containsKey(file) || fetching.size() >= MOST_AT_ONCE) return;
        Long wait = failed.get(file);
        if (wait != null && now < wait) return;
        HttpRequest request = HttpRequest.newBuilder(URI.create(basis + "/" + dimension + "/u/" + rx + "_" + rz + ".webp?v=" + hash))
                .timeout(Duration.ofSeconds(20)).build();
        fetching.put(file, fetch(request));
        overviewFetching.put(file, key);
    }

    /** Schreibt erst daneben und verschiebt dann: Wer gleichzeitig liest, sieht nie eine halbe Datei. */
    static void write(Path file, byte[] data) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(temp, data);
        SafeFile.replace(temp, file);
    }
}
