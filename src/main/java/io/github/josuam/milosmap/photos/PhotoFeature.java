package io.github.josuam.milosmap.photos;

import io.github.josuam.milosmap.Hud;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.gallery.PictureViewScreen;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.commands.Cmd;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapMenu;
import io.github.josuam.milosmap.feature.MapPoint;
import io.github.josuam.milosmap.feature.Heights;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.feature.TeamMessage;
import io.github.josuam.milosmap.inbox.Mail;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.Places;
import io.github.josuam.milosmap.waypoints.Points;
import io.github.josuam.milosmap.waypoints.Waypoints;
import io.github.josuam.milosmap.waypoints.SetStyles;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Fotos auf der Karte: Nach einem Screenshot fragt die Mod, ob er mit Standort und Blickrichtung in die Karte soll. Ohne
 * Zustimmung passiert nichts; geteilt wird nur, wenn der Spieler es sagt (oder „immer“ eingestellt hat und Fotos ohne
 * Prüfung hochladen darf). Die Mod sieht dafür nur in den eigenen Screenshot-Ordner. Was das Team dazu entscheidet, steht in
 * {@link PhotoReview}.
 */
public final class PhotoFeature implements Feature {
    private static final String T = "milosmap_photos.", MODE = "photos";
    /** So heißen die Zusatzfunktionen des Kartenservers: mit Prüfung durch das Team bzw. sofort sichtbar. */
    private static final String REVIEWED = "fotos", DIRECT = "fotos_direkt", ON_MARKERS = "wegpunktbilder";
    private static final long WAIT_MS = 30_000;

    /** Wo man beim Auslösen stand und hinsah. */
    private record Pose(String dimension, int x, int y, int z, int yaw, int pitch, long at) {}

    private static final List<Pose> shots = new ArrayList<>();
    private static final Set<String> used = new HashSet<>();
    private static final Map<Integer, PhotoStore.Photo> asked = new HashMap<>();
    private static PhotoStore.Photo last;
    private static int number, ticks;
    private static long size = -1;
    private static PhotoStore store;
    private static Path storeAt;

    private static PhotoStore store() {
        MapStore map = MilosMapClient.store();
        if (map == null) return null;
        Path file = map.root().resolve(PhotoStore.FILE);
        if (!file.equals(storeAt)) {
            storeAt = file;
            store = new PhotoStore(file);
            last = null;
            asked.clear();
        }
        return store;
    }

    private static String mode() {
        return Settings.option(MODE, "ask");
    }

    /** Vom Mixin beim Auslösen eines Screenshots: nur Ort und Blickrichtung merken, die Datei entsteht erst danach. */
    public static void screenshotStarted() {
        Minecraft mc = Minecraft.getInstance();
        String dimension = Waypoints.dimension();
        if (!Settings.enabled || mc.player == null || dimension == null || MilosMapClient.store() == null) return;
        var at = mc.player.blockPosition();
        shots.add(new Pose(dimension, at.getX(), at.getY(), at.getZ(), Math.floorMod(Math.round(mc.player.getYRot()), 360),
                Math.round(mc.player.getXRot()), System.currentTimeMillis()));
        if (shots.size() > 5) shots.removeFirst();
    }

    @Override
    public void init() {
        PhotoCard.register();
    }

    @Override
    public void hud(GuiGraphicsExtractor g) {
        PhotoCard.hud(g);
        PhotoSets.world(g);
    }

    @Override
    public void tick(Minecraft mc) {
        if (++ticks % 20 == 0 && mc.player != null) {
            PhotoReview.tick();
            PhotoCard.tick();
        }
        if (ticks % 10 != 0 || shots.isEmpty()) return;
        Pose pose = shots.getFirst();
        File[] files = new File(mc.gameDirectory, "screenshots").listFiles((dir, name) -> name.endsWith(".png"));
        File found = null;
        if (files != null) {
            for (File file : files) {
                if (file.lastModified() >= pose.at - 2000 && !used.contains(file.getName())
                        && (found == null || file.getName().compareTo(found.getName()) < 0)) found = file;
            }
        }
        if (found == null) {
            if (System.currentTimeMillis() - pose.at > WAIT_MS) shots.removeFirst();
            return;
        }
        // Erst wenn die Datei nicht mehr wächst, ist sie ganz geschrieben.
        long now = found.length();
        if (now == 0 || now != size) {
            size = now;
            return;
        }
        size = -1;
        shots.removeFirst();
        used.add(found.getName());
        taken(found.toPath(), pose);
    }

