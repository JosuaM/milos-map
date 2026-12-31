package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Pillars.Eye;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Erfasst die echten Blöcke ({@link Pillars}) der geladenen Chunks um dich und schickt sie dem Kartenserver: was von außen zu sehen ist, und Räume und
 * Höhlen (innen), die er nur Mitgliedern zeigt. Hinaus geht nur, was er noch nicht hat. Der Spielthread nimmt nur Abzüge der Chunks, wenige je
 * Tick; gerechnet wird auf einem eigenen Faden mit niedrigem Vorrang, ein Auftrag nach dem anderen.
 *
 * <p>Hier wird entschieden, was wann angesehen wird; gerechnet wird in {@link PillarJob}, die Blockarten kennt {@link PillarCells},
 * gesendet wird in {@link PillarUpload}.
 */
public final class PillarWatcher {
    /** Seite eines Auftrags in Chunks und so weit um dich herum. */
    private static final int FIELD = 4, NEAR = 8;
    /** Räume und Höhlen um dich: so viele Chunks in jede Richtung, so weit gesehen, so viele Blöcke unter dir. */
    private static final int AROUND = 2, SIGHT = 32;
    private static final long SETTLE_MS = 1500, CHANGED_MS = 6000, AGAIN_MS = 25_000, INSIDE_MS = 5000;

    private static final Map<Long, Long> due = new HashMap<>();
    static final Map<Long, Long> done = new HashMap<>();
    /** Chunks, deren sämtliche Hohlräume festgehalten sind, und wann; negativ: seither hat sich dort etwas geändert. */
    static final Map<Long, Long> fullDone = new HashMap<>();
    /** Nach einer Änderung frühestens so viel später noch einmal. */
    private static final long FULL_AGAIN_MS = 15_000;
    static ClientLevel level;
    static MapStore store;
    static ExecutorService worker;
    static volatile PillarJob job;
    private static long insideAt;
    private static int insideX, insideY, insideZ;
    /** In deiner Nähe hat sich etwas geändert: Räume und Höhlen neu ansehen, auch wenn du stehen bleibst. */
    private static boolean insideStale;

    private PillarWatcher() {}

