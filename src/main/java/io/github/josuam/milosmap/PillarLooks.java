package io.github.josuam.milosmap;

import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Pillars;
import io.github.josuam.milosmap.share.PillarWatcher;
import io.github.josuam.milosmap.share.core.Tex;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Sucht zu den Blöcken der Säulen die Bilder aus deinem Ressourcenpaket. Die Rechenfäden fragen; was noch fehlt, liest der Spielthread in
 * kleinen Portionen nach, danach zeichnen sich die Stücke neu, die es brauchten.
 */
public final class PillarLooks implements Pillars.Skins {
    private static final long BUDGET = 700_000;
    /** Mehr Zustände eines Blocks werden nicht durchprobiert (Zäune, Mauern): Da entscheidet die Form, nicht das Bild. */
    private static final int MOST_STATES = 32;
    /** Steigt, wenn neue Bilder da sind. */
    private static volatile int revision;

    private final MapStore store;
    private final PaletteBuilder palette;
    private final Map<String, Pillars.Skin> known = new ConcurrentHashMap<>();
    private final Map<String, Pillars.Kind> asked = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Pillars.Kind> queue = new ConcurrentLinkedQueue<>();

    PillarLooks(MapStore store) {
        this.store = store;
        palette = new PaletteBuilder(store);
    }

    static int revision() { return revision; }

    /** Ein ganzer Block und einer aus Quadern können gleich heißen; ein Bild braucht nur der zweite. */
    private static String key(Pillars.Kind kind) { return kind.boxes().length == 0 ? kind.name() : kind.name() + "+" + (kind.flags() & (Pillars.CROSS | Pillars.FLAME)); }

    @Override
    public Pillars.Skin of(Pillars.Kind kind) {
        Pillars.Skin skin = known.get(key(kind));
        if (skin == null && asked.putIfAbsent(key(kind), kind) == null) queue.add(kind);
        return skin;
    }

    /** Spielthread. */
    void tick(Minecraft mc) {
        if (queue.isEmpty()) return;
        long start = System.nanoTime();
        while (System.nanoTime() - start < BUDGET) {
            Pillars.Kind kind = queue.poll();
            if (kind == null) break;
            Pillars.Skin skin;
            try {
                skin = find(mc, kind);
            } catch (RuntimeException e) {
                skin = new Pillars.Skin(0, null, null);
            }
            known.put(key(kind), skin);
        }
        if (queue.isEmpty()) {
            revision++;
            store.skinsChanged(revision);
        }
    }

    private Pillars.Skin find(Minecraft mc, Pillars.Kind kind) {
        BlockState state = PillarWatcher.example(kind.name());
        if (state == null) {
            String plain = Tex.plain(kind.name());
            var block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(plain));
            if (block.isEmpty()) return new Pillars.Skin(0, null, null); // aus einer Mod, die hier fehlt
            state = block.get().defaultBlockState();
            var states = block.get().getStateDefinition().getPossibleStates();
            if (!plain.equals(kind.name()) && states.size() <= MOST_STATES) {
                for (BlockState other : states) if (PillarWatcher.name(mc, other).equals(kind.name())) { state = other; break; }
            }
        }
        PaletteBuilder.Info info = palette.info(mc, state);
        String flame = (kind.flags() & Pillars.FLAME) == 0 ? null
                : palette.texture(mc, io.github.josuam.milosmap.share.BlockLooks.crossTexture(mc, state));
        return new Pillars.Skin(info == null ? 0 : info.paletteId(), kind.boxes().length == 0 ? null : palette.particle(mc, state), flame);
    }
}
