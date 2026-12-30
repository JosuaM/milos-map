package io.github.josuam.milosmap.gallery;

import io.github.josuam.milosmap.share.core.Edition;
import java.util.concurrent.CompletableFuture;
import java.nio.file.Path;
import java.nio.file.Files;
import io.github.josuam.milosmap.Compat;
import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapimage.GpuImage;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.waypoints.Symbols;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Line;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Die Bilder einer Aufgabe, groß über der Karte: eines nach dem anderen, vom Kartenserver geholt ({@code /<karte>/blobs/<id>})
 * mit der Anmeldung der Karte. Geschlossen ist man wieder auf der Karte.
 *
 * <p>Ein Eintrag ist eine Blob-Id, {@code file:<Pfad>} (ein eigenes Foto) oder {@code web:<Pfad>} (ein Bild der Webseite).
 */
public final class PictureViewScreen extends CompatScreen {
    /** Ein Knopf unter dem Bild; {@code confirm}: erst der zweite Klick zählt. */
    public record Tool(Component label, boolean confirm, Runnable run) {}

    private static final int MOST_BYTES = 1 << 20, MOST_SIDE = 2048, MOST_OWN = 40 << 20;
    /** Mehr Bildpunkte wird nicht entpackt: ein kleines PNG kann riesig sein und den Speicher des Spiels sprengen. */
    private static final long MOST_PIXELS = 4096L * 4096;

    private final Screen back;
    private final List<String> ids;
    private int index;
    private GpuImage image;
    private int imageWidth, imageHeight;
    private boolean failed;
    /** Zählt jedes Laden: eine späte Antwort zum vorigen Bild wird verworfen. */
    private int asked;
    private boolean removed;
    private final Function<PictureViewScreen, List<Tool>> tools;
    /** Die Datei hinter dem gezeigten Bild, wie sie kam: zum Speichern. */
    private byte[] raw;
    private Component note;
    private boolean noteBad;
    /** Welcher Knopf auf seine Bestätigung wartet. */
    private int sure = -1;

    public PictureViewScreen(Screen back, List<String> ids) {
        this(back, ids, null);
    }

    public PictureViewScreen(Screen back, List<String> ids, Function<PictureViewScreen, List<Tool>> tools) {
        super(Component.translatable("milosmap_tasks.pictures.title"));
        this.back = back;
        this.ids = ids;
        this.tools = tools;
        load();
    }

    /** Der gezeigte Eintrag. */
    public String picture() {
        return ids.get(index);
    }

    /** Die Bytes des gezeigten Bildes; {@code null}, solange es lädt. */
    public byte[] raw() {
        return raw;
    }

    /** Eine Zeile über den Knöpfen; dabei werden die Knöpfe neu aufgebaut. */
    public void note(Component words, boolean bad) {
        note = words;
        noteBad = bad;
        refresh();
    }

    private void refresh() {
        if (tools != null && Minecraft.getInstance().gui.screen() == this) rebuildWidgets();
    }

    @Override
    protected void init() {
        if (removed) { // wieder geöffnet: das Bild war freigegeben
            removed = false;
            load();
        }
        int y = height - 26, gap = 4;
        List<Tool> more = tools == null ? List.of() : tools.apply(this);
        boolean several = ids.size() > 1;
        // Alle in einer Reihe; wird es eng, teilen sich die Knöpfe zwischen den Pfeilen den Platz.
        int arrows = several ? 2 * (24 + gap) : 0, done = 80, widest = 0;
        for (Tool tool : more) widest = Math.max(widest, font.width(tool.label()) + 16);
        int each = Math.max(done, widest);
        int count = more.size() + 1;
        each = Math.min(each, (width - 8 - arrows - (count - 1) * gap) / count);
        int x = (width - (arrows + count * each + (count - 1) * gap)) / 2;
        if (several) {
            addRenderableWidget(Button.builder(Component.literal("<"), b -> step(-1)).bounds(x, y, 24, 20).build());
            x += 24 + gap;
        }
        for (int i = 0; i < more.size(); i++) {
            Tool tool = more.get(i);
            int n = i;
            Component label = sure == n ? Component.translatable("milosmap_photos.sure") : tool.label();
            Button button = Button.builder(label, b -> {
                if (tool.confirm() && sure != n) {
                    sure = n;
                    rebuildWidgets();
                    return;
                }
                sure = -1;
                tool.run().run();
            }).bounds(x, y, each, 20).build();
            button.active = tool.run() != null;
            addRenderableWidget(button);
            x += each + gap;
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(x, y, each, 20).build());
        x += each + gap;
        if (several) addRenderableWidget(Button.builder(Component.literal(">"), b -> step(1)).bounds(x, y, 24, 20).build());
    }

    /** Ob gerade ein Bild zu sehen ist (für den Spieltest). */
    public boolean loaded() {
        return image != null;
    }

