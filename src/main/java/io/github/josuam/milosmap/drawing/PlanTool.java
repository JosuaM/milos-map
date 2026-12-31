package io.github.josuam.milosmap.drawing;

/** Die Werkzeuge beim Planen, in der Reihenfolge von unten nach oben; die letzten drei nur fürs Team. */
public enum PlanTool {
    NONE, ERASER, PEN, STREET, RECT, AREA, WAND, DELETE, PUBLIC, LOCK;

    /** Ob nur das Team dieses Werkzeug sieht und benutzt. */
    public boolean team() {
        return this == DELETE || this == PUBLIC || this == LOCK;
    }

    /** Ob das Werkzeug eine eigene Farbe hat (links daneben). */
    public boolean colored() {
        return this == PEN || this == STREET || this == RECT || this == AREA;
    }

    /** Ob man mit gedrückter Taste zieht; sonst wird geklickt, und Ziehen schiebt die Karte. */
    public boolean drags() {
        return this != NONE && this != AREA && this != WAND;
    }

    String symbol() {
        return switch (this) {
            case ERASER -> "eraser";
            case PEN -> "edit";
            case STREET -> "street";
            case RECT -> "rect";
            case AREA -> "polygon";
            case WAND -> "wand";
            case DELETE -> "delzone";
            case PUBLIC -> "dim_overworld";
            case LOCK -> "lock";
            default -> "plan";
        };
    }
}
