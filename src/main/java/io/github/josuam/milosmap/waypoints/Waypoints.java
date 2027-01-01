package io.github.josuam.milosmap.waypoints;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.feature.Cached;
import static io.github.josuam.milosmap.commands.Cmd.literal;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapMenu;
import io.github.josuam.milosmap.feature.MapPoint;
import io.github.josuam.milosmap.feature.Heights;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.share.Members;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Wegpunkte samt Xaero: die Ebene auf der Karte, das Rechtsklick-Menü, {@code /map waypoints} und {@code /map coords}. Die
 * Daten kommen als Objekte des Kartenservers über die Verbindung des Teilens; wer etwas sehen und ändern darf, entscheidet
 * der Server. Nach Xaero kommt nur, was jemand holt ({@link XaeroSync}).
 */
public final class Waypoints implements Feature {
    /** Wie nah am Marker ein Klick diesen Punkt meint, in Bildpunkten. */
    private static final int NEAR = 6;

    private static XaeroState state;
    private static Minimap minimap = new XaeroMinimap();
    /** Was zuletzt abgeglichen wurde: Stand der Objekte und Xaeros Welt. */
    private static String synced = "";
    private static int ticks;
    /** Der Punkt, der gerade verschoben wird. */
    private static Spot moving;
    /** Vom Menü für den Reiter: diesen Punkt bearbeiten oder an dieser Stelle einen neuen anlegen. */
    static Edit pending;

    /** {@code spot} {@code null}: ein neuer Punkt an ({@code x}, {@code z}). */
    record Edit(Spot spot, String dimension, int x, int z) {}

    /**
     * Ein Punkt auf der Karte, privat ({@code own}) oder vom Kartenserver ({@code server}). {@code set}: die Kennung seines
     * Sets ("local…" für private, leer bei Todespunkten).
     */
    record Spot(String name, int x, Integer y, int z, int color, String icon, boolean death, String set,
            Points.Point server, OwnPoints.Own own) {}

    /** Die Sets, die in der Welt stehen (Server, von Haus aus aus) bzw. nicht (private, von Haus aus an). */
    static final String WORLD_ON = "waypoints.world.on", WORLD_OFF = "waypoints.world.off";
    /** Das Set, das die Taste „Set öffnen“ zeigt; {@link #DEATHS_SET} die Todespunkte. */
    static final String KEY_SET = "waypoints.keySet", DEATHS_SET = "deaths";
    /** Vom Tastendruck für den Reiter: dieses Set aufgeklappt zeigen. */
    static String openSet;

    private KeyMapping openKey;
    private static KeyMapping setKey;

    /** Die Taste für „gewähltes Set öffnen“, {@code null}: keine belegt. */
    static Component setKeyName() {
        return setKey == null || setKey.isUnbound() ? null : setKey.getTranslatedKeyMessage();
    }

    // ----- Daten -------------------------------------------------------------------------------------------------------------

    static boolean connected() {
        return Members.role() != null;
    }

    static boolean shown() {
        return !"off".equals(Settings.option("waypoints", "on"));
    }

    /** Wegpunkte auch im Spiel selbst markieren; von Haus aus an. */
    static boolean inWorld() {
        return !"off".equals(Settings.option("waypoints.world", "on"));
    }

    private static Set<String> ids(String option) {
        return new LinkedHashSet<>(Arrays.asList(Settings.option(option, "").split(",")));
    }

    /** Ob die Punkte dieses Sets im Spiel stehen (Welt und Minimap). */
    public static boolean inWorld(String set) {
        boolean local = set.startsWith(OwnPoints.PRIVATE);
        return ids(local ? WORLD_OFF : WORLD_ON).contains(set) != local;
    }

    static void setInWorld(String set, boolean on) {
        boolean local = set.startsWith(OwnPoints.PRIVATE);
        String option = local ? WORLD_OFF : WORLD_ON;
        Set<String> ids = ids(option);
        ids.remove("");
        if (on != local) ids.add(set);
        else ids.remove(set);
        Settings.setOption(option, ids.isEmpty() ? null : String.join(",", ids));
    }

    private static final Cached<List<Points.Group>> GROUPS = new Cached<>();
    private static final Cached<List<Points.Point>> POINTS = new Cached<>();

