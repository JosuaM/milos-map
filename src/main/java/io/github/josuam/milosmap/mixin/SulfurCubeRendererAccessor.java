package io.github.josuam.milosmap.mixin;

import net.minecraft.client.renderer.entity.SulfurCubeRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Das Modell der Großen: Das Spiel wählt erst beim Zeichnen. */
@Mixin(SulfurCubeRenderer.class)
public interface SulfurCubeRendererAccessor {
    @Accessor("normalModel")
    net.minecraft.client.model.monster.slime.SulfurCubeModel milosmap$normal();
}
