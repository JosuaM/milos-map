package io.github.josuam.milosmap.gallery;

import static io.github.josuam.milosmap.MilosMapClient.LOG;
import static io.github.josuam.milosmap.MilosMapClient.chat;
import static io.github.josuam.milosmap.MilosMapClient.rendering;
import static io.github.josuam.milosmap.MilosMapClient.renderProgress;
import static io.github.josuam.milosmap.MilosMapClient.renderStarted;
import static io.github.josuam.milosmap.MilosMapClient.renderStatus;
import static io.github.josuam.milosmap.MilosMapClient.renderFailed;
import static io.github.josuam.milosmap.MilosMapClient.lastExport;
import static io.github.josuam.milosmap.MilosMapClient.renderCancelled;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.capture.XaeroTables;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.share.Diagnostics;
import java.nio.file.Path;
import java.time.LocalDateTime;
import net.minecraft.network.chat.Component;

/** Der Auftrag, ein Rechteck der Karte als großes Bild zu speichern, und die Zeile über seinen Stand. */
public final class ImageExport {
    private ImageExport() {}

    /** Seconds the running job still needs, or -1 while that cannot be told yet. */
    static long remainingSeconds() {
        double done = renderProgress;
        long passed = System.currentTimeMillis() - renderStarted;
        if (!rendering || done < 0.02 || passed < 1500) return -1;
        return Math.max(1, Math.round(passed * (1 - done) / done / 1000));
    }

    static String duration(long seconds) {
        return seconds < 60 ? seconds + " s" : seconds < 3600 ? seconds / 60 + " min " + seconds % 60 + " s" : seconds / 3600 + " h " + seconds % 3600 / 60 + " min";
    }

    /** Ab wann eine fertige Statusmeldung nicht mehr gezeigt wird, und welche zuletzt gezählt hat. */
    private static long statusFade;
    private static Component statusSeen = Component.empty();

    /** "Rendering: 40 % · about 2 min left" or the result of the last job. */
    public static Component renderLine() {
        if (!rendering) {
            // Die Vorbereitung dauert Minuten: so lange bleibt ihr Stand stehen.
            if (XaeroTables.preparing()) return Component.translatable("milos_map.xaero.preparing");
            // Eine fertige Meldung bleibt nicht für immer stehen, auch wenn noch etwas im Hintergrund läuft.
            if (renderStatus != statusSeen) {
                statusSeen = renderStatus;
                statusFade = System.currentTimeMillis() + 12_000;
            }
            return System.currentTimeMillis() > statusFade ? Component.empty() : renderStatus;
        }
        statusSeen = Component.empty();
        long left = remainingSeconds();
        int percent = (int) (renderProgress * 100);
        return left < 0 ? Component.translatable("milos_map.status.rendering", percent)
                : Component.translatable("milos_map.status.rendering_eta", percent, duration(left));
    }

    private static Component describe(ImageRenderer.Problem problem) {
        return Component.translatable(problem.key(), problem.args());
    }

    private static long megabytes(long bytes) { return bytes / 1024 / 1024; }

    /** Starts the image job in the background. The game reports the result in chat. */
    public static void start(ImageRenderer.Request request) {
        start(request, SharedMap.shown(Names.fixed(MilosMapClient.viewedLayer()))); // der Regler darf weiterwandern, das Bild bleibt auf dieser Höhe
    }

    private static void start(ImageRenderer.Request request, String layer) {
        MapStore s = MilosMapClient.store();
        if (s == null) return;
        if (rendering) { chat(Component.translatable("milos_map.msg.already_rendering")); return; }
        ImageRenderer.Problem problem = ImageRenderer.check(request);
        if (problem != null) {
            Component text = describe(problem);
            chat(Component.translatable("milos_map.msg.prefixed", text));
            renderStatus = text;
            renderFailed = true;
            return;
        }
        String world = MilosMapClient.worldKey();
        String label = Settings.name;
        String name = Names.fileName(label, world, layer, request, LocalDateTime.now());
        Path target = MilosMapClient.exportFolder().resolve(name);
        rendering = true;
        renderCancelled = false;
        renderFailed = false;
        renderProgress = 0;
        renderStarted = System.currentTimeMillis();
        renderStatus = Component.translatable("milos_map.status.starting");
        Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("milosmap-image").start(() -> {
            try {
                s.saveAll();
                ImageRenderer.Result result = ImageRenderer.render(s, layer, request, target, new ImageRenderer.Progress() {
                    @Override public void report(double fraction) { renderProgress = fraction; }
                    @Override public boolean cancelled() { return renderCancelled; }
                }, label, world);
                Previews.write(s, layer, request, result.image());
                long took = System.currentTimeMillis() - renderStarted;
                // Für die Beispiele zur Dauer: so schnell ist dieser Rechner.
                if (took > 1500) Settings.setOption("render.rate", Long.toString(result.pixelWidth() * result.pixelHeight() * 1000L / took));
                lastExport = result.image();
                renderStatus = Component.translatable("milos_map.status.done", result.image().getFileName().toString(),
                        result.pixelWidth(), result.pixelHeight(), megabytes(result.bytes()));
                chat(Component.translatable("milos_map.msg.done", result.pixelWidth(), result.pixelHeight(),
                        megabytes(result.bytes()), result.image().getFileName().toString()));
            } catch (ImageRenderer.CancelledException ex) {
                renderFailed = true;
                renderStatus = Component.translatable("milos_map.status.cancelled");
            } catch (Exception | OutOfMemoryError ex) {
                Diagnostics.note("RENDER_FAILED");
                Component reason = ex instanceof OutOfMemoryError
                        ? Component.translatable("milos_map.problem.out_of_memory")
                        : Component.literal(String.valueOf(ex.getMessage()));
                renderFailed = true;
                renderStatus = Component.translatable("milos_map.status.failed", reason);
                chat(Component.translatable("milos_map.msg.failed", reason));
                LOG.warn("Image render failed", ex);
            } finally {
                rendering = false;
            }
        });
    }
}
