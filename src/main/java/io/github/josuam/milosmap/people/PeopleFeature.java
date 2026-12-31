package io.github.josuam.milosmap.people;

import io.github.josuam.milosmap.feature.Feature;
import net.minecraft.client.Minecraft;

/** Merkt sich nebenbei die Namen aus der Spielerliste, damit die Suche später auch frühere findet. */
public final class PeopleFeature implements Feature {
    private int ticks;

    @Override
    public void tick(Minecraft mc) {
        if (++ticks % 200 != 0) return;
        var connection = mc.getConnection();
        if (connection != null) {
            for (var info : connection.getOnlinePlayers()) {
                People.book().seen(info.getProfile().id().toString().replace("-", ""), info.getProfile().name(), true);
            }
        }
        if (ticks % 1200 == 0) People.save(false);
    }

    @Override
    public void disconnected() {
        People.disconnected();
    }

    @Override
    public void stopping() {
        People.save(true);
    }
}
