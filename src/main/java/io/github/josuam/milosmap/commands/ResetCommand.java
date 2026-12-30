package io.github.josuam.milosmap.commands;

import static io.github.josuam.milosmap.commands.Cmd.leaf;
import static io.github.josuam.milosmap.commands.Cmd.literal;
import static io.github.josuam.milosmap.commands.Cmd.other;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.FreshStart;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import java.io.IOException;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** {@code /map reset}: fragt erst, ob nur die Einstellungen oder alles wie frisch installiert. */
final class ResetCommand {
    private ResetCommand() {}

    static LiteralArgumentBuilder<FabricClientCommandSource> tree() {
        return leaf("reset", ctx -> ask("milos_map.reset.ask", choice("milos_map.reset.settings", "settings"), choice("milos_map.reset.all", "all")))
                .then(leaf("settings", ctx -> settings()))
                .then(literal("all")
                        .executes(ctx -> ask("milos_map.reset.all_ask", choice("milos_map.reset.all_yes", "all confirm"), choice("milos_map.reset.no", "cancel")))
                        .then(leaf("confirm", ctx -> everything()))
                        .then(other("all", "confirm")))
                .then(leaf("cancel", ctx -> cancel()))
                .then(other("all", "settings", "all", "cancel"));
    }

    private static int ask(String question, Component first, Component second) {
        MilosMapClient.chat(MilosMapClient.prefixed(Component.translatable(question).append("\n").append(first).append("  ").append(second)));
        return 1;
    }

    private static Component choice(String key, String words) {
        return Component.literal("[").append(Component.translatable(key)).append("]")
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.RunCommand("/map reset " + words)));
    }

    private static int settings() {
        Settings.forgetAll();
        MinimapSettings.forget();
        MilosMapClient.reset();
        return 1;
    }

    private static int everything() {
        try {
            FreshStart.ask(FabricLoader.getInstance().getConfigDir());
            MutableComponent text = Component.translatable("milos_map.reset.planned").append(" ");
            MilosMapClient.chat(MilosMapClient.prefixed(text.append(choice("milos_map.reset.no", "cancel"))));
        } catch (IOException e) {
            failed(e);
        }
        return 1;
    }

    private static int cancel() {
        try {
            FreshStart.cancel(FabricLoader.getInstance().getConfigDir());
            MilosMapClient.chat(MilosMapClient.prefixed(Component.translatable("milos_map.reset.cancelled")));
        } catch (IOException e) {
            failed(e);
        }
        return 1;
    }

    private static void failed(IOException e) {
        MilosMapClient.LOG.warn("Reset failed", e);
        MilosMapClient.chat(MilosMapClient.prefixed(Component.translatable("milos_map.reset.failed")));
    }
}