    static List<Points.Group> groups() {
        if (!connected()) return List.of();
        List<Points.Group> groups = GROUPS.get(() -> Points.groups(Members.objects().of("waypoint_set"), Members.world()), Members.objects().revision(), Members.world());
        // Abgelaufene verschwinden sofort, auch bevor der Server sie entfernt.
        long now = System.currentTimeMillis();
        return groups.stream().anyMatch(g -> g.expired(now)) ? groups.stream().filter(g -> !g.expired(now)).toList() : groups;
    }

    static List<Points.Point> points() {
        if (!connected()) return List.of();
        List<Points.Group> groups = groups();
        List<Points.Point> points = POINTS.get(() -> Points.points(Members.objects().of("waypoint"), groups), Members.objects().revision(), Members.world());
        Set<String> known = new java.util.HashSet<>();
        for (Points.Group group : groups) known.add(group.id());
        for (Points.Point p : points) if (!known.contains(p.group())) return points.stream().filter(q -> known.contains(q.group())).toList();
        return points;
    }

    /** Alle Punkte dieser Dimension: die privaten samt Todespunkten und die des Kartenservers. */
    static List<Spot> spots(String dimension) { return spots(dimension, false); }

    static List<Spot> spots(String dimension, boolean world) {
        if (dimension == null || ServerRules.blocked(ServerRules.Block.WAYPOINTS)) return List.of();
        List<Spot> spots = new ArrayList<>();
        OwnPoints own = OwnPointsFeature.points();
        if (own != null) {
            for (OwnPoints.Own p : own.in(dimension)) {
                if (!p.death() && !world && SetStyles.hidden(p.setId())) continue;
                spots.add(new Spot(p.name(), p.x(), p.y(), p.z(), color(p), p.icon() == null ? "" : p.icon(), p.death(),
                        p.death() ? "" : p.setId(), null, p));
            }
        }
        for (Points.Point point : points()) {
            Points.Pos pos = point.at(dimension);
            if (pos == null || !world && SetStyles.hidden(point.group())) continue;
            spots.add(new Spot(point.title(), pos.x(), pos.y(), pos.z(), color(point), point.icon(), false, point.group(), point, null));
        }
        return spots.stream().filter(spot -> PointVisibility.visible(spot, world)).toList();
    }

    static int color(Points.Point point) {
        return Marker.color(null, point.tint(), point.icon(), 0xFF000000 | Colors.rgb(Colors.of(point.tint())));
    }

    static int color(OwnPoints.Own p) {
        if (p.death()) return OwnPointsFeature.DEATH;
        OwnPoints own = OwnPointsFeature.points();
        return Marker.color(p.category(), own == null ? null : own.color(p.setId()), p.icon(), OwnPointsFeature.COLOR);
    }

    static Points.Point point(String id) {
        return points().stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
    }

    static Points.Group group(String id) {
        return groups().stream().filter(g -> g.id().equals(id)).findFirst().orElse(null);
    }

