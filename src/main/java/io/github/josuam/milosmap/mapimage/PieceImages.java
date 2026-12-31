package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.core.MapPiece;
import static io.github.josuam.milosmap.mapimage.MapTextures.*;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Die scharfen Stücke mit echten Blockbildern, flach oder mit Netz ({@link ReliefPainter}). */
final class PieceImages {
    /** The detailed pieces of one computing thread; a new one when the world (and with it the store) changes. */
    private static final class PieceHolder {
        MapPiece piece;
        MapStore store;
    }
    private static final ThreadLocal<PieceHolder> PIECES = ThreadLocal.withInitial(PieceHolder::new);

    private PieceImages() {}

    /** The piece {@code bx, bz} (in pieces of {@link #PIECE} blocks) with real block textures; {@code null} until it is drawn. */
    static Identifier detail(MapStore store, String dimension, int bx, int bz, int px) {
        return detail(store, new Key(dimension, bx, bz, 1, px)).id;
    }

    /**
     * Dasselbe Stück mit Netz ({@link ReliefPainter}). Solange es in dieser Auflösung noch fehlt, das gleiche Stück in einer anderen: Es soll
     * beim Zoomen nicht erst flach werden.
     */
    static ReliefPainter.Piece raised(MapStore store, String dimension, int bx, int bz, int px) {
        Entry e = detail(store, new Key(dimension, bx, bz, 1, px, true));
        for (int other = 8; e.piece == null && other <= 128; other *= 2) {
            Entry held = pieceBlocks(other) == pieceBlocks(px) ? ENTRIES.get(new Key(dimension, bx, bz, 1, other, true)) : null;
            if (held == null || held.piece == null) continue;
            held.lastUsed = ++clock;
            e = held;
        }
        return e.piece;
    }

    private static Entry detail(MapStore store, Key key) {
        seen(key);
        Entry e = ENTRIES.computeIfAbsent(key, k -> new Entry());
        e.lastUsed = ++clock;
        takeOver(e);
        boolean refresh = e.early && !e.loading;
        if (refresh) {
            e.early = false;
            e.stale = true;
        }
        piece(store, key, e, false);
        if (refresh) e.requestedAt = 0; // es ist schon zu sehen: zählt nicht als Wartezeit
        return e;
    }

    /**
     * Zeichnet ein Stück rund um dich schon während des Spielens (nur, was es noch gar nicht gibt): die Karte ist beim Öffnen
     * sofort scharf. Game thread.
     */
    static void warmPiece(MapStore store, String dimension, int bx, int bz, int px, boolean raised) {
        Key key = new Key(dimension, bx, bz, 1, px, raised);
        Entry e = ENTRIES.computeIfAbsent(key, k -> new Entry());
        e.lastUsed = ++clock;
        if (!e.there()) piece(store, key, e, true);
    }

    /** Stößt das Zeichnen eines Stücks an, wenn es fehlt oder veraltet ist. */
    private static void piece(MapStore store, Key key, Entry e, boolean warm) {
        String dimension = key.dimension();
        int bx = key.rx(), bz = key.rz(), px = key.px(), side = pieceBlocks(px);
        int rx = Math.floorDiv(bx, Region.SIZE / side), rz = Math.floorDiv(bz, Region.SIZE / side);
        int shadow = Settings.shadowStrength, shadowLength = Settings.shadowLength, look = Settings.look(), skins = PillarLooks.revision();
        boolean lit = Settings.lightingOn();
        long now = System.nanoTime();
        ImageAge.wake(store, key, e, now);
        boolean fresh = !warm && !e.loading && !e.empty && Fresh.since(key, e.computedAt);
        boolean outdated = !e.loading && !e.empty && now - e.computedAt > Fresh.pause(fresh, e.took, REDRAW_PAUSE) && ImageAge.outOfDate(store, key, e)
                || e.there() && (e.look != look || e.cut != ImageAge.cut(dimension) || e.unsure >= 0 && e.unsure != skins);
        if (e.loading || !(e.stale || !e.empty && (!e.there() || outdated))) return;
        e.fresh = fresh;
        e.loading = true;
        e.stale = false;
        e.look = look;
        e.computedAt = now;
        e.requestedAt = warm ? 0 : now;
        int gen = generation;
        Minecraft mc = Minecraft.getInstance();
        BooleanSupplier gone = () -> !warm && !visible(key);
        Runnable draw = () -> {
            try {
                if (gen != generation) {
                    mc.execute(() -> e.loading = false);
                    return;
                }
                if (gone.getAsBoolean()) {
                    cancelCompute(mc, e);
                    return;
                }
                long state = ImageAge.changes(store, key); // vor dem Lesen, wie bei den Kacheln
                if (!store.tileFileExists(dimension, rx, rz) && store.cachedVersion(dimension, rx, rz) < 0) {
                    mc.execute(() -> { e.empty = true; e.state = state; e.loading = false; });
                    return;
                }
                PieceHolder holder = PIECES.get();
                if (holder.piece == null || holder.store != store) {
                    holder.piece = new MapPiece(store, BlockTextureStore.texturesFor(store));
                    holder.store = store;
                }
                if (gone.getAsBoolean()) {
                    cancelCompute(mc, e);
                    return;
                }
                String layer = Names.fixed(dimension); // der Regler darf beim Zeichnen weiterwandern
                long from = System.nanoTime();
                if (key.raised()) {
                    MapPiece.Raised image = holder.piece.raised(layer, bx * side, bz * side, side, px, shadow, shadowLength, lit, gone);
                    if (image == null) {
                        cancelCompute(mc, e);
                        return;
                    }
                    ReliefPainter.Packed packed = ReliefPainter.pack(image, px);
                    e.took = System.nanoTime() - from;
                    boolean unsure = image.unsure();
                    image.done();
                    (warm ? UPLOADS_WARM : UPLOADS).add(new Delivery(packed, () -> {
                        try {
                            upload(mc, key, e, packed, state, gen, warm);
                            e.cut = ImageAge.cut(layer);
                            e.unsure = unsure ? skins : -1;
                        } finally {
                            e.loading = false;
                        }
                    }));
                    return;
                }
                int[] flat = holder.piece.draw(layer, bx * side, bz * side, side, px, shadow, shadowLength, lit, gone);
                if (flat == null) {
                    cancelCompute(mc, e);
                    return;
                }
                e.took = System.nanoTime() - from;
                (warm ? UPLOADS_WARM : UPLOADS).add(() -> {
                    try {
                        upload(mc, key, e, flat, side * px, state, gen, warm);
                        e.cut = ImageAge.cut(layer);
                    } finally {
                        e.loading = false;
                    }
                });
            } catch (RuntimeException ex) {
                MilosMapClient.LOG.warn("Could not draw map detail", ex);
                mc.execute(() -> e.loading = false);
            }
        };
        if (!warm) {
            ImageThreads.queue(e.there() && !e.fresh ? ImageThreads.REFRESH : ImageThreads.DRAW, draw);
            return;
        }
        e.queued = true;
        ImageThreads.warmPool().submit(() -> {
            if (!e.queued) return;
            e.queued = false;
            draw.run();
        });
    }
}
