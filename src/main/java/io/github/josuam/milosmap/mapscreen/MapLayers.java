package io.github.josuam.milosmap.mapscreen;

import static io.github.josuam.milosmap.MilosMapClient.pickedLayer;
import static io.github.josuam.milosmap.MilosMapClient.scanner;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapimage.HeightFollow;
import io.github.josuam.milosmap.capture.ChunkScanner;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.RoomHold;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import io.github.josuam.milosmap.share.CaveWatcher;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/** Welche Ebene der Karte zu dir gehört und welche es in dieser Welt gibt. */
public final class MapLayers {
    private MapLayers() {}

    /** The layer of the map that belongs to where you are: the dimension, or below a ceiling the chosen roof or ground. */
    public static String currentLayer() {
        ChunkScanner s = scanner;
        if (s == null) return "minecraft_overworld";
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        // Die Dimension gleich von der Welt selbst: der Scanner zieht erst nach, sobald die Welt erkannt ist.
        String dim = level != null ? level.dimension().identifier().toString() : s.dimension();
        if (level != null && level.dimensionType().hasCeiling()) {
            boolean roof = mc.player != null && mc.player.getY() >= NETHER_ROOF_Y || ServerRules.caveBlocked(dim.equals("minecraft:the_nether"));
            return roof ? Names.roofLayer(dim) : netherLayer(dim);
        }
        return Settings.slice && !ServerRules.caveBlocked(false) ? sliceLayer(dim) : MapStore.folderName(dim);
    }

    /** Ab dieser Höhe steht man auf der Netherdecke (die oberste Bedrockschicht liegt bei 127). */
    static final int NETHER_ROOF_Y = 127;

    /** The layer below a ceiling with the chosen heights. */
    public static String netherLayer(String dim) {
        int to = Settings.netherY, from = Math.min(Settings.netherFrom, to - 1);
        return Names.rangeLayer(dim, from <= 0 ? null : from, to);
    }

    /** The layer of the height view where there is no ceiling. */
    public static String sliceLayer(String dim) {
        return Names.rangeLayer(dim, Settings.sliceFrom, Settings.sliceTo);
    }

    public static String viewedLayer() {
        // Eine von Hand gewählte Höhlenansicht zählt nicht, solange der Server sie verbietet.
        return pickedLayer == null || ServerRules.blocked(ServerRules.Block.CAVE) ? currentLayer() : pickedLayer;
    }

    /**
     * Die Ebene um dich herum (Minimap, Vorbereitung): unter der Erde die auf deiner Höhe aufgeschnittene Karte, sonst die, auf der
     * du stehst.
     */
    public static String nearLayer() {
        Minecraft mc = Minecraft.getInstance();
        if (MinimapSettings.on() && MinimapSettings.caves() && cutAllowed() && HeightFollow.inOverworld(mc)) {
            Integer y = roomCut(mc);
            if (y != null) return Names.CUT + y;
        } else {
            nearRoom.reset();
        }
        // Die Höhe der Minimap ist ihre eigene: Der Höhenregler der großen Karte ändert sie nur, wenn man das so will.
        ClientLevel level = mc.level;
        if (MinimapSettings.on() && MinimapSettings.height() != MinimapSettings.Height.MAP && level != null && !level.dimensionType().hasCeiling()) {
            return MapStore.folderName(level.dimension().identifier().toString());
        }
        return currentLayer();
    }

    /**
     * Die Höhe, auf der gerade mitgegangen wird, für Minimap und große Karte dieselbe; dazu der Raum, dessen Säulen je unter ihrer
     * Decke aufgeschnitten werden. {@code null}: Du bist draußen.
     */
    static Integer roomCut(Minecraft mc) {
        var room = HeightFollow.found(mc);
        Integer y = nearRoom.look(room == null ? null : room.cut(), CaveWatcher.underground(mc), mc.player.getBlockY(), SharedMap.ABOVE_FEET,
                System.currentTimeMillis());
        // Kurz ohne erkannten Raum (in der Tür, am Fenster) bleibt der letzte stehen.
        if (y != null) MapStore.room(room != null ? room : MapStore.room(), y);
        else MapStore.room(null, 0);
        return y;
    }

    private static final RoomHold nearRoom = new RoomHold();

    /** In Häuser und unter die Erde sehen: jeder in dem, was er selbst gesehen hat; was der Kartenserver zeigt, prüft er selbst. */
    public static boolean cutAllowed() { return !ServerRules.caveBlocked(false); }

    /** Jede zeigbare Ebene dieser Welt; {@code recorded}: die mit Kacheln ({@link MapStore#layers}, liest die Platte). */
    public static List<String> layers(List<String> recorded) {
        TreeSet<String> all = new TreeSet<>(recorded);
        all.removeIf(layer -> layer.startsWith("shared_")); // the shared map lies on top of the own layers, it is none of its own
        all.add(currentLayer());
        if (CaveWatcher.available() && Names.dimensionOf(currentLayer()).equals("minecraft_overworld")) {
            all.add(Names.CAVE);
        }
        String cut = Names.cutOf(Names.dimensionOf(currentLayer()));
        if (cutAllowed() && Names.isCut(cut)) all.add(cut);
        ClientLevel level = Minecraft.getInstance().level;
        if (scanner != null && level != null && level.dimensionType().hasCeiling()) {
            String dim = level.dimension().identifier().toString();
            all.add(Names.roofLayer(dim));
            all.add(netherLayer(dim));
        }
        return List.copyOf(all);
    }
}