    private static void taken(Path file, Pose pose) {
        if (store() == null) return;
        PhotoStore.Photo photo = new PhotoStore.Photo(file.toAbsolutePath().toString(), pose.dimension, pose.x, pose.y, pose.z, pose.yaw,
                pose.pitch, pose.at, "", "");
        last = photo;
        String mode = mode();
        if (mode.equals("never")) return;
        if (mode.equals("always")) {
            if (!shareable(photo)) {
                keep(photo);
                return;
            }
            if (Members.has(DIRECT)) {
                keep(photo);
                share(photo);
                return;
            }
        }
        ask(photo);
    }

    /** Für den Spieltest: so, als wäre dieser Screenshot gerade hier entstanden. */
    public static void takenForTest(Path file) {
        Minecraft mc = Minecraft.getInstance();
        var at = mc.player.blockPosition();
        taken(file, new Pose(Waypoints.dimension(), at.getX(), at.getY(), at.getZ(), Math.floorMod(Math.round(mc.player.getYRot()), 360),
                Math.round(mc.player.getXRot()), System.currentTimeMillis()));
    }

    /** Für den Spieltest: die Antwort auf die zuletzt gestellte Frage, wie ein Klick im Chat ({@code share}, {@code keep}, {@code no}). */
    public static void answerForTest(String what) {
        answer(number, what);
    }

    /** Für den Spieltest: die eigenen Fotos. */
    public static List<PhotoStore.Photo> photos() {
        return store() == null ? List.of() : store().all();
    }

    private static boolean shareable(PhotoStore.Photo p) {
        return Members.member() && Members.world() != null && (Members.has(REVIEWED) || Members.has(DIRECT))
                && !Members.locked(p.dimension(), p.x(), p.z());
    }

