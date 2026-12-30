package io.github.josuam.milosmap.mixin;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Hinter der offenen Karte muss das Spiel die Welt nicht zeichnen: sie deckt alles zu. {@code false} ist derselbe Weg wie im
 * Hauptmenü. Nur eine Ersparnis, deshalb kein Muss: passt die Stelle in einer neuen Version nicht, läuft alles wie ohne sie.
 */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @ModifyVariable(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("HEAD"), argsOnly = true, require = 0)
    private boolean milosMap$extract(boolean world) {
        return world && !MapScreen.hidesWorld();
    }
}
