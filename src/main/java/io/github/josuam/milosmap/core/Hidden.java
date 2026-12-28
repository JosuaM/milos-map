package io.github.josuam.milosmap.core;

import io.github.josuam.milosmap.share.core.Tex;
import java.util.EnumSet;
import java.util.Set;

/**
 * Blockgruppen, die der Minecraft-Server oder der Betreiber der Karte nicht zeigen will; dazu Erze, die wie das Gestein um sie aussehen.
 * Gilt nur für das Bild: Aufgezeichnet und gespeichert wird alles wie sonst, mit der Erlaubnis ist es wieder da.
 */
public final class Hidden {
    public enum Group {
        CHESTS, SIGNS, BANNERS, HEADS, SWITCHES;

        /** Zu welcher Gruppe der Block gehört ({@code minecraft:oak_sign/v-…}), {@code null}: zu keiner. */
        public static Group of(String name) {
            if (name == null) return null;
            int colon = name.indexOf(':'), slash = name.indexOf('/');
            String path = name.substring(colon + 1, slash < 0 ? name.length() : slash);
            if (path.endsWith("chest") || path.endsWith("barrel") || path.endsWith("shulker_box")) return CHESTS;
            if (path.endsWith("_sign")) return SIGNS;
            if (path.endsWith("_banner")) return BANNERS;
            if (path.endsWith("_head") && !path.equals("piston_head") || path.endsWith("_skull")) return HEADS;
            if (path.endsWith("_button") || path.endsWith("_pressure_plate") || path.equals("lever") || path.startsWith("tripwire")) return SWITCHES;
            return null;
        }
    }

    private static volatile Set<Group> now = EnumSet.noneOf(Group.class);
    private static Set<Group> server = EnumSet.noneOf(Group.class), card = EnumSet.noneOf(Group.class);
    private static volatile int revision;

    private Hidden() {}

    /** Was der Minecraft-Server sperrt. */
    public static synchronized void server(Set<Group> groups) {
        server = copy(groups);
        join();
    }

    /** Was der Besitzer der gemeinsamen Karte ausblendet. */
    public static synchronized void card(Set<Group> groups) {
        card = copy(groups);
        join();
    }

    private static Set<Group> copy(Set<Group> groups) {
        return groups.isEmpty() ? EnumSet.noneOf(Group.class) : EnumSet.copyOf(groups);
    }

    private static void join() {
        Set<Group> both = copy(server);
        both.addAll(card);
        if (both.equals(now)) return;
        now = both;
        revision++;
    }

    /** Zählt jede Änderung, für gezeichnete Bilder. */
    public static int revision() { return revision; }

    public static boolean hides(String name) {
        Set<Group> groups = now;
        if (groups.isEmpty()) return false;
        Group group = Group.of(name == null ? null : Tex.plain(name).split("#", 2)[0]);
        return group != null && groups.contains(group);
    }

    private static volatile boolean ores;
    private static volatile long pack;

    /** {@code true}: Es hat sich etwas geändert, gezeichnete Bilder gelten nicht mehr. */
    public static synchronized boolean ores(boolean hide) {
        if (hide == ores) return false;
        ores = hide;
        revision++;
        return true;
    }

    /** Mit anderen Ressourcenpaketen sind abgelegte Bilder ebenso veraltet. */
    public static void pack(int hash) { pack = hash; }

    /** Geht in die Stände abgelegter Bilder ein. */
    public static long salt() {
        long bits = ores ? 1 : 0;
        for (Group group : now) bits |= 2L << group.ordinal();
        return bits + pack * 64;
    }

    /** Was von einer Blocksäule zu sehen sein soll. */
    static Pillars.Run[] shown(Pillars.Run[] column) {
        if (now.isEmpty() || column == null || java.util.Arrays.stream(column).noneMatch(run -> hides(run.kind().name()))) return column;
        return java.util.Arrays.stream(column).filter(run -> !hides(run.kind().name())).toArray(Pillars.Run[]::new);
    }

    /** Die Textur, die statt der des Blocks gezeichnet wird, oder {@code null}. */
    public static String instead(String blockName) {
        if (!ores) return null;
        String plain = Tex.plain(blockName).split("#", 2)[0];
        String path = plain.substring(plain.indexOf(':') + 1);
        if (!path.endsWith("_ore") && !path.equals("ancient_debris")) return null;
        if (path.startsWith("deepslate_")) return "minecraft/block/deepslate";
        if (path.startsWith("nether_") || path.equals("ancient_debris")) return "minecraft/block/netherrack";
        return "minecraft/block/stone";
    }
}
