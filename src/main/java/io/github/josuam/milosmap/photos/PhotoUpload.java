package io.github.josuam.milosmap.photos;

import io.github.josuam.milosmap.share.core.Edition;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Line;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Lädt einen Screenshot als Bild zum Kartenserver. Nur aufrufen, wenn der Spieler dem zugestimmt hat. */
final class PhotoUpload {
    private PhotoUpload() {}

    static void upload(Path file, Consumer<String> done, Consumer<Component> failed) {
        Minecraft mc = Minecraft.getInstance();
        CompletableFuture.supplyAsync(() -> {
            try {
                var image = ImageIO.read(file.toFile());
                return image == null ? null : PhotoImages.jpeg(image);
            } catch (IOException e) {
                return null;
            }
        }).whenComplete((bytes, error) -> mc.execute(() -> {
            if (bytes == null) failed.accept(Component.translatable("milosmap_photos.unreadable"));
            else offer(bytes, done, failed);
        }));
    }

    private static void offer(byte[] bytes, Consumer<String> done, Consumer<Component> failed) {
        JsonObject request = Requests.request("blob_anbieten", null);
        JsonObject data = new JsonObject();
        data.addProperty("zweck", "foto");
        data.addProperty("mime", "image/jpeg");
        data.addProperty("bytes", bytes.length);
        try {
            data.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        request.addProperty("typ", "foto");
        request.add("daten", data);
        Requests.send(request, answer -> send(bytes, answer.get("uploadToken").getAsString(), done, failed), failed);
    }

    private static void send(byte[] bytes, String token, Consumer<String> done, Consumer<Component> failed) {
        Members.Access access = Members.access();
        Line line = Line.parse(ShareConfig.line);
        if (access == null || line == null) {
            failed.accept(Component.translatable("milosmap_inbox.error.nicht_verbunden"));
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        HttpClient client = Edition.client().connectTimeout(Duration.ofSeconds(10)).build();
        client.sendAsync(HttpRequest.newBuilder(line.forMap(access.map()).action("blobs")).timeout(Duration.ofSeconds(60))
                        .header("Authorization", "Bearer " + token).header("Content-Type", "image/jpeg")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.ofString())
                .whenComplete((response, error) -> mc.execute(() -> {
                    client.shutdown(); // close() würde auf dem Spielthread warten
                    try {
                        if (response != null && response.statusCode() == 200) {
                            done.accept(JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("blob").get("id").getAsString());
                            return;
                        }
                    } catch (RuntimeException e) {
                        MilosMapClient.LOG.warn("Unreadable answer to a picture: {}", e.toString());
                    }
                    failed.accept(Component.translatable("milosmap_photos.failed"));
                }));
    }
}
