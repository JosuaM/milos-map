package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.core.Pillars;
import io.github.josuam.milosmap.core.Pillars.Cell;
import io.github.josuam.milosmap.core.Pillars.Kind;
import io.github.josuam.milosmap.share.core.Tex;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;

/**
 * Was die Aufzeichnung über Blockarten weiß: aus einem Blockzustand die Zelle mit Bild, Form und Farbe ({@link Pillars}).
 * Angesehen wird nur auf dem Spielthread; der Arbeitsfaden liest mit.
 */
public final class PillarCells {
    /** So lange sieht der Spielthread je Tick höchstens neue Blockarten an. */
    private static final long LOOK_NANOS = 700_000;

    private static BlockLooks looks = new BlockLooks();
    record Tinter(BlockState state, net.minecraft.client.color.block.BlockTintSource source) {}

    /** Was über die Blockarten bekannt ist. Bei einem anderen Ressourcenpaket gibt es ein neues; ein laufender Auftrag behält seines. */
    static final class Known {
        final Map<BlockState, Cell> cells = new ConcurrentHashMap<>();
        final Map<Kind, Tinter> tinters = new ConcurrentHashMap<>();
    }

    static volatile Known known = new Known();
    static final Set<BlockState> unknown = ConcurrentHashMap.newKeySet();
    /** Ein Blockzustand, der so heißt: Damit findet die Karte seine Bilder ({@link io.github.josuam.milosmap.mapimage.PillarLooks}). */
    private static final Map<String, BlockState> examples = new ConcurrentHashMap<>();

    private PillarCells() {}

    public static BlockState example(String name) { return examples.get(name); }

    /** Wie die Karte diesen Zustand nennt. Spielthread. */
    public static String name(Minecraft mc, BlockState state) {
        BlockLooks.Look look = looks.of(mc, state);
        return look == null ? "" : look.texture().name();
    }

    /** Ein anderes Ressourcenpaket: Farben und Bilder neu ansehen. */
    public static void forgetLooks() {
        looks = new BlockLooks();
        known = new Known();
        examples.clear();
    }

    // ----- Blöcke kennenlernen --------------------------------------------------------------------------------------------------

    static void lookUp(Minecraft mc) {
        long start = System.nanoTime();
        for (var it = unknown.iterator(); it.hasNext() && System.nanoTime() - start < LOOK_NANOS;) {
            BlockState state = it.next();
            it.remove();
            if (known.cells.containsKey(state)) continue;
            Cell cell;
            try {
                cell = cell(mc, state);
            } catch (RuntimeException e) {
                cell = Cell.AIR; // ein unbekannter Block darf nichts aufhalten
            }
            known.cells.put(state, cell);
        }
    }

