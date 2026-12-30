package io.github.josuam.milosmap.mixin;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Achievements und andere Toasts decken die offene Karte nicht zu: sie warten, bis sie zu ist (auch ihre Zeit läuft erst dann). */
@Mixin(ToastManager.class)
abstract class ToastManagerMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void milosMap$extractRenderState(GuiGraphicsExtractor g, CallbackInfo ci) {
        if (Minecraft.getInstance().gui.screen() instanceof MapScreen) ci.cancel();
    }

    @Inject(method = "update", at = @At("HEAD"), cancellable = true)
    private void milosMap$update(CallbackInfo ci) {
        if (Minecraft.getInstance().gui.screen() instanceof MapScreen) ci.cancel();
    }
}
