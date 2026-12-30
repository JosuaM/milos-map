package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.capture.PaletteBuilder;
import io.github.josuam.milosmap.core.Pillars;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.AbstractChestBlock;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.CopperGolemStatueBlock;
import net.minecraft.world.level.block.DecoratedPotBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Transformation;
import java.util.Comparator;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.object.skull.SkullModelBase;
import net.minecraft.client.renderer.blockentity.CopperGolemStatueBlockRenderer;
import net.minecraft.client.renderer.blockentity.DecoratedPotRenderer;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import org.joml.Vector3f;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Truhen, Shulker-Kisten und Köpfe aus ihren Kisten und Texturen, so wie das Spiel sie baut. */
final class EntityModels {
    private EntityModels() {}

    /** Die Stofffarben in der Reihenfolge von {@code DyeColor} (Weiß … Schwarz). */
    private static final int[] DYES = {0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52,
            0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432, 0x5E7C16, 0xB02E26, 0x1D1D21};

    static Pillars.Model of(Minecraft mc, BlockState state, PaletteBuilder palette) {
        String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        List<Pillars.Face> faces = new ArrayList<>();
        if (state.getBlock() instanceof AbstractChestBlock<?>) chest(mc, state, palette, name, faces);
        else if (state.getBlock() instanceof ShulkerBoxBlock) shulker(mc, palette, name, faces);
        else if (state.getBlock() instanceof AbstractSkullBlock) skull(mc, state, palette, name, faces);
        else if (state.getBlock() instanceof CopperGolemStatueBlock statue) statue(mc, state, palette, statue, faces);
        else if (state.getBlock() instanceof DecoratedPotBlock) pot(mc, state, palette, faces);
        else if (state.getBlock() instanceof AbstractBannerBlock banner) banner(mc, state, palette, DYES[banner.getColor().ordinal()], faces);
        return faces.isEmpty() ? null : new Pillars.Model(faces.toArray(Pillars.Face[]::new), false, false);
    }

