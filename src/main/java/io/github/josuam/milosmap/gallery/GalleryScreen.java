package io.github.josuam.milosmap.gallery;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.Wheel;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.photos.PhotoFeature;
import io.github.josuam.milosmap.photos.PhotoStore;
import io.github.josuam.milosmap.share.ShareClient;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Everything you have rendered: the list on the left, the picture in the middle (drag to move, scroll to zoom), details on the
 * right. The details can be hidden, and the picture can fill the whole screen.
 * „Webseite“ zeigt statt der eigenen Bilder die Projekte von der Webseite der verbundenen Karte ({@link WebGallery}); was
 * angesehen wird, liegt als PNG in {@code exports/.web}. Um die Bilder herum scheint die Welt durch.
 */
public final class GalleryScreen extends CompatScreen {
    private final Wheel wheel = new Wheel();
    private static final int LIST_WIDTH = 130, INFO_WIDTH = 140, ROW = 34, TOP = 26;
    private static final ExecutorService LOADER = daemon("milosmap-gallery"), THUMBS = daemon("milosmap-thumbs");

    private static ExecutorService daemon(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    private static boolean showInfo = !"off".equals(Settings.option("gallery.info", "on"));

    private final Screen parent;
    /** Only one picture: the current state of an area. */
    private final boolean single;
    private final String heading;
    private List<Path> images = new ArrayList<>();
    private final Map<Path, Facts> facts = new HashMap<>();
    /** Welche Einträge eigene Screenshots sind (Fotos auf der Karte); alle anderen sind gerenderte Kartenbilder. */
    private final Map<Path, PhotoStore.Photo> shots = new HashMap<>();
    private final Map<Path, GuiImage> thumbs = new HashMap<>();
    private final Set<Path> thumbsAsked = new HashSet<>();
    private int selected, scroll;
    private boolean full, closed;

    private GuiImage picture, detail;
    private int sourceWidth, sourceHeight;
    private String problem = "";
    private boolean loading;
    private JsonObject info = new JsonObject();
    /** Screen pixels per image pixel, and the image pixel in the middle of the view. */
    private double zoom, centerX, centerY;
    private boolean fitted, dragging;
    /** The part of the image the sharp detail shows: x, y, width, height. */
    private int[] detailArea;
    private long viewChanged;
    private int generation;

    /** Nur für den Spieltest: eine Webseite auf diesem Rechner. */
    public static URI sourceForTest;
    /** Die Webseite: ihre Adresse ({@code null}: der Kartenserver nennt keine), ob sie gezeigt wird und was schon gelesen ist. */
    private URI source;
    private boolean web;
    private List<WebGallery.Album> albums;
    private WebGallery.Album album;
    private boolean reading;
    private final Map<Path, URI> remote = new ConcurrentHashMap<>(), remoteSmall = new ConcurrentHashMap<>();

    public GalleryScreen(Screen parent) {
        this(parent, false, "");
    }

    private GalleryScreen(Screen parent, boolean single, String heading) {
        super(Component.translatable("milos_map.gallery.title"));
        this.parent = parent;
        this.single = single;
        this.heading = heading;
    }

    /** Draws the current state of an area in the background and shows it. */
    public static GalleryScreen current(Screen parent, String name, MapStore store, String layer, ImageRenderer.Request request, Path target) {
        GalleryScreen screen = new GalleryScreen(parent, true, name);
        screen.images = new ArrayList<>(List.of(target));
        screen.loading = true;
        Minecraft mc = Minecraft.getInstance();
        LOADER.submit(() -> {
            try {
                store.saveAll();
                ImageRenderer.render(store, layer, request, target, null);
                // The preview of an earlier look at another area is outdated.
                Files.deleteIfExists(Previews.file(target));
                mc.execute(() -> { if (!screen.closed) screen.open(0); });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                MilosMapClient.LOG.warn("Could not draw the current state", e);
                mc.execute(() -> { screen.loading = false; screen.problem = String.valueOf(e.getMessage()); });
            }
        });
        return screen;
    }

    @Override
    protected void init() {
        boolean back = closed;
        closed = false;
        // Reopened after another screen (link question): the pictures were given back and are loaded again.
        if (back && !images.isEmpty()) open(selected);
        source = single ? null : sourceForTest != null ? sourceForTest : WebGallery.sourceOf(ShareClient.mapAbout());
        if (source == null) web = false;
        if (!single && !web && images.isEmpty()) {
            images = mine();
            if (!images.isEmpty()) open(0);
        }
        if (full) return;
        int x = width - 4;
        x -= 50;
        button(Component.translatable("milos_map.gallery.back"), x, 48, b -> onClose());
        x -= 70;
        button(Component.translatable("milos_map.gallery.full"), x, 68, b -> setFull(true));
        x -= 54;
        button(Component.translatable("milos_map.gallery.info"), x, 52, b -> { toggleInfo(); });
        x -= 76;
        if (web) {
            button(Component.translatable("milos_map.gallery.mine"), x, 74, b -> showWeb(false));
        } else {
            button(Component.translatable("milos_map.button.folder"), x, 74, b -> MilosMapClient.openExportFolder());
            if (source != null) {
                x -= 76;
                button(Component.translatable("milos_map.gallery.web"), x, 74, b -> showWeb(true));
            }
        }
    }

    /** Zwischen den eigenen Bildern und den Projekten der Webseite wechseln. */
    public void showWeb(boolean on) {
        web = on;
        album = null;
        leavePictures();
        if (on && albums == null) read();
        rebuildWidgets();
    }

    private void leavePictures() {
        generation++;
        dropPicture();
        images = new ArrayList<>();
        shots.clear();
        selected = scroll = 0;
        loading = false;
        problem = "";
        info = new JsonObject();
    }

    /** Die Alben frisch von der Webseite lesen. */
    private void read() {
        if (reading) return;
        reading = true;
        URI from = source;
        Minecraft mc = Minecraft.getInstance();
        LOADER.submit(() -> {
            try {
                List<WebGallery.Album> found = WebGallery.load(from);
                mc.execute(() -> { reading = false; albums = found; });
            } catch (IOException | RuntimeException e) {
                MilosMapClient.LOG.warn("Cannot read the gallery of the website: {}", e.toString());
                mc.execute(() -> { reading = false; if (web) problem = Component.translatable("milos_map.gallery.web_failed").getString(); });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static Path cached(WebGallery.Album album, int index) {
        return MilosMapClient.exportFolder().resolve(".web").resolve(album.id()).resolve((index + 1) + ".png");
    }

    private Path remember(WebGallery.Album of, int index) {
        Path file = cached(of, index);
        remote.put(file, of.pictures().get(index));
        remoteSmall.put(file, of.previews().get(index));
        return file;
    }

    private void openAlbum(WebGallery.Album chosen) {
        leavePictures();
        album = chosen;
        for (int i = 0; i < chosen.pictures().size(); i++) images.add(remember(chosen, i));
        if (!images.isEmpty()) open(0);
    }

    private void button(Component label, int x, int w, Button.OnPress action) {
        addRenderableWidget(Button.builder(label, action).bounds(x, 3, w, 20).build());
    }

    private void setFull(boolean on) {
        full = on;
        fitted = false;
        rebuildWidgets();
    }

    /** Die eigenen Bilder: Kartenbilder aus dem Exportordner und die Screenshots, die als Foto auf der Karte sind; Neues zuerst. */
    private List<Path> mine() {
        shots.clear();
        for (PhotoStore.Photo photo : PhotoFeature.photos()) {
            Path file = Path.of(photo.file());
            // An mehreren Stellen (Marke und eigenes Foto) steht es trotzdem nur einmal; „geteilt“ gewinnt.
            if (Files.isRegularFile(file)) shots.merge(file, photo, (a, b) -> a.local() ? b : a);
        }
        facts.clear();
        List<Path> result = list(MilosMapClient.exportFolder());
        result.addAll(shots.keySet());
        result.sort(Comparator.comparingLong((Path p) -> facts(p).modified()).reversed());
        return result;
    }

    /** Datum und Größe einer Datei: einmal gefragt, nicht in jedem Bild und bei jedem Vergleich. */
    private record Facts(long modified, long size) {}

    private Facts facts(Path file) {
        return facts.computeIfAbsent(file, p -> new Facts(p.toFile().lastModified(), p.toFile().length()));
    }

    /** The images in the folder, unsorted. */
    private static List<Path> list(Path folder) {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(folder)) return result;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png") && Files.isRegularFile(p)) result.add(p);
            }
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not list the images", e);
        }
        return result;
    }

    private void open(int index) {
        selected = index;
        int gen = ++generation;
        dropPicture();
        problem = "";
        loading = true;
        fitted = false;
        Path image = images.get(index);
        info = readInfo(image);
        Minecraft mc = Minecraft.getInstance();
        URI address = remote.get(image);
        LOADER.submit(() -> {
            try {
                if (address != null) WebGallery.fetch(address, image);
                Previews.Pixels p = Previews.preview(image);
                mc.execute(() -> {
                    if (gen != generation || closed) return;
                    picture = new GuiImage(p);
                    sourceWidth = p.sourceWidth();
                    sourceHeight = p.sourceHeight();
                    loading = false;
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                MilosMapClient.LOG.warn("Could not show {}", image.getFileName(), e);
                mc.execute(() -> { if (gen == generation) { loading = false; problem = String.valueOf(e.getMessage()); } });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static JsonObject readInfo(Path image) {
        Path file = image.resolveSibling(image.getFileName().toString().replaceAll("\\.png$", "") + ".json");
        try {
            if (Files.isRegularFile(file)) return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            MilosMapClient.LOG.debug("No details for {}", image.getFileName(), e);
        }
        return new JsonObject();
    }

    private void dropPicture() {
        if (picture != null) picture.close();
        if (detail != null) detail.close();
        picture = null;
        detail = null;
        detailArea = null;
    }

    private void toggleInfo() {
        showInfo = !showInfo;
        Settings.setOption("gallery.info", showInfo ? "on" : "off");
        fitted = false;
    }

    private int viewLeft() { return full || single ? 0 : LIST_WIDTH; }

    private int viewTop() { return full ? 0 : TOP; }

    private int viewRight() { return full || !showInfo ? width : width - INFO_WIDTH; }

    private double screenX(double px) { return (viewLeft() + viewRight()) / 2.0 + (px - centerX) * zoom; }

    private double screenY(double py) { return (viewTop() + height) / 2.0 + (py - centerY) * zoom; }

    private double fitZoom() {
        return Math.min((viewRight() - viewLeft()) / (double) sourceWidth, (height - viewTop()) / (double) sourceHeight);
    }

    /** Zoomed in beyond what the preview holds: read the visible part of the image itself, once the view rests. */
    private void loadDetail() {
        double previewScale = picture.width / (double) sourceWidth;
        if (zoom <= previewScale * 1.3 || System.currentTimeMillis() - viewChanged < 350 || loading) return;
        int x = (int) Math.max(0, centerX - (viewRight() - viewLeft()) / 2.0 / zoom), y = (int) Math.max(0, centerY - (height - viewTop()) / 2.0 / zoom);
        int w = (int) Math.min(sourceWidth - x, (viewRight() - viewLeft()) / zoom + 2), h = (int) Math.min(sourceHeight - y, (height - viewTop()) / zoom + 2);
        if (w <= 0 || h <= 0) return;
        if (detailArea != null && detailArea[0] == x && detailArea[1] == y && detailArea[2] == w && detailArea[3] == h) return;
        int[] area = {x, y, w, h};
        loading = true;
        int gen = generation;
        Path image = images.get(selected);
        Minecraft mc = Minecraft.getInstance();
        LOADER.submit(() -> {
            try {
                Previews.Pixels p = Previews.read(image, x, y, w, h, Previews.SIDE);
                mc.execute(() -> {
                    if (gen != generation || closed) return;
                    if (detail != null) detail.close();
                    detail = new GuiImage(p);
                    detailArea = area;
                    loading = false;
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                MilosMapClient.LOG.warn("Could not read a part of {}", image.getFileName(), e);
                mc.execute(() -> {
                    if (gen != generation || closed) return;
                    // Dieselbe Ansicht nicht in jedem Bild neu versuchen: erst wieder, wenn sie sich ändert.
                    if (detail != null) detail.close();
                    detail = null;
                    detailArea = area;
                    loading = false;
                });
            }
        });
    }

    /** So groß wird ein Vorschaubild der Liste gelesen und dann verkleinert. */
    private static final int THUMB_READ = 512, THUMB_SIDE = 128;

    private GuiImage thumbnail(Path image) {
        GuiImage t = thumbs.get(image);
        if (t == null && thumbsAsked.add(image)) {
            Minecraft mc = Minecraft.getInstance();
            THUMBS.submit(() -> {
                if (closed) return;
                try {
                    URI address = remoteSmall.get(image);
                    Path small = image;
                    if (address != null) {
                        // Für die Liste genügt die kleine Vorschau der Webseite.
                        small = image.resolveSibling(".small").resolve(image.getFileName().toString());
                        WebGallery.fetch(address, small);
                    } else {
                        Previews.preview(image);
                        if (Files.isRegularFile(Previews.file(image))) small = Previews.file(image);
                    }
                    // Groß lesen und gemittelt verkleinern: Nur Bildpunkte zu überspringen sähe grob und flimmrig aus.
                    Previews.Pixels p = Previews.smooth(Previews.read(small, 0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE, THUMB_READ), THUMB_SIDE);
                    mc.execute(() -> {
                        if (closed) return;
                        // Nach einem Wiederöffnen kann ein Vorschaubild doppelt ankommen: das alte freigeben.
                        GuiImage old = thumbs.put(image, new GuiImage(p));
                        if (old != null) old.close();
                    });
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    MilosMapClient.LOG.debug("No thumbnail for {}", image.getFileName(), e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        return t;
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseXNow, int mouseYNow) {
        // Nur die Bildansicht über den ganzen Schirm ist deckend; sonst scheint die Welt durch.
        g.fill(0, 0, width, height, full ? 0xFF0E1216 : 0x900E1216);
        int left = viewLeft(), top = viewTop(), right = viewRight();
        g.enableScissor(left, top, right, height);
        if (picture != null) {
            if (!fitted) {
                zoom = fitZoom();
                centerX = sourceWidth / 2.0;
                centerY = sourceHeight / 2.0;
                fitted = true;
            }
            int x0 = (int) Math.round(screenX(0)), y0 = (int) Math.round(screenY(0));
            picture.draw(g, x0, y0, (int) Math.round(screenX(sourceWidth)) - x0, (int) Math.round(screenY(sourceHeight)) - y0);
            if (detail != null && detailArea != null && zoom > picture.width / (double) sourceWidth * 1.3) {
                int dx = (int) Math.round(screenX(detailArea[0])), dy = (int) Math.round(screenY(detailArea[1]));
                detail.draw(g, dx, dy, (int) Math.round(screenX(detailArea[0] + detailArea[2])) - dx,
                        (int) Math.round(screenY(detailArea[1] + detailArea[3])) - dy);
            }
            loadDetail();
        }
        String note = !problem.isEmpty() ? problem : loading ? Component.translatable("milos_map.gallery.loading").getString()
                : web && album == null ? albums == null ? Component.translatable("milos_map.gallery.loading").getString()
                        : Component.translatable("milos_map.gallery.choose").getString()
                : images.isEmpty() ? Component.translatable("milos_map.gallery.empty").getString() : "";
        if (!note.isEmpty()) g.centeredText(font, note, (left + right) / 2, picture == null ? height / 2 : height - 12, 0xFFFFD060);
        g.disableScissor();
        if (!full) {
            if (!single) drawList(g);
            if (showInfo) drawInfo(g);
            g.fill(0, 0, width, TOP, 0x90101820);
            String headline = single ? Component.translatable("milos_map.gallery.current", heading).getString()
                    : web ? album != null ? album.title() : Component.translatable("milos_map.gallery.web").getString()
                    : title.getString() + " (" + images.size() + ")";
            g.text(font, font.plainSubstrByWidth(headline, Math.max(0, width - 338)), 6, 9, 0xFFFFFFFF);
        }
        drawWidgets(g);
    }

    /** Zeilen der Liste: in der Webseite erst die Alben, in einem Album oben „‹ Alben“ und dann seine Bilder. */
    private int rows() {
        if (!web) return images.size();
        if (album == null) return albums == null ? 0 : albums.size();
        return images.size() + 1;
    }

    private void drawList(GuiGraphicsExtractor g) {
        g.fill(0, TOP, LIST_WIDTH, height, 0x90141B22);
        g.enableScissor(0, TOP, LIST_WIDTH, height);
        for (int i = scroll; i < rows() && TOP + (i - scroll) * ROW < height; i++) {
            int y = TOP + (i - scroll) * ROW;
            if (web && album == null) {
                WebGallery.Album a = albums.get(i);
                if (!a.pictures().isEmpty()) thumb(g, remember(a, 0), y);
                g.text(font, font.plainSubstrByWidth(a.title(), LIST_WIDTH - 40), 36, y + 6, 0xFFFFFFFF);
                g.text(font, font.plainSubstrByWidth(a.date(), LIST_WIDTH - 40), 36, y + 18, 0xFF9FB0C0);
                continue;
            }
            int index = web ? i - 1 : i;
            if (index < 0) {
                g.text(font, Component.translatable("milos_map.gallery.albums"), 8, y + 12, 0xFFFFFFFF);
                continue;
            }
            if (index == selected) g.fill(0, y, LIST_WIDTH, y + ROW, 0xC02A3A4A);
            Path image = images.get(index);
            thumb(g, image, y);
            if (web) {
                g.text(font, Component.translatable("milos_map.gallery.picture", index + 1), 36, y + 12, 0xFFFFFFFF);
                continue;
            }
            PhotoStore.Photo shot = shots.get(image);
            String file = image.getFileName().toString();
            String name = shot != null ? shot.x() + " " + shot.y() + " " + shot.z()
                    : file.contains("__") ? file.substring(0, file.indexOf("__")) : file;
            g.text(font, Component.translatable(shot != null ? "milos_map.gallery.screenshot" : "milos_map.gallery.rendered"), 36, y + 3,
                    shot != null ? GuiStyle.ACCENT : 0xFF7FD0FF);
            g.text(font, font.plainSubstrByWidth(name, LIST_WIDTH - 40), 36, y + 13, 0xFFFFFFFF);
            g.text(font, MilosMapClient.clock(facts(image).modified() / 1000), 36, y + 23, 0xFF9FB0C0);
        }
        g.disableScissor();
    }

    private void thumb(GuiGraphicsExtractor g, Path image, int y) {
        GuiImage t = thumbnail(image);
        if (t == null) return;
        int w = t.width >= t.height ? 30 : Math.max(1, 30 * t.width / t.height);
        int h = t.height >= t.width ? 30 : Math.max(1, 30 * t.height / t.width);
        t.draw(g, 2 + (30 - w) / 2, y + 2 + (30 - h) / 2, w, h);
    }

    private String value(String key) {
        return info.has(key) && info.get(key).isJsonPrimitive() ? info.get(key).getAsString() : "";
    }

    private void drawInfo(GuiGraphicsExtractor g) {
        int x = width - INFO_WIDTH;
        g.fill(x, TOP, width, height, 0x90141B22);
        if (images.isEmpty()) return;
        Path image = images.get(selected);
        List<Component> lines = new ArrayList<>();
        if (web && album != null) {
            for (String words : new String[] {album.title(), album.date(), album.text()}) if (!words.isEmpty()) lines.add(Component.literal(words));
        }
        PhotoStore.Photo shot = shots.get(image);
        if (!single && !web) {
            lines.add(Component.translatable(shot != null ? "milos_map.gallery.screenshot" : "milos_map.gallery.rendered"));
            lines.add(Component.literal(image.getFileName().toString()));
        }
        if (shot != null) {
            GuiStyle.button(g, x + 7, height - 23, INFO_WIDTH - 14, 18, false, MilosMapClient.store() != null);
            g.centeredText(font, Component.translatable("milos_map.gallery.on_map").getString(), x + INFO_WIDTH / 2, height - 18, GuiStyle.WHITE);
            lines.add(Component.translatable("milos_map.gallery.spot", shot.x(), shot.y(), shot.z()));
            lines.add(Component.translatable(shot.local() ? "milos_map.gallery.private" : "milos_map.gallery.shared"));
        }
        if (picture != null) lines.add(Component.translatable("milos_map.gallery.pixels", sourceWidth, sourceHeight));
        if (info.has("x1")) {
            lines.add(Component.translatable("milos_map.gallery.area", value("x1"), value("x2"), value("z1"), value("z2")));
            lines.add(Component.translatable("milos_map.gallery.scale", value("pixelsPerBlock")));
            lines.add(Component.translatable("milos_map.gallery.where", value("layer"), value("world")));
            lines.add(Component.translatable("milos_map.gallery.unknown", value("unknownBlocks")));
        }
        if (!single && !web) {
            lines.add(Component.translatable("milos_map.gallery.size",
                    String.format(Locale.ROOT, "%.1f", facts(image).size() / 1_048_576.0)));
            lines.add(Component.translatable("milos_map.gallery.created", MilosMapClient.clock(facts(image).modified() / 1000)));
        }
        int y = TOP + 6;
        for (Component line : lines) {
            g.textWithWordWrap(font, line, x + 6, y, INFO_WIDTH - 12, 0xFFD0D8E0);
            y += font.wordWrapHeight(line, INFO_WIDTH - 12) + 4;
        }
        if (picture != null && (long) sourceWidth * sourceHeight > Previews.HUGE_PIXELS) {
            g.textWithWordWrap(font, Component.translatable("milos_map.gallery.huge"), x + 6, y + 4, INFO_WIDTH - 12, 0xFFFFB050);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (super.mouseClicked(e, doubleClick)) return true;
        if (e.button() == 0 && !full && showInfo && !images.isEmpty()
                && e.x() >= width - INFO_WIDTH + 7 && e.x() < width - 7 && e.y() >= height - 23 && e.y() < height - 5) {
            var photo = shots.get(images.get(selected));
            if (photo != null && MilosMapClient.store() != null) {
                var map = parent instanceof io.github.josuam.milosmap.mapscreen.MapScreen previous ? previous
                        : new io.github.josuam.milosmap.mapscreen.MapScreen();
                minecraft.setScreenAndShow(map);
                map.jumpTo(photo.dimension(), photo.x(), photo.z());
                return true;
            }
        }
        if (!full && e.y() < TOP) return false;
        if (!full && !single && e.x() < LIST_WIDTH) {
            int index = scroll + (int) (e.y() - TOP) / ROW;
            if (index >= 0 && index < rows()) {
                GuiStyle.clickSound();
                press(index);
            }
            return true;
        }
        if (doubleClick) { fitted = false; return true; } // double click: the whole picture again
        dragging = true;
        return true;
    }

    /** Ein Klick auf eine Zeile der Liste (auch für den Spieltest). */
    public void press(int row) {
        if (!web) {
            open(row);
        } else if (album == null) {
            openAlbum(albums.get(row));
        } else if (row == 0) {
            album = null;
            leavePictures();
        } else {
            open(row - 1);
        }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (dragging && zoom > 0) {
            centerX -= dx / zoom;
            centerY -= dy / zoom;
            viewChanged = System.currentTimeMillis();
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        dragging = false;
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (!full && !single && x < LIST_WIDTH) {
            scroll = Math.max(0, Math.min(Math.max(0, rows() - 1), scroll - wheel.steps(scrollY)));
            return true;
        }
        if (picture == null || scrollY == 0) return false;
        double before = zoom;
        zoom = Math.max(fitZoom() / 2, Math.min(16, zoom * Math.pow(1.25, scrollY)));
        double offsetX = x - (viewLeft() + viewRight()) / 2.0, offsetY = y - (viewTop() + height) / 2.0;
        centerX += offsetX / before - offsetX / zoom;
        centerY += offsetY / before - offsetY / zoom;
        viewChanged = System.currentTimeMillis();
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.isEscape() && full) { setFull(false); return true; }
        if (e.key() == InputConstants.KEY_F) { setFull(!full); return true; }
        if (e.key() == InputConstants.KEY_I) { toggleInfo(); return true; }
        return super.keyPressed(e);
    }

    @Override
    public void removed() {
        closed = true;
        generation++;
        dropPicture();
        thumbs.values().forEach(GuiImage::close);
        thumbs.clear();
        thumbsAsked.clear();
        loading = false;
        super.removed();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
