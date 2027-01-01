package io.github.josuam.milosmap.feature;

import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.sharedmap.SharedMap;

/** Was im Schnitt auf die gezeigte Höhe gehört: Marker darüber oder weit darunter bleiben weg, an der Oberfläche stehen alle. */
public final class Heights {
    /** So tief unter dem Schnitt ist noch etwas zu sehen. */
    private static final int DOWN = 24;

    private Heights() {}

    /** {@code y}: die Höhe des Markers; {@code null} (unbekannt) steht immer da. */
    public static boolean visible(String layer, Integer y) {
        if (y == null) return true;
        Integer top = Names.isCut(layer) ? Integer.valueOf(Names.cutAt(layer))
                : Names.isCave(layer) ? Integer.valueOf(SharedMap.caveY()) : Names.belowY(layer);
        return top == null || y <= top && y >= top - DOWN;
    }
}
