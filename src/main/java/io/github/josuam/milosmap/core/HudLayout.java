package io.github.josuam.milosmap.core;

/** Wo am Spielbild was steht: Meldungen oben links und Minimap weichen einander, der Aufgabenliste und den Köpfen von Simple Voice Chat aus. */
public final class HudLayout {
    /** Wo die Meldungen ohne Hindernis beginnen. */
    public static final int LEFT = 2, TOP = 3;
    /** Luft zwischen den Meldungen und der Minimap darunter, und neben der Aufgabenliste. */
    private static final int AIR = 3;

    /** Eine Fläche auf dem Spielbild in Oberflächen-Punkten. */
    public record Box(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public Box at(int newX, int newY) { return new Box(newX, newY, width, height); }

        /** Ob sich beide überdecken oder näher als {@code gap} beieinander liegen. */
        public boolean touches(Box other, int gap) {
            return x < other.right() + gap && other.x < right() + gap && y < other.bottom() + gap && other.y < bottom() + gap;
        }
    }

    /**
     * Die Gruppen-Köpfe: ihre Fläche und wie weit sie vom Rand stehen ({@code gap}, so weit bleibt auch das Nächste von ihnen
     * weg). {@code column}: untereinander, sonst nebeneinander. {@code far}: am rechten bzw. unteren Rand.
     */
    public record Heads(Box box, int gap, boolean column, boolean far) {}

    private HudLayout() {}

    /**
     * Die Köpfe so, wie Simple Voice Chat sie zeichnet: ab {@code posX}/{@code posY} (negativ: vom rechten bzw. unteren Rand),
     * jeder 10 Punkte groß (mit dem Sprechrahmen), 11 Punkte Abstand, alles mal {@code scale}. {@code null}: keine da.
     */
    public static Heads heads(int posX, int posY, double scale, boolean column, int count, int screenWidth, int screenHeight) {
        if (count <= 0 || !(scale > 0)) return null;
        int one = (int) Math.ceil(10 * scale), all = (int) Math.ceil((11 * count - 1) * scale);
        int width = column ? one : all, height = column ? all : one;
        Box box = new Box(posX < 0 ? screenWidth + posX - width : posX, posY < 0 ? screenHeight + posY - height : posY, width, height);
        return new Heads(box, Math.abs(column ? posX : posY), column, (column ? posX : posY) < 0);
    }

    /** Von den Köpfen weg: neben eine Säule, unter oder über eine Reihe. */
    private static Box beside(Box box, Heads heads) {
        if (heads == null || !box.touches(heads.box(), heads.gap())) return box;
        Box h = heads.box();
        if (heads.column()) return box.at(heads.far() ? h.x() - heads.gap() - box.width() : h.right() + heads.gap(), box.y());
        return box.at(box.x(), heads.far() ? h.y() - heads.gap() - box.height() : h.bottom() + heads.gap());
    }

    /** Der Block der Meldungen: oben links, neben Köpfen und Aufgabenliste, falls sie dort stehen. */
    public static Box notices(int width, int height, Heads heads, Box list, int screenWidth) {
        Box box = beside(new Box(LEFT, TOP, width, height), heads);
        if (list == null || !box.touches(list, 0)) return box;
        return list.right() + AIR + width <= screenWidth ? box.at(list.right() + AIR, box.y()) : box.at(box.x(), list.bottom() + AIR);
    }

    /**
     * Wo die Minimap (samt ihren Zeilen) steht: an ihrem Platz {@code map}, nur so weit verschoben, dass sie nichts verdeckt.
     * {@code notices} und {@code list} dürfen {@code null} sein.
     */
    public static Box minimap(Box map, Heads heads, Box notices, Box list, int screenWidth, int screenHeight) {
        Box box = beside(map, heads);
        if (notices != null && box.touches(notices, AIR)) box = box.at(box.x(), notices.bottom() + AIR);
        if (list != null && box.touches(list, 0)) box = around(box, list, notices, screenWidth, screenHeight);
        if (box.equals(map)) return map;
        return box.at(Math.max(0, Math.min(box.x(), screenWidth - box.width())), Math.max(0, Math.min(box.y(), screenHeight - box.height())));
    }

    /** Die Aufgabenliste steht fest: darunter, sonst darüber (unter den Meldungen), sonst daneben. */
    private static Box around(Box box, Box list, Box notices, int screenWidth, int screenHeight) {
        if (list.bottom() + AIR + box.height() <= screenHeight) return box.at(box.x(), list.bottom() + AIR);
        int above = list.y() - AIR - box.height();
        Box higher = box.at(box.x(), above);
        if (above >= 0 && (notices == null || !higher.touches(notices, AIR))) return higher;
        return list.right() + AIR + box.width() <= screenWidth ? box.at(list.right() + AIR, box.y()) : box.at(list.x() - AIR - box.width(), box.y());
    }
}
