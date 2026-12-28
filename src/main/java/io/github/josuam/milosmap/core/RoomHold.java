package io.github.josuam.milosmap.core;

/**
 * Ob die Minimap dich gerade „drinnen“ zeigt, und auf welcher Höhe: hinein sofort, hinaus erst, wenn du eine Weile draußen bist.
 * Ohne das springt sie in Räumen mit Fenstern, Türen oder einem Loch in der Decke ständig zwischen innen und außen.
 */
public final class RoomHold {
    private static final long LEAVE_MS = 1500;
    /** Nicht bei jeder Stufe neu: Jede Höhe hat eigene Kacheln. */
    private static final int STEP = 3;

    private boolean inside;
    private int cut, feet;
    private long outsideSince;

    /**
     * {@code room}: die Schnitthöhe des erkannten Raums ({@link Room#cut}) oder {@code null}; {@code dark}: ohne Himmelslicht.
     * Zurück: die Schnitthöhe, oder {@code null}: draußen.
     */
    public Integer look(Integer room, boolean dark, int feetY, int above, long now) {
        if (room == null && !dark) {
            if (!inside) return null;
            if (outsideSince == 0) outsideSince = now;
            if (now - outsideSince >= LEAVE_MS) {
                reset();
                return null;
            }
            return cut;
        }
        outsideSince = 0;
        int wanted = room != null ? room : feetY + above;
        // Ohne erkannte Decke (unter einem Loch) bleibt die Höhe, solange du selbst auf deiner bleibst.
        if (!inside || Math.abs(wanted - cut) >= STEP && (room != null || Math.abs(feetY - feet) >= STEP)) {
            cut = wanted;
            feet = feetY;
        }
        inside = true;
        return cut;
    }

    public void reset() {
        inside = false;
        outsideSince = 0;
    }
}