    /** Die Blockarten zu Xaeros Namen ({@code minecraft:stone[…]}), in kleinen Portionen auf dem Spielthread. Nie von dort aufrufen. */
    public static Map<String, Cell> cells(Set<String> names) {
        Minecraft mc = Minecraft.getInstance();
        Map<String, Cell> result = new HashMap<>();
        List<String> all = List.copyOf(names);
        for (int from = 0; from < all.size(); from += 16) {
            List<String> part = all.subList(from, Math.min(all.size(), from + 16));
            result.putAll(mc.submit(() -> {
                Map<String, Cell> here = new HashMap<>();
                for (String name : part) {
                    try {
                        BlockState state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, name, false).blockState();
                        Cell cell = known.cells.get(state);
                        if (cell == null) known.cells.put(state, cell = cell(mc, state));
                        here.put(name, cell);
                    } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException e) {
                        here.put(name, Cell.AIR); // ein Block, den dieses Spiel nicht (mehr) kennt
                    }
                }
                return here;
            }).join());
        }
        return result;
    }

    private static Cell cell(Minecraft mc, BlockState state) {
        boolean liquid = state.getBlock() instanceof LiquidBlock, leaves = state.is(net.minecraft.tags.BlockTags.LEAVES);
        if (!liquid && !leaves && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()
                && !(state.getBlock() instanceof BaseRailBlock || state.getBlock() instanceof BasePressurePlateBlock || state.getBlock() instanceof SnowLayerBlock)) {
            if (BlockLooks.crossed(state)) return crossCell(mc, state);
            if (BlockLooks.shaped(state)) return solid(mc, state, false, false);
            // Alles andere mit eigenem Bild und Umriss steht ebenso da (Pulverschnee, Hängemoos, Redstone). Bloße Blasensäulen sind Wasser.
            if (state.getRenderShape() == RenderShape.MODEL && !state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) return solid(mc, state, false, false);
            if (!state.getFluidState().is(Fluids.WATER)) return Cell.AIR;
            state = Blocks.WATER.defaultBlockState();
            liquid = true;
        }
        return solid(mc, state, liquid, leaves);
    }

    private static Cell solid(Minecraft mc, BlockState state, boolean liquid, boolean leaves) {
        BlockLooks.Look look = looks.of(mc, state);
        if (look == null) return Cell.AIR;
        byte[] boxes = leaves ? new byte[0] : liquid ? pool(state) : boxes(state);
        boolean wet = !liquid && !leaves && state.getFluidState().is(Fluids.WATER) && look.texture().flags() != Tex.WATER;
        int flags = look.texture().flags() | (BlockLooks.flames(state) ? Pillars.FLAME : 0) | (wet ? Pillars.WET : 0);
        Kind kind = new Kind(look.texture().name(), flags, look.texture().color(), boxes);
        int closed = 0;
        // Durch Laub sieht man: So gehören Stamm und Boden unter der Krone dazu.
        if (liquid && !state.getFluidState().is(Fluids.WATER)) closed = Cell.ALL;
        // Was ausgeblendet werden kann (Fässer), verdeckt nichts: Sonst fehlte darunter der Boden und der Block stünde nur flach im Bild.
        else if (!liquid && !leaves && state.canOcclude() && !BlockLooks.hideable(state)) {
            Direction[] order = {Direction.UP, Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
            for (int f = 0; f < 6; f++) if (Block.isShapeFullBlock(state.getFaceOcclusionShape(order[f]))) closed |= 1 << f;
        }
        examples.putIfAbsent(kind.name(), state);
        return new Cell(kind, closed, tinted(mc, state, kind, look.tint()));
    }

    /** Kleinzeug ohne feste Form: schließt nichts, sein Quader nennt nur Platz und Höhe. */
    private static Cell crossCell(Minecraft mc, BlockState state) {
        BlockLooks.Look look = looks.of(mc, state);
        var shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (look == null || shape.isEmpty()) return Cell.AIR;
        byte[] box = sixteenths(List.of(shape.bounds()));
        int flags = Pillars.CROSS | (state.getFluidState().is(Fluids.WATER) ? Pillars.WET : 0);
        Kind kind = new Kind(look.texture().name(), flags, look.texture().color(), box);
        examples.putIfAbsent(kind.name(), state);
        return new Cell(kind, 0, tinted(mc, state, kind, look.tint()));
    }

    /** Merkt die Biomfarbe vor; ein Block voll Wasser ohne eigene Farbe trägt die seines Wassers. */
    private static boolean tinted(Minecraft mc, BlockState state, Kind kind, BlockTintSource tint) {
        if (tint == null && (kind.flags() & Pillars.WET) != 0) tint = mc.getModelManager().getFluidStateModelSet().get(state.getFluidState()).tintSource();
        if (tint == null) return false;
        known.tinters.putIfAbsent(kind, new Tinter(state, tint));
        return true;
    }

    /** Fließendes Wasser und Lava stehen so hoch wie im Spiel; Quellen und Fallendes füllen den Block. */
    private static byte[] pool(BlockState state) {
        float height = state.getFluidState().getOwnHeight();
        if (state.getFluidState().isSource() || height > 0.85f) return new byte[0];
        return new byte[] {0, 0, 0, 16, (byte) Math.max(1, Math.round(height * 16)), 16};
    }

    /** Die Quader, die für diesen Zustand erfasst werden: Damit findet die Karte zu ihnen das passende Modell. */
    public static byte[] shapeOf(BlockState state) {
        if (BlockLooks.crossed(state)) {
            var shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            return shape.isEmpty() ? new byte[0] : sixteenths(List.of(shape.bounds()));
        }
        return state.getBlock() instanceof LiquidBlock || state.is(net.minecraft.tags.BlockTags.LEAVES) ? new byte[0] : boxes(state);
    }

    /** Die Form in Sechzehnteln, höchstens acht Quader; leer: ein ganzer Block. */
    private static byte[] boxes(BlockState state) {
        // Die Umrisse des Spiels machen aus Zaun und Lagerfeuer einen Klotz: Sie bekommen Pfosten mit Riegeln und vier Scheite.
        if (state.getBlock() instanceof FenceBlock) return fence(state);
        if (state.getBlock() instanceof CampfireBlock) return LOGS;
        // Banner: Stange und Tuch statt eines Wollklotzes.
        if (state.getBlock() instanceof BannerBlock) return BANNER;
        // Der Umriss fasst mehrere Kerzen zu einem Klotz zusammen.
        if (state.getBlock() instanceof CandleBlock) return CANDLES[state.getValue(CandleBlock.CANDLES) - 1];
        // Ohne eine einzige Seite (nur per Befehl) zeigt das Spiel alle sechs.
        if (state.getBlock() instanceof MultifaceBlock && Block.isShapeFullBlock(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))) return ALL_SIDES;
        var shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (shape.isEmpty()) return new byte[0];
        if (Block.isShapeFullBlock(shape)) return detailed(state);
        List<AABB> parts = shape.toAabbs();
        if (parts.size() > 8) parts = List.of(shape.bounds());
        return sixteenths(parts);
    }

    private static final Map<BlockState, byte[]> DETAILED = new ConcurrentHashMap<>();
    /** Gewöhnlicher Boden: Sein Einheitsbild genügt, und es gibt zu viel davon für eigene Flächen. */
    private static final Set<Block> GROUND = Set.of(Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM);

    /**
     * Ganze Blöcke, die nicht rundum gleich aussehen (Ofen, Fass, Bücherregal, liegende Stämme) oder innen etwas haben (Leuchtfeuer), bekommen
     * die Flächen ihres Modells. Dafür steht hinter dem ganzen Quader ein winziger zweiter, unsichtbar im Inneren: Er unterscheidet die
     * Aussehen eines Blocks. Alle anderen: leer (ganzer Block). Spielthread.
     */
    private static byte[] detailed(BlockState state) {
        byte[] known = DETAILED.get(state);
        if (known != null) return known;
        Block block = state.getBlock();
        byte[] out = new byte[0];
        if (!GROUND.contains(block) && state.getRenderShape() == RenderShape.MODEL) {
            List<BakedQuad> quads = quads(state);
            if (!quads.isEmpty() && (state.hasProperty(BlockStateProperties.LAYERS) || !uniform(quads))) {
                // Die Nummer des ersten Zustands mit demselben Aussehen.
                String mine = signature(quads);
                int number = 0;
                for (BlockState other : block.getStateDefinition().getPossibleStates()) {
                    if (signature(quads(other)).equals(mine)) break;
                    number++;
                }
                int x = number % 14 + 1, y = number / 14 % 14 + 1, z = number / 196 % 14 + 1;
                out = new byte[] {0, 0, 0, 16, 16, 16, (byte) x, (byte) y, (byte) z, (byte) (x + 1), (byte) (y + 1), (byte) (z + 1)};
            }
        }
        DETAILED.put(state, out);
        return out;
    }

    private static List<BakedQuad> quads(BlockState state) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state).collectParts(RandomSource.create(42L), parts);
        List<BakedQuad> quads = new ArrayList<>();
        for (BlockStateModelPart part : parts) {
            quads.addAll(part.getQuads(null));
            for (Direction direction : Direction.values()) quads.addAll(part.getQuads(direction));
        }
        return quads;
    }

    /** Alle Flächen außen am Würfel, mit demselben Bild in derselben Lage. */
    private static boolean uniform(List<BakedQuad> quads) {
        String first = null;
        for (BakedQuad quad : quads) {
            Direction face = quad.direction();
            int axis = face.getAxis() == Direction.Axis.X ? 0 : face.getAxis() == Direction.Axis.Y ? 1 : 2;
            float at = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
            StringBuilder look = new StringBuilder(quad.materialInfo().sprite().contents().name().toString());
            for (int i = 0; i < 4; i++) {
                var p = quad.position(i);
                if (Math.abs((axis == 0 ? p.x() : axis == 1 ? p.y() : p.z()) - at) > 0.001f) return false;
                look.append(' ').append(quad.packedUV(i));
            }
            if (first == null) first = look.toString();
            else if (!first.equals(look.toString())) return false;
        }
        return true;
    }

    private static String signature(List<BakedQuad> quads) {
        StringBuilder out = new StringBuilder();
        for (BakedQuad quad : quads) {
            out.append(quad.materialInfo().sprite().contents().name());
            for (int i = 0; i < 4; i++) out.append(quad.position(i)).append(quad.packedUV(i));
        }
        return out.toString();
    }

    /** Ein bis vier Kerzen, wie das Spiel sie stellt. */
    private static final byte[][] CANDLES = {
            {7, 0, 7, 9, 6, 9},
            {5, 0, 7, 7, 5, 9, 9, 0, 6, 11, 6, 8},
            {7, 0, 9, 9, 3, 11, 5, 0, 7, 7, 5, 9, 8, 0, 6, 10, 6, 8},
            {6, 0, 8, 8, 3, 10, 9, 0, 8, 11, 5, 10, 5, 0, 5, 7, 5, 7, 8, 0, 5, 10, 6, 7}};

    private static final byte[] ALL_SIDES = {0, 0, 0, 16, 1, 16, 0, 15, 0, 16, 16, 16, 0, 0, 0, 16, 16, 1, 0, 0, 15, 16, 16, 16,
            0, 0, 0, 1, 16, 16, 15, 0, 0, 16, 16, 16};

    private static final byte[] BANNER = {7, 0, 7, 9, 16, 9, 1, 4, 9, 15, 16, 10};

    private static final byte[] LOGS = {1, 0, 0, 5, 4, 16, 11, 0, 0, 15, 4, 16, 0, 3, 1, 16, 7, 5, 0, 3, 11, 16, 7, 15};

    private static byte[] fence(BlockState state) {
        List<int[]> parts = new ArrayList<>();
        parts.add(new int[] {6, 0, 6, 10, 16, 10});
        boolean west = state.getValue(FenceBlock.WEST), east = state.getValue(FenceBlock.EAST);
        boolean north = state.getValue(FenceBlock.NORTH), south = state.getValue(FenceBlock.SOUTH);
        for (int y : new int[] {6, 12}) {
            if (west || east) parts.add(new int[] {west ? 0 : 8, y, 7, east ? 16 : 8, y + 3, 9});
            if (north || south) parts.add(new int[] {7, y, north ? 0 : 8, 9, y + 3, south ? 16 : 8});
        }
        byte[] out = new byte[parts.size() * 6];
        for (int i = 0; i < out.length; i++) out[i] = (byte) parts.get(i / 6)[i % 6];
        return out;
    }

    private static byte[] sixteenths(List<AABB> parts) {
        byte[] out = new byte[parts.size() * 6];
        for (int i = 0; i < parts.size(); i++) {
            AABB b = parts.get(i);
            double[] from = {b.minX, b.minY, b.minZ}, to = {b.maxX, b.maxY, b.maxZ};
            for (int a = 0; a < 3; a++) {
                int low = Math.max(0, Math.min(15, (int) Math.round(from[a] * 16)));
                out[i * 6 + a] = (byte) low;
                out[i * 6 + 3 + a] = (byte) Math.max(low + 1, Math.min(16, (int) Math.round(to[a] * 16)));
            }
        }
        return out;
    }

    /** Jede Blockart eines Abschnitts, aus seiner Liste statt aus allen 4096 Blöcken. Sie darf eine zu viel nennen (gerade abgebaut). */
    static void kinds(PalettedContainer<BlockState> section, java.util.function.Consumer<BlockState> each) {
        boolean[] listed = {false};
        section.maybeHas(state -> {
            listed[0] = true;
            each.accept(state);
            return false;
        });
        // Sehr bunte Abschnitte führen keine eigene Liste.
        if (!listed[0]) section.getAll(each);
    }
}
