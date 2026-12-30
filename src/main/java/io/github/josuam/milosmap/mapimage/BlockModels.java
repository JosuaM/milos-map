package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.capture.PaletteBuilder;
import io.github.josuam.milosmap.core.Pillars;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3fc;

/** Die Flächen, aus denen das Spiel selbst einen Block baut (Ressourcenpaket): So stehen Pflanzen, Zäune oder Kuchen auf der Karte. */
public final class BlockModels {
    private BlockModels() {}

    /** {@code null}: kein Modell; dann zeichnet die Karte die Quader des Blocks. Spielthread. */
    public static Pillars.Model of(Minecraft mc, BlockState state, PaletteBuilder palette) {
        // Truhen, Shulker-Kisten und Köpfe baut das Spiel nicht aus Blockmodellen.
        Pillars.Model own = EntityModels.of(mc, state, palette);
        if (own != null) return own;
        List<BlockStateModelPart> parts = new ArrayList<>();
        mc.getModelManager().getBlockStateModelSet().get(state).collectParts(RandomSource.create(42L), parts);
        List<BakedQuad> quads = new ArrayList<>();
        for (BlockStateModelPart part : parts) {
            quads.addAll(part.getQuads(null));
            for (Direction direction : Direction.values()) quads.addAll(part.getQuads(direction));
        }
        List<Pillars.Face> faces = new ArrayList<>(EntityModels.extra(mc, state, palette));
        // Die Karte malt nacheinander: was tiefer liegt, zuerst (sonst deckt bei der Sporenblüte die Blüte ihre Blätter zu).
        quads.sort(java.util.Comparator.comparingDouble(q -> q.position(0).y() + q.position(1).y() + q.position(2).y() + q.position(3).y()));
        for (BakedQuad quad : quads) {
            TextureAtlasSprite sprite = quad.materialInfo().sprite();
            String picture = palette.texture(mc, sprite.contents().name());
            float[] at = new float[12], uv = new float[8];
            for (int i = 0; i < 4; i++) {
                Vector3fc p = quad.position(i);
                at[3 * i] = p.x();
                at[3 * i + 1] = p.y();
                at[3 * i + 2] = p.z();
                long packed = quad.packedUV(i);
                uv[2 * i] = (UVPair.unpackU(packed) - sprite.getU0()) / (sprite.getU1() - sprite.getU0());
                uv[2 * i + 1] = (UVPair.unpackV(packed) - sprite.getV0()) / (sprite.getV1() - sprite.getV0());
            }
            Direction shade = quad.materialInfo().shadeDirectionOverride();
            if (shade == null) shade = quad.direction();
            float light = switch (shade) {
                case UP -> 1;
                case NORTH, SOUTH -> 0.8f;
                case EAST, WEST -> 0.62f;
                case DOWN -> 0.55f;
            };
            faces.add(new Pillars.Face(at, uv, picture, quad.materialInfo().isTinted(), light));
        }
        if (faces.isEmpty()) return null;
        boolean offset = state.hasOffsetFunction(), sink = false;
        if (offset) for (int x = 0; x < 8 && !sink; x++) sink = state.getOffset(new BlockPos(x, 0, 3 * x)).y != 0;
        return new Pillars.Model(faces.toArray(Pillars.Face[]::new), offset, sink);
    }
}
