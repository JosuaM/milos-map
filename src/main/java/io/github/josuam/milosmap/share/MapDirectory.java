package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.Hud;
import io.github.josuam.milosmap.share.core.Line;
import io.github.josuam.milosmap.share.core.Maps;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Was der Kartenserver über seine Karten, Welten und Gebiete sagt: holen, merken und daraus beantworten, welche Karte
 * hier gilt. Nur Spielfaden; die Antworten der Anfragen werden dorthin weitergereicht.
 */
final class MapDirectory {
    /** How often the map server is asked again whether its maps, worlds and areas are still the same. */
    private static final long ASK_AGAIN_MS = 600_000, ASK_AFTER_FAILURE_MS = 30_000;
    /** On entering a world the lists are fetched again, but not more often than this (a command always does). */
    private static final long LISTS_AGAIN_MS = 300_000;
    /** The maps of the map server, as {@code /karten} last answered; {@code null} until it has said anything. */
    private static Maps maps;
    /** What the map server said about the worlds and areas of each map, map id to parsed answer. */
    private static final Map<String, Worlds> worldsByMap = new LinkedHashMap<>();
    /** Maps whose worlds the map server has answered for since this join (or restart). */
    private static final Set<String> freshWorlds = new HashSet<>();
    private static CompletableFuture<Maps.Answer> askingMaps;
    private static final Map<String, CompletableFuture<Worlds.Answer>> askingWorlds = new LinkedHashMap<>();
    /** When to ask the map server next. 0: right away, so every game start asks once. */
    private static long askAt;
    /** What the map server last said about each map ("" = the map list itself). A problem of a map you do not use stays quiet. */
    private static final Map<String, Sender.State> askProblems = new LinkedHashMap<>();
    /** The problem of the map that matters here, refreshed every tick on the game thread (also read by tests off it). */
    private static volatile Sender.State relevantState;
    /** When the lists were last complete, for the pause between fetches on entering a world. */
    private static long listsAt;
    /** {@code /map maps refresh}: tell the result once everything asked for has answered. */
    private static boolean reportLists;
    private static boolean reportMaps;
    /** Maps whose worlds could not be asked this round, for the report. */
    private static int listFailures;

    private MapDirectory() {}

    /** Forgets what was asked and reads what is stored; the next tick asks again. */
    static void restart() {
        var oldMaps = askingMaps;
        askingMaps = null;
        if (oldMaps != null) oldMaps.cancel(false);
        var oldWorlds = List.copyOf(askingWorlds.values());
        askingWorlds.clear();
        oldWorlds.forEach(request -> request.cancel(false));
        load();
        askAt = 0;
        askProblems.clear();
        relevantState = null;
        freshWorlds.clear();
        reportLists = reportMaps = false;
        listFailures = 0;
    }

    /** Another server was joined: what it says has to be asked for again. */
    static void joined() {
        freshWorlds.clear();
        askAt = 0;
    }

    static void disconnected() {
        reportLists = reportMaps = false;
    }

    static void clear() {
        worldsByMap.clear();
        maps = null;
    }

    static void askSoon() {
        askAt = 0;
    }

    /** What the map server last said, as stored: map id to raw answer for the worlds, the raw list for the maps. */
    static void load() {
        worldsByMap.clear();
        for (Map.Entry<String, String> e : ShareConfig.worldsAll().entrySet()) {
            Worlds w = Worlds.parse(e.getValue());
            if (w != null) worldsByMap.put(e.getKey(), w);
        }
        maps = Maps.parse(ShareConfig.maps);
    }

    /** Takes worlds and areas as if the map server had said them, for the map of the line (for the game test). */
    static void useWorlds(String answer) {
        Line line = Line.parse(ShareConfig.line);
        String id = line == null ? "" : line.map();
        ShareConfig.worldsFor(id, answer);
        Worlds w = Worlds.parse(answer);
        if (w != null) worldsByMap.put(id, w);
        else worldsByMap.remove(id);
    }

    static boolean knowsWorlds() {
        return !worldsByMap.isEmpty();
    }

    /** Whether the worlds of this map have been answered for since this join. */
    static boolean fresh(String map) {
        return freshWorlds.contains(map);
    }

    static boolean freshLobby(String address) {
        return freshWorlds.stream().anyMatch(id -> isLobby(id, address));
    }

    /** Nothing asked is still on its way. */
    static boolean answered() {
        return askingMaps == null && askingWorlds.isEmpty();
    }

    static boolean isLobby(String map, String address) {
        Worlds w = worldsByMap.get(map);
        return w != null && w.isLobby(address, Whereabouts.world());
    }

    /** Ob irgendeine bekannte Karte die Welt, in der du stehst, als Lobby führt. */
    static boolean anyLobby(String address) {
        return mapList().stream().anyMatch(e -> isLobby(e.id(), address));
    }

