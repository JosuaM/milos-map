package io.github.josuam.milosmap.share;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PillarStore;
import io.github.josuam.milosmap.core.Pillars;
import io.github.josuam.milosmap.core.Pillars.Cell;
import io.github.josuam.milosmap.core.Pillars.Chunk;
import io.github.josuam.milosmap.core.Pillars.Eye;
import io.github.josuam.milosmap.core.Pillars.Kind;
import io.github.josuam.milosmap.core.Pillars.Volume;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Tex;
import io.github.josuam.milosmap.share.core.Worlds;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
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
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;

/**
 * Erfasst die echten Blöcke ({@link Pillars}) der geladenen Chunks um dich und schickt sie dem Kartenserver: was von außen zu sehen ist, und Räume und
 * Höhlen (innen), die er nur Mitgliedern zeigt. Hinaus geht nur, was er noch nicht hat. Der Spielthread nimmt nur Abzüge der Chunks, wenige je
 * Tick; gerechnet wird auf einem eigenen Faden mit niedrigem Vorrang, ein Auftrag nach dem anderen.
 */
public final class PillarWatcher {
    /** Seite eines Auftrags in Chunks und so weit um dich herum. */
    private static final int FIELD = 4, NEAR = 8;
    /** Räume und Höhlen um dich: so viele Chunks in jede Richtung, so weit gesehen, so viele Blöcke unter dir. */
    private static final int AROUND = 2, SIGHT = 32, BELOW = 40;
    /** Tiefer als so viele Blöcke unter dem niedrigsten Boden sieht von oben niemand. */
    private static final int DEEP = 24;
    private static final long SETTLE_MS = 1500, CHANGED_MS = 6000, AGAIN_MS = 25_000, INSIDE_MS = 5000, SNAP_NANOS = 400_000, LOOK_NANOS = 700_000;

    private static final Map<Long, Long> due = new HashMap<>(), done = new HashMap<>();
    private static ClientLevel level;
    private static MapStore store;
    private static ExecutorService worker;
    private static volatile Job job;
    private static long insideAt;
    private static int insideX, insideY, insideZ;
    /** In deiner Nähe hat sich etwas geändert: Räume und Höhlen neu ansehen, auch wenn du stehen bleibst. */
    private static boolean insideStale;

    private static BlockLooks looks = new BlockLooks();
    private record Tinter(BlockState state, net.minecraft.client.color.block.BlockTintSource source) {}

    /** Was über die Blockarten bekannt ist. Bei einem anderen Ressourcenpaket gibt es ein neues; ein laufender Auftrag behält seines. */
    private static final class Known {
        final Map<BlockState, Cell> cells = new ConcurrentHashMap<>();
        final Map<Kind, Tinter> tinters = new ConcurrentHashMap<>();
    }

    private static volatile Known known = new Known();
    private static final Set<BlockState> unknown = ConcurrentHashMap.newKeySet();
    /** Ein Blockzustand, der so heißt: Damit findet die Karte seine Bilder ({@link io.github.josuam.milosmap.PillarLooks}). */
    private static final Map<String, BlockState> examples = new ConcurrentHashMap<>();

    private PillarWatcher() {}

    public static BlockState example(String name) { return examples.get(name); }

    /** Wie die Karte diesen Zustand nennt. Spielthread. */
    public static String name(Minecraft mc, BlockState state) {
        BlockLooks.Look look = looks.of(mc, state);
        return look == null ? "" : look.texture().name();
    }

    private static long key(int cx, int cz) { return (long) cx << 32 | cz & 0xFFFFFFFFL; }

