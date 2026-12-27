package io.github.josuam.kartenvergleich.mixin;

import io.github.josuam.kartenvergleich.Vergleich;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class FrameMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void vergleich(boolean render, CallbackInfo info) { Vergleich.frame(); }
}