    /** The map the shared map in the game would show here, {@code null} if none applies. */
    static String shownMap(String address) {
        if (worldsByMap.isEmpty()) return null;
        // A picked map is shown even where the world belongs to another one; sending keeps to the world's own map.
        String pick = ShareConfig.mapPick;
        if (!pick.isEmpty() && mapList().stream().anyMatch(e -> e.id().equals(pick))) return pick;
        if (Whereabouts.world() == null) return viewMap(address);
        Maps.Found found = resolve(address);
        return found == null ? null : found.map();
    }

    /** Which map this world belongs to, over all known maps: exact fingerprint before wildcard. */
    static Maps.Found resolve(String address) {
        return Maps.find(mapList(), worldsByMap, address, Whereabouts.world());
    }

    /** Whether any known map takes blocks from this server address. */
    static boolean addressKnown(String address) {
        for (Maps.Entry e : mapList()) {
            Worlds w = worldsByMap.get(e.id());
            if (w != null && w.knowsAddress(address)) return true;
        }
        return false;
    }

    /** The addresses all known maps take blocks from, for the "wrong server" hint. */
    static String allAddresses() {
        List<String> all = new ArrayList<>();
        for (Maps.Entry e : mapList()) {
            Worlds w = worldsByMap.get(e.id());
            if (w == null) continue;
            for (Worlds.World wld : w.list()) for (String a : wld.addresses()) if (!all.contains(a)) all.add(a);
        }
        return String.join(", ", all);
    }

    /** While the world is not recognised yet: the first map (in order) that knows this server address. */
    private static String viewMap(String address) {
        for (Maps.Entry e : mapList()) {
            Worlds w = worldsByMap.get(e.id());
            if (w != null && w.knowsAddress(address)) return e.id();
        }
        return null;
    }

    /** The maps of the server: the answer of {@code /karten}, plus the map of the line as fallback. */
    static List<Maps.Entry> mapList() {
        Line line = Line.parse(ShareConfig.line);
        List<Maps.Entry> list = maps == null ? List.of() : maps.list();
        if (line != null && list.stream().noneMatch(e -> e.id().equals(line.map()))) {
            List<Maps.Entry> all = new ArrayList<>(list.size() + 1);
            all.add(new Maps.Entry(line.map(), line.map()));
            all.addAll(list);
            return all;
        }
        return list;
    }

    /** What {@code /karten} says about this map, {@code null} if it does not name it. */
    static Maps.Entry entry(String id) {
        return maps == null ? null : maps.entry(id);
    }

    /** The display name of a map: the one of {@code /karten}, or the id itself. */
    private static String mapName(String id) {
        Maps.Entry e = entry(id);
        return e == null ? id : e.name();
    }

    /** Once per game start, then every ten minutes: which maps, worlds and areas apply right now? */
    static void askLists(Line line) {
        long now = System.currentTimeMillis();
        if (now < askAt) return;
        askAt = now + ASK_AGAIN_MS;
        refreshLists(line, false);
    }

    /** A world was recognised: the lists of the map server may have changed since (a new event map, for example). */
    static void worldRecognised() {
        if (System.currentTimeMillis() - listsAt > LISTS_AGAIN_MS) {
            Line line = Line.parse(ShareConfig.line);
            if (line != null) refreshLists(line, false);
        }
    }

    /**
     * Asks the map server again: the list of maps and the worlds of every known map. Pending asks are kept unless
     * {@code force} (the command): then they are replaced and their late answers ignored.
     */
    static void refreshLists(Line line, boolean force) {
        if (line == null) return;
        if (force || askingMaps == null) {
            var old = askingMaps;
            askingMaps = Maps.ask(line);
            if (old != null) old.cancel(false);
            askWorlds(line, force, Set.of());
            askMaps(line, askingMaps);
        } else {
            askWorlds(line, force, Set.of());
        }
    }

    /** Asks {@code /welten} for every known map that has no ask pending (or all of them, with {@code force}). */
    private static void askWorlds(Line line, boolean force, Set<String> skip) {
        Map<String, CompletableFuture<Worlds.Answer>> started = new LinkedHashMap<>();
        for (Maps.Entry e : mapList()) {
            if (skip.contains(e.id())) continue;
            CompletableFuture<Worlds.Answer> old = askingWorlds.get(e.id());
            if (old != null && !force) continue;
            CompletableFuture<Worlds.Answer> asking = Worlds.ask(line.forMap(e.id()));
            askingWorlds.put(e.id(), asking);
            if (old != null) old.cancel(false);
            started.put(e.id(), asking);
        }
        started.forEach(MapDirectory::askWorld);
    }

