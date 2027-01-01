package io.github.josuam.milosmap.capture;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.core.XaeroSteps;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;

/** Die Zeile zu einem laufenden Schritt aus Xaero: Fortschritt und geschätzte Restzeit je Schritt. */
public final class XaeroStatus {
    private XaeroStatus() {}

    /** Die Meldung zum Schritt, der gerade läuft. */
    public static Component line(XaeroSteps steps) {
        long left = steps.left(System.currentTimeMillis());
        String time = left < 0 ? "" : " · ~" + (left < 60 ? left + " s" : (left + 59) / 60 + " min");
        return Component.translatable(steps.step().key()).append(" " + steps.percent() + " %" + time);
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
