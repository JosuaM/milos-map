package io.github.josuam.milosmap.mixin;

import java.util.Map;
import net.minecraft.client.renderer.entity.ChickenRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Die Modelle je Spielart: Das Spiel wählt erst beim Zeichnen. */
@Mixin(ChickenRenderer.class)
public interface ChickenRendererAccessor {
    @Accessor("models")
    Map<?, ?> milosmap$models();
}
