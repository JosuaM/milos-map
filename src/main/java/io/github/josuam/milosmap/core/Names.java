package io.github.josuam.milosmap.core;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Layers of a world and the file names of exported images.
 *
 * <p>A layer is one recorded surface: a dimension, or in a dimension with a ceiling (Nether) either the roof or the ground
 * below a height you choose. Its id is also the folder of its map tiles.
 *
 * <p>File name: {@code name__layer__x1_z1_x2_z2__px__time.png}, for example
 * {@code Spawn__nether-y70__x-40_z12_x90_z140__128px__2026-12-12_18.44.05.png}. The parts are separated by two underscores,
 * and a name can never contain two in a row, so {@code Spawn_Overworld} stays a name and is not read as a dimension.
 */
public final class Names {
    public static final String ROOF = "_roof";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss");

    private Names() {}

    public static String roofLayer(String dimension) { return MapStore.folderName(dimension) + ROOF; }

    public static String belowLayer(String dimension, int y) { return MapStore.folderName(dimension) + "_y" + y; }

    /** The layer without the mark "with the shared map on top": names and labels are the same either way. */
    private static String plain(String layer) {
        return layer.endsWith(MapStore.SHARED) ? layer.substring(0, layer.length() - MapStore.SHARED.length()) : layer;
    }

    public static boolean isRoof(String layer) { return plain(layer).endsWith(ROOF); }

    /** The shared cave map at the height picked on the map screen. */
    public static final String CAVE = "minecraft_overworld_hoehle0";

    private static final String SCHNITT = "_schnitt";
    /**
     * Die Oberwelt, aufgeschnitten auf einer Höhe: nichts Aufgezeichnetes, erst beim Zeichnen zusammengesetzt. So heißt sie auf der Höhe des
     * Reglers ({@link MapStore#cutY}); mit einer Zahl dahinter ({@link #fixed}) bleibt sie auf dieser. Nether und End: {@link #cutOf}.
     */
    public static final String CUT = "minecraft_overworld" + SCHNITT;
    private static final Pattern CUT_LAYER = Pattern.compile("minecraft_(?:overworld|the_nether|the_end)" + SCHNITT + "(-?\\d{1,5})?");

    /** Die aufgeschnittene Ebene dieser Dimension; im Nether liegt damit alles unter der Decke offen. */
    public static String cutOf(String dimension) { return MapStore.folderName(dimension) + SCHNITT; }

    /** Die Oberfläche einer Dimension: im Nether die Decke. */
    public static String surfaceLayer(String dimension) {
        String folder = MapStore.folderName(dimension);
        return folder.equals("minecraft_the_nether") ? folder + ROOF : folder;
    }

    /** Die gemeinsame Höhlenkarte dieser Dimension (heute nur für die Oberwelt gefüllt). */
    public static String caveLayer(String dimension) { return MapStore.folderName(dimension) + CAVE.substring("minecraft_overworld".length()); }

    public static boolean isCut(String layer) { return layer.contains(SCHNITT) && CUT_LAYER.matcher(plain(layer)).matches(); }

    /** Auf welcher Höhe diese Ebene ({@link #isCut}) aufgeschnitten ist. */
    public static int cutAt(String layer) {
        String id = plain(layer), y = id.substring(id.indexOf(SCHNITT) + SCHNITT.length());
        return y.isEmpty() ? MapStore.cutY() : Integer.parseInt(y);
    }

    /** Dieselbe Ebene; eine aufgeschnittene bleibt auf der jetzigen Höhe, auch wenn der Regler weiterwandert. */
    public static String fixed(String layer) {
        if (!isCut(layer)) return layer;
        String id = plain(layer);
        return id.substring(0, id.indexOf(SCHNITT) + SCHNITT.length()) + cutAt(layer) + layer.substring(id.length());
    }

