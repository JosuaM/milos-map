package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.share.core.Identity;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.ProfileKeyPair;

/** Wer du bist: Name, Kennung und das Spieler-Zertifikat von Minecraft. */
final class PlayerIdentity {
    private PlayerIdentity() {}

    /** Called on a background thread when a connection or the automatic join asks who you are. */
    static Identity now() {
        Minecraft mc = Minecraft.getInstance();
        Identity.Certificate certificate = null;
        try {
            ProfileKeyPair pair = mc.submit(() -> mc.getProfileKeyPairManager().prepareKeyPair()).get(10, TimeUnit.SECONDS).get(20, TimeUnit.SECONDS).orElse(null);
            if (pair != null) {
                var data = pair.publicKey().data();
                certificate = new Identity.Certificate(pair.privateKey(), data.key(), data.expiresAt(), data.keySignature());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            MilosMapClient.LOG.warn("Minecraft did not hand out the player certificate", e);
        }
        return new Identity(mc.getUser().getProfileId(), mc.getUser().getName(), certificate);
    }
}
