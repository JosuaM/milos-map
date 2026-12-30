package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.capture.PaletteBuilder;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Pillars;
import io.github.josuam.milosmap.share.PillarCells;
import io.github.josuam.milosmap.share.core.Tex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
    /** Steigt, wenn neue Bilder da sind. */
    private static volatile int revision;

    private final MapStore store;
    private final PaletteBuilder palette;
    private final Map<String, Pillars.Skin> known = new ConcurrentHashMap<>();
    private final Map<String, Pillars.Kind> asked = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Pillars.Kind> queue = new ConcurrentLinkedQueue<>();

    public PillarLooks(MapStore store) {
        this.store = store;
        palette = new PaletteBuilder(store);
    }

    static int revision() { return revision; }

    /** Ein ganzer Block und einer aus Quadern können gleich heißen; jede Form hat ihr eigenes Modell (Schneehöhen, Zaun mit und ohne Arm). */
    private static String key(Pillars.Kind kind) {
        return kind.boxes().length == 0 ? kind.name()
                : kind.name() + "+" + (kind.flags() & (Pillars.CROSS | Pillars.FLAME)) + Arrays.toString(kind.boxes());
    }

    @Override
    public Pillars.Skin of(Pillars.Kind kind) {
        Pillars.Skin skin = known.get(key(kind));
        if (skin == null && asked.putIfAbsent(key(kind), kind) == null) queue.add(kind);
        return skin;
    }

    /** Spielthread. */
    public void tick(Minecraft mc) {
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
        BlockState state = PillarCells.example(kind.name());
        if (state != null && kind.boxes().length > 0 && !Arrays.equals(PillarCells.shapeOf(state), kind.boxes())) state = null;
        if (state == null) {
            String plain = Tex.plain(kind.name());
            var block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(plain));
            if (block.isEmpty()) return new Pillars.Skin(0, null, null); // aus einer Mod, die hier fehlt
            state = block.get().defaultBlockState();
            // Der Grundzustand zuerst: In der Liste des Spiels steht „true“ vor „false“, ein geschlossenes Zauntor fände sonst ein offenes.
            List<BlockState> states = new ArrayList<>();
            states.add(state);
            states.addAll(block.get().getStateDefinition().getPossibleStates());
            boolean named = !plain.equals(kind.name());
            // Bei Formen zählt auch, dass die Quader stimmen (Zaun mit Ecke, Treppe nach Norden); sonst der erste passende Name.
            for (BlockState other : states) {
                if (kind.boxes().length > 0 && !Arrays.equals(PillarCells.shapeOf(other), kind.boxes())) continue;
                if (kind.boxes().length == 0 && !named) break;
                state = other;
                if (!named || PillarCells.name(mc, other).equals(kind.name())) break;
            }
        }
        PaletteBuilder.Info info = palette.info(mc, state);
        String flame = (kind.flags() & Pillars.FLAME) == 0 ? null
                : palette.texture(mc, io.github.josuam.milosmap.share.BlockLooks.crossTexture(mc, state));
        return new Pillars.Skin(info == null ? 0 : info.paletteId(), kind.boxes().length == 0 ? null : palette.particle(mc, state), flame,
                kind.boxes().length == 0 ? null : BlockModels.of(mc, state, palette));
    }
}
