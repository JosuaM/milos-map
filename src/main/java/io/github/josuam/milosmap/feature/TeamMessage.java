package io.github.josuam.milosmap.feature;

import io.github.josuam.milosmap.MilosMapClient;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;

/**
 * Der eine Rahmen für alles, was das Team im Chat gemeldet bekommt: jede Zeile mit derselben orangen Leiste, die erste mit
 * „TEAM“ und dem Betreff, darunter der Text und die Knöpfe. Jede neue Meldung fürs Team geht hier durch.
 */
public final class TeamMessage {
    /** Die Team-Farbe wie im Kartenfenster und auf der Webseite. */
    private static final int TEAM = 0xE0A030;
    private static final String BAR = "▌ ";

    private TeamMessage() {}

    /** Ein Knopf unter der Meldung; er schickt nur einen Befehl der Mod ({@code /map …}). */
    public static Component button(Component label, String command, ChatFormatting color) {
        return Component.literal("[").append(label).append("]")
                .withStyle(s -> s.withColor(color).withClickEvent(new ClickEvent.RunCommand(command)));
    }

    /** {@code text} und {@code buttons} dürfen leer sein. Darf aus jedem Faden kommen. */
    public static void show(Component title, String text, List<Component> buttons) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            MutableComponent message = bar().append(Component.translatable("milos_map.team.head").withStyle(s -> s.withColor(TEAM).withBold(true)))
                    .append(Component.literal(" · ").withStyle(ChatFormatting.GRAY)).append(title.copy().withStyle(ChatFormatting.WHITE));
            for (String line : wrap(mc, text)) message.append("\n").append(bar()).append(Component.literal(line).withStyle(ChatFormatting.GRAY));
            if (!buttons.isEmpty()) {
                MutableComponent row = bar();
                for (int i = 0; i < buttons.size(); i++) row.append(i > 0 ? "  " : "").append(buttons.get(i));
                message.append("\n").append(row);
            }
            MilosMapClient.chat(message);
        });
    }

    private static MutableComponent bar() {
        // Als eigenes Stück: Farbe der Leiste färbt nicht auf den Rest ab.
        return Component.empty().append(Component.literal(BAR).withStyle(s -> s.withColor(TEAM)));
    }

    /** Der Text in Zeilen, die samt Leiste in den Chat passen: Umbrochene Zeilen behielten sie sonst nicht. */
    private static List<String> wrap(Minecraft mc, String text) {
        if (text.isBlank()) return List.of();
        int width = Math.max(120, Mth.floor(ChatComponent.getWidth(mc.options.chatWidth().get()) / Math.max(0.1, mc.options.chatScale().get()))
                - mc.font.width(BAR) - 8);
        List<String> lines = new ArrayList<>();
        text.strip().lines().forEach(line -> mc.font.getSplitter().splitLines(line, width, Style.EMPTY, false,
                (style, start, end) -> lines.add(line.substring(start, end))));
        return lines;
    }
}