    /** Die Ebene, auf der aufgezeichnet wird, was diese zeigt: zu einer aufgeschnittenen die ganze Oberfläche. */
    public static String recorded(String layer) { return isCut(layer) ? surfaceLayer(dimensionOf(layer)) : layer; }

    public static boolean isCave(String layer) {
        String id = plain(layer);
        return id.endsWith(CAVE.substring("minecraft_overworld".length()));
    }

    /** A layer that only looks between two heights; {@code from == null}: everything below {@code to}. */
    public static String rangeLayer(String dimension, Integer from, int to) {
        return from == null ? belowLayer(dimension, to) : MapStore.folderName(dimension) + "_y" + from + "to" + to;
    }

    private static final Pattern HEIGHTS = Pattern.compile("_y(?:(-?\\d{1,5})to)?(-?\\d{1,5})$");

    /** The upper height of a layer with a height limit, or {@code null} for every other layer. */
    public static Integer belowY(String withMark) {
        Matcher m = HEIGHTS.matcher(plain(withMark));
        return m.find() ? Integer.valueOf(m.group(2)) : null;
    }

    /** The lower height of such a layer, or {@code null} if it goes down to the bottom. */
    public static Integer fromY(String withMark) {
        Matcher m = HEIGHTS.matcher(plain(withMark));
        return m.find() && m.group(1) != null ? Integer.valueOf(m.group(1)) : null;
    }

    /** The folder name of the dimension of a layer, without roof or height. */
    public static String dimensionOf(String layer) {
        String id = MapStore.folderName(plain(layer));
        if (isRoof(id)) return id.substring(0, id.length() - ROOF.length());
        if (isCave(id)) return id.substring(0, id.lastIndexOf("_hoehle"));
        if (isCut(id)) return id.substring(0, id.lastIndexOf("_schnitt"));
        return belowY(id) == null ? id : id.substring(0, id.lastIndexOf("_y"));
    }

    /** Short dimension name: {@code overworld}, {@code nether}, {@code end}, or the name of a modded dimension. */
    public static String dimensionLabel(String layer) {
        String d = dimensionOf(layer);
        return switch (d) {
            case "minecraft_overworld" -> "overworld";
            case "minecraft_the_nether" -> "nether";
            case "minecraft_the_end" -> "end";
            default -> (d.startsWith("minecraft_") ? d.substring("minecraft_".length()) : d).replace('_', '-');
        };
    }

    /** Label of a layer as used in file names and on buttons: {@code nether-roof}, {@code nether-y70}, {@code overworld}. */
    public static String label(String layer) {
        String id = MapStore.folderName(plain(layer));
        if (isRoof(id)) return dimensionLabel(id) + "-roof";
        if (isCave(layer)) return dimensionLabel(id) + "-cave";
        if (isCut(layer)) return dimensionLabel(id) + "-y" + cutAt(layer);
        Integer y = belowY(id);
        if (y == null) return dimensionLabel(id);
        Integer from = fromY(id);
        return dimensionLabel(id) + "-y" + (from == null ? "" : from + "to") + y;
    }

    /** A name as typed by the player, made safe for a file name. May be empty. */
    public static String sanitize(String name) {
        String s = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").replaceAll("_{2,}", "_");
        s = s.replaceAll("^[ ._]+|[ ._]+$", "");
        if (s.length() > 60) s = s.substring(0, 60).replaceAll("[ ._]+$", "");
        return s;
    }

    /** {@code name} may be empty; then the world (or server) stands in front. */
    public static String fileName(String name, String world, String layer, ImageRenderer.Request r, LocalDateTime time) {
        String first = sanitize(name);
        if (first.isEmpty()) first = sanitize(world);
        return first + "__" + label(layer) + "__x" + r.x1() + "_z" + r.z1() + "_x" + r.x2() + "_z" + r.z2() + "__" + r.px() + "px__"
                + TIME.format(time) + ".png";
    }

    /** A text as a JSON string including the quotes. */
    public static String json(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