    static long key(int cx, int cz) { return (long) cx << 32 | cz & 0xFFFFFFFFL; }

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
            fullDone.remove(k);
        });
    }

    private static void begin(ClientLevel next) {
        level = next;
        due.clear();
        done.clear();
        fullDone.clear();
        full = 0;
        job = null;
        insideAt = 0;
        insideStale = false;
    }

    /** Gleich ändert sich ein Block (Spielthread). */
    public static void changed(int x, int z) {
        long k = key(x >> 4, z >> 4), now = System.currentTimeMillis();
        Long last = done.get(k);
        if (last != null) due.putIfAbsent(k, Math.max(now + CHANGED_MS, last + AGAIN_MS));
        Long whole = fullDone.get(k);
        if (whole != null && whole > 0) fullDone.put(k, -whole);
        var player = Minecraft.getInstance().player;
        if (player != null && Math.abs((x >> 4) - (player.getBlockX() >> 4)) <= AROUND && Math.abs((z >> 4) - (player.getBlockZ() >> 4)) <= AROUND) insideStale = true;
    }

    /** Die Welt ist zu: nichts von ihr behalten. Das Trennen meldet sich vom Netzfaden. */
    public static void leave(MapStore left) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) { if (store == left) forget(); }
        else mc.execute(() -> { if (store == left) forget(); });
    }

    private static void forget() {
        PillarUpload.forget();
        begin(null);
        store = null;
        PillarCells.unknown.clear();
    }

    /** Der Aufnahme sind vielleicht Änderungen entgangen: alles Geladene noch einmal ansehen. */
    public static void missedSome(Minecraft mc) {
        done.clear();
        fullDone.clear();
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
        PillarCells.lookUp(mc);
        String dim = dimension(level);
        if (dim == null) return;
        if (job == null) job = next(mc, dim);
        if (job == null) return;
        if (job.snapping()) job.snap();
        else if (job.waits && PillarCells.unknown.isEmpty()) {
            job.waits = false;
            job.work();
        }
    }

    /** Die Dimension für die Säulen, oder {@code null}: in anderen Welten gibt es keine, im Nether nur, wo man unter die Decke sehen darf. */
    private static String dimension(ClientLevel level) {
        String id = level.dimension().identifier().toString();
        if (id.equals("minecraft:the_nether")) return ServerRules.caveBlocked(true) ? null : "nether";
        return id.equals("minecraft:overworld") || id.equals("minecraft:the_end") ? Biomes.dimension(id) : null;
    }

    /** Ob Räume und Höhlen festgehalten werden dürfen. */
    static boolean insideAllowed() { return !ServerRules.caveBlocked(level != null && level.dimension().identifier().toString().equals("minecraft:the_nether")); }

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

    private static PillarJob next(Minecraft mc, String dim) {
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
                return new PillarJob(dim, cx - AROUND - 1, cz - AROUND - 1, 2 * AROUND + 3, targets, new Eye(px, py, pz, SIGHT), false);
            }
        }
        Long first = nearest(cx, cz, now);
        if (first == null) return whole(mc, dim, cx, cz, now);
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
        return around(dim, targets, false);
    }

    /** Der Auftrag über diese Chunks. */
    private static PillarJob around(String dim, Set<Long> targets, boolean whole) {
        // Nur so groß wie nötig: Meist hat sich beim Bauen ein einziger Chunk geändert.
        int x0 = Integer.MAX_VALUE, z0 = x0, x1 = Integer.MIN_VALUE, z1 = x1;
        for (long k : targets) {
            x0 = Math.min(x0, (int) (k >> 32));
            x1 = Math.max(x1, (int) (k >> 32));
            z0 = Math.min(z0, (int) k);
            z1 = Math.max(z1, (int) k);
        }
        return new PillarJob(dim, x0 - 1, z0 - 1, Math.max(x1 - x0, z1 - z0) + 3, targets, null, whole);
    }

    /** So weit ringsum ist schon alles festgehalten: Von dort wird weitergesucht. */
    private static int full;
    private static long fullCentre = Long.MIN_VALUE, fullAt;

    /**
     * Ist sonst nichts zu tun: alles, was dein Spiel geladen hat, mit sämtlichen Höhlen unter dir festhalten, die nächsten Chunks zuerst.
     * Das bleibt auf diesem Rechner ({@link io.github.josuam.milosmap.core.PillarStore#putAll}); was der Kartenserver bekommt, ändert sich nicht.
     */
    private static PillarJob whole(Minecraft mc, String dim, int cx, int cz, long now) {
        if (!insideAllowed()) return null;
        // Wer weitergeht oder etwas ändert, beginnt wieder innen; sonst alle paar Sekunden.
        if (key(cx, cz) != fullCentre || now > fullAt) {
            fullCentre = key(cx, cz);
            fullAt = now + 5000;
            full = 0;
        }
        for (int far = mc.options.getEffectiveRenderDistance(); full <= far; full++) {
            for (int x = cx - full; x <= cx + full; x++) {
                for (int z = cz - full; z <= cz + full; z += x == cx - full || x == cx + full ? 1 : 2 * full) {
                    if (kept(x, z, now) || !surrounded(x, z)) continue;
                    int fx = Math.floorDiv(x, FIELD) * FIELD, fz = Math.floorDiv(z, FIELD) * FIELD;
                    Set<Long> targets = new HashSet<>();
                    for (int a = fx; a < fx + FIELD; a++) {
                        for (int b = fz; b < fz + FIELD; b++) {
                            if (kept(a, b, now) || !surrounded(a, b)) continue;
                            targets.add(key(a, b));
                            fullDone.put(key(a, b), now);
                        }
                    }
                    return around(dim, targets, true);
                }
            }
        }
        return null;
    }

    /** Ob die Hohlräume dieses Chunks noch stimmen oder (nach einer Änderung) noch nicht wieder dran sind. */
    private static boolean kept(int cx, int cz, long now) {
        Long at = fullDone.get(key(cx, cz));
        return at != null && (at > 0 || now + at < FULL_AGAIN_MS);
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

    static LevelChunk loaded(int cx, int cz) { return level.getChunkSource().getChunkNow(cx, cz); }

    private static boolean surrounded(int cx, int cz) {
        for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++) if (loaded(x, z) == null) return false;
        return true;
    }

    /** Räume und Höhlen aus Xaeros Karte liegen jetzt in der Ablage: noch einmal nachsehen, was dem Kartenserver fehlt. Spielthread. */
    public static void imported() { PillarUpload.lookThroughAgain(); }

    /** Siehe {@link PillarUpload#later}. Spielthread. */
    static void later(int seconds) { PillarUpload.later(seconds); }

    /** Siehe {@link PillarUpload#share}. Spielthread. */
    static void share(Sender sender, Worlds.World scope) { PillarUpload.share(sender, scope); }
}
