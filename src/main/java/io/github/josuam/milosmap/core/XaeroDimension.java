package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/** Was je Dimension verschieden ist, wenn aus Xaeros Karte übernommen wird: sein Ordner, die eigene Ebene, die Merklisten. */
public enum XaeroDimension {
    OVERWORLD("null", "minecraft_overworld", "overworld", "", "minecraft:grass_block[snowy=false]"),
    NETHER("DIM-1", "minecraft_the_nether" + Names.ROOF, "nether", "-nether", "minecraft:netherrack"),
    END("DIM1", "minecraft_the_end", "end", "-end", "minecraft:end_stone");

    /** Die Zeile in einer Merkliste, nach der diese Dimension ganz übernommen ist. */
    static final String COMPLETE = "fertig";

    /** Xaeros Ordner neben denen der anderen Dimensionen. */
    final String folder;
    /** Die Ebene der eigenen Karte mit der Oberfläche; im Nether die Decke. */
    public final String layer;
    /** Der Name bei Blocksäulen, Biomen und auf dem Kartenserver. */
    public final String server;
    private final String suffix;
    /** Was unter Blumen und dergleichen liegt, wo sonst nichts bekannt ist. */
    public final String ground;

    XaeroDimension(String folder, String layer, String server, String suffix, String ground) {
        this.folder = folder;
        this.layer = layer;
        this.server = server;
        this.suffix = suffix;
        this.ground = ground;
    }

    String done() { return "xaero-done-2" + suffix + ".txt"; }

    String caves() { return "xaero-caves-3" + suffix + ".txt"; }

    String biomes() { return "xaero-biome" + suffix + ".txt"; }

    /** Die Oberfläche einer Xaero-Datei. Nur in der Oberwelt heißt ein Chunk mit Löchern: unvollständig. */
    void surface(Path file, int rx, int rz, XaeroImport.Sink sink) throws IOException {
        if (this == OVERWORLD) XaeroImport.surface(file, rx, rz, sink);
        else XaeroImport.read(file, rx, rz, sink);
    }

    /** Ob diese Merkliste den Schlussvermerk trägt. */
    static boolean complete(MapStore store, String list) {
        Path file = store.root().resolve(list);
        try {
            return Files.isRegularFile(file) && Files.readAllLines(file, StandardCharsets.UTF_8).contains(COMPLETE);
        } catch (IOException e) {
            return true; // nicht lesbar: nicht von selbst noch einmal
        }
    }

    static void markComplete(MapStore store, String list) throws IOException {
        if (complete(store, list)) return;
        Files.write(store.root().resolve(list), List.of(COMPLETE), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
