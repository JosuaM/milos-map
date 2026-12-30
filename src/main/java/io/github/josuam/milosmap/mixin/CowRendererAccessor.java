package io.github.josuam.milosmap.mixin;

import java.util.Map;
import net.minecraft.client.renderer.entity.CowRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Die Modelle je Spielart: Das Spiel wählt erst beim Zeichnen. */
@Mixin(CowRenderer.class)
public interface CowRendererAccessor {
    @Accessor("models")
    Map<?, ?> milosmap$models();
}
