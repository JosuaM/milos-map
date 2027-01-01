package io.github.josuam.milosmap.photos;

import com.google.gson.JsonObject;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.feature.MapMenu;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.SetStyles;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/** Ordnet Fotos einem Set zu und merkt sich die persönliche Sichtbarkeit der Fotomarker. */
final class PhotoSets {
    private static final String T = "milosmap_photos.";
    private static String worldLayer = "";
    private static Object worldStore;
    private static Integer worldId;
    private static long worldRefresh;
    private static List<PhotoFeature.Mark> worldMarks = List.of();
    private PhotoSets() {}

    static void world(net.minecraft.client.gui.GuiGraphicsExtractor g) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        String layer = io.github.josuam.milosmap.MilosMapClient.currentLayer();
        long now = System.currentTimeMillis();
        Object store = io.github.josuam.milosmap.MilosMapClient.store();
        Integer world = io.github.josuam.milosmap.share.Members.world();
        if (!layer.equals(worldLayer) || store != worldStore || !java.util.Objects.equals(world, worldId) || now >= worldRefresh) {
            worldMarks = PhotoFeature.marks(layer, true);
            worldLayer = layer;
            worldStore = store;
            worldId = world;
            worldRefresh = now + 500;
        }
        for (var mark : worldMarks) {
            if (Math.hypot(mark.x() - mc.player.getX(), mark.z() - mc.player.getZ()) > 128) continue;
            double y = mark.y() == null ? mc.player.getEyeY() : mark.y() + 1.2;
            io.github.josuam.milosmap.mapscreen.WorldPins.draw(g,
                    new net.minecraft.world.phys.Vec3(mark.x() + 0.5, y, mark.z() + 0.5), "camera",
                    io.github.josuam.milosmap.mapscreen.GuiStyle.ACCENT);
        }
    }

    private static String id(JsonObject object) { return object.get("id").getAsString(); }

    private static String visibilityKey(String id) {
        return "foto.map." + Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8));
    }

    static boolean hidden(String id) { return "off".equals(Settings.option(visibilityKey(id), "on")); }

    static void settings(SidePanel panel, List<PhotoStore.Photo> own, List<JsonObject> shared) {
        panel.confirmed("photo_show_all", "view", T + "menu.show_all", () -> {
            for (var photo : own) if (hidden("file:" + photo.file())) Settings.setOption(visibilityKey("file:" + photo.file()), null);
            for (var photo : shared) if (hidden(id(photo))) Settings.setOption(visibilityKey(id(photo)), null);
        });
    }

    static void menu(MapMenu menu, PhotoStore.Photo photo, JsonObject object, String picture, boolean canShare,
                     Consumer<PhotoStore.Photo> keep, Consumer<PhotoStore.Photo> share) {
        String identity = object != null ? id(object) : picture;
        menu.add("photo_hide", Component.translatable(T + "menu.hide"), () -> Settings.setOption(visibilityKey(identity), "off"));
        String worldId = object != null ? id(object) : picture;
        boolean local = object == null;
        boolean inWorld = io.github.josuam.milosmap.mapscreen.WorldPins.visible("photo", worldId, local);
        menu.add("photo_world", Component.translatable(inWorld ? "milos_map.world_pin_off" : "milos_map.world_pin"),
                () -> io.github.josuam.milosmap.mapscreen.WorldPins.flip("photo", worldId, local));
        if (photo != null && photo.local()) {
            List<SetStyles.Style> localSets = SetStyles.all().stream().filter(style -> !style.shared()).toList();
            var own = photo;
            if (localSets.size() > 1) {
                var current = SetStyles.of(own.setId());
                int next = (localSets.indexOf(current) + 1) % localSets.size();
                var set = localSets.get(next);
                menu.add("photo_set", Component.translatable(T + "menu.set", set.name()), () -> keep.accept(own.withSet(set.id())));
            }
            if (canShare) {
                var sharedSets = Members.has("objektsets") ? SetStyles.all().stream().filter(SetStyles.Style::shared).toList() : List.<SetStyles.Style>of();
                if (sharedSets.isEmpty()) menu.add("photo_share", Component.translatable(T + "share"), () -> share.accept(own));
                else for (var set : sharedSets.stream().limit(8).toList()) {
                    menu.add("photo_share_" + set.id(), Component.translatable(T + "menu.share_set", set.name()), () -> share.accept(own.withSet(set.id())));
                }
            }
        }
    }
}
