package io.github.josuam.milosmap.core;

import java.io.BufferedInputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipInputStream;

/** Liest eine Gegenddatei von Xaeros Weltkarte; die Dateien werden nur gelesen. */
final class XaeroFile {
    private XaeroFile() {}

    /** Reads one region file ({@code <rx>_<rz>.zip}, save format 4 to 8) and hands over every saved column. */
    static void read(Path file, int rx, int rz, XaeroImport.Sink sink) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (zip.getNextEntry() == null) throw new IOException("Empty file");
            DataInputStream in = new DataInputStream(new BufferedInputStream(zip, 1 << 16));
            int first = in.read();
            if (first != 255) throw new IOException("Old Xaero format");
            int version = in.readInt();
            int minor = version & 0xFFFF, major = version >>> 16;
            if (major < 4 || major > 8) throw new IOException("Unknown Xaero format " + major + "." + minor);
            List<String> states = new ArrayList<>(), biomes = new ArrayList<>();
            for (int tileChunk = in.read(); tileChunk >= 0; tileChunk = in.read()) {
                int tcx = tileChunk >> 4, tcz = tileChunk & 15;
                for (int tx = 0; tx < 4; tx++) {
                    for (int tz = 0; tz < 4; tz++) {
                        int parameters = in.readInt();
                        if (parameters == -1) continue;
                        int x0 = rx * Region.SIZE + tcx * 64 + tx * 16, z0 = rz * Region.SIZE + tcz * 64 + tz * 16;
                        for (int bx = 0; bx < 16; bx++) {
                            for (int bz = 0; bz < 16; bz++) {
                                if (bx + bz > 0) parameters = in.readInt();
                                sink.column(x0 + bx, z0 + bz, column(in, parameters, minor, major, states, biomes));
                            }
                        }
                        if (minor >= 4) in.readByte();
                        if (minor >= 6) {
                            in.readInt();
                            if (minor >= 7) in.readByte();
                        }
                    }
                }
            }
        }
    }

    private static XaeroImport.Column column(DataInputStream in, int p, int minor, int major, List<String> states, List<String> biomes) throws IOException {
        String block = (p & 1) == 0 ? "minecraft:grass_block[snowy=false]" : state(in, (p & 0x200000) != 0, states);
        int height;
        if ((p & 64) != 0) height = in.readUnsignedByte();
        else {
            int high = (p >> (minor >= 4 ? 25 : 24)) & 15;
            height = (((p >> 12) & 255) | (high << 8)) << 20 >> 20;
        }
        int top = height;
        if (minor >= 4 && (p & 0x1000000) != 0) top = in.readUnsignedByte();
        // Only one byte is saved; heights below 0 or above 255 continue from the block below.
        if (top != height) {
            top = (height & ~255) | top;
            if (top < height) top += 256;
        }
        List<String> overlays = List.of();
        if ((p & 2) != 0) {
            int count = in.readUnsignedByte();
            overlays = new ArrayList<>(count);
            for (int i = 0; i < count; i++) overlays.add(overlay(in, minor, major, states));
        }
        int colorType = minor < 5 ? (p >> 2) & 3 : 0;
        if (colorType == 3) in.readInt();
        String biome = null; // nicht gespeichert: Farben nehmen dann die der Ebene, als Biom zählt es nicht
        if ((colorType != 0 && colorType != 3) || (p & 0x100000) != 0) {
            if ((p & 0x400000) != 0) {
                String name = (p & 0x800000) != 0 ? "#" + in.readInt() : in.readUTF();
                biome = name.indexOf(':') < 0 ? "minecraft:" + name : name;
                biomes.add(biome);
            } else {
                biome = entry(biomes, in.readInt());
            }
        }
        if (minor == 2 && (p & 16) != 0) in.readByte();
        return new XaeroImport.Column(block, height, top, overlays, biome);
    }

    private static String overlay(DataInputStream in, int minor, int major, List<String> states) throws IOException {
        int o = in.readInt();
        String block = (o & 1) == 0 ? "minecraft:water[level=0]" : state(in, (o & 1024) != 0, states);
        if (minor < 1 && (o & 2) != 0) in.readInt();
        int light = (o >> 8) & 3;
        if (light == 2 || (o & 4) != 0) in.readInt();
        if (minor < 8 && (o & 8) != 0) in.readInt();
        return block;
    }

    private static String state(DataInputStream in, boolean fresh, List<String> states) throws IOException {
        if (!fresh) return entry(states, in.readInt());
        String state = stateName(in);
        states.add(state);
        return state;
    }

    private static String entry(List<String> list, int i) throws IOException {
        if (i < 0 || i >= list.size()) throw new IOException("Broken Xaero file");
        return list.get(i);
    }

    /** A block state in the game's binary format, as {@code name[property=value,…]} with sorted properties. */
    private static String stateName(DataInput in) throws IOException {
        byte type = in.readByte();
        if (type != 10) throw new IOException("Broken block state");
        in.readUTF();
        Map<?, ?> root = (Map<?, ?>) tag(in, 10, 0);
        Object name = root.get("Name") != null ? root.get("Name") : root.get("id");
        Object properties = root.get("Properties") != null ? root.get("Properties") : root.get("properties");
        String text = String.valueOf(name);
        if (properties instanceof Map<?, ?> map && !map.isEmpty()) {
            TreeMap<String, String> sorted = new TreeMap<>();
            map.forEach((k, v) -> sorted.put(String.valueOf(k), String.valueOf(v)));
            StringBuilder b = new StringBuilder(text).append('[');
            sorted.forEach((k, v) -> b.append(k).append('=').append(v).append(','));
            b.setCharAt(b.length() - 1, ']');
            text = b.toString();
        }
        return text;
    }

    private static Object tag(DataInput in, int type, int depth) throws IOException {
        if (depth > 16) throw new IOException("Broken block state");
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: in.skipBytes(in.readInt()); return "";
            case 8: return in.readUTF();
            case 9: {
                int inner = in.readByte(), n = in.readInt();
                for (int i = 0; i < n; i++) tag(in, inner, depth + 1);
                return "";
            }
            case 10: {
                Map<String, Object> map = new LinkedHashMap<>();
                for (int t = in.readByte(); t != 0; t = in.readByte()) {
                    String key = in.readUTF();
                    map.put(key, tag(in, t, depth + 1));
                }
                return map;
            }
            case 11: in.skipBytes(4 * in.readInt()); return "";
            case 12: in.skipBytes(8 * in.readInt()); return "";
            default: throw new EOFException("Broken block state");
        }
    }
}
