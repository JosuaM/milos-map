package io.github.josuam.milosmap.capture;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.core.XaeroSteps;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;

/** Die Zeile zu einem laufenden Schritt aus Xaero: „Xaero-Import, Schritt x von y“, was, wie weit und wie lange noch. */
public final class XaeroStatus {
    private XaeroStatus() {}

    /** Die Meldung zum Schritt, der gerade läuft. */
    public static Component line(XaeroSteps steps) {
        long left = steps.left(System.currentTimeMillis());
        Component what = Component.translatable(steps.step().key());
        return left < 0 ? Component.translatable("milos_map.xaero.progress", steps.number(), steps.total(), what, steps.percent())
                : Component.translatable("milos_map.xaero.progress_eta", steps.number(), steps.total(), what, steps.percent(), duration(left));
    }

    /** „40 s“, „3 min 5 s“, „1 h 12 min“. */
    public static String duration(long seconds) {
        return seconds < 60 ? seconds + " s" : seconds < 3600 ? seconds / 60 + " min " + seconds % 60 + " s" : seconds / 3600 + " h " + seconds % 3600 / 60 + " min";
    }

    /** Beginnt den Schritt und zeigt ihn an. */
    static void begin(XaeroSteps steps, XaeroSteps.Step step) {
        steps.begin(step, System.currentTimeMillis());
        show(steps);
    }

    static void show(XaeroSteps steps) {
        MilosMapClient.renderProgress = steps.done();
        MilosMapClient.renderStatus = line(steps);
    }

    /** Ein Zuhörer für den Schritt, der gerade läuft. */
    static XaeroImport.Listener listener(XaeroSteps steps, BooleanSupplier stop) {
        return listener(steps, stop, 0, 1);
    }

    /** Wie oben, wenn der Schritt aus {@code parts} gleich gezählten Teilen besteht und dies der Teil {@code part} ist. */
    static XaeroImport.Listener listener(XaeroSteps steps, BooleanSupplier stop, int part, int parts) {
        return new XaeroImport.Listener() {
            @Override public void report(int done, int total, String text) {
                steps.progress((long) part * total + done, (long) parts * total);
                show(steps);
            }

            @Override public boolean cancelled() { return stop.getAsBoolean(); }
        };
    }
}