    private void step(int by) {
        index = Math.floorMod(index + by, ids.size());
        note = null;
        sure = -1;
        load();
        refresh();
    }

    private void load() {
        release();
        failed = false;
        raw = null;
        int mine = ++asked;
        String id = ids.get(index);
        if (id.startsWith("file:")) {
            Path file = Path.of(id.substring(5));
            CompletableFuture.supplyAsync(() -> {
                try {
                    return Files.size(file) <= MOST_OWN ? read(Files.readAllBytes(file)) : null;
                } catch (IOException e) {
                    return null;
                }
            }).whenComplete((picture, error) -> Minecraft.getInstance().execute(() -> show(mine, picture)));
            return;
        }
        if (id.startsWith("web:")) {
            URI address = Symbols.site(id.substring(4));
            if (address == null) failed = true;
            else {
                fetch(mine, HttpRequest.newBuilder(address), 4 * MOST_BYTES);
            }
            return;
        }
        Members.Access access = Members.access();
        Line line = Line.parse(ShareConfig.line);
        if (access == null || line == null || !id.matches("[a-z0-9_-]{1,60}")) {
            failed = true;
            return;
        }
        fetch(mine, HttpRequest.newBuilder(line.forMap(access.map()).action("blobs/" + id))
                .header("Authorization", "Bearer " + access.token()), MOST_BYTES);
    }

    private void fetch(int mine, HttpRequest.Builder request, int most) {
        HttpClient client = Edition.client().connectTimeout(Duration.ofSeconds(10)).build();
        client.sendAsync(request.timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofByteArray())
                .thenApplyAsync(response -> response.statusCode() == 200 && response.body().length <= most ? read(response.body()) : null)
                .whenComplete((picture, error) -> Minecraft.getInstance().execute(() -> {
                    client.close();
                    show(mine, picture);
                }));
    }

    private record Loaded(BufferedImage picture, byte[] data) {}

    private static Loaded read(byte[] data) {
        BufferedImage picture = decode(data);
        return picture == null ? null : new Loaded(picture, data);
    }

    private void show(int mine, Loaded loaded) {
        if (mine != asked) return;
        if (loaded == null) {
            failed = true;
            return;
        }
        BufferedImage picture = loaded.picture();
        raw = loaded.data();
        imageWidth = picture.getWidth();
        imageHeight = picture.getHeight();
        Identifier name = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "task_picture/" + mine + "_" + index);
        image = GpuImage.smooth(name, MilosMapClient.MOD_ID + " task picture", imageWidth, imageHeight,
                picture.getRGB(0, 0, imageWidth, imageHeight, null, 0, imageWidth));
        refresh();
    }

    /** Höchstens {@link #MOST_SIDE} Punkte je Seite; {@code null}: kein Bild. */
    private static BufferedImage decode(byte[] data) {
        try {
            BufferedImage source;
            try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
                if (!readers.hasNext()) return null;
                ImageReader reader = readers.next();
                try {
                    reader.setInput(in, true, true);
                    if ((long) reader.getWidth(0) * reader.getHeight(0) > MOST_PIXELS) return null;
                    source = reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            double scale = Math.min(1, MOST_SIDE / (double) Math.max(source.getWidth(), source.getHeight()));
            int w = Math.max(1, (int) (source.getWidth() * scale)), h = Math.max(1, (int) (source.getHeight() * scale));
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, w, h, null);
            g.dispose();
            return out;
        } catch (IOException | RuntimeException e) {
            MilosMapClient.LOG.warn("Could not read a task picture", e);
            return null;
        }
    }

    private void release() {
        if (image != null) image.close();
        image = null;
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(0, 0, width, height, 0xE00E1216);
        if (image != null) {
            double fit = Math.min((width - 20.0) / imageWidth, (height - 50.0) / imageHeight);
            int w = (int) (imageWidth * fit), h = (int) (imageHeight * fit);
            Compat.blit(g, image.id, (width - w) / 2, 10 + (height - 50 - h) / 2, w, h, imageWidth, imageHeight);
        } else {
            g.centeredText(font, Component.translatable(failed ? "milosmap_tasks.pictures.failed" : "milosmap_tasks.pictures.loading"), width / 2,
                    height / 2 - 4, failed ? GuiStyle.BAD : GuiStyle.MUTED);
        }
        if (note != null) g.centeredText(font, note, width / 2, height - 37, noteBad ? GuiStyle.BAD : GuiStyle.WHITE);
        else if (ids.size() > 1) g.centeredText(font, (index + 1) + " / " + ids.size(), width / 2, height - 37, GuiStyle.MUTED);
        drawWidgets(g);
    }

    /** Auch wenn ein anderes Fenster dieses verdrängt (Tod, Weltwechsel): das Bild gibt seinen Grafikspeicher zurück. */
    @Override
    public void removed() {
        removed = true;
        asked++;
        release();
        super.removed();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
