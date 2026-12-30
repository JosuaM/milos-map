package io.github.josuam.milosmap.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Features;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The few {@code /map} commands that are not easier in the panel, one class per topic. Managing is only suggested while the
 * connected map server has recognised the player as owner or team, and the lobby command only with the admin key.
 */
public final class Commands {
    private Commands() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> map() {
        LiteralArgumentBuilder<FabricClientCommandSource> map = Cmd.literal("map")
                .executes(ctx -> { MilosMapClient.requestMap("menu"); return 1; });
        LiteralArgumentBuilder<FabricClientCommandSource> help = Cmd.literal("help").executes(ctx -> help("all"));
        TeamCommands.helpTopics(help);
        help.then(ClientCommands.argument("page", IntegerArgumentType.integer(1)).executes(ctx -> pages(IntegerArgumentType.getInteger(ctx, "page"))));
        help.then(Cmd.rest("all", help));
        map.then(help);
        ShareCommands.register(map);
        GeneralCommands.register(map);
        for (Feature feature : Features.all()) feature.commands(map);
        // Last, so that everything above wins: anything else gets the overview instead of going to the server.
        map.then(Cmd.rest("all", map));
        return map;
    }

    /** The help of a topic in the chat; {@code all} also lists what only some players have. */
    public static int help(String topic) {
        if (topic.equals("all")) return pages(1);
        MilosMapClient.chat(Component.translatable("milos_map.help." + topic));
        return 1;
    }

    /** So viele Befehle stehen auf einer Seite der Hilfe: mehr passen nicht ohne Scrollen in den Chat. */
    private static final int PER_PAGE = 8;

    /** Alle Befehle seitenweise; unten zum Weiterklicken. */
    private static int pages(int asked) {
        MutableComponent all = Component.translatable("milos_map.help.all");
        TeamCommands.helpRights(all);
        String[] rows = all.getString().split("\n");
        int count = Math.max(1, (rows.length - 1 + PER_PAGE - 1) / PER_PAGE), page = Math.min(asked, count);
        MutableComponent text = Component.literal(rows[0]);
        for (int i = (page - 1) * PER_PAGE + 1; i < Math.min(rows.length, page * PER_PAGE + 1); i++) text.append("\n" + rows[i]);
        text.append("\n").append(turn("«", page - 1, page > 1)).append(" ")
                .append(Component.translatable("milos_map.help.page", page, count)).append(" ").append(turn("»", page + 1, page < count));
        MilosMapClient.chat(text);
        return 1;
    }

    private static Component turn(String sign, int to, boolean possible) {
        MutableComponent button = Component.literal("[ " + sign + " ]");
        if (!possible) return button.withStyle(ChatFormatting.DARK_GRAY);
        return button.withStyle(style -> style.withColor(ChatFormatting.GREEN).withClickEvent(new ClickEvent.RunCommand("/map help " + to)));
    }
}
