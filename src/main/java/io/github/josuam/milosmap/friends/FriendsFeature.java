package io.github.josuam.milosmap.friends;

import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.world.item.component.ResolvableProfile;

/**
 * Die Ebene „Xaero-Freunde“: was Xaero dem Client über geteilte Freunde gibt, auch wenn sie nicht zum Clan gehören. Die
 * Standorte bleiben in dieser Karte; sie gehen nie an den Kartenserver (diese Leute nutzen unser System nicht).
 */
public final class FriendsFeature implements Feature {
    public record Friend(UUID id, double x, double z, String dimension) {}

    private static final String OPTION = "xaeroFriends";
    private static final String EDGE = "xaeroFriends.edge";
    private static final int FRAME = 0xFF4FC3F7;
    private static final XaeroFriends XAERO = new XaeroFriends();
    private static Supplier<Iterable<Friend>> source = XAERO::read;
    private static boolean replaced;

    /** Für Tests ohne Xaero. */
    public static void useSource(Supplier<Iterable<Friend>> other) {
        replaced = other != null;
        source = other == null ? XAERO::read : other;
    }

    private static boolean available() {
        return replaced || XaeroFriends.installed();
    }

    private static boolean shown() {
        return !"off".equals(Settings.option(OPTION, "on"));
    }

    @Override
    public String settingsSection() { return "map"; }

    @Override
    public void settings(SidePanel panel) {
        if (!available()) return;
        panel.toggle("friends", "milosmap_friends.show", FriendsFeature::shown,
                () -> Settings.setOption(OPTION, shown() ? "off" : null));
        panel.toggle("friends_edge", "milosmap_friends.edge", FriendsFeature::showEdge,
                () -> Settings.setOption(EDGE, showEdge() ? null : "on"));
    }

    private static boolean showEdge() { return "on".equals(Settings.option(EDGE, "off")); }

    /** Ein Freund, der gerade auf der Karte dieser Ebene stehen darf. {@code name} ist {@code null}, wenn er nicht in der Spielerliste steht. */
    public record Seen(UUID id, String name, double x, double z) {}

    /** Die Freunde dieser Ebene; wer in {@code members} (kleingeschrieben) steht, erscheint nicht zweimal. */
    public static List<Seen> visible(String layer, Set<String> members) {
        if (!available() || !shown() || ServerRules.blocked(ServerRules.Block.PLAYERS)) return List.of();
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || mc.player == null) return List.of();
        String dimension = Names.dimensionOf(layer);
        List<Seen> friends = new ArrayList<>();
        for (Friend friend : source.get()) {
            if (friend.id().equals(mc.player.getUUID())) continue;
            if (!Names.dimensionOf(MapStore.folderName(friend.dimension())).equals(dimension)) continue;
            var info = mc.getConnection().getPlayerInfo(friend.id());
            String name = info == null ? null : info.getProfile().name();
            if (name != null && members.contains(name.toLowerCase(Locale.ROOT))) continue;
            friends.add(new Seen(friend.id(), name, friend.x(), friend.z()));
        }
        return friends;
    }

    /** Der Kopf im blauen Rahmen um ({@code x}, {@code z}). */
    public static void head(GuiGraphicsExtractor g, Seen friend, int x, int z) {
        Minecraft mc = Minecraft.getInstance();
        var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(friend.id());
        g.fill(x - 5, z - 5, x + 5, z + 5, 0xFF000000);
        g.fill(x - 4, z - 4, x + 4, z + 4, FRAME);
        PlayerFaceExtractor.extractRenderState(g, info != null ? info.getSkin()
                : mc.playerSkinRenderCache().getOrDefault(ResolvableProfile.createUnresolved(friend.id())).playerSkin(), x - 3, z - 3, 6);
    }

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        // Wer schon als Mitglied auf der Karte steht, erscheint nicht zweimal.
        Set<String> members = new HashSet<>();
        String serverDimension = view.serverDimension();
        for (SharedMap.Player player : SharedMap.players())
            if (player.dimension().equals(serverDimension)) members.add(player.name().toLowerCase(Locale.ROOT));
        for (Seen friend : visible(view.layer(), members)) {
            double[] at = view.place(friend.x(), friend.z());
            int x = (int) Math.round(at[0]), z = (int) Math.round(at[1]);
            if (x < 12 || z < 22 || x > view.width() - 12 || z > view.height() - 28) {
                if (!showEdge()) continue;
                var edge = io.github.josuam.milosmap.core.EdgeMarks.place(x, z, view.width() / 2.0, view.height() / 2.0,
                        12, view.width() - 12, 22, view.height() - 28);
                if (edge == null) continue;
                x = (int) Math.round(edge[0]);
                z = (int) Math.round(edge[1]);
            }
            head(g, friend, x, z);
            String name = friend.name();
            if (name == null || Math.abs(mouseX - x) > 6 || Math.abs(mouseY - z) > 6) continue;
            int w = view.font().width(name);
            g.fill(x - w / 2 - 2, z + 7, x + w / 2 + 2, z + 17, 0xC0000000);
            g.centeredText(view.font(), name, x, z + 8, 0xFFFFFFFF);
        }
    }
}