    private static MutableComponent button(String key, String command, ChatFormatting color) {
        return Component.literal(" [").append(Component.translatable(T + key)).append("]")
                .withStyle(s -> s.withColor(color).withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private static void ask(PhotoStore.Photo photo) {
        int id = ++number;
        asked.put(id, photo);
        boolean share = shareable(photo);
        MutableComponent line = Component.translatable(T + (share ? "ask.share" : "ask"));
        if (share) line.append(button("share", "/map photo share " + id, ChatFormatting.GOLD));
        line.append(button(share ? "keep" : "yes", "/map photo keep " + id, ChatFormatting.GREEN));
        line.append(button("no", "/map photo no " + id, ChatFormatting.GRAY));
        MilosMapClient.chat(MilosMapClient.prefixed(line));
    }

    private static int answer(int id, String what) {
        // Zuerst der Bestand: nach einem Kartenwechsel verwirft er die alten Fragen, sonst ginge das Foto auf die falsche Karte.
        if (store() == null) return 1;
        PhotoStore.Photo photo = asked.remove(id);
        if (photo == null || what.equals("no")) return 1;
        keep(photo);
        if (what.equals("share")) share(photo);
        else Hud.notice(Component.translatable(T + "added"));
        return 1;
    }

    private static void keep(PhotoStore.Photo photo) {
        try {
            if (store() != null) store().put(photo);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot keep the photo: {}", e.toString());
        }
    }

    static void say(Component words) {
        MilosMapClient.chat(MilosMapClient.prefixed(words));
    }

    static void problem(Component words) {
        say(words.copy().withStyle(ChatFormatting.RED));
    }

    private static void share(PhotoStore.Photo photo) {
        share(photo, PhotoFeature::say, PhotoFeature::problem);
    }

    private static void share(PhotoStore.Photo photo, Consumer<Component> done, Consumer<Component> failed) {
        if (!shareable(photo)) {
            failed.accept(Component.translatable(T + "not_now"));
            return;
        }
        PhotoStore mine = store();
        int world = Members.world();
        boolean direct = Members.has(DIRECT);
        PhotoUpload.upload(Path.of(photo.file()), blob -> {
            JsonObject request = Requests.request("anlegen", "foto");
            JsonObject data = new JsonObject(), at = new JsonObject();
            data.addProperty("welt", world);
            data.addProperty("dimension", photo.dimension());
            at.addProperty("x", photo.x());
            at.addProperty("y", photo.y());
            at.addProperty("z", photo.z());
            data.add("ort", at);
            data.addProperty("blob", blob);
            data.addProperty("richtung", photo.yaw());
            data.addProperty("neigung", photo.pitch());
            data.addProperty("aufgenommen", Instant.ofEpochMilli(photo.at()).toString());
            var set = SetStyles.of(photo.setId());
            if (Members.has("objektsets") && set != null && set.shared()) data.addProperty("set", set.id());
            request.add("daten", data);
            Requests.send(request, answer -> {
                try {
                    if (answer.has("objekt")) mine.put(photo.shared(answer.getAsJsonObject("objekt").get("id").getAsString()));
                } catch (IOException e) {
                    MilosMapClient.LOG.warn("Cannot keep the photo: {}", e.toString());
                }
                // Auf der Karte ist es gleich; in die Galerie kommt es erst mit dem Ja vom Team.
                boolean gallery = Members.has(PhotoReview.GALLERY) && !Members.team();
                done.accept(Component.translatable(T + (!direct ? "requested" : gallery ? "shared_map" : "shared")));
            }, failed);
        }, failed);
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        LiteralArgumentBuilder<FabricClientCommandSource> photo = Cmd.literal("photo").executes(context -> {
            MilosMapClient.chat(MilosMapClient.prefixed(net.minecraft.network.chat.Component.translatable("milos_map.help.photo")));
            return 1;
        });
        for (String what : new String[] {"share", "keep", "no"}) {
            photo.then(Cmd.literal(what).then(ClientCommands.argument("number", IntegerArgumentType.integer(1))
                    .executes(context -> answer(IntegerArgumentType.getInteger(context, "number"), what))));
        }
        // Die Knöpfe unter den Meldungen ans Team.
        for (String what : new String[] {"look", "ok", "deny"}) {
            var id = ClientCommands.argument("id", StringArgumentType.word()).executes(context -> decideCommand(what, StringArgumentType.getString(context, "id"), false));
            if (what.equals("deny")) id.then(Cmd.literal("sure").executes(context -> decideCommand(what, StringArgumentType.getString(context, "id"), true)));
            photo.then(Cmd.literal(what).then(id));
        }
        map.then(photo);
    }

    private static int decideCommand(String what, String id, boolean sure) {
        JsonObject object = PhotoReview.find(id);
        if (!Members.team() || object == null) {
            say(Component.translatable(T + "gone"));
        } else if (what.equals("look")) {
            // Der Befehl kommt aus dem Chat, der sich danach schließt: das Bild erst im nächsten Durchlauf öffnen.
            Minecraft.getInstance().schedule(() -> view(null, PhotoReview.blob(object)));
        } else if (!PhotoReview.pending(object)) {
            say(Component.translatable(T + "gone"));
        } else if (what.equals("ok")) {
            PhotoReview.allow(object, PhotoFeature::say, PhotoFeature::problem);
        } else if (PhotoReview.waiting(object) && !sure) {
            // Das Nein löscht ein wartendes Foto: noch einmal nachfragen.
            TeamMessage.show(Component.translatable(T + "request", PhotoReview.name(object)), Component.translatable(T + "deny.ask").getString(),
                    List.of(TeamMessage.button(Component.translatable(T + "deny.sure"), "/map photo deny " + id + " sure", ChatFormatting.RED)));
        } else {
            PhotoReview.deny(object, PhotoFeature::say, PhotoFeature::problem);
        }
        return 1;
    }

    @Override
    public String settingsSection() { return "game"; }

    @Override
    public void settings(SidePanel panel) {
        PhotoSets.settings(panel, photos(), Members.objects().of("foto"));
        panel.button("photo_mode", "image", SidePanel.text(T + "mode." + mode()), () -> {
            String next = switch (mode()) {
                case "ask" -> "always";
                case "always" -> "never";
                default -> null;
            };
            Settings.setOption(MODE, next);
            panel.rebuild();
        });
    }

    // ----- Karte -------------------------------------------------------------------------------------------------------------

    /** Ein Fotomarker: ein eigenes Foto ({@code own}) oder eines vom Kartenserver ({@code object}). */
    record Mark(int x, Integer y, int z, int yaw, String picture, PhotoStore.Photo own, JsonObject object) {}

    private static String string(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }

    private static Mark server(JsonObject object, String dimension) {
        try {
            if (!dimension.equals(string(object, "dimension"))) return null;
            JsonObject data = object.getAsJsonObject("daten"), at = object.getAsJsonObject("ort");
            String blob = string(data, "blob");
            if (!blob.matches("[a-z0-9_-]{1,60}")) return null;
            return new Mark(at.get("x").getAsInt(), at.has("y") ? at.get("y").getAsInt() : null, at.get("z").getAsInt(), data.get("richtung").getAsInt(), blob, null, object);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<Mark> marks(MapView view) { return marks(view.layer(), false); }
    static List<Mark> marks(String layer, boolean worldView) {
        String dimension = Points.dimensionOf(layer);
        List<Mark> marks = new ArrayList<>();
        if (dimension == null || !worldView && !marksShown()) return marks;
        Set<String> markers = Waypoints.keys(dimension);
        Set<String> onServer = new HashSet<>();
        Integer world = Members.world();
        for (JsonObject object : Members.objects().of("foto")) {
            Mark mark = server(object, dimension);
            if (mark == null || object.has("welt") && world != null && !object.get("welt").isJsonNull()
                    && object.get("welt").getAsInt() != world) continue;
            String id = string(object, "id");
            onServer.add(id);
            String set = string(object.getAsJsonObject("daten"), "set");
            if (worldView ? (set.isEmpty() || io.github.josuam.milosmap.waypoints.Waypoints.inWorld(set))
                    && io.github.josuam.milosmap.mapscreen.WorldPins.visible("photo", id, false)
                    : !SetStyles.hidden(set) && !PhotoSets.hidden(id)) marks.add(mark);
        }
        PhotoStore own = store();
        if (own == null) return marks;
        for (PhotoStore.Photo p : own.all()) {
            // Am Marker hängende stehen dort; geteilte, die der Server zeigt, nicht doppelt.
            if (!p.dimension().equals(dimension) || markers.contains(p.marker() == null ? "" : p.marker()) || onServer.contains(p.remote())) continue;
            // Zurückgenommene und noch nie geteilte; vom Server gelöschte bleiben dir ebenfalls.
            if (worldView ? !io.github.josuam.milosmap.waypoints.Waypoints.inWorld(p.setId())
                    || !io.github.josuam.milosmap.mapscreen.WorldPins.visible("photo", "file:" + p.file(), true)
                    : SetStyles.hidden(p.setId()) || PhotoSets.hidden("file:" + p.file())) continue;
            marks.add(new Mark(p.x(), p.y(), p.z(), p.yaw(), "file:" + p.file(), p, null));
        }
        if (!worldView) marks.removeIf(m -> !Heights.visible(layer, m.y));
        return marks;
    }

    /** Die Bildersymbole auf der Karte; abschalten lassen sie sich im Feld der Wegpunkte. */
    public static boolean marksShown() {
        return !"off".equals(Settings.option("photos.marks", "on"));
    }

    public static void toggleMarks() {
        Settings.setOption("photos.marks", marksShown() ? "off" : null);
    }

    /**
     * Die Kantenlänge eines Fotosymbols bei {@code zoom} Bildpunkten je Block, gleich wie auf der Webseite: nie größer als
     * {@link #MARK}, herausgezoomt bis auf die Hälfte kleiner, ganz weit draußen weg (0).
     */
    static int markSize(double zoom) {
        double steps = Math.log(zoom) / Math.log(2);
        return steps < -2.4 ? 0 : (int) Math.round(MARK * Math.max(0.5, Math.min(1, 1 + steps / 4)));
    }

    private static final int MARK = 10;

    private static Mark at(List<Mark> marks, MapView view, double x, double y) {
        int size = markSize(view.zoom());
        if (size == 0) return null;
        double reach = size / 2.0 + 1;
        for (Mark m : marks) {
            double[] at = view.place(m.x + 0.5, m.z + 0.5);
            if (Math.abs(at[0] - x) <= reach && Math.abs(at[1] - y) <= reach) return m;
        }
        return null;
    }

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        int size = markSize(view.zoom());
        if (size == 0) return;
        List<Mark> marks = marks(view);
        Mark hovered = at(marks, view, mouseX, mouseY);
        for (Mark m : marks) {
            double[] at = view.place(m.x + 0.5, m.z + 0.5);
            int x = (int) Math.round(at[0]), y = (int) Math.round(at[1]);
            if (x < -20 || y < -20 || x > view.width() + 20 || y > view.height() + 20) continue;
            boolean marked = hovered != null && m.picture.equals(hovered.picture);
            int color = marked ? GuiStyle.WHITE : m.object == null ? 0xFFD5DEE6 : PhotoReview.waiting(m.object) ? GuiStyle.TEAM : GuiStyle.ACCENT;
            // Nur der Fotoapparat, ohne Kasten; der Schatten hält ihn auf hellem Gelände lesbar.
            Icons.draw(g, "camera", x - size / 2 + 1, y - size / 2 + 1, size, 0xFF101010);
            Icons.draw(g, "camera", x - size / 2, y - size / 2, size, color);
        }
    }

    private static void look(MapView view, List<String> pictures) {
        Minecraft.getInstance().setScreenAndShow(new PictureViewScreen(Minecraft.getInstance().gui.screen(), pictures, PhotoFeature::tools));
    }

    /** Ein Foto vom Server groß, mit den Knöpfen dazu; {@code back} {@code null}: danach wieder ins Spiel. */
    static void view(Screen back, String blob) {
        Minecraft.getInstance().setScreenAndShow(new PictureViewScreen(back, List.of(blob), PhotoFeature::tools));
    }

    // ----- Vollbild ----------------------------------------------------------------------------------------------------------

    /** Zurückgenommen oder gelöscht, bevor der Server die Änderung geschickt hat. */
    private static final Set<String> gone = new HashSet<>();
    /** Fotos, deren Teilen oder Zurücknehmen gerade läuft. */
    private static final Set<String> busy = new HashSet<>();

    private static PictureViewScreen.Tool tool(String key, boolean confirm, Runnable run) {
        return new PictureViewScreen.Tool(Component.translatable(T + key), confirm, run);
    }

    private static boolean creator(JsonObject object) {
        try {
            return Mail.key(object.getAsJsonObject("erstelltVon").get("id").getAsString())
                    .equals(Mail.key(Minecraft.getInstance().getUser().getProfileId().toString()));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Die Knöpfe unter einem Foto: teilen und zurücknehmen nur beim eigenen, die Verwaltung darf jedes zurückziehen oder löschen. */
    private static List<PictureViewScreen.Tool> tools(PictureViewScreen screen) {
        PhotoStore mine = store();
        if (mine == null) return List.of();
        String picture = screen.picture();
        boolean file = picture.startsWith("file:");
        PhotoStore.Photo own = file ? mine.all().stream().filter(p -> picture.equals("file:" + p.file())).findFirst().orElse(null) : null;
        JsonObject object = null;
        for (JsonObject o : Members.objects().of("foto")) {
            String id = string(o, "id");
            boolean same = file ? own != null && !own.local() && id.equals(own.remote())
                    : o.has("daten") && picture.equals(string(o.getAsJsonObject("daten"), "blob"));
            if (same && !gone.contains(id)) object = o;
        }
        if (own == null && object != null) {
            String id = string(object, "id");
            own = mine.all().stream().filter(p -> id.equals(p.remote())).findFirst().orElse(null);
        }
        List<PictureViewScreen.Tool> tools = new ArrayList<>();
        Path local = own == null ? null : Path.of(own.file());
        if (local != null && Files.isRegularFile(local)) {
            tools.add(tool("folder", false, () -> Blaze3D.openPath(local.getParent())));
        } else if (!file && picture.matches("[a-z0-9_-]{1,60}")) {
            tools.add(download(screen, picture));
        }
        PhotoStore.Photo photo = own;
        if (object == null) {
            if (photo != null && (photo.marker() == null || photo.marker().isEmpty()) && shareable(photo)) {
                tools.add(tool("share", false, busy.contains(photo.file()) ? null : () -> {
                    busy.add(photo.file());
                    screen.note(Component.translatable(T + "busy"), false);
                    share(photo, words -> {
                        busy.remove(photo.file());
                        screen.note(words, false);
                    }, words -> {
                        busy.remove(photo.file());
                        screen.note(words, true);
                    });
                }));
            }
            return tools;
        }
        JsonObject shared = object;
        if (Members.team()) teamTools(screen, shared, tools);
        if (photo != null || creator(shared)) {
            tools.add(tool("withdraw", true, () -> delete(screen, shared, () -> {
                if (photo != null) keep(photo.shared(""));
                return photo != null ? "withdrawn" : "removed";
            })));
        } else if (Members.team() && !PhotoReview.waiting(shared)) { // das Löschen eines wartenden ist sein „Ablehnen“
            tools.add(tool("unpublish", false, () -> {
                JsonObject request = Requests.request("aendern", "foto", shared), change = new JsonObject();
                change.addProperty("zustand", "wartet");
                request.add("daten", change);
                // Selbst zurückgezogen: keine Meldung an sich selbst.
                PhotoReview.seen(string(shared, "id"));
                Requests.send(request, answer -> screen.note(Component.translatable(T + "unpublished"), false),
                        words -> screen.note(words, true));
            }));
            tools.add(tool("delete", true, () -> delete(screen, shared, () -> "removed")));
        }
        return tools;
    }

    /** Ja und Nein des Teams, solange etwas offen ist; danach nur noch das Herein und Heraus der Galerie. */
    private static void teamTools(PictureViewScreen screen, JsonObject object, List<PictureViewScreen.Tool> tools) {
        Consumer<Component> done = words -> screen.note(words, false), failed = words -> screen.note(words, true);
        if (PhotoReview.pending(object)) {
            boolean waiting = PhotoReview.waiting(object);
            tools.add(new PictureViewScreen.Tool(PhotoReview.yes(object), false, () -> PhotoReview.allow(object, done, failed)));
            tools.add(new PictureViewScreen.Tool(PhotoReview.no(object), waiting, () -> PhotoReview.deny(object, words -> {
                if (waiting) gone.add(string(object, "id"));
                done.accept(words);
            }, failed)));
        } else if (Members.has(PhotoReview.GALLERY)) {
            boolean in = PhotoReview.inGallery(object);
            tools.add(tool(in ? "gallery.remove" : "gallery.yes", false, () -> {
                if (in) PhotoReview.deny(object, done, failed);
                else PhotoReview.allow(object, done, failed);
            }));
        }
    }

    private static void delete(PictureViewScreen screen, JsonObject object, java.util.function.Supplier<String> then) {
        Requests.send(Requests.request("loeschen", "foto", object), answer -> {
            gone.add(string(object, "id"));
            screen.note(Component.translatable(T + then.get()), false);
        }, words -> screen.note(words, true));
    }

    /** Ein fremdes Bild: in {@code screenshots/milos-map} speichern; liegt es schon da, den Ordner zeigen. */
    private static PictureViewScreen.Tool download(PictureViewScreen screen, String blob) {
        Path folder = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve("milos-map");
        byte[] data = screen.raw();
        for (String type : new String[] {".jpg", ".png"}) {
            if (Files.isRegularFile(folder.resolve("foto-" + blob + type))) return tool("folder", false, () -> Blaze3D.openPath(folder));
        }
        return tool("download", false, data == null ? null : () -> {
            try {
                Files.createDirectories(folder);
                Files.write(folder.resolve("foto-" + blob + (data.length > 1 && data[1] == 'P' ? ".png" : ".jpg")), data);
                screen.note(Component.translatable(T + "saved"), false);
            } catch (IOException e) {
                screen.note(Component.translatable(T + "not_saved"), true);
            }
        });
    }

    @Override
    public boolean clicked(MapView view, double x, double y) {
        Mark mark = at(marks(view), view, x, y);
        if (mark == null) return false;
        GuiStyle.clickSound();
        look(view, List.of(mark.picture));
        return true;
    }

    private static boolean deletable(JsonObject object) {
        if (Members.team()) return true;
        try {
            return Mail.key(object.getAsJsonObject("erstelltVon").get("id").getAsString())
                    .equals(Mail.key(Minecraft.getInstance().getUser().getProfileId().toString()));
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void menu(MapMenu menu, MapPoint at, MapView view) {
        if (at.dragged() || store() == null || Points.dimensionOf(at.layer()) == null) return;
        Waypoints.Target target = Waypoints.target(view, at.screenX(), at.screenY());
        if (target != null) {
            List<String> attached = store().all().stream().filter(p -> target.key().equals(p.marker())).map(p -> "file:" + p.file()).toList();
            if (!attached.isEmpty()) {
                menu.add("photo_pictures", Component.translatable(T + "menu.pictures", attached.size()), () -> look(view, attached));
                menu.add("photo_detach", Component.translatable(T + "menu.detach"), () -> {
                    for (PhotoStore.Photo p : store().all()) if (target.key().equals(p.marker())) remove(p);
                });
            }
            PhotoStore.Photo latest = last;
            if (latest != null && !mode().equals("never")) {
                menu.add("photo_attach", Component.translatable(T + "menu.attach"), () -> attach(target, latest));
            }
            return;
        }
        Mark mark = at(marks(view), view, at.screenX(), at.screenY());
        if (mark == null) return;
        menu.kind(MapMenu.Kind.POINT);
        menu.add("photo_view", Component.translatable(T + "menu.view"), () -> look(view, List.of(mark.picture)));
        PhotoSets.menu(menu, mark.own, mark.object, mark.picture, mark.own != null && shareable(mark.own), PhotoFeature::keep, PhotoFeature::share);
        if (mark.own != null) menu.danger("photo_delete", Component.translatable(T + "menu.delete"), () -> remove(mark.own));
        else if (deletable(mark.object)) {
            menu.danger("photo_delete", Component.translatable(T + "menu.delete"),
                    () -> Requests.send(Requests.request("loeschen", "foto", mark.object), answer -> removeShared(mark.object), PhotoFeature::problem));
        }
    }

    /** Auf dem Server gelöscht: die eigene Ablage des geteilten Fotos geht mit, sonst stünde es gleich wieder da. */
    private static void removeShared(JsonObject object) {
        if (store() == null || !object.has("id")) return;
        String id = object.get("id").getAsString();
        for (PhotoStore.Photo photo : List.copyOf(store().all())) if (id.equals(photo.remote())) remove(photo);
    }

    private static void remove(PhotoStore.Photo photo) {
        try {
            if (store() != null) store().remove(photo);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot remove the photo: {}", e.toString());
        }
    }

    /**
     * Hängt das letzte Foto an einen Marker: bei geteilten Punkten für das Team auf dem Kartenserver (wenn der das kann), sonst
     * nur auf diesem Rechner.
     */
    private static void attach(Waypoints.Target target, PhotoStore.Photo photo) {
        boolean server = !target.server().isEmpty() && Members.team() && Members.has(ON_MARKERS)
                && !Members.locked(photo.dimension(), photo.x(), photo.z());
        if (!server) {
            keep(photo.withMarker(target.key()));
            Hud.notice(Component.translatable(T + "attached", target.name()));
            return;
        }
        PhotoUpload.upload(Path.of(photo.file()), blob -> {
            JsonObject object = Members.objects().of("waypoint").stream().filter(o -> target.server().equals(string(o, "id"))).findFirst().orElse(null);
            if (object == null) return;
            JsonArray pictures = new JsonArray();
            JsonElement old = object.getAsJsonObject("daten").get("bilder");
            if (old != null && old.isJsonArray()) pictures.addAll(old.getAsJsonArray());
            pictures.add(blob);
            JsonObject request = Requests.request("aendern", "waypoint", object), data = new JsonObject();
            data.add("bilder", pictures);
            request.add("daten", data);
            Requests.send(request, answer -> Hud.notice(Component.translatable(T + "attached", target.name())), PhotoFeature::problem);
        }, PhotoFeature::problem);
    }

    // ----- Anfragen im Postfach ----------------------------------------------------------------------------------------------

    /** Für das Team oben im Eingang: Fotos, zu denen noch ein Ja oder Nein fehlt. */
    public static void requests(SidePanel panel, int width) {
        if (!Members.team()) return;
        int i = 0;
        for (JsonObject object : PhotoReview.open().stream().limit(3).toList()) {
            boolean waiting = PhotoReview.waiting(object);
            String name = PhotoReview.name(object), blob = PhotoReview.blob(object);
            int n = i++;
            panel.textAt(() -> SidePanel.text(T + "request", name), () -> GuiStyle.TEAM, PAD, width - 72, 1);
            panel.icon("photo_look_" + n, PAD + width - 68, "view", T + "menu.view", () -> view(panel.screen(), blob));
            panel.icon("photo_ok_" + n, PAD + width - 44, "check", T + (waiting ? "approve" : "gallery.yes"),
                    () -> PhotoReview.allow(object, words -> panel.rebuild(), PhotoFeature::problem));
            panel.icon("photo_reject_" + n, PAD + width - 20, waiting ? "delete" : "close", T + (waiting ? "reject" : "gallery.no"),
                    () -> PhotoReview.deny(object, words -> panel.rebuild(), PhotoFeature::problem));
            panel.gap(ROW + GAP);
        }
    }

    @Override
    public void disconnected() {
        asked.clear();
        gone.clear();
        busy.clear();
        PhotoReview.disconnected();
        PhotoCard.disconnected();
        shots.clear(); // ein Foto von hier gehört nicht auf die nächste Karte
    }
}
