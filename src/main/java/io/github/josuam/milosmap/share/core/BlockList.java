package io.github.josuam.milosmap.share.core;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** The list of blocks the map server already has a picture of. */
final class BlockList {
    /** The block list of a map server as it was last fetched, with the server's mark for that version of it. */
    private record KnownBlocks(String address, String tag, Map<String, Integer> numbers) {}

    private static volatile KnownBlocks knownBlocks;

    private BlockList() {}

    /**
     * The blocks the map already has a picture of, as block name to number, from the address the map server names:
     * {@code {"ab": first number, "bloecke": [[name, flags], ...]}}. Without it (or if it cannot be read) every block is
     * introduced by name and colour and shows as a flat area on the map until the map knows it. Pictures never travel.
     * The list is kept while the game runs: a new connection only asks whether it has changed, and does without an answer.
     */
    static Map<String, Integer> fetch(HttpClient http, String address) throws InterruptedException {
        KnownBlocks kept = knownBlocks;
        if (kept != null && !kept.address().equals(address)) kept = null;
        Map<String, Integer> known = new HashMap<>();
        // HTTPS only; plain HTTP just on this PC, for trying a map server out.
        if (address == null || !(address.startsWith("https://") || address.startsWith("http://127.0.0.1:") || address.startsWith("http://localhost:"))) return known;
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(15));
            if (kept != null && !kept.tag().isEmpty()) request.header("If-None-Match", kept.tag());
            HttpResponse<byte[]> response = Web.get(http, request.build(), 8 << 20, 30);
            if (response.statusCode() != 200) return kept == null ? known : kept.numbers();
            NetStats.down(response.body().length);
            var file = JsonParser.parseString(new String(response.body(), StandardCharsets.UTF_8)).getAsJsonObject();
            int from = file.get("ab").getAsInt();
            var list = file.getAsJsonArray("bloecke");
            if (from < 1 || from + list.size() > Part.OWN_FROM) return known;
            for (int i = 0; i < list.size(); i++) known.putIfAbsent(list.get(i).getAsJsonArray().get(0).getAsString(), from + i);
            knownBlocks = new KnownBlocks(address, response.headers().firstValue("ETag").orElse(""), Map.copyOf(known));
        } catch (IOException | RuntimeException e) {
            if (kept != null) return kept.numbers();
            known.clear();
        }
        return known;
    }
}
