package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.share.core.Worlds;
import java.lang.ref.WeakReference;
import java.net.InetSocketAddress;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.world.level.Level;

/** Wo du gerade bist: die Verbindung zum Minecraft-Server, seine Adresse und die Welt dahinter. Nur Spielfaden. */
final class Whereabouts {
    /** How long a world is looked at before it is recognised: the spawn point arrives a moment after the world. */
    private static final int RECOGNISE_TICKS = 40;
    private static Connection joined;
    private static WeakReference<ClientLevel> entered = new WeakReference<>(null);
    private static int enteredTicks;
    private static String world;

    private Whereabouts() {}

    /** The connection of the game was announced; {@code false} if it is the one already known (a proxy moved you on). */
    static boolean join(Connection connection) {
        if (joined == connection) return false;
        joined = connection;
        return true;
    }

    static void disconnected() {
        joined = null;
    }

    /** What was recognised about the world no longer counts. */
    static void forget() {
        entered = new WeakReference<>(null);
        world = null;
    }

    /** The Minecraft server you are on; {@code null} in singleplayer and in the menu. */
    static String server() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (mc.hasSingleplayerServer()) return System.getProperty("milosmap.test") != null ? "test" : null;
        ServerData server = mc.getCurrentServer();
        if (server == null || server.ip == null) return null;
        String address = server.ip.trim().toLowerCase(Locale.ROOT);
        if (address.endsWith(":25565")) address = address.substring(0, address.length() - 6);
        while (address.endsWith(".")) address = address.substring(0, address.length() - 1);
        return address;
    }

    /**
     * The numeric address the game is really connected to, read from the existing connection only. Nothing is resolved
     * for this and nothing is sent to the Minecraft server. {@code null} while there is no connected multiplayer socket.
     */
    static String serverIp() {
        if (joined == null || !(joined.getRemoteAddress() instanceof InetSocketAddress address) || address.getAddress() == null) return null;
        return address.getAddress().getHostAddress().toLowerCase(Locale.ROOT);
    }

    /**
     * What the world behind the server address is recognised by: a lobby or an event world has another spawn point, other
     * heights or another name. In the Nether and the End it stays the one you came from. {@code null} while it is not known.
     */
    static String world() {
        return world;
    }

    /** Just arrived in another level and the time to recognise it is not over yet. */
    static boolean recognising() {
        return world == null && enteredTicks < RECOGNISE_TICKS;
    }

    /** Every tick. {@code true} in the one tick in which the level has been looked at ({@link #world} may still be unknown). */
    static boolean recognise(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return false;
        boolean base = level.dimension() != Level.NETHER && level.dimension() != Level.END;
        if (entered.get() != level) {
            entered = new WeakReference<>(level);
            enteredTicks = 0;
            if (base) world = null;
        }
        if (world != null || enteredTicks >= RECOGNISE_TICKS || ++enteredTicks < RECOGNISE_TICKS) return false;
        BlockPos spawn = level.getRespawnData().pos();
        if (base) {
            String id = level.getSeaLevel() + "|" + level.getMinY() + "|" + level.getHeight() + "|" + spawn.getX() + "," + spawn.getZ();
            if (level.dimension() != Level.OVERWORLD) id += "|" + level.dimension().identifier();
            world = id;
        } else {
            // Joined straight into the Nether or the End: the world you were in last, if the spawn point is still the same.
            world = Worlds.remembered(ShareConfig.lastWorld, server(), spawn.getX(), spawn.getZ());
        }
        return true;
    }

    /** Keeps the world you are in for a later join straight into the Nether or the End. */
    static void remember(Minecraft mc, String address) {
        if (mc.level.dimension() == Level.NETHER || mc.level.dimension() == Level.END) return;
        String memory = Worlds.memory(address, world);
        if (memory.equals(ShareConfig.lastWorld)) return;
        ShareConfig.lastWorld = memory;
        ShareConfig.save();
    }
}