    private static void askMaps(Line line, CompletableFuture<Maps.Answer> asking) {
        asking.whenComplete((answer, failure) -> Minecraft.getInstance().execute(() -> {
            if (askingMaps != asking) return;
            askingMaps = null;
            if (answer == null) {
                listFailures++;
                listsDone();
                return;
            }
            problem("", answer.problem());
            if (answer.problem() != null) listFailures++;
            if (answer.body() == null) {
                listsDone();
                return;
            }
            Set<String> known = new HashSet<>();
            for (Maps.Entry e : mapList()) known.add(e.id());
            Maps fresh = Maps.parse(answer.body());
            maps = fresh;
            if (!answer.body().equals(ShareConfig.maps)) {
                ShareConfig.maps = answer.body();
                ShareConfig.mapsAt = System.currentTimeMillis();
                ShareConfig.save();
            }
            // New maps on the list need their worlds asked for, too.
            askWorlds(line, false, known);
            listsDone();
        }));
    }

    private static void askWorld(String id, CompletableFuture<Worlds.Answer> asking) {
        asking.whenComplete((answer, failure) -> Minecraft.getInstance().execute(() -> {
            if (askingWorlds.get(id) != asking) return;
            askingWorlds.remove(id);
            if (answer == null) {
                freshWorlds.remove(id);
                listFailures++;
                listsDone();
                return;
            }
            problem(id, answer.problem());
            if (answer.problem() != null) listFailures++;
            if (answer.body() == null) {
                freshWorlds.remove(id);
                listsDone();
                return;
            }
            freshWorlds.add(id);
            String before = ShareConfig.worldsFor(id);
            Worlds fresh = Worlds.parse(answer.body());
            if (!Objects.equals(fresh, worldsByMap.get(id))) ShareConnection.allowAgain();
            if (fresh != null) worldsByMap.put(id, fresh);
            else worldsByMap.remove(id);
            if (!answer.body().equals(before)) {
                ShareConfig.worldsFor(id, answer.body());
                ShareConfig.save();
            }
            listsDone();
        }));
    }

    private static void problem(String map, Sender.State problem) {
        Sender.State before = problem == null ? askProblems.remove(map) : askProblems.put(map, problem);
        if (problem != null && problem != before) Diagnostics.note(problem.name());
        if (problem == Sender.State.UNREACHABLE) askAt = Math.min(askAt, System.currentTimeMillis() + ASK_AFTER_FAILURE_MS);
    }

    /** The map whose problems matter right now: the one shown (picked or the world's own), else the map of the line. */
    private static String relevantMap() {
        String address = Whereabouts.server();
        if (address != null) {
            String shown = shownMap(address);
            if (shown != null) return shown;
        }
        Line line = Line.parse(ShareConfig.line);
        return line == null ? "" : line.map();
    }

    /** Every tick: the last problem of the map that matters here, or of the map list if that map has none. */
    static void updateProblem() {
        String shown = relevantMap();
        Sender.State p = shown.isEmpty() ? null : askProblems.get(shown);
        relevantState = p != null ? p : askProblems.get("");
    }

    static Sender.State relevantProblem() {
        return relevantState;
    }

    /** Called whenever an ask has answered: the lists are complete once nothing is pending any more. */
    private static void listsDone() {
        if (!answered()) return;
        listsAt = System.currentTimeMillis();
        if (reportMaps) {
            reportMaps = false;
            showWritableMaps();
        }
        if (!reportLists) return;
        reportLists = false;
        Hud.notice(Component.translatable("milos_map.share.chat.maps_refreshed", mapList().size(), worldsByMap.size(), listFailures));
    }

    /** {@code /map maps refresh}: fetches the list of maps and the worlds of every map again, then says how it went. */
    static void refreshCommand() {
        Line line = Line.parse(ShareConfig.line);
        if (line == null) {
            ShareClient.say(Component.translatable("milos_map.share.problem.no_line"));
            return;
        }
        reportLists = true;
        listFailures = 0;
        refreshLists(line, true);
    }

    static void mapsCommand() {
        Line line = Line.parse(ShareConfig.line);
        if (line == null) {
            ShareClient.say(Component.translatable("milos_map.share.problem.no_line"));
            return;
        }
        reportMaps = true;
        refreshLists(line, true);
    }

    private static void showWritableMaps() {
        List<String> names = new ArrayList<>();
        for (Maps.Entry e : mapList()) {
            Worlds w = worldsByMap.get(e.id());
            if (freshWorlds.contains(e.id()) && w != null && w.list().stream().anyMatch(x -> !x.areas().isEmpty())) {
                names.add(e.name().equals(e.id()) ? e.id() : e.name() + " (" + e.id() + ")");
            }
        }
        String address = Whereabouts.server();
        Maps.Found found = address == null || Whereabouts.world() == null ? null : resolve(address);
        String here = found == null ? null : found.map();
        ShareClient.say(names.isEmpty() ? Component.translatable("milos_map.share.chat.no_writable_maps")
                : Component.translatable("milos_map.share.chat.writable_maps", String.join(", ", names),
                        here == null || !freshWorlds.contains(here) ? "–" : mapName(here)));
    }
}
