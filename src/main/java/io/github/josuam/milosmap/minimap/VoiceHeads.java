package io.github.josuam.milosmap.minimap;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.HudLayout;
import java.lang.reflect.Method;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Util;

/**
 * Wo gerade die Gruppen-Köpfe von Simple Voice Chat stehen. Über Reflection (die Mod braucht sie weder zum Bauen noch zum
 * Laufen), mit ihren Werten aus voicechat-client.properties, wie sie jetzt gelten. Ohne die Mod oder ohne Gruppe: nichts.
 */
public final class VoiceHeads {
    private static final String ROOT = "de.maxhenkel.voicechat.";
    /** So oft wird nachgesehen: nicht in jedem Bild. */
    private static final long EVERY_MS = 250;

    private static Object config;
    private static Method value, stateManager, groupId, members;
    private static boolean missing;

    private static long askedAt;
    private static HudLayout.Heads seen;
    private static int seenWidth, seenHeight;

    private VoiceHeads() {}

    /** Die Köpfe auf einem Schirm dieser Größe, oder {@code null}. */
    public static HudLayout.Heads now(int width, int height) {
        long now = Util.getMillis();
        if (now - askedAt < EVERY_MS && width == seenWidth && height == seenHeight) return seen;
        askedAt = now;
        seenWidth = width;
        seenHeight = height;
        seen = read(width, height);
        return seen;
    }

    private static HudLayout.Heads read(int width, int height) {
        if (missing) return null;
        try {
            if (config == null && !link()) return null;
            if (flag("hideIcons") || !flag("showHudIcons") || !flag("showGroupHud")) return null;
            if (groupId.invoke(stateManager.invoke(null)) == null) return null;
            int count = ((List<?>) members.invoke(null, flag("showOwnGroupIcon"))).size();
            boolean column = "VERTICAL".equals(((Enum<?>) setting("groupPlayerIconOrientation")).name());
            return HudLayout.heads((Integer) setting("groupPlayerIconPosX"), (Integer) setting("groupPlayerIconPosY"),
                    (Double) setting("groupHudIconScale"), column, count, width, height);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // Eine Fassung, die anders gebaut ist: dann weicht eben nichts aus.
            missing = true;
            MilosMapClient.LOG.info("Simple Voice Chat heads are not readable: {}", e.toString());
            return null;
        }
    }

    /** {@code false}: die Mod ist nicht da oder noch nicht so weit. */
    private static boolean link() throws ReflectiveOperationException {
        if (!FabricLoader.getInstance().isModLoaded("voicechat")) {
            missing = true;
            return false;
        }
        Object found = Class.forName(ROOT + "VoicechatClient").getField("CLIENT_CONFIG").get(null);
        if (found == null) return false;
        value = Class.forName(ROOT + "configbuilder.entry.ConfigEntry").getMethod("get");
        stateManager = Class.forName(ROOT + "voice.client.ClientManager").getMethod("getPlayerStateManager");
        groupId = Class.forName(ROOT + "voice.client.ClientPlayerStateManager").getMethod("getGroupID");
        members = Class.forName(ROOT + "voice.client.GroupChatManager").getMethod("getGroupMembers", boolean.class);
        config = found;
        return true;
    }

    private static Object setting(String name) throws ReflectiveOperationException {
        return value.invoke(config.getClass().getField(name).get(config));
    }

    private static boolean flag(String name) throws ReflectiveOperationException {
        return (Boolean) setting(name);
    }
}