    public static void init() {
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            if (world != level) begin(world);
            int cx = chunk.getPos().getMinBlockX() >> 4, cz = chunk.getPos().getMinBlockZ() >> 4;
            long at = System.currentTimeMillis() + SETTLE_MS;
            // Am Rand des Geladenen fehlte bisher ein Nachbar: Jetzt kann auch der Chunk daneben drankommen.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long k = key(cx + dx, cz + dz);
                    if (dx == 0 && dz == 0 || !done.containsKey(k)) due.put(k, at);
                }
            }
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            long k = key(chunk.getPos().getMinBlockX() >> 4, chunk.getPos().getMinBlockZ() >> 4);
            due.remove(k);
            done.remove(k);
        });
    }

    private static void begin(ClientLevel next) {
        level = next;
        due.clear();
        done.clear();
        job = null;
        insideAt = 0;
        insideStale = false;
    }

    /** Gleich ändert sich ein Block (Spielthread). */
    public static void changed(int x, int z) {
        long k = key(x >> 4, z >> 4), now = System.currentTimeMillis();
        Long last = done.get(k);
        if (last != null) due.putIfAbsent(k, Math.max(now + CHANGED_MS, last + AGAIN_MS));
        var player = Minecraft.getInstance().player;
        if (player != null && Math.abs((x >> 4) - (player.getBlockX() >> 4)) <= AROUND && Math.abs((z >> 4) - (player.getBlockZ() >> 4)) <= AROUND) insideStale = true;
    }

    /** Ein anderes Ressourcenpaket: Farben und Bilder neu ansehen. */
    static void forgetLooks() {
        looks = new BlockLooks();
        known = new Known();
        examples.clear();
    }

    /** Die Welt ist zu: nichts von ihr behalten. Das Trennen meldet sich vom Netzfaden. */
    public static void leave(MapStore left) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) { if (store == left) forget(); }
        else mc.execute(() -> { if (store == left) forget(); });
    }

    private static void forget() {
        unsure();
        synchronized (waiting) { waiting.clear(); }
        begin(null);
        store = null;
        unknown.clear();
    }

    /** Der Aufnahme sind vielleicht Änderungen entgangen: alles Geladene noch einmal ansehen. */
    public static void missedSome(Minecraft mc) {
        done.clear();
        if (mc.player == null || level == null) return;
        int cx = mc.player.getBlockX() >> 4, cz = mc.player.getBlockZ() >> 4, far = mc.options.getEffectiveRenderDistance() + 2;
        long at = System.currentTimeMillis() + SETTLE_MS;
        for (int x = cx - far; x <= cx + far; x++) for (int z = cz - far; z <= cz + far; z++) if (loaded(x, z) != null) due.putIfAbsent(key(x, z), at);
    }

    /** Einmal je Spieltick, solange aufgezeichnet wird. */
    public static void tick(Minecraft mc, ClientLevel now, MapStore map) {
        if (now != level) begin(now);
        if (map != store) {
            forget();
            store = map;
            level = now;
            missedSome(mc);
        }
        if (mc.player == null) return;
        lookUp(mc);
        String dim = dimension(level);
        if (dim == null) return;
        if (job == null) job = next(mc, dim);
        if (job == null) return;
        if (job.snapping()) job.snap();
        else if (job.waits && unknown.isEmpty()) {
            job.waits = false;
            job.work();
        }
    }

    /** Im Nether sieht man von oben nur die Decke: dort gibt es keine Säulen. */
    private static String dimension(ClientLevel level) {
        String id = level.dimension().identifier().toString();
        return id.equals("minecraft:overworld") || id.equals("minecraft:the_end") ? Biomes.dimension(id) : null;
    }

    /** Ob Räume und Höhlen festgehalten werden dürfen. */
    private static boolean insideAllowed() { return !ServerRules.caveBlocked(false); }

    /** Ragt ringsum etwas über dich? Dann stehst du in einem Krater, Schacht oder Tal, auch wenn über dir der Himmel frei ist. */
    private static boolean walledIn(int px, int py, int pz) {
        int higher = 0;
        for (int i = 0; i < 8; i++) {
            double turn = i * Math.PI / 4;
            for (int far = 8; far <= 32; far += 8) {
                int x = px + (int) Math.round(Math.cos(turn) * far), z = pz + (int) Math.round(Math.sin(turn) * far);
                if (level.getChunkSource().hasChunk(x >> 4, z >> 4) && level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) > py + 4) {
                    higher++;
                    break;
                }
            }
        }
        return higher >= 6;
    }

    private static Job next(Minecraft mc, String dim) {
        long now = System.currentTimeMillis();
        int px = mc.player.getBlockX(), py = mc.player.getBlockY() + 1, pz = mc.player.getBlockZ(), cx = px >> 4, cz = pz >> 4;
        if (now >= insideAt && insideAllowed() && (level.getBrightness(LightLayer.SKY, new BlockPos(px, py, pz)) < 15 || walledIn(px, py, pz))
                && (insideAt == 0 || insideStale || Math.abs(px - insideX) + Math.abs(py - insideY) + Math.abs(pz - insideZ) >= 5)) {
            Set<Long> targets = new HashSet<>();
            for (int x = cx - AROUND; x <= cx + AROUND; x++) for (int z = cz - AROUND; z <= cz + AROUND; z++) if (surrounded(x, z)) targets.add(key(x, z));
            if (!targets.isEmpty()) {
                insideStale = false;
                insideAt = now + INSIDE_MS;
                insideX = px;
                insideY = py;
                insideZ = pz;
                return new Job(dim, cx - AROUND - 1, cz - AROUND - 1, 2 * AROUND + 3, targets, new Eye(px, py, pz, SIGHT));
            }
        }
        Long first = nearest(cx, cz, now);
        if (first == null) return null;
        int fx = Math.floorDiv((int) (first >> 32), FIELD) * FIELD, fz = Math.floorDiv((int) (long) first, FIELD) * FIELD;
        Set<Long> targets = new HashSet<>();
        for (int x = fx; x < fx + FIELD; x++) {
            for (int z = fz; z < fz + FIELD; z++) {
                Long at = due.get(key(x, z));
                if (at != null && at <= now && surrounded(x, z)) {
                    targets.add(key(x, z));
                    due.remove(key(x, z));
                    done.put(key(x, z), now);
                }
            }
        }
        // Nur so groß wie nötig: Meist hat sich beim Bauen ein einziger Chunk geändert.
        int x0 = Integer.MAX_VALUE, z0 = x0, x1 = Integer.MIN_VALUE, z1 = x1;
        for (long k : targets) {
            x0 = Math.min(x0, (int) (k >> 32));
            x1 = Math.max(x1, (int) (k >> 32));
            z0 = Math.min(z0, (int) k);
            z1 = Math.max(z1, (int) k);
        }
        return new Job(dim, x0 - 1, z0 - 1, Math.max(x1 - x0, z1 - z0) + 3, targets, null);
    }

    /** Der nächste fällige Chunk um dich, Ring für Ring: Wartende gibt es beim Fliegen Hunderte, die meisten zu weit weg. */
    private static Long nearest(int cx, int cz, long now) {
        if (due.isEmpty()) return null;
        for (int far = 0; far <= NEAR; far++) {
            for (int x = cx - far; x <= cx + far; x++) {
                for (int z = cz - far; z <= cz + far; z += x == cx - far || x == cx + far ? 1 : 2 * far) {
                    long k = key(x, z);
                    Long at = due.get(k);
                    if (at == null || at > now) continue;
                    if (surrounded(x, z)) return k;
                    due.remove(k); // kommt mit dem fehlenden Nachbarn wieder
                    done.remove(k);
                }
            }
        }
        return null;
    }

    private static LevelChunk loaded(int cx, int cz) { return level.getChunkSource().getChunkNow(cx, cz); }

    private static boolean surrounded(int cx, int cz) {
        for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++) if (loaded(x, z) == null) return false;
        return true;
    }

    // ----- Blöcke kennenlernen --------------------------------------------------------------------------------------------------

    private static void lookUp(Minecraft mc) {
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

    /** Räume und Höhlen aus Xaeros Karte liegen jetzt in der Ablage: noch einmal nachsehen, was dem Kartenserver fehlt. Spielthread. */
    public static void imported() { backlog = null; }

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
    private static void kinds(PalettedContainer<BlockState> section, java.util.function.Consumer<BlockState> each) {
        boolean[] listed = {false};
        section.maybeHas(state -> {
            listed[0] = true;
            each.accept(state);
            return false;
        });
        // Sehr bunte Abschnitte führen keine eigene Liste.
        if (!listed[0]) section.getAll(each);
    }

    // ----- Ein Auftrag ------------------------------------------------------------------------------------------------------------

    /** Der Ausschnitt eines Auftrags, mehrere Megabyte: Der eine Arbeitsfaden nimmt ihn immer wieder. */
    private static char[] cells = new char[0];

    private static final class Job {
        final String dim;
        final int cx, cz, wide;
        final Set<Long> targets;
        final Eye eye;
        final boolean inside = insideAllowed();
        final ClientLevel world = level;
        final MapStore map = store;
        final int bottom = level.getMinY();
        final List<PalettedContainer<BlockState>[]> chunks = new ArrayList<>();
        int highest = Integer.MIN_VALUE, lowest = Integer.MAX_VALUE;
        /** Die Höhen sind bekannt: Abgezogen wird erst ab {@link #floor}, denn der meiste Boden liegt tiefer. */
        private boolean[] measured;
        /** Es fehlen noch Blockarten: Der Spielthread sieht sie an und schickt den Auftrag dann weiter. */
        volatile boolean waits;

        Job(String dim, int cx, int cz, int wide, Set<Long> targets, Eye eye) {
            this.dim = dim;
            this.cx = cx;
            this.cz = cz;
            this.wide = wide;
            this.targets = targets;
            this.eye = eye;
        }

        boolean snapping() { return chunks.size() < wide * wide; }

        /** Spielthread: Abzüge der nächsten Chunks. */
        @SuppressWarnings("unchecked")
        void snap() {
            long start = System.nanoTime();
            if (measured == null) measure();
            int from = highest == Integer.MIN_VALUE ? 0 : floor() - bottom >> 4;
            do {
                int n = chunks.size();
                // Erst nach dem Messen geladen: Seine Höhen fehlen, er zählt noch als nicht da.
                LevelChunk chunk = measured[n] ? loaded(cx + n % wide, cz + n / wide) : null;
                if (chunk == null) {
                    chunks.add(null);
                    without(cx + n % wide, cz + n / wide);
                    continue;
                }
                LevelChunkSection[] sections = chunk.getSections();
                PalettedContainer<BlockState>[] copy = new PalettedContainer[sections.length];
                for (int s = from; s < sections.length; s++) if (!sections[s].hasOnlyAir()) copy[s] = sections[s].getStates().copy();
                chunks.add(copy);
            } while (snapping() && System.nanoTime() - start < SNAP_NANOS);
            if (!snapping()) work();
        }

        private void measure() {
            measured = new boolean[wide * wide];
            for (int n = 0; n < wide * wide; n++) {
                LevelChunk chunk = loaded(cx + n % wide, cz + n / wide);
                measured[n] = chunk != null;
                for (int i = 0; chunk != null && i < 256; i++) {
                    int h = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4);
                    if (h <= bottom) continue;
                    highest = Math.max(highest, h);
                    lowest = Math.min(lowest, h);
                }
            }
        }

        /** Die unterste Höhe, die dieser Auftrag ansieht. */
        private int floor() {
            // Von innen geschaut: auch so tief, wie der Blick nach unten reicht (ein Kraterboden unter einem Dach).
            return Math.max(bottom, eye == null ? lowest - DEEP : Math.min(eye.y() - Pillars.VIEW, lowest - DEEP));
        }

        /** Dieser Chunk ist inzwischen weg: Er und seine Nachbarn kommen dran, wenn er wieder da ist. */
        private void without(int x, int z) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long k = key(x + dx, z + dz);
                    if (targets.remove(k)) done.remove(k);
                }
            }
        }

        private void work() {
            if (highest == Integer.MIN_VALUE || targets.isEmpty()) { finish(); return; }
            if (worker == null) worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "milosmap-saeulen");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
            worker.execute(() -> {
                try {
                    if (job != this) return; // inzwischen in einer anderen Welt
                    // Neue Blockarten lernt der Spielthread in kleinen Portionen kennen; so lange wartet der Auftrag.
                    Known now = known;
                    Set<BlockState> missing = new HashSet<>();
                    for (var chunk : chunks) if (chunk != null) for (var section : chunk) if (section != null) kinds(section, s -> { if (!now.cells.containsKey(s)) missing.add(s); });
                    if (!missing.isEmpty()) {
                        unknown.addAll(missing);
                        waits = true;
                        return;
                    }
                    compute(now);
                } catch (RuntimeException e) {
                    MilosMapClient.LOG.warn("Could not record the blocks of an area", e);
                }
                finish();
            });
        }

        private void finish() {
            Minecraft.getInstance().execute(() -> { if (job == this) job = null; });
        }

        private void compute(Known known) {
            int y0 = floor();
            int high = highest + 2 - y0, side = wide * 16;
            int size = side * side * high;
            if (cells.length < size) cells = new char[size];
            else Arrays.fill(cells, 0, size, (char) 0);
            char[] all = cells;
            boolean[] missing = new boolean[side * side];
            List<Cell> palette = new ArrayList<>(List.of(Cell.AIR));
            Map<BlockState, Character> numbers = new IdentityHashMap<>();
            Map<Cell, Character> same = new HashMap<>(Map.of(Cell.AIR, (char) 0));
            for (int n = 0; n < chunks.size(); n++) {
                int ox = n % wide * 16, oz = n / wide * 16;
                PalettedContainer<BlockState>[] chunk = chunks.get(n);
                if (chunk == null) {
                    for (int z = 0; z < 16; z++) Arrays.fill(missing, (oz + z) * side + ox, (oz + z) * side + ox + 16, true);
                    continue;
                }
                for (int s = 0; s < chunk.length; s++) {
                    if (chunk[s] == null) continue;
                    BlockState last = null;
                    char number = 0;
                    for (int dy = 0; dy < 16; dy++) {
                        int y = bottom + s * 16 + dy - y0;
                        if (y < 0 || y >= high) continue;
                        for (int z = 0; z < 16; z++) {
                            int at = (y * side + oz + z) * side + ox;
                            for (int x = 0; x < 16; x++) {
                                BlockState state = chunk[s].get(x, dy, z);
                                if (state != last) {
                                    last = state;
                                    number = numbers.computeIfAbsent(state, k -> {
                                        Cell cell = known.cells.get(k);
                                        return same.computeIfAbsent(cell, c -> { palette.add(c); return (char) (palette.size() - 1); });
                                    });
                                }
                                all[at + x] = number;
                            }
                        }
                    }
                }
            }
            Volume v = new Volume(cx * 16, y0, cz * 16, side, high, all, palette, missing);
            byte[] seen = Pillars.seen(v, inside, inside ? eye : null);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            Pillars.Tints tints = (x, y, z, kind) -> {
                Tinter t = known.tinters.get(kind);
                // Etwas gröber: So bleiben gleiche Blöcke übereinander ein Stück.
                return t == null ? Pillars.UNTINTED : t.source.colorInWorld(t.state, world, pos.set(x, y, z)) & 0xFCFCFC;
            };
            PillarStore pillars = map.pillars;
            for (long k : targets) {
                int x = (int) (k >> 32), z = (int) k;
                if (eye == null) put(pillars, x, z, false, Pillars.chunk(v, seen, x, z, false, null, tints));
                if (!inside) continue;
                Chunk before = Pillars.merge(decode(pillars.packed(true, dim, x, z, true)), decode(pillars.packed(false, dim, x, z, true)));
                Chunk now = Pillars.chunk(v, seen, x, z, true, before, tints);
                // Tiefer als dieser Ausschnitt weiß er nichts: Was dort bekannt ist, bleibt.
                now = Pillars.keepBelow(now, before, y0);
                if (before != null || !now.empty()) put(pillars, x, z, true, now);
            }
        }

        private void put(PillarStore pillars, int x, int z, boolean kind, Chunk chunk) {
            byte[] packed = Pillars.encode(chunk);
            if (packed == null || !pillars.put(dim, x, z, kind, packed)) return;
            synchronized (waiting) {
                if (waiting.size() < 20_000) waiting.add(new Place(dim, x, z));
            }
        }

        private static Chunk decode(byte[] packed) {
            try {
                return packed == null ? null : Pillars.decode(packed);
            } catch (IOException e) {
                return null;
            }
        }
    }

    // ----- Zum Kartenserver -------------------------------------------------------------------------------------------------------

    private record Place(String dim, int cx, int cz) {}
    private record Said(Place place, boolean inside, byte[] packed) {}

    private static final class Message {
        final PillarStore pillars;
        final List<Said> said;
        private boolean lost;

        Message(PillarStore pillars, List<Said> said) {
            this.pillars = pillars;
            this.said = said;
        }

        /** Auf dem Arbeitsfaden, vielleicht erst nach {@link #lose}: Dann gilt sie nicht mehr als angekommen. */
        synchronized void arrived() {
            if (!lost) for (Said s : said) pillars.arrived(s.place.dim, s.place.cx, s.place.cz, s.inside, s.packed);
        }

        synchronized void lose() {
            lost = true;
            for (Said s : said) pillars.lost(s.place.dim, s.place.cx, s.place.cz, s.inside);
        }
    }

    private static final LinkedHashSet<Place> waiting = new LinkedHashSet<>();
    /** Die letzten Nachrichten: Reißt die Leitung ab, weiß niemand, ob sie noch ankamen. */
    private static final ArrayDeque<Message> lastSaid = new ArrayDeque<>();
    private static final int MOST_CHUNKS = 48, MOST_TEXT = 56_000, MOST_PACKED = 24 * 1024;
    private static final long SEND_MS = 6000;
    private static int connection;
    private static long shareAt;
    /** Wird der Rückstand durchgesehen ({@link PillarStore.Backlog}): was auf diesem Rechner liegt und noch nie beim Kartenserver ankam. */
    private static PillarStore.Backlog backlog;
    private static volatile boolean searching;

    /** Ob Räume und Höhlen hinausgehen: du willst es, der Kartenserver nimmt sie, und der Minecraft-Server verbietet die Höhlenansicht nicht. */
    private static boolean sendsInside() { return ShareConfig.caves && CaveWatcher.available(); }

    /** Nichts Neues wartet: die nächsten Gegenden der Ablage ansehen. Was du gerade siehst, geht so immer vor. */
    private static void searchBacklog(Worlds.World scope, boolean caves) {
        PillarStore pillars = store.pillars;
        if (backlog == null || !backlog.of(pillars, MapStore.sharedTag, caves)) backlog = pillars.backlog(caves);
        if (searching || backlog.done() || worker == null) return;
        PillarStore.Backlog from = backlog;
        searching = true;
        worker.execute(() -> {
            try {
                from.next((dim, cx, cz) -> {
                    if (scope.touchesChunk(dim, cx, cz)) synchronized (waiting) { waiting.add(new Place(dim, cx, cz)); }
                });
            } catch (RuntimeException e) {
                MilosMapClient.LOG.warn("Could not look through the recorded blocks", e);
            } finally {
                searching = false;
            }
        });
    }

    /** Die letzten Nachrichten gelten wieder als nicht gesendet, jede bei der Karte, zu der sie gehört. */
    private static void unsure() {
        for (Message m : lastSaid) {
            m.lose();
            synchronized (waiting) { for (Said s : m.said) waiting.add(s.place); }
        }
        lastSaid.clear();
    }

    /**
     * Der Kartenserver hat Säulen fallen lassen: Was zuletzt hinausging, gilt wieder als nicht gesendet, und so lange geht
     * nichts hinaus. Spielthread.
     */
    static void later(int seconds) {
        unsure();
        shareAt = System.currentTimeMillis() + Math.clamp(seconds, 1, 6 * 3600) * 1000L;
    }

    /** Doch nicht gesendet. In einer anderen Welt gelten die Orte nicht mehr; dort sind sie weiter als ungesendet vermerkt. */
    private static void again(PillarStore pillars, List<Place> places) {
        if (store == null || store.pillars != pillars) return;
        synchronized (waiting) { waiting.addAll(places); }
    }

    /** Ab und zu eine Nachricht mit neuen Chunks. {@code scope}: was der Kartenserver nimmt, ohne die Sperrzonen. Spielthread. */
    static void share(Sender sender, Worlds.World scope) {
        long now = System.currentTimeMillis();
        int open = sender.pillars();
        if (open == 0 || store == null) return;
        // Eine neue Verbindung (andere Karte, anderer Server) erbt keine Pause der alten: ihr Server sagt es selbst, wenn sie gilt.
        if (open != connection) {
            connection = open;
            shareAt = 0;
            unsure();
        }
        if (now < shareAt) return;
        shareAt = now + SEND_MS;
        boolean caves = sendsInside();
        List<Place> places = new ArrayList<>();
        synchronized (waiting) {
            String dim = null;
            for (Iterator<Place> it = waiting.iterator(); it.hasNext() && places.size() < MOST_CHUNKS;) {
                Place p = it.next();
                if (dim != null && !p.dim.equals(dim)) continue;
                it.remove();
                if (!scope.touchesChunk(p.dim, p.cx, p.cz)) continue;
                dim = p.dim;
                places.add(p);
            }
        }
        if (places.isEmpty()) {
            searchBacklog(scope, caves);
            return;
        }
        PillarStore pillars = store.pillars;
        String dim = places.get(0).dim;
        Runnable pack = () -> {
            JsonArray chunks = new JsonArray();
            List<Said> said = new ArrayList<>();
            List<Place> later = new ArrayList<>();
            int size = 0;
            Place ask = null;
            for (Place p : places) {
                if (caves && !pillars.settled(p.dim, p.cx, p.cz)) {
                    if (ask == null) ask = p;
                    later.add(p);
                    continue;
                }
                byte[] out = unsent(pillars, p, false), in = caves ? unsent(pillars, p, true) : null;
                String outside = text(out), inside = text(in);
                if (outside.isEmpty() && inside.isEmpty()) continue;
                if (size > 0 && size + outside.length() + inside.length() > MOST_TEXT) {
                    later.add(p); // mit der nächsten Nachricht
                    continue;
                }
                if (!outside.isEmpty() && outside.length() + inside.length() > MOST_TEXT) { // zu groß für eine Nachricht: innen kommt mit der nächsten
                    later.add(p);
                    inside = "";
                }
                size += outside.length() + inside.length() + 24;
                JsonArray entry = new JsonArray();
                entry.add(p.cx);
                entry.add(p.cz);
                entry.add(outside);
                entry.add(inside);
                chunks.add(entry);
                if (!outside.isEmpty()) said.add(new Said(p, false, out));
                if (!inside.isEmpty()) said.add(new Said(p, true, in));
            }
            if (ask != null) {
                Place first = ask;
                Minecraft.getInstance().execute(() -> { if (store != null && store.pillars == pillars) PillarNet.ask(store, first.dim, first.cx >> 3, first.cz >> 3); });
            }
            if (chunks.isEmpty()) {
                Minecraft.getInstance().execute(() -> again(pillars, later));
                return;
            }
            JsonObject body = new JsonObject(), message = new JsonObject();
            body.addProperty("d", dim);
            body.add("c", chunks);
            body.addProperty("antwort", true); // lässt der Kartenserver etwas fallen, sagt er es
            message.add("saeulen", body);
            String text = message.toString();
            Minecraft.getInstance().execute(() -> {
                // Hat der Minecraft-Server die Höhlenansicht inzwischen verboten, geht auch das schon Gepackte nicht mehr hinaus.
                if (sender.pillars() != open || store == null || store.pillars != pillars || caves && !sendsInside()) {
                    again(pillars, places);
                    return;
                }
                again(pillars, later);
                sender.sayPillars(text);
                // Nicht auf dem Spielthread: Die Ablage schreibt vielleicht gerade auf eine langsame Platte.
                Message sent = new Message(pillars, said);
                worker.execute(sent::arrived);
                lastSaid.add(sent);
                if (lastSaid.size() > 4) lastSaid.removeFirst();
            });
        };
        if (worker != null) worker.execute(pack);
        else synchronized (waiting) { waiting.addAll(places); }
    }

    private static byte[] unsent(PillarStore pillars, Place p, boolean inside) {
        byte[] packed = pillars.unsent(p.dim, p.cx, p.cz, inside);
        return packed == null || packed.length > MOST_PACKED ? null : packed;
    }

    private static String text(byte[] packed) { return packed == null ? "" : Base64.getEncoder().encodeToString(packed); }
}