    private static void chest(Minecraft mc, BlockState state, PaletteBuilder palette, String name, List<Pillars.Face> out) {
        String type = state.hasProperty(BlockStateProperties.CHEST_TYPE) ? state.getValue(BlockStateProperties.CHEST_TYPE).getSerializedName() : "single";
        String file = name.equals("ender_chest") ? "ender" : name.equals("trapped_chest") ? "trapped" : name.equals("chest") ? "normal"
                : name.replace("waxed_", "").replace("_chest", "").replaceAll("^(exposed|weathered|oxidized)_copper$", "copper_$1");
        if (!type.equals("single")) file += "_" + type;
        int turns = turns(state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.SOUTH);
        // Die Vorderseite liegt im Bild nach Süden; die Breite reicht bei Doppeltruhen bis an den Nachbarn.
        var bounds = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).bounds();
        double a = turns % 2 == 0 ? bounds.minX : bounds.minZ, b = turns % 2 == 0 ? bounds.maxX : bounds.maxZ;
        int x0 = (int) Math.round(a * 16), x1 = (int) Math.round(b * 16);
        if (turns == 1 || turns == 2) { int t = x0; x0 = 16 - x1; x1 = 16 - t; }
        int w = x1 - x0;
        String path = "chest/" + file;
        box(mc, palette, path, out, turns, x0, 0, 1, x1, 10, 15, 0, 19, w, 10, 14, true);
        box(mc, palette, path, out, turns, x0, 9, 1, x1, 14, 15, 0, 0, w, 5, 14, true);
        int lock = type.equals("single") ? 7 : type.equals("left") ? x0 : x1 - 1, lw = type.equals("single") ? 2 : 1;
        box(mc, palette, path, out, turns, lock, 7, 15, lock + lw, 11, 16, 0, 0, lw, 4, 1, true);
    }

    private static void shulker(Minecraft mc, PaletteBuilder palette, String name, List<Pillars.Face> out) {
        String colour = name.equals("shulker_box") ? "" : "_" + name.replace("_shulker_box", "");
        String path = "shulker/shulker" + colour;
        box(mc, palette, path, out, 0, 0, 0, 0, 16, 8, 16, 0, 28, 16, 8, 16, false);
        box(mc, palette, path, out, 0, 0, 4, 0, 16, 16, 16, 0, 0, 16, 12, 16, false);
    }

    /** Köpfe aus dem Modell, das auch das Spiel für sie nimmt. */
    private static void skull(Minecraft mc, BlockState state, PaletteBuilder palette, String name, List<Pillars.Face> out) {
        String path = name.startsWith("skeleton") ? "skeleton/skeleton" : name.startsWith("wither") ? "skeleton/wither_skeleton" : name.startsWith("zombie") ? "zombie/zombie"
                : name.startsWith("creeper") ? "creeper/creeper" : name.startsWith("piglin") ? "piglin/piglin" : name.startsWith("dragon") ? "enderdragon/dragon"
                : name.startsWith("player") ? "player/wide/steve" : null;
        SkullModelBase model = SkullBlockRenderer.createModel(mc.getEntityModels(), ((AbstractSkullBlock) state.getBlock()).getType());
        if (path == null || model == null) return;
        Transformation place = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                ? SkullBlockRenderer.TRANSFORMATIONS.wallTransformation(state.getValue(BlockStateProperties.HORIZONTAL_FACING))
                : SkullBlockRenderer.TRANSFORMATIONS.freeTransformations(state.hasProperty(BlockStateProperties.ROTATION_16) ? state.getValue(BlockStateProperties.ROTATION_16) : 0);
        part(mc, palette, model.root(), place, path, out);
    }

    private static void statue(Minecraft mc, BlockState state, PaletteBuilder palette, CopperGolemStatueBlock block, List<Pillars.Face> out) {
        ModelLayerLocation layer = switch (state.getValue(CopperGolemStatueBlock.POSE)) {
            case STANDING -> ModelLayers.COPPER_GOLEM;
            case RUNNING -> ModelLayers.COPPER_GOLEM_RUNNING;
            case SITTING -> ModelLayers.COPPER_GOLEM_SITTING;
            case STAR -> ModelLayers.COPPER_GOLEM_STAR;
        };
        String age = block.getWeatheringState().getSerializedName();
        ModelPart root = mc.getEntityModels().bakeLayer(layer);
        // So stellt auch das Spiel das Modell auf die Füße.
        root.y = 0;
        root.zRot = (float) Math.PI;
        part(mc, palette, root, CopperGolemStatueBlockRenderer.modelTransformation(state.getValue(BlockStateProperties.HORIZONTAL_FACING)),
                "copper_golem/copper_golem" + (age.equals("unaffected") ? "" : "_" + age), out);
    }

    private static void pot(Minecraft mc, BlockState state, PaletteBuilder palette, List<Pillars.Face> out) {
        Transformation place = DecoratedPotRenderer.modelTransformation(state.getValue(BlockStateProperties.HORIZONTAL_FACING));
        part(mc, palette, mc.getEntityModels().bakeLayer(ModelLayers.DECORATED_POT_SIDES), place, "decorated_pot/decorated_pot_side", out);
        part(mc, palette, mc.getEntityModels().bakeLayer(ModelLayers.DECORATED_POT_BASE), place, "decorated_pot/decorated_pot_base", out);
    }

    /** Was das Spiel zusätzlich zum Blockmodell zeichnet: die Glocke in ihrem Gestell. */
    static List<Pillars.Face> extra(Minecraft mc, BlockState state, PaletteBuilder palette) {
        List<Pillars.Face> faces = new ArrayList<>();
        if (state.getBlock() instanceof BellBlock) part(mc, palette, mc.getEntityModels().bakeLayer(ModelLayers.BELL), null, "bell/bell_body", faces);
        return faces;
    }

    /** Alle Flächen eines Spielmodells, an ihren Platz im Block gestellt, von unten nach oben (so wird gemalt). */
    private static void part(Minecraft mc, PaletteBuilder palette, ModelPart root, Transformation place, String path, List<Pillars.Face> out) {
        PoseStack stack = new PoseStack();
        if (place != null) stack.mulPose(place);
        List<Pillars.Face> found = new ArrayList<>();
        root.visit(stack, (pose, at, index, cube) -> {
            for (ModelPart.Polygon polygon : cube.polygons) {
                ModelPart.Vertex[] v = polygon.vertices();
                Vector3f[] p = new Vector3f[4];
                float u0 = 1, v0 = 1, u1 = 0, v1 = 0;
                for (int i = 0; i < 4; i++) {
                    p[i] = pose.pose().transformPosition(new Vector3f(v[i].worldX(), v[i].worldY(), v[i].worldZ()));
                    u0 = Math.min(u0, v[i].u());
                    v0 = Math.min(v0, v[i].v());
                    u1 = Math.max(u1, v[i].u());
                    v1 = Math.max(v1, v[i].v());
                }
                Vector3f normal = pose.transformNormal(polygon.normal().x(), polygon.normal().y(), polygon.normal().z(), new Vector3f());
                Vector3f cross = new Vector3f(p[1]).sub(p[0]).cross(new Vector3f(p[2]).sub(p[0]));
                if (cross.lengthSquared() < 1e-9f || u1 <= u0 || v1 <= v0) continue;
                String picture = palette.region(mc, path, u0, v0, u1, v1);
                if (picture == null) continue;
                // Die Ecken laufen von außen gesehen gegen den Uhrzeigersinn, wie bei den Blockmodellen.
                boolean turned = cross.dot(normal) < 0;
                float[] xyz = new float[12], uv = new float[8];
                for (int i = 0; i < 4; i++) {
                    int from = turned ? 3 - i : i;
                    xyz[3 * i] = p[from].x;
                    xyz[3 * i + 1] = p[from].y;
                    xyz[3 * i + 2] = p[from].z;
                    uv[2 * i] = (v[from].u() - u0) / (u1 - u0);
                    uv[2 * i + 1] = (v[from].v() - v0) / (v1 - v0);
                }
                float light = shade(normal.x, normal.y, normal.z);
                found.add(new Pillars.Face(xyz, uv, picture, false, light));
            }
        });
        found.sort(Comparator.comparingDouble(EntityModels::depth));
        out.addAll(found);
    }

    private static double depth(Pillars.Face face) {
        float[] at = face.at();
        return (at[1] + at[4] + at[7] + at[10]) + 0.3 * (at[2] + at[5] + at[8] + at[11]);
    }

    /** Stange, Querholz und Tuch in der Farbe des Banners (Muster stehen nicht im Blockzustand). */
    private static void banner(Minecraft mc, BlockState state, PaletteBuilder palette, int colour, List<Pillars.Face> out) {
        boolean wall = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING);
        int turns = wall ? turns(state.getValue(BlockStateProperties.HORIZONTAL_FACING))
                : state.hasProperty(BlockStateProperties.ROTATION_16) ? (state.getValue(BlockStateProperties.ROTATION_16) + 2) / 4 % 4 : 0;
        String path = "banner/banner_base";
        float thick = 4 / 3f, side = 4 / 3f;
        float top = wall ? 15 : 29, z = wall ? 0 : 8 - thick / 2;
        List<Pillars.Face> cloth = new ArrayList<>();
        box(mc, palette, path, cloth, turns, side, top - 80 / 3f, z + thick, 16 - side, top, z + thick + 2 / 3f, 0, 0, 20, 40, 1, false, colour);
        // Gemalt wird nacheinander: Schaut das Banner nach Norden, sieht man von Süden auf Stange und Querholz, sonst auf das Tuch.
        if (turns == 2) out.addAll(cloth);
        if (!wall) box(mc, palette, path, out, turns, 8 - thick / 2, 0, z, 8 + thick / 2, 28, z + thick, 44, 0, 2, 42, 2, false, 0xFFFFFF);
        box(mc, palette, path, out, turns, side, top - thick, z, 16 - side, top, z + thick, 0, 42, 20, 2, 2, false, 0xFFFFFF);
        if (turns != 2) out.addAll(cloth);
    }

    /** Vierteldrehungen von Süden aus (im Uhrzeigersinn von oben). */
    private static int turns(Direction facing) {
        return switch (facing) {
            case WEST -> 1;
            case NORTH -> 2;
            case EAST -> 3;
            default -> 0;
        };
    }

    /**
     * Eine Kiste wie im Spiel: Ecken in Sechzehnteln, {@code u, v} die Stelle ihres Netzes in der Textur, {@code w, h, d} ihre Maße darin.
     * {@code chest}: Truhen legen Oberseite und Vorderseite anders ab und stehen im Bild auf dem Kopf.
     */
    private static void box(Minecraft mc, PaletteBuilder palette, String path, List<Pillars.Face> out, int turns, float x0, float y0, float z0, float x1, float y1, float z1,
            int u, int v, int w, int h, int d, boolean chest) {
        box(mc, palette, path, out, turns, x0, y0, z0, x1, y1, z1, u, v, w, h, d, chest, 0xFFFFFF);
    }

    private static void box(Minecraft mc, PaletteBuilder palette, String path, List<Pillars.Face> out, int turns, float x0, float y0, float z0, float x1, float y1, float z1,
            int u, int v, int w, int h, int d, boolean chest, int colour) {
        String top = palette.crop(mc, path, chest ? u + d + w : u + d, v, w, d, false, colour);
        String south = palette.crop(mc, path, chest ? u + 2 * d + w : u + d, v + d, w, h, chest, colour);
        String north = palette.crop(mc, path, chest ? u + d : u + 2 * d + w, v + d, w, h, chest, colour);
        String west = palette.crop(mc, path, u, v + d, d, h, chest, colour);
        String east = palette.crop(mc, path, u + d + w, v + d, d, h, chest, colour);
        face(out, turns, top, 1, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        face(out, turns, south, 0.8f, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
        face(out, turns, north, 0.8f, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
        face(out, turns, west, 0.62f, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
        face(out, turns, east, 0.62f, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
    }

    private static final float[] UV = {0, 0, 0, 1, 1, 1, 1, 0};

    /** Das Licht, in dem das Spiel solche Modelle zeigt: zwei Lampen schräg von oben, von Norden und Süden. */
    private static float shade(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length < 1e-6f) return 1;
        float first = Math.max(0, (0.2f * x + y - 0.7f * z) / (length * 1.2369f));
        float second = Math.max(0, (-0.2f * x + y + 0.7f * z) / (length * 1.2369f));
        return Math.min(1, 0.4f + 0.6f * (first + second));
    }

    private static void face(List<Pillars.Face> out, int turns, String picture, float light, float... corners) {
        if (picture == null) return;
        float[] at = new float[12];
        for (int i = 0; i < 4; i++) {
            float x = corners[3 * i] / 16f, z = corners[3 * i + 2] / 16f;
            for (int t = 0; t < turns; t++) {
                float old = x;
                x = 1 - z;
                z = old;
            }
            at[3 * i] = x;
            at[3 * i + 1] = corners[3 * i + 1] / 16f;
            at[3 * i + 2] = z;
        }
        // Nach dem Drehen zählt die neue Richtung für die Helligkeit.
        if (light < 1 && turns % 2 == 1) light = light == 0.8f ? 0.62f : 0.8f;
        // Truhen leuchtet das Spiel wie alle solchen Modelle aus, dunkler als gewöhnliche Blöcke.
        if (light < 1) light = light == 0.8f ? 0.74f : light == 0.62f ? 0.5f : 0.4f;
        out.add(new Pillars.Face(at, UV, picture, false, light));
    }
}
