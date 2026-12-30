package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.share.core.Release;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Die neueste Version, die der Besitzer der Karte nennt. Nur Spielfaden. */
final class VersionNotice {
    private static Release release;

    private VersionNotice() {}

    static void announced(Release newest) {
        release = newest;
    }

    /** Die neueste Version, falls sie neuer ist als diese; sonst {@code null}. */
    static String newerVersion() {
        Release newest = release;
        return newest != null && newest.newerThan(Diagnostics.version(MilosMapClient.MOD_ID)) ? newest.version() : null;
    }

    static void command() {
        String installed = Diagnostics.version(MilosMapClient.MOD_ID);
        MutableComponent version = Component.translatable("milos_map.share.chat.version", installed);
        if (release != null && release.newerThan(installed)) {
            MutableComponent update = Component.translatable("milos_map.share.chat.version_update", release.version());
            if (release.link() != null && !Edition.CURSEFORGE) {
                update.withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(release.link())));
            } else {
                update.withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent.RunCommand("/map update")));
            }
            version.append(" · ").append(update);
        }
        ShareClient.say(version);
    }
}
