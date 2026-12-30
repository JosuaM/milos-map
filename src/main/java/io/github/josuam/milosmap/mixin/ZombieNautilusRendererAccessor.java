package io.github.josuam.milosmap.mixin;

import java.util.Map;
import net.minecraft.client.renderer.entity.ZombieNautilusRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Die Modelle je Spielart: Das Spiel wählt erst beim Zeichnen. */
@Mixin(ZombieNautilusRenderer.class)
public interface ZombieNautilusRendererAccessor {
    @Accessor("models")
    Map<?, ?> milosmap$models();
}
