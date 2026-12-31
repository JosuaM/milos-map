package io.github.josuam.milosmap;

import io.github.josuam.milosmap.core.AutoJoinRule;
import io.github.josuam.milosmap.share.ShareClient;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

/**
 * „Beim Start verbinden“, wie der Schnellstart eines Launchers: nur wenn du es selbst eingestellt hast (Standard aus), einmal
 * nach dem Spielstart, mit ein paar Sekunden zum Abbrechen, und nie nach Kick oder Abbruch ({@link AutoJoinRule}).
 */
public final class AutoJoin {
    public record Server(String name, String address) {}

    /** Vor dem Ordnernamen einer Welt: Ein „/“ kommt in keiner Serveradresse vor. */
    private static final String WORLD = "welt/";
    private static final int MOST = 8, MOST_WORLDS = 5;
    private static AutoJoinRule rule = new AutoJoinRule();

    private AutoJoin() {}

    static void tick(Minecraft mc) {
        var screen = mc.gui.screen();
        AutoJoinRule.Seen seen = mc.level != null || screen instanceof ConnectScreen || screen instanceof DisconnectedScreen ? AutoJoinRule.Seen.GAME
                : screen instanceof TitleScreen && mc.gui.overlay() == null ? AutoJoinRule.Seen.TITLE : AutoJoinRule.Seen.OTHER;
        if (!rule.due(seen) || !Settings.enabled || Settings.autojoin.isEmpty()) return;
        if (!isWorld(Settings.autojoin) && !ServerAddress.isValidAddress(Settings.autojoin)) return;
        if (isWorld(Settings.autojoin) && !mc.getLevelSource().levelExists(Settings.autojoin.substring(WORLD.length()))) return;
        mc.setScreenAndShow(new AutoJoinScreen(screen, Settings.autojoin));
    }

    /** Only the game test: as right after the start of the game. */
    public static void restartForTest() {
        rule = new AutoJoinRule();
    }

    /** Connects now, the same way the list of servers does. */
    static void join(net.minecraft.client.gui.screens.Screen parent, String address) {
        Minecraft mc = Minecraft.getInstance();
        if (isWorld(address)) {
            // Wie ein Klick in der Weltenliste: Fragt das Spiel nach (Sicherung, Umwandlung), bleibt das beim Spieler.
            mc.createWorldOpenFlows().openWorld(address.substring(WORLD.length()), () -> mc.setScreenAndShow(parent));
            return;
        }
        ServerList list = new ServerList(mc);
        list.load();
        ServerData data = null;
        for (int i = 0; i < list.size(); i++) if (list.get(i).ip.equalsIgnoreCase(address)) data = list.get(i);
        if (data == null) data = new ServerData(address, address, ServerData.Type.OTHER);
        ConnectScreen.startConnecting(parent, mc, ServerAddress.parseString(address), data, false, null);
    }

    /** The servers to choose from: the one you are on first, then your list of servers. */
    public static List<Server> servers() {
        List<Server> servers = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        ServerData now = mc.getCurrentServer();
        if (now != null && mc.level != null && now.ip != null) servers.add(new Server(now.name, now.ip.trim()));
        ServerList list = new ServerList(mc);
        list.load();
        for (int i = 0; i < list.size() && servers.size() < MOST; i++) {
            ServerData data = list.get(i);
            if (servers.stream().noneMatch(s -> s.address().equalsIgnoreCase(data.ip))) servers.add(new Server(data.name, data.ip));
        }
        addWorlds(servers);
        return servers;
    }

    public static boolean isWorld(String target) {
        return target.startsWith(WORLD);
    }

    /** Was in Meldungen steht: die Adresse, bei einer Welt ihr Name. */
    public static String label(String target) {
        if (!isWorld(target)) return target;
        String id = target.substring(WORLD.length());
        return worlds().stream().filter(w -> w.address().equals(target)).map(Server::name).findFirst().orElse(id);
    }

    private static List<Server> worlds = List.of();
    private static long worldsAt;

    /**
     * Die eigenen Welten, die zuletzt gespielte zuerst. Kurz gemerkt: Die Liste liest jede Welt von der Platte, und die
     * Befehlsvorschläge fragen bei jedem Tastendruck.
     */
    private static List<Server> worlds() {
        long now = System.currentTimeMillis();
        if (now - worldsAt > 5000) {
            worlds = readWorlds();
            worldsAt = now;
        }
        return worlds;
    }

    private static List<Server> readWorlds() {
        try {
            var source = Minecraft.getInstance().getLevelSource();
            return source.loadLevelSummaries(source.findLevelCandidates()).join().stream()
                    .filter(world -> !world.isDisabled()).sorted((a, b) -> Long.compare(b.getLastPlayed(), a.getLastPlayed()))
                    .map(world -> new Server(world.getLevelName(), WORLD + world.getLevelId())).toList();
        } catch (RuntimeException e) {
            MilosMapClient.LOG.warn("Cannot list the worlds: {}", e.toString());
            return List.of();
        }
    }

    private static void addWorlds(List<Server> targets) {
        List<Server> worlds = worlds();
        String here = currentWorld();
        worlds.stream().filter(w -> w.address().equals(here)).forEach(w -> targets.add(0, w));
        worlds.stream().filter(w -> !w.address().equals(here)).limit(MOST_WORLDS).forEach(targets::add);
    }

    /** Die eigene Welt, in der man gerade ist, oder {@code null}. */
    private static String currentWorld() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        return server == null ? null : WORLD + server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName();
    }

    /** {@code ""}: off. */
    public static void set(String address) {
        Settings.autojoin = address.trim();
        Settings.save();
    }

    /** {@code /map autojoin}: the server you are on; without one, what is set. */
    public static int commandHere() {
        String world = currentWorld();
        if (world != null) return command(world);
        String here = Minecraft.getInstance().level == null ? null : ShareClient.currentServer();
        if (here != null && !"test".equals(here)) return command(here);
        return note(Settings.autojoin.isEmpty() ? Component.translatable("milos_map.msg.autojoin_off")
                : Component.translatable("milos_map.msg.autojoin_on", label(Settings.autojoin)));
    }

    /** {@code /map autojoin <server>|off}. */
    public static int command(String server) {
        String address = server.trim();
        if (address.equalsIgnoreCase("off")) {
            set("");
            return note(Component.translatable("milos_map.msg.autojoin_off"));
        }
        if (isWorld(address) ? !Minecraft.getInstance().getLevelSource().levelExists(address.substring(WORLD.length()))
                : !ServerAddress.isValidAddress(address)) return tell(Component.translatable("milos_map.msg.autojoin_bad", address));
        set(address);
        return note(Component.translatable("milos_map.msg.autojoin_on", label(address)));
    }

    /** Bestätigungen stehen oben links, nur Fehler im Chat. */
    private static int note(Component text) {
        Hud.notice(text);
        return 1;
    }

    private static int tell(Component text) {
        MilosMapClient.chat(MilosMapClient.prefixed(text));
        return 1;
    }
}
