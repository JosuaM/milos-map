package io.github.josuam.milosmap.core;

/** Einstellung des Spiels für die Deckkraft von Laub, von den Zeichenfäden gelesen. */
public final class LeafGraphics {
    private static volatile boolean cutout = true;
    private LeafGraphics() {}
    public static boolean cutout() { return cutout; }
    public static void cutout(boolean enabled) { cutout = enabled; }
}
