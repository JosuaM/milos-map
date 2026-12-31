package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.SelfTest.require;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;

/** Prüft das Rechnen mit Gebieten (Teil von {@code ./gradlew selfTest}). */
final class AreaSelfTest {
    private AreaSelfTest() {}

    private static PlanShape plan(String data) {
        JsonObject object = new JsonObject();
        object.add("daten", JsonParser.parseString(data));
        return PlanShape.read(object);
    }

    static void run() {
        List<int[]> outer = List.of(new int[] {0, 0}, new int[] {10, 0}, new int[] {10, 10}, new int[] {0, 10});
        List<int[]> hole = List.of(new int[] {4, 4}, new int[] {6, 4}, new int[] {6, 6}, new int[] {4, 6});
        List<List<int[]>> area = List.of(outer, hole);
        require(Areas.contains(area, 0, 0) && Areas.contains(area, 9, 9), "area corners");
        require(!Areas.contains(area, 10, 5) && !Areas.contains(area, -1, 5), "area outside");
        require(!Areas.contains(area, 4, 4) && !Areas.contains(area, 5, 5) && Areas.contains(area, 6, 6), "area hole");
        int[] box = Areas.bounds(area);
        require(box[0] == 0 && box[1] == 0 && box[2] == 10 && box[3] == 10, "area bounds");
        require(Areas.size(outer) == 100, "area size");
        double[] at = Areas.labelPoint(area);
        require(at[0] == 5 && at[1] == 5, "area label");

        PlanShape house = plan("{\"art\":\"haus\",\"zustand\":\"umbau\",\"besitzer\":\"Alex\",\"ringe\":[[[0,0],[4,0],[4,4]]]}");
        require(house != null && house.color() == 0xFFD93D && house.owner().equals("Alex") && house.rings().size() == 1, "plan house");
        PlanShape street = plan("{\"art\":\"strasse\",\"breite\":5,\"linie\":[[0,0],[9,0]]}");
        require(street != null && street.width() == 5 && street.line().size() == 2 && street.rings().isEmpty(), "plan street");
        // Freie Gebiete und Projektflächen gehören nicht zum Plan.
        require(plan("{\"name\":\"a\",\"ringe\":[[[0,0],[4,0],[4,4]]]}") == null && plan("{\"art\":\"projekt\"}") == null, "not a plan");
    }
}
