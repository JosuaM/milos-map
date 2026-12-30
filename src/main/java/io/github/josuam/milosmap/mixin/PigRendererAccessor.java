package io.github.josuam.milosmap.mixin;

import java.util.Map;
import net.minecraft.client.renderer.entity.PigRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Die Modelle je Spielart: Das Spiel wählt erst beim Zeichnen. */
@Mixin(PigRenderer.class)
public interface PigRendererAccessor {
    @Accessor("models")
    Map<?, ?> milosmap$models();
}
