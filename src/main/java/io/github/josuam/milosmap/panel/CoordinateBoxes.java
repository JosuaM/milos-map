package io.github.josuam.milosmap.panel;

import io.github.josuam.milosmap.core.Coordinates;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.EditBox;

/** Felder für X, (Y,) Z: Wer mehrere Zahlen in eines davon einfügt, füllt alle auf einmal. */
public final class CoordinateBoxes {
    /** Lang genug für die ganze eingefügte Zeile; geprüft werden die einzelnen Zahlen beim Speichern. */
    private static final int MOST = 120;

    private CoordinateBoxes() {}

    /** X, Y und Z. */
    public static void link(EditBox x, Consumer<String> xChanged, EditBox y, Consumer<String> yChanged, EditBox z, Consumer<String> zChanged) {
        watch(x, xChanged, x, y, z);
        watch(y, yChanged, x, y, z);
        watch(z, zChanged, x, y, z);
    }

    /** Nur X und Z: Aus drei Zahlen zählen die erste und die letzte. */
    public static void link(EditBox x, Consumer<String> xChanged, EditBox z, Consumer<String> zChanged) {
        watch(x, xChanged, x, null, z);
        watch(z, zChanged, x, null, z);
    }

    private static void watch(EditBox box, Consumer<String> changed, EditBox x, EditBox y, EditBox z) {
        box.setMaxLength(MOST);
        box.setResponder(text -> {
            List<Integer> numbers = Coordinates.parse(text);
            if (numbers.size() == 3) {
                x.setValue(Integer.toString(numbers.get(0)));
                if (y != null) y.setValue(Integer.toString(numbers.get(1)));
                z.setValue(Integer.toString(numbers.get(2)));
            } else if (numbers.size() == 2) {
                x.setValue(Integer.toString(numbers.get(0)));
                z.setValue(Integer.toString(numbers.get(1)));
            } else {
                changed.accept(text);
            }
        });
    }
}
