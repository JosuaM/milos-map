package io.github.josuam.milosmap.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import io.github.josuam.milosmap.photos.PhotoFeature;
import java.io.File;
import java.util.function.Consumer;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Merkt nur, dass der Spieler gerade einen Screenshot macht, damit Ort und Blickrichtung zum Zeitpunkt passen. Bilder mit
 * vorgegebenem Namen (Spieltest, Panorama) zählen nicht.
 */
@Mixin(Screenshot.class)
abstract class ScreenshotMixin {
    @Inject(method = "grab(Ljava/io/File;Ljava/lang/String;Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V",
            at = @At("HEAD"))
    private static void milosMap$grab(File folder, String name, RenderTarget target, int scale, Consumer<Component> done, CallbackInfo ci) {
        if (name == null) PhotoFeature.screenshotStarted();
    }
}
