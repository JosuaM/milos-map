package io.github.josuam.milosmap.linkwatch;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.LinkTrouble;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;

/** Verbunden, aber es kommen keine Daten: eine verständliche Meldung im Chat, welche Verbindung hakt und woran es liegen kann. */
public final class LinkWatchFeature implements Feature {
    private final LinkTrouble watch = new LinkTrouble();

    @Override
    public void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            watch.forget();
            return;
        }
        // {@code null}: hier gibt es keine Verbindung (keine Zeile, anderer Server), dann ist auch nichts gestört.
        Sender.State state = ShareClient.state();
        boolean sending = state != null && state != Sender.State.CONNECTED;
        String loading = SharedMap.problem();
        switch (watch.look(sending || loading != null, Util.getMillis())) {
            case TROUBLE -> {
                MutableComponent text = Component.translatable("milosmap_linkwatch.trouble").withStyle(ChatFormatting.YELLOW);
                if (sending) {
                    text.append(line("milosmap_linkwatch.sending", Component.translatable("milos_map.share.state." + state.name().toLowerCase(Locale.ROOT))));
                }
                if (loading != null) text.append(line("milosmap_linkwatch.loading", Component.translatable(loading)));
                text.append(line("milosmap_linkwatch.causes"));
                MilosMapClient.chat(MilosMapClient.prefixed(text));
            }
            case BACK -> MilosMapClient.chat(MilosMapClient.prefixed(Component.translatable("milosmap_linkwatch.back").withStyle(ChatFormatting.GREEN)));
            default -> {}
        }
    }

    private static Component line(String key, Object... words) {
        return Component.literal("\n").append(Component.translatable(key, words).withStyle(ChatFormatting.WHITE));
    }
}
