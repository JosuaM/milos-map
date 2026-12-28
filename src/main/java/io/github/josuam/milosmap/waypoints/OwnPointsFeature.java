package io.github.josuam.milosmap.waypoints;

import static io.github.josuam.milosmap.commands.Cmd.literal;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Text;
import java.io.IOException;
import java.util.List;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Eigene (private) Wegpunkte per Taste oder {@code /map point} und die Todespunkte, ganz ohne Kartenserver. Gezeichnet und
 * bedient werden sie mit den geteilten zusammen in {@link Waypoints}.
 */
public final class OwnPointsFeature implements Feature {
    static final int COLOR = 0xFF3FD0E8, DEATH = 0xFFB03030;

    private static OwnPoints points;
    private static MapStore of;

    private KeyMapping add;
    private boolean dead;

    /** Die Liste, wie sie zuletzt im Chat stand: Ihre Löschen-Knöpfe nennen Nummern daraus, auch wenn inzwischen Punkte fehlen. */
    private static List<OwnPoints.Own> listed = List.of();

    /** Die Punkte dieses Servers; {@code null} ohne offene Karte. */
    static OwnPoints points() {
        MapStore store = MilosMapClient.store();
        if (store == null) return null;
        if (store != of) {
            of = store;
            listed = List.of();
            points = new OwnPoints(store.root().resolve(OwnPoints.FILE));
        }
        return points;
    }

    /** Die eigenen Todespunkte dieser Dimension als Marken. */
    static List<Marks.Mark> marks(String dimension) {
        OwnPoints own = points();
        if (own == null || dimension == null) return List.of();
        return own.in(dimension).stream().filter(OwnPoints.Own::death)
                .map(p -> new Marks.Mark(p.x(), p.y(), p.z(), p.name(), DEATH, true, "")).toList();
    }

    static int revision() {
        OwnPoints own = points();
        return own == null ? 0 : own.revision();
    }

    private static boolean deathsKept() {
        return !"off".equals(Settings.option("ownDeaths", "on"));
    }

    @Override
    public void init() {
        add = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.milosmap_waypoints.add", InputConstants.UNKNOWN.getValue(), MilosMapClient.keyCategory));
    }

    @Override
    public void tick(Minecraft mc) {
        while (add.consumeClick()) addHere("");
        boolean now = mc.player != null && mc.player.isDeadOrDying();
        if (now && !dead) died(mc);
        dead = now;
    }

    private static void died(Minecraft mc) {
        OwnPoints own = points();
        String dimension = Waypoints.dimension();
        if (own == null || dimension == null || !deathsKept()) return;
        var at = mc.player.blockPosition();
        try {
            own.died(Component.translatable("milosmap_waypoints.own.death").getString(), dimension, at.getX(), at.getY(), at.getZ());
            if (!ServerRules.blocked(ServerRules.Block.WAYPOINTS)) {
                say(Component.translatable("milosmap_waypoints.own.died", at.getX() + " " + at.getY() + " " + at.getZ()));
            }
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Cannot keep the death point: {}", e.toString());
        }
    }

    private static void addHere(String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        var at = mc.player.blockPosition();
        OwnPoints own = points();
        String dimension = Waypoints.dimension();
        if (ServerRules.blocked(ServerRules.Block.WAYPOINTS)) {
            say(Component.translatable("milosmap_waypoints.own.forbidden"));
            return;
        }
        if (own == null || dimension == null) {
            say(Component.translatable("milos_map.msg.no_world"));
            return;
        }
        try {
            OwnPoints.Own point = own.add(Text.plain(name, 32), Component.translatable("milosmap_waypoints.own.point").getString(),
                    dimension, at.getX(), at.getY(), at.getZ());
            say(Component.translatable("milosmap_waypoints.own.added", point.name(), at.getX() + " " + at.getY() + " " + at.getZ()));
        } catch (IOException e) {
            say(Component.translatable("milosmap_waypoints.own.failed"));
        }
    }

    private static int list() {
        OwnPoints own = points();
        List<OwnPoints.Own> all = own == null || ServerRules.blocked(ServerRules.Block.WAYPOINTS) ? List.of() : own.all();
        if (all.isEmpty()) {
            say(Component.translatable("milosmap_waypoints.own.none"));
            return 1;
        }
        listed = all;
        for (int i = 0; i < all.size(); i++) {
            OwnPoints.Own p = all.get(i);
            String words = p.x() + " " + p.y() + " " + p.z();
            int number = i + 1;
            MutableComponent line = Component.literal(number + ". " + p.name() + "  ")
                    .append(Component.literal(words).withStyle(ChatFormatting.GRAY))
                    .append(" (").append(Component.translatable("milosmap_waypoints.dim." + p.dimension())).append(") ")
                    .append(Component.literal("[" + Component.translatable("milosmap_waypoints.copy").getString() + "]")
                            .withStyle(s -> s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.CopyToClipboard(words))))
                    .append(" ")
                    .append(Component.literal("[" + Component.translatable("milosmap_waypoints.own.delete").getString() + "]")
                            .withStyle(s -> s.withColor(ChatFormatting.RED).withClickEvent(new ClickEvent.RunCommand("/map point remove " + number))));
            MilosMapClient.chat(line);
        }
        return 1;
    }

    private static void say(Component message) {
        MilosMapClient.chat(MilosMapClient.prefixed(message));
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(literal("point").executes(ctx -> list())
                .then(literal("add").executes(ctx -> {
                    addHere("");
                    return 1;
                }).then(ClientCommands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                    addHere(StringArgumentType.getString(ctx, "name"));
                    return 1;
                })))
                .then(literal("remove").then(ClientCommands.argument("number", IntegerArgumentType.integer(1)).executes(ctx -> {
                    OwnPoints own = points();
                    int number = IntegerArgumentType.getInteger(ctx, "number");
                    if (own == null) return 1;
                    List<OwnPoints.Own> from = listed.isEmpty() ? own.all() : listed;
                    if (number > from.size()) return list();
                    OwnPoints.Own point = from.get(number - 1);
                    try {
                        if (!own.remove(point)) return list(); // schon weg: die Nummern von jetzt zeigen
                        say(Component.translatable("milosmap_waypoints.own.removed", point.name()));
                    } catch (IOException e) {
                        say(Component.translatable("milosmap_waypoints.own.failed"));
                    }
                    return 1;
                })))
                .then(literal("deaths").executes(ctx -> {
                    boolean on = !deathsKept();
                    Settings.setOption("ownDeaths", on ? null : "off");
                    say(Component.translatable(on ? "milosmap_waypoints.own.deaths_on" : "milosmap_waypoints.own.deaths_off"));
                    return 1;
                })));
    }

    @Override
    public void help(MutableComponent text) {
        text.append("\n").append(Component.translatable("milosmap_waypoints.own.help"));
    }
}
