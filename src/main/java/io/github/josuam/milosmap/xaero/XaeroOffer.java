package io.github.josuam.milosmap.xaero;

import io.github.josuam.milosmap.Hud;
import static io.github.josuam.milosmap.commands.Cmd.literal;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.share.XaeroUpload;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Beim ersten Mal auf einem Server: Gibt es von ihm schon eine Karte von Xaero, übernimmt die Mod sie von selbst.
 * Je Server nur einmal; später geht es mit {@code /map xaeroimport} oder dem Knopf in den Einstellungen.
 */
public final class XaeroOffer implements Feature {
    /** So lange nach dem Betreten warten, damit die Frage nicht in der Begrüßung des Servers untergeht. */
    private static final int WAIT = 100;

    private int sinceResume;
    private MapStore seen;
    private boolean caughtUp;
    private int waited;
    private int ticks;
    private CompletableFuture<Boolean> search;

    private static String key(MapStore store) {
        return "xaero.offered." + store.root().getFileName();
    }

    @Override
    public void tick(Minecraft mc) {
        MapStore store = MilosMapClient.store();
        // Ein Import, der noch nicht auf der gemeinsamen Karte ist: alle paar Sekunden nachsehen, ob sie jetzt verbunden ist.
        if (store != null && !MilosMapClient.rendering && ++sinceResume >= WAIT) {
            sinceResume = 0;
            XaeroUpload.resume(store, MilosMapClient.xaeroProfiles());
        }
        if (store != seen) {
            seen = store;
            caughtUp = false;
            waited = 0;
            ticks = 0;
            search = null;
        }
        // Einmal je Besuch, sobald die Karte steht: ein früherer Import ohne Biome oder Höhenschichten.
        if (store != null && !caughtUp && mc.player != null && ++waited >= WAIT && !MilosMapClient.rendering) {
            caughtUp = true;
            MilosMapClient.catchUpXaero(store);
        }
        if (store == null || mc.player == null || !Settings.view || Settings.option(key(store), null) != null) return;
        if (++ticks == WAIT) {
            // Die Ordner von Xaero liegen auf der Platte: nicht im Spielthread suchen.
            search = CompletableFuture.supplyAsync(() -> !MilosMapClient.xaeroMaps().isEmpty());
        }
        if (search == null || !search.isDone() || mc.gui.screen() != null) return;
        boolean found = !search.isCompletedExceptionally() && search.join();
        search = null;
        if (!found) return;
        if (MilosMapClient.rendering) return;
        Settings.setOption(key(store), "started");
        Hud.notice(Component.translatable("milos_map.xaero.auto"));
        MilosMapClient.startXaeroImport();
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(literal("xaeroimport").executes(ctx -> {
            MilosMapClient.startXaeroImport();
            return 1;
        }));
    }
}
