package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.Hud;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.share.core.Maps;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Was der Spieler über die Verbindung erfährt: die Zeile in den Einstellungen und die Meldung nach dem Betreten. */
final class ShareStatus {
    /** Until when the outcome of the join is waited for ({@link System#nanoTime}); 0: nothing to tell. */
    private static long joinDeadline;

    private ShareStatus() {}

    /** A server was joined: say within 20 seconds whether sharing works here. */
    static void awaitJoin() {
        joinDeadline = Settings.enabled && ShareConfig.enabled ? System.nanoTime() + TimeUnit.SECONDS.toNanos(20) : 0;
    }

    static void forgetJoin() {
        joinDeadline = 0;
    }

    /** Every tick while sharing: tells the outcome of the join as soon as it is clear. */
    static void joinStatus(String address) {
        if (joinDeadline == 0) return;
        boolean lobby = MapDirectory.freshLobby(address);
        if (lobby || ShareConnection.state() == Sender.State.CONNECTED
                && Objects.equals(Whereabouts.world(), ShareConnection.sharingWorld()) && MapDirectory.fresh(ShareConnection.sharingMap())) {
            joinStatus(true);
        } else if (System.nanoTime() >= joinDeadline ||
                Whereabouts.world() != null && MapDirectory.answered() && MapDirectory.resolve(address) == null) {
            joinStatus(false);
        }
    }

    static void joinStatus(boolean connected) {
        if (joinDeadline == 0) return;
        joinDeadline = 0;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        if (connected) {
            Hud.notice(Component.translatable("milos_map.share.join.true" + (ShareConfig.position ? "" : ".position_off")).withStyle(ChatFormatting.GREEN));
            return;
        }
        player.sendSystemMessage(Component.translatable("milos_map.share.join." + connected
                        + (connected && !ShareConfig.position ? ".position_off" : ""))
                .withStyle(connected ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    private static Component text(Sender.State state) {
        return Component.translatable("milos_map.share.state." + state.name().toLowerCase(Locale.ROOT));
    }

    /** What the settings screen says about the connection. */
    static Component status() {
        if (!ShareConfig.enabled) return Component.translatable("milos_map.share.status.off");
        Sender.State problem = MapDirectory.relevantProblem();
        if (!MapDirectory.knowsWorlds()) {
            if (problem != null) return text(problem);
            if (!ShareConfig.worldsAll().isEmpty()) return Component.translatable("milos_map.share.status.no_areas");
            return Component.translatable(Whereabouts.server() == null ? "milos_map.share.status.no_server" : "milos_map.share.state.connecting");
        }
        if (problem == Sender.State.WRONG_KEY || problem == Sender.State.WRONG_ADDRESS) return text(problem);
        String address = Whereabouts.server();
        if (address == null) return Component.translatable("milos_map.share.status.no_server");
        if (!MapDirectory.addressKnown(address)) {
            return Component.translatable("milos_map.share.status.other_server", MapDirectory.allAddresses());
        }
        if (Whereabouts.world() == null) return Component.translatable("milos_map.share.problem.no_world");
        if (MapDirectory.anyLobby(address)) return Component.translatable("milos_map.share.status.lobby");
        Maps.Found found = MapDirectory.resolve(address);
        if (ShareConnection.refusedHere() || found == null) return Component.translatable("milos_map.share.status.other_world");
        Sender.State now = ShareConnection.state();
        if (now == null || now == Sender.State.CONNECTING) return Component.translatable("milos_map.share.state.connecting");
        if (now != Sender.State.CONNECTED) return text(now);
        Worlds.World sharing = ShareConnection.sharing();
        int sent = ShareConnection.sentColumns();
        Worlds.Area area = areaHere();
        if (area == null && Members.extended() && sharing != null && locked()) return Component.translatable("milos_map.share.status.locked");
        if (area == null && Members.extended() && sharing != null && widenedHere()) {
            return Component.translatable("milos_map.share.status.members", sent);
        }
        if (area == null) return Component.translatable("milos_map.share.status.outside", sharing == null ? "" : sharing.areaNames());
        long millis = ShareConnection.lastMillis();
        return millis < 0 ? Component.translatable("milos_map.share.status.ready", area.name())
                : Component.translatable("milos_map.share.status.sent", area.name(), sent, millis);
    }

    private static Worlds.Area areaHere() {
        Minecraft mc = Minecraft.getInstance();
        Worlds.World sharing = ShareConnection.sharing();
        if (sharing == null || mc.level == null || mc.player == null) return null;
        return sharing.areaAt(ChangeWatcher.dimension(mc.level), mc.player.getBlockX(), mc.player.getBlockZ());
    }

    private static boolean locked() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null && Members.scope(ShareConnection.sharing())
                .locked(ChangeWatcher.dimension(mc.level), mc.player.getBlockX(), mc.player.getBlockZ());
    }

    /** Outside the areas, but the map server takes it for its members. */
    private static boolean widenedHere() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null && Members.scope(ShareConnection.sharing())
                .areaAt(ChangeWatcher.dimension(mc.level), mc.player.getBlockX(), mc.player.getBlockZ()) != null;
    }

    static boolean working() {
        return ShareConfig.enabled && ShareConnection.state() == Sender.State.CONNECTED
                && (areaHere() != null || Members.extended() && ShareConnection.sharing() != null && widenedHere());
    }
}
