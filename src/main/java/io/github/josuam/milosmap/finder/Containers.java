package io.github.josuam.milosmap.finder;

import java.util.Set;

/** Welche Blöcke Behälter sind, in die man etwas legen kann, allein nach ihrer Kennung (ohne Minecraft prüfbar). */
final class Containers {
    private static final Set<String> OTHERS = Set.of("barrel", "furnace", "blast_furnace", "smoker", "dispenser", "dropper", "hopper",
            "brewing_stand", "crafter");

    private Containers() {}

    /** Truhen aller Art (auch End- und Kupfertruhen), Shulker, Fass, Öfen, Spender, Trichter, Braustand, Werker. */
    static boolean is(String block) {
        String id = path(block);
        return id.endsWith("chest") || id.endsWith("shulker_box") || OTHERS.contains(id);
    }

    /** Dieselbe Kiste, auch wenn Kupfer altert oder gewachst wird. */
    static String family(String block) {
        String id = path(block);
        for (String prefix : new String[] {"waxed_", "exposed_", "weathered_", "oxidized_"}) {
            if (id.startsWith(prefix)) id = id.substring(prefix.length());
        }
        return id;
    }

    private static String path(String block) {
        return block.substring(block.indexOf(':') + 1);
    }
}
