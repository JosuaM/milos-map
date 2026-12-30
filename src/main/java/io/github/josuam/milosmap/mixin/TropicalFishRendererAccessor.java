package io.github.josuam.milosmap.mixin;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.TropicalFishRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Beide Fischformen: Das Spiel wählt erst beim Zeichnen. */
@Mixin(TropicalFishRenderer.class)
public interface TropicalFishRendererAccessor {
    @Accessor("smallModel")
    EntityModel<?> milosmap$small();

    @Accessor("largeModel")
    EntityModel<?> milosmap$large();
}