    /** Die Dimension, in der man steht, wie der Kartenserver sie nennt. */
    public static String dimension() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? null : Points.dimensionOf(MapStore.folderName(mc.level.dimension().identifier().toString()));
    }

    // ----- Xaero -------------------------------------------------------------------------------------------------------------

    public static Minimap minimap() {
        return minimap;
    }

    /** Für den Spieltest: eine Nachbildung statt Xaero; {@code null} stellt Xaero wieder her. */
    public static void useMinimap(Minimap other) {
        minimap = other == null ? new XaeroMinimap() : other;
        state = null;
        synced = "";
    }

    private static Path file() {
        return MilosMapClient.dataRoot().resolve("waypoints-xaero.json");
    }

    static XaeroState state() {
        if (state == null) state = XaeroState.load(file());
        return state;
    }

    private static void keep() {
        try {
            Files.createDirectories(MilosMapClient.dataRoot());
            state().save(file());
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot remember the waypoints in Xaero: {}", e.toString());
        }
    }

    /** Unter diesem Namen merkt sich der Zustand Karte und Welt; {@code null} ohne Verbindung. */
    private static String scope() {
        Members.Access access = Members.access();
        return access == null || !connected() ? null : access.map() + "/" + (Members.world() == null ? "" : Members.world());
    }

    /** Ein ganzes Set holen. */
    static void fetch(Points.Group group, boolean reset) {
        String scope = scope();
        if (scope == null) return;
        if (minimap.world() == null) {
            say(Component.translatable("milosmap_waypoints.no_xaero"));
            return;
        }
        List<Points.Point> all = points();
        long count = all.stream().filter(p -> p.group().equals(group.id())).count();
        XaeroSync.Result result = new XaeroSync(state(), minimap).fetch(scope, group, all, dimension(), reset);
        keep();
        say(Component.translatable("milosmap_waypoints.fetched", group.name(), count, result.added(), result.changed()));
        say(question("set", group.id()));
    }

    /** „In Xaero“ für einen einzelnen Punkt: fragt, in welches Set. */
    static void ask(Points.Point point) {
        if (minimap.world() == null) {
            say(Component.translatable("milosmap_waypoints.no_xaero"));
            return;
        }
        MutableComponent line = Component.translatable("milosmap_waypoints.which_set", point.title());
        for (String set : xaeroSets()) {
            line.append(" ").append(button("[" + Component.translatable(set).getString() + "]", "/map wp put " + point.id() + " " + set));
        }
        say(line);
    }

    /** Die Sets in Xaero, das zuletzt benutzte zuerst. */
    static List<String> xaeroSets() {
        List<String> sets = new ArrayList<>(minimap.sets());
        String last = state().lastSet;
        if (last != null && sets.remove(last)) sets.add(0, last);
        return sets;
    }

    /** Was in dieser Welt schon geholt wurde; {@code null} ohne Verbindung. */
    static XaeroState.Scope fetched() {
        String scope = scope();
        return scope == null ? null : state().scope(scope);
    }

    static void put(String id, String set) {
        String scope = scope();
        Points.Point point = point(id);
        if (scope == null || point == null || minimap.world() == null) return;
        String dimension = dimension();
        XaeroSync.Result result = new XaeroSync(state(), minimap).put(scope, point, set, dimension);
        state().lastSet = set;
        keep();
        XaeroState.Entry entry = state().scope(scope).points.get(id);
        boolean entered = entry != null && entry.sides.get(dimension) != null && entry.sides.get(dimension).world != null;
        say(Component.translatable(entered || result.added() > 0 ? "milosmap_waypoints.put" : "milosmap_waypoints.put_later", point.title(), set));
        say(question("point", id));
    }

    private static Component question(String kind, String id) {
        return Component.translatable("milosmap_waypoints.live." + kind)
                .append(" ").append(button(Component.translatable("milosmap_waypoints.yes").getString(), "/map wp live " + kind + " " + id + " on"))
                .append(" ").append(button(Component.translatable("milosmap_waypoints.no").getString(), "/map wp live " + kind + " " + id + " off"));
    }

    static void live(String kind, String id, boolean on) {
        String scope = scope();
        if (scope == null) return;
        XaeroSync sync = new XaeroSync(state(), minimap);
        if ("set".equals(kind)) sync.liveGroup(scope, id, on);
        else sync.livePoint(scope, id, on);
        keep();
        synced = "";
        say(Component.translatable(on ? "milosmap_waypoints.live.on" : "milosmap_waypoints.live.off"));
    }

    @Override
    public void init() {
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.milosmap_waypoints.open", InputConstants.UNKNOWN.getValue(), MilosMapClient.keyCategory));
        setKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.milosmap_waypoints.open_set", InputConstants.UNKNOWN.getValue(), MilosMapClient.keyCategory));
    }

    /** Läuft abgelaufene private Sets in den Verlauf räumen. */
    private static void expire() {
        OwnPoints own = OwnPointsFeature.points();
        if (own == null) return;
        try {
            for (String name : own.expire(System.currentTimeMillis())) say(Component.translatable("milosmap_waypoints.expired", name));
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot remove an expired set: {}", e.toString());
        }
    }

    @Override
    public void tick(Minecraft mc) {
        while (openKey.consumeClick()) MilosMapClient.requestMap("waypoints");
        while (setKey.consumeClick()) {
            openSet = Settings.option(KEY_SET, OwnPoints.PRIVATE);
            MilosMapClient.requestMap("waypoints");
        }
        if (++ticks % 20 != 0) return;
        expire();
        Symbols.tick();
        String scope = scope();
        if (scope == null || mc.level == null) {
            synced = "";
            return;
        }
        if (state().empty(scope)) return;
        String world = minimap.world();
        boolean complete = Members.objects().complete();
        String now = scope + "|" + world + "|" + Members.objects().revision() + "|" + complete;
        if (world == null || now.equals(synced)) return;
        synced = now;
        XaeroSync.Result result = new XaeroSync(state(), minimap).update(scope, groups(), points(), dimension(), complete);
        keep();
        if (result.changed() + result.removed() > 0) say(Component.translatable("milosmap_waypoints.updated", result.changed() + result.removed()));
    }

    @Override
    public void hud(GuiGraphicsExtractor g) {
        WorldMarkers.draw(g);
    }

    @Override
    public String settingsSection() { return "map"; }

    @Override
    public void settings(SidePanel panel) {
        panel.toggle("wp_world", "milosmap_waypoints.in_world", Waypoints::inWorld,
                () -> Settings.setOption("waypoints.world", inWorld() ? "off" : null), "milosmap_waypoints.in_world_tip");
    }

    @Override
    public void disconnected() {
        synced = "";
        moving = null;
        pending = null;
        openSet = null;
    }

    // ----- Ändern ------------------------------------------------------------------------------------------------------------

    /** Die letzte Ablehnung; der Reiter zeigt sie, denn den Chat sieht man bei offener Karte nicht. */
    static Component error;

    /** Schickt eine Änderung; bei Erfolg steht sie sofort hier, sonst sagt der Chat, warum nicht. */
    static void send(JsonObject request, Consumer<JsonObject> done) {
        error = null;
        // Verschieben und Koppeln brauchen nach dem Erfolg nichts.
        Requests.send(request, done != null ? done : answer -> {}, problem -> {
            error = problem;
            say(problem.copy().withStyle(ChatFormatting.RED));
        });
    }

    /** Wie {@link #send}, aber {@code after} läuft am Ende in jedem Fall: für Knöpfe, die so lange nichts tun. */
    static void send(JsonObject request, Consumer<JsonObject> done, Runnable after) {
        error = null;
        Requests.send(request, answer -> {
            after.run();
            done.accept(answer);
        }, problem -> {
            after.run();
            error = problem;
            say(problem.copy().withStyle(ChatFormatting.RED));
        });
    }

    static void startMoving(Spot spot) {
        moving = spot;
    }

    /**
     * Löscht einen Punkt ohne Nachfrage; er steht danach im Verlauf. Geteilte darf nur das Team löschen.
     */
    static void delete(Spot spot, MapView view) {
        OwnPoints own = OwnPointsFeature.points();
        if (own == null) return;
        if (spot.own() != null) {
            try {
                if (own.remove(spot.own())) view.toast(Component.translatable("milosmap_waypoints.own.removed", spot.name()).getString());
            } catch (IOException e) {
                say(Component.translatable("milosmap_waypoints.own.failed"));
            }
            view.rebuild();
            return;
        }
        if (!Members.team()) {
            view.toast(Component.translatable("milosmap_waypoints.no_right").getString());
            return;
        }
        Points.Point point = spot.server();
        Points.Group group = group(point.group());
        send(Points.delete("waypoint", point.id(), point.rev()), answer -> {
            remember(point, group, dimension());
            view.toast(Component.translatable("milosmap_waypoints.own.removed", point.title()).getString());
            view.rebuild();
        });
    }

    /** Einen auf dem Server gelöschten Punkt für den Verlauf merken. */
    static void remember(Points.Point point, Points.Group group, String dimension) {
        OwnPoints own = OwnPointsFeature.points();
        var sides = point.stored();
        if (own == null || sides.isEmpty()) return;
        String side = sides.containsKey(dimension) ? dimension : sides.keySet().iterator().next();
        Points.Pos pos = sides.get(side);
        try {
            own.remember(new OwnPoints.Own(point.title(), side, pos.x(), pos.y() == null ? 64 : pos.y(), pos.z(), false, null,
                    Marker.categoryOf(point.color()), point.icon()), group == null ? null : group.name(), point.group(), point.color());
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot keep the deleted waypoint: {}", e.toString());
        }
    }

    // ----- Karte -------------------------------------------------------------------------------------------------------------

    /** Der Punkt, dessen Marker an dieser Stelle des Schirms liegt. */
    private static Spot at(MapView view, double x, double y) {
        return shown() ? at(view, here(view), x, y) : null;
    }

    /** Die Punkte, die in diese Ansicht gehören: im Schnitt nur die auf der gezeigten Höhe. */
    private static List<Spot> here(MapView view) {
        return spots(Points.dimensionOf(view.layer())).stream().filter(spot -> !spot.death() && PointVisibility.outsideCut(spot.set()) || Heights.visible(view.layer(), spot.y())).toList();
    }

    private static Spot at(MapView view, List<Spot> spots, double x, double y) {
        Spot near = null;
        double best = NEAR + 0.5;
        for (Spot spot : spots) {
            double[] at = view.place(spot.x() + 0.5, spot.z() + 0.5);
            double away = Math.max(Math.abs(at[0] - x), Math.abs(at[1] - y));
            if (away < best) {
                best = away;
                near = spot;
            }
        }
        return near;
    }

    private static boolean same(Spot a, Spot b) {
        if (a == null || b == null) return false;
        return a.own() != null ? a.own().equals(b.own()) : b.server() != null && a.server().id().equals(b.server().id());
    }

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        if (!shown()) return;
        List<Spot> spots = here(view);
        Spot hovered = at(view, spots, mouseX, mouseY), top = null;
        for (Spot spot : spots) {
            double[] at = view.place(spot.x() + 0.5, spot.z() + 0.5);
            int x = (int) Math.round(at[0]), y = (int) Math.round(at[1]);
            if (x < -60 || y < -10 || x > view.width() + 60 || y > view.height() + 10) continue;
            if (same(spot, hovered) || same(spot, moving)) {
                top = spot;
                continue;
            }
            if (view.zoom() < 0.5 && !spot.death()) Marker.dot(g, x, y, 1, spot.color(), 0xD0222222);
            else mark(g, x, y, spot, false);
        }
        WaypointPanel.Ghost ghost = WaypointPanel.ghost();
        if (ghost != null && ghost.dimension().equals(Points.dimensionOf(view.layer()))) {
            double[] at = view.place(ghost.x() + 0.5, ghost.z() + 0.5);
            int x = (int) Math.round(at[0]), y = (int) Math.round(at[1]);
            Marker.draw(g, x, y, 3, 0x80C0C0C0, "", false);
            if (Math.abs(x - mouseX) <= NEAR && Math.abs(y - mouseY) <= NEAR)
                Marker.label(g, view.font(), x, y + 8, ghost.title() == null ? "" : ghost.title(),
                        Component.translatable("milosmap_waypoints.ghost").getString());
        }
        // Der Punkt unter der Maus liegt über allen.
        if (top == null) return;
        double[] at = view.place(top.x() + 0.5, top.z() + 0.5);
        int x = (int) Math.round(at[0]), y = (int) Math.round(at[1]);
        mark(g, x, y, top, true);
        Marker.label(g, view.font(), x, y + 8, top.name(),
                words(top) + "  ·  " + Component.translatable("milos_map.menu.copy_hint").getString());
        Marker.people(g, view.font(), x, y + 29, top.server() != null ? Places.memberList(top.server().id()) : top.own().members());
    }

    private static void mark(GuiGraphicsExtractor g, int x, int y, Spot spot, boolean marked) {
        if (spot.death()) {
            Marker.dot(g, x, y, 6, 0xFF202020, marked ? GuiStyle.WHITE : spot.color());
            Icons.draw(g, "grave", x - 6, y - 6);
        } else {
            Marker.draw(g, x, y, 2, spot.color(), spot.icon(), marked);
        }
    }

    static String words(Spot spot) {
        return spot.x() + (spot.y() == null ? " " : " " + spot.y() + " ") + spot.z();
    }

    @Override
    public void drawOver(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        if (moving == null) return;
        String words = Component.translatable("milosmap_waypoints.moving", moving.name()).getString();
        int w = view.font().width(words) + 10, x = (view.width() - w) / 2;
        g.fill(x, 28, x + w, 42, 0xC0000000);
        g.text(view.font(), words, x + 5, 31, 0xFFFFD060);
    }

    @Override
    public boolean mousePressed(MapView view, MouseButtonEvent event) {
        if (moving == null || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        Spot spot = moving;
        String dimension = Points.dimensionOf(view.layer());
        moving = null;
        if (dimension == null) return false;
        GuiStyle.clickSound();
        double[] to = view.pointed(event.x(), event.y());
        int x = (int) Math.floor(to[0]), z = (int) Math.floor(to[1]);
        if (spot.own() != null) {
            OwnPoints.Own old = spot.own();
            try {
                OwnPoints own = OwnPointsFeature.points();
                if (own != null) own.replace(old, new OwnPoints.Own(old.name(), dimension, x, old.y(), z, old.death(), old.set(),
                        old.category(), old.icon(), old.people()));
            } catch (IOException e) {
                say(Component.translatable("milosmap_waypoints.own.failed"));
            }
            view.rebuild();
            return true;
        }
        Points.Point point = point(spot.server().id());
        if (point == null) return true;
        Points.Pos old = point.at(dimension);
        send(Points.change("waypoint", point.id(), point.rev(),
                Points.moved(point, dimension, new Points.Pos(x, old == null ? null : old.y(), z))), null);
        return true;
    }

    /** Der letzte angeklickte Marker und wann; erst der Doppelklick kopiert seine Koordinaten. */
    private static Spot lastSpot;
    private static long lastClick;

    /** Ein Klick auf einen Marker zeigt nur ihn; der Doppelklick kopiert seine Koordinaten. */
    @Override
    public boolean clicked(MapView view, double x, double y) {
        Spot spot = at(view, x, y);
        if (spot == null) return reopen(view, x, y);
        GuiStyle.clickSound();
        // Ein besonderer Ort öffnet seine Infotafel; dort stehen auch die Koordinaten.
        Places.Info info = spot.server() == null ? null : Places.of(spot.server().id());
        long now = System.currentTimeMillis();
        boolean twice = same(spot, lastSpot) && now - lastClick < 500;
        lastSpot = spot;
        lastClick = now;
        if (twice) copy(view, words(spot));
        else if (info != null && info.special()) InfoBoard.open(view, info.id());
        return true;
    }

    /** Ein Klick auf den Geister-Wegpunkt öffnet den angefangenen Entwurf wieder. */
    private static boolean reopen(MapView view, double x, double y) {
        WaypointPanel.Ghost ghost = WaypointPanel.ghost();
        if (ghost == null || !ghost.dimension().equals(Points.dimensionOf(view.layer()))) return false;
        double[] at = view.place(ghost.x() + 0.5, ghost.z() + 0.5);
        if (Math.abs(at[0] - x) > NEAR || Math.abs(at[1] - y) > NEAR) return false;
        GuiStyle.clickSound();
        pending = new Edit(null, ghost.dimension(), ghost.fromX(), ghost.fromZ());
        view.open("waypoints");
        return true;
    }

    /** Ein Marker unter der Maus, soweit andere Teile ihn kennen müssen. {@code server}: seine Kennung beim Kartenserver. */
    public record Target(String key, String name, String server) {}

    public static Target target(MapView view, double x, double y) {
        Spot spot = shown() ? at(view, x, y) : null;
        if (spot == null || spot.death()) return null;
        String key = spot.server() != null ? spot.server().id() : key(Points.dimensionOf(view.layer()), spot.x(), spot.z());
        return new Target(key, spot.name(), spot.server() == null ? "" : spot.server().id());
    }

    private static String key(String dimension, int x, int z) {
        return "own:" + dimension + ":" + x + ":" + z;
    }

    /** Die Kennungen aller Marker dieser Dimension, an denen Bilder hängen können. */
    public static Set<String> keys(String dimension) {
        Set<String> keys = new java.util.HashSet<>();
        if (dimension == null || !shown()) return keys;
        for (Spot spot : spots(dimension)) keys.add(spot.server() != null ? spot.server().id() : key(dimension, spot.x(), spot.z()));
        return keys;
    }

    static void copy(MapView view, String words) {
        Minecraft.getInstance().keyboardHandler.setClipboard(words);
        view.toast(Component.translatable("milosmap_waypoints.copied", words).getString());
    }

    @Override
    public boolean keyPressed(MapView view, KeyEvent event) {
        if (moving != null && event.key() == InputConstants.KEY_ESCAPE) {
            moving = null;
            return true;
        }
        // Am Mac ist „Entfernen“ die Rücktaste.
        if (event.key() != InputConstants.KEY_DELETE && event.key() != InputConstants.KEY_BACKSPACE) return false;
        Minecraft mc = Minecraft.getInstance();
        Spot spot = at(view, mc.mouseHandler.getScaledXPos(mc.getWindow()), mc.mouseHandler.getScaledYPos(mc.getWindow()));
        if (spot == null) return false;
        delete(spot, view);
        return true;
    }

    @Override
    public void menu(MapMenu menu, MapPoint at, MapView view) {
        String dimension = Points.dimensionOf(at.layer());
        if (dimension == null || at.dragged() || ServerRules.blocked(ServerRules.Block.WAYPOINTS) || OwnPointsFeature.points() == null) return;
        Spot spot = at(view, at.screenX(), at.screenY());
        if (spot == null) {
            // Auf dem eigenen Kopf ist genau der Standort gemeint, dann kennt das Formular auch die Höhe.
            var player = Minecraft.getInstance().player;
            double[] head = player == null ? null : player.level().dimensionType().hasCeiling() ? view.place(player.getX(), player.getZ())
                    : view.place(player.getX(), player.getY(), player.getZ());
            // Ist ein Block groß genug zum Treffen, zählt nur der eigene: Sonst sprang ein Klick daneben auf den Standort.
            boolean self = head != null && dimension.equals(dimension()) && (player.getBlockX() == at.blockX() && player.getBlockZ() == at.blockZ()
                    || view.screenX(1) - view.screenX(0) < 2 && Math.abs(head[0] - at.screenX()) <= NEAR + 2 && Math.abs(head[1] - at.screenY()) <= NEAR + 2);
            int x = self ? player.getBlockX() : at.blockX(), z = self ? player.getBlockZ() : at.blockZ();
            menu.add("wp_here", Component.translatable(self ? "milosmap_waypoints.add_here" : "milosmap_waypoints.menu.here"), () -> {
                pending = new Edit(null, dimension, x, z);
                view.open("waypoints");
                view.rebuild();
            });
            return;
        }
        menu.kind(MapMenu.Kind.POINT);
        menu.coords(words(spot), clipboard -> copy(view, clipboard));
        Places.Info info = spot.server() == null ? null : Places.of(spot.server().id());
        if (info != null && info.worthShowing()) {
            menu.add("wp_info", Component.translatable("milosmap_waypoints.menu.info"), () -> InfoBoard.open(view, info.id()));
        }
        boolean editable = spot.own() != null || Members.team() || spot.server() != null && Places.editable(spot.server().id());
        if (editable && !spot.death()) {
            menu.add("wp_edit", Component.translatable("milosmap_waypoints.menu.edit"), () -> {
                pending = new Edit(spot, dimension, spot.x(), spot.z());
                view.open("waypoints");
                view.rebuild();
            });
            menu.add("wp_move", Component.translatable("milosmap_waypoints.menu.move"), () -> startMoving(spot));
        }
        Points.Point point = spot.server();
        if (point != null) {
            if (editable && !Points.END.equals(dimension)) {
                menu.add("wp_couple", Component.translatable(point.coupled() ? "milosmap_waypoints.menu.decouple" : "milosmap_waypoints.menu.couple"),
                        () -> send(Points.change("waypoint", point.id(), point.rev(),
                                point.coupled() ? Points.decoupled(point) : Points.coupled(point, dimension)), answer ->
                                        view.toast(io.github.josuam.milosmap.mapscreen.SidePanel.text(point.coupled() ? "milosmap_waypoints.unlinked" : "milosmap_waypoints.linked"))));
            }
            if (minimap.world() != null) menu.add("wp_xaero", Component.translatable("milosmap_waypoints.menu.xaero"), () -> ask(point));
        }
        if (editable) menu.danger("wp_delete", Component.translatable("milosmap_waypoints.menu.delete"), () -> delete(spot, view));
    }

    // ----- Chat und Befehle --------------------------------------------------------------------------------------------------

    static String words(Points.Pos pos) {
        return pos.x() + (pos.y() == null ? " " : " " + pos.y() + " ") + pos.z();
    }

    private static MutableComponent button(String label, String command) {
        return Component.literal(label).withStyle(style -> style.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private static void say(Component message) {
        MilosMapClient.chat(MilosMapClient.prefixed(message));
    }

    /** Eine Zeile je Punkt: Set, Name, Stelle, „Kopieren“ und mit Xaero „In Xaero“. */
    private static void line(Points.Group group, Points.Point point) {
        String dimension = dimension();
        Points.Pos pos = point.at(dimension);
        String shownIn = dimension;
        if (pos == null) {
            var first = point.all().entrySet().stream().findFirst().orElse(null);
            if (first == null) return;
            shownIn = first.getKey();
            pos = first.getValue();
        }
        String copy = words(pos);
        MutableComponent line = Component.literal(group.name() + " › " + point.title() + "  ").append(Component.literal(copy).withStyle(ChatFormatting.GRAY));
        if (shownIn != null && !shownIn.equals(dimension)) line.append(" (").append(Component.translatable("milosmap_waypoints.dim." + shownIn)).append(")");
        line.append(" ").append(Component.literal("[" + Component.translatable("milosmap_waypoints.copy").getString() + "]")
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.CopyToClipboard(copy))));
        if (minimap.world() != null) {
            line.append(" ").append(button("[" + Component.translatable("milosmap_waypoints.menu.xaero").getString() + "]", "/map wp xaero " + point.id()));
        }
        say(line);
    }

    private static boolean ready() {
        if (!connected()) say(Component.translatable("milosmap_waypoints.not_connected"));
        else if (groups().isEmpty()) say(Component.translatable("milosmap_waypoints.empty"));
        else return true;
        return false;
    }

    /** {@code /map waypoints [<Set> [reset]]}. */
    private static void waypoints(String words) {
        if (!ready()) return;
        boolean reset = words.endsWith(" reset");
        String name = reset ? words.substring(0, words.length() - " reset".length()).trim() : words;
        List<Points.Group> groups = groups();
        Points.Group group = groups.stream().filter(g -> g.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (group != null) {
            fetch(group, reset);
            return;
        }
        if (!name.isEmpty()) say(Component.translatable("milosmap_waypoints.unknown_set", name));
        MutableComponent line = Component.translatable("milosmap_waypoints.sets");
        for (Points.Group g : groups) line.append(" ").append(button("[" + g.name() + "]", "/map waypoints " + g.name()));
        say(line);
    }

    /** {@code /map coords [<Set>] [<Name>]}. */
    private static void coords(String words) {
        if (!ready()) return;
        List<Points.Group> groups = groups();
        List<Points.Point> points = points();
        String wanted = words.toLowerCase(Locale.ROOT);
        int printed = 0, left = 0;
        for (Points.Group group : groups) {
            String set = group.name().toLowerCase(Locale.ROOT);
            for (Points.Point point : points) {
                if (!point.group().equals(group.id())) continue;
                String name = point.title().toLowerCase(Locale.ROOT);
                if (!wanted.isEmpty() && !wanted.equals(set) && !wanted.equals(set + " " + name) && !wanted.equals(name)) continue;
                if (printed < 30) {
                    line(group, point);
                    printed++;
                } else left++;
            }
        }
        if (left > 0) say(Component.translatable("milosmap_waypoints.more", left));
        if (printed == 0) say(Component.translatable("milosmap_waypoints.unknown_point", words));
    }

    private static CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (Points.Group group : groups()) if (group.name().toLowerCase(Locale.ROOT).startsWith(typed)) builder.suggest(group.name());
        return builder.buildFuture();
    }

    private static com.mojang.brigadier.builder.ArgumentBuilder<FabricClientCommandSource, ?> named(String word, Consumer<String> run) {
        return io.github.josuam.milosmap.commands.Cmd.quiet(word).executes(ctx -> {
            run.accept("");
            return 1;
        }).then(ClientCommands.argument("name", StringArgumentType.greedyString())
                .suggests((ctx, builder) -> suggest(builder))
                .executes(ctx -> {
                    run.accept(StringArgumentType.getString(ctx, "name").trim());
                    return 1;
                }));
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(named("waypoints", Waypoints::waypoints));
        map.then(named("coords", Waypoints::coords));
        // Nur zum Anklicken im Chat.
        map.then(io.github.josuam.milosmap.commands.Cmd.quiet("wp")
                .then(literal("xaero").then(ClientCommands.argument("point", StringArgumentType.word()).executes(ctx -> {
                    Points.Point point = point(StringArgumentType.getString(ctx, "point"));
                    if (point != null) ask(point);
                    return 1;
                })))
                .then(literal("put").then(ClientCommands.argument("point", StringArgumentType.word())
                        .then(ClientCommands.argument("set", StringArgumentType.greedyString()).executes(ctx -> {
                            put(StringArgumentType.getString(ctx, "point"), StringArgumentType.getString(ctx, "set"));
                            return 1;
                        }))))
                .then(literal("live").then(ClientCommands.argument("kind", StringArgumentType.word())
                        .then(ClientCommands.argument("id", StringArgumentType.word())
                                .then(literal("on").executes(ctx -> {
                                    live(StringArgumentType.getString(ctx, "kind"), StringArgumentType.getString(ctx, "id"), true);
                                    return 1;
                                }))
                                .then(literal("off").executes(ctx -> {
                                    live(StringArgumentType.getString(ctx, "kind"), StringArgumentType.getString(ctx, "id"), false);
                                    return 1;
                                }))))));
    }
}
