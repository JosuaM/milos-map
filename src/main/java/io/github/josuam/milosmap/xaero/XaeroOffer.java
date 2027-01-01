package io.github.josuam.milosmap.xaero;

import io.github.josuam.milosmap.Hud;
import static io.github.josuam.milosmap.commands.Cmd.literal;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.share.XaeroUpload;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Holt Schichten früherer Xaero-Importe nach und setzt den Upload fort, sobald die Karte verbunden ist. */
public final class XaeroOffer implements Feature {
    private static final int WAIT = 100;
    private int sinceResume, waited;
    private MapStore seen;
    private boolean caughtUp;

    @Override
    public void tick(Minecraft mc) {
        MapStore store = MilosMapClient.store();
        if (store != null && !MilosMapClient.rendering && ++sinceResume >= WAIT) {
            sinceResume = 0;
            XaeroUpload.resume(store, MilosMapClient.xaeroProfiles());
        }
        if (store != seen) {
            seen = store;
            caughtUp = false;
            waited = 0;
        }
        if (store != null && !caughtUp && mc.player != null && ++waited >= WAIT && !MilosMapClient.rendering) {
            caughtUp = true;
            MilosMapClient.catchUpXaero(store);
        }
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(literal("xaeroimport").executes(ctx -> {
            var mc = Minecraft.getInstance();
            MapStore world = MilosMapClient.store();
            XaeroChoice.sources().thenAccept(sources -> mc.execute(() -> {
                if (world != MilosMapClient.store()) return;
                if (sources.all() && !io.github.josuam.milosmap.capture.XaeroTransfer.running()) XaeroChoice.ask(mc.gui.screen(), sources);
                else Hud.notice(Component.translatable(sources.all() ? "milos_map.msg.already_rendering" : "milos_map.xaero.scope.none"));
            }));
            return 1;
        }));
    }
}
