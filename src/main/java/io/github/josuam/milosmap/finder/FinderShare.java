package io.github.josuam.milosmap.finder;

import com.google.gson.JsonObject;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * Die Spielseite des Teilens mit dem Kartenserver: wann gemeldet werden darf, was aus dem eigenen Inventar an benannten Dingen
 * gemeldet wird und was von anderen zurückkommt. Alles nur an den Kartenserver, nie an den Minecraft-Server.
 */
final class FinderShare {
    private static final String CHOICE = "finder_share";

    private record Named(String item, String name) {}

    private static final ShareRules.Queue QUEUE = new ShareRules.Queue();
    /** Schlüssel, die der Server nicht kennt und die nicht angelegt werden dürfen. */
    private static final Set<String> unknown = new HashSet<>();
    /** Die benannten Dinge, die man zuletzt bei sich hatte, und wo man dabei war. */
    private static Map<String, Named> carried = new HashMap<>();
    private static BlockPos seenAt;
    private static String seenIn;
    private static int appliedRevision = -1;
    private static FindStore appliedTo;
    /** Eigene benannte Gegenstände, die gerade woanders sind. */
    private static List<ShareRules.Tracked> tracked = List.of();
    /** Jemand anders hat etwas geändert, und der Finder war seitdem nicht offen. */
    static boolean news;

    private FinderShare() {}

    /** In der CurseForge-Ausgabe erst nach Zustimmung, sonst voreingestellt an. */
    static boolean wanted() {
        return "on".equals(Settings.option(CHOICE, Edition.CURSEFORGE ? "" : "on"));
    }

    static void choose(boolean on) {
        Settings.setOption(CHOICE, on ? "on" : "off");
    }

    /** Ob der Minecraft-Server es erlaubt und der Kartenserver es kann. */
    private static boolean possible() {
        return Settings.enabled && !ServerRules.blocked(ServerRules.Block.TRACKING) && Members.member() && Members.has(ShareRules.BOX);
    }

    static boolean allowed() {
        return wanted() && possible();
    }

    /** Ob noch nach der Zustimmung gefragt werden muss. */
    static boolean asks() {
        return Edition.CURSEFORGE && Settings.option(CHOICE, "").isEmpty() && possible();
    }

    static List<ShareRules.Tracked> tracked() {
        return allowed() ? tracked : List.of();
    }

    static void reset() {
        QUEUE.clear();
        unknown.clear();
        carried = new HashMap<>();
        seenAt = null;
        appliedRevision = -1;
        tracked = List.of();
        news = false;
    }

    // ----- Melden ---------------------------------------------------------------------------------------------------------

    static void box(String folder, BlockPos pos, String block, String name, List<FindStore.Stack> inside, boolean gone,
            boolean placed) {
        String dimension = Points.dimensionOf(folder);
        if (!allowed() || dimension == null || Members.locked(dimension, pos.getX(), pos.getZ())) return;
        QUEUE.add("box/" + dimension + "/" + pos.getX() + "/" + pos.getY() + "/" + pos.getZ(), ShareRules.box(Members.world(),
                dimension, pos.getX(), pos.getY(), pos.getZ(), block, name, inside, gone, placed));
    }

    /** Der benannte Gegenstand liegt an dieser Stelle; er gilt damit nicht mehr als bei mir. */
    static void put(String item, String name, String folder, BlockPos pos, boolean mayCreate) {
        carried.remove(ShareRules.key(item, name));
        item(new Named(item, name), folder, pos, mayCreate);
    }

    /** {@code folder} {@code null}: Er ist bei mir. */
    private static void item(Named thing, String folder, BlockPos pos, boolean mayCreate) {
        String key = ShareRules.key(thing.item(), thing.name());
        String dimension = folder == null ? null : Points.dimensionOf(folder);
        if (!allowed() || folder != null && (dimension == null || Members.locked(dimension, pos.getX(), pos.getZ()))) return;
        if (!mayCreate && unknown.contains(key)) return;
        QUEUE.add("item/" + key, ShareRules.item(Members.world(), thing.item(), thing.name(), dimension,
                pos == null ? 0 : pos.getX(), pos == null ? 0 : pos.getY(), pos == null ? 0 : pos.getZ(), mayCreate));
    }

    /** Schickt die nächste wartende Meldung. */
    static void send(Minecraft mc) {
        if (!allowed()) return;
        var due = QUEUE.due(System.currentTimeMillis());
        if (due == null) return;
        String key = due.getKey();
        var asking = ShareClient.object(due.getValue().deepCopy());
        if (asking == null) return;
        QUEUE.sent(key, System.currentTimeMillis());
        asking.whenComplete((answer, error) -> mc.execute(() -> {
            if (answer == null || !answer.has("ok") || !answer.get("ok").getAsBoolean()) QUEUE.refused(key);
            else if (answer.has("verworfen") && key.startsWith("item/")) {
                unknown.add(key.substring(5));
            }
        }));
    }

    // ----- Das eigene Inventar --------------------------------------------------------------------------------------------

    /** Meldet, was an Benanntem neu bei mir ist, und wo das lag, das es nicht mehr ist. */
    static void scan(LocalPlayer player, String folder) {
        if (!allowed()) {
            carried = new HashMap<>();
            seenAt = null;
            return;
        }
        // Solange eine Kiste offen ist, wird erst nach dem Schließen nachgesehen.
        if (player.containerMenu != player.inventoryMenu) return;
        Map<String, Named> now = new HashMap<>();
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) named(inventory.getItem(i), now, 0);
        named(player.containerMenu.getCarried(), now, 0);
        now.forEach((key, thing) -> {
            if (!carried.containsKey(key)) item(thing, null, null, true);
        });
        carried.forEach((key, thing) -> {
            if (!now.containsKey(key) && seenAt != null) item(thing, seenIn, seenAt, false);
        });
        carried = now;
        seenAt = player.blockPosition();
        seenIn = folder;
    }

    private static void named(ItemStack stack, Map<String, Named> found, int depth) {
        if (stack.isEmpty()) return;
        var custom = stack.getCustomName();
        String name = custom == null ? "" : Text.plain(custom.getString(), 64);
        if (!name.isEmpty()) {
            String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            found.put(ShareRules.key(item, name), new Named(item, name));
        }
        ItemContainerContents inside = stack.get(DataComponents.CONTAINER);
        if (inside != null && depth < 2) inside.nonEmptyItemCopyStream().forEach(next -> named(next, found, depth + 1));
    }

    // ----- Was zurückkommt ------------------------------------------------------------------------------------------------

    private static String folder(String dimension) {
        return switch (dimension) {
            case "overworld" -> "minecraft_overworld";
            case "nether" -> "minecraft_the_nether";
            case "end" -> "minecraft_the_end";
            default -> null;
        };
    }

    private static boolean elsewhere(Integer world) {
        return world != null && Members.world() != null && !world.equals(Members.world());
    }

    /** Übernimmt, was andere an den eigenen Behältern getan haben, und wo die eigenen benannten Dinge sind. */
    static void apply(Minecraft mc, FindStore store) {
        if (!allowed()) {
            appliedRevision = -1;
            return;
        }
        int revision = Members.objects().revision();
        if (revision == appliedRevision && store == appliedTo) return;
        appliedRevision = revision;
        appliedTo = store;
        String me = mc.getUser().getProfileId().toString().replace("-", "");
        for (JsonObject object : Members.objects().of(ShareRules.BOX)) {
            ShareRules.Remote remote = ShareRules.remote(object);
            if (remote == null || !me.equals(remote.owner()) || remote.lastId().isEmpty() || me.equals(remote.lastId())
                    || elsewhere(remote.world())) continue;
            if (take(store, remote)) news = true;
        }
        List<ShareRules.Tracked> away = new ArrayList<>();
        for (JsonObject object : Members.objects().of(ShareRules.ITEM)) {
            ShareRules.Tracked thing = ShareRules.tracked(object);
            if (thing != null && me.equals(thing.owner()) && !me.equals(thing.holderId()) && !elsewhere(thing.world())) away.add(thing);
        }
        tracked = away;
    }

    /** {@code true}: Am eigenen Stand hat sich etwas geändert. */
    private static boolean take(FindStore store, ShareRules.Remote remote) {
        String folder = folder(remote.dimension());
        if (folder == null) return false;
        int x = remote.x(), y = remote.y(), z = remote.z();
        String who = Text.plain(remote.lastName(), 32), message = remote.time() + "/" + remote.lastId() + "/" + remote.gone();
        String name = Text.plain(remote.name(), 64);
        FindStore.Find mine = store.at(folder, x, y, z);
        if (mine == null) {
            // Auf einem anderen PC hingestellt: nur Stehendes, und nichts, was hier schon als weg gilt.
            if (remote.gone() || !Containers.is(remote.block()) || store.wasGone(folder, x, y, z)) return false;
            mine = new FindStore.Find(folder, x, y, z, remote.block(), name, null, remote.time());
        } else if (message.equals(mine.heard()) || remote.time() != 0 && remote.time() < mine.time() - 60_000) {
            return false;
        }
        if (remote.gone()) {
            store.remove(folder, x, y, z, remote.time() == 0 ? System.currentTimeMillis() : remote.time(), who);
            return true;
        }
        // Die zweite Hälfte einer Doppelkiste: Der Inhalt gehört zur ersten.
        if (mine.half()) {
            for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                FindStore.Find next = store.at(folder, x + side[0], y, z + side[1]);
                if (next != null && !next.half() && next.block().equals(mine.block())) {
                    store.put(mine.told(message));
                    mine = next;
                    break;
                }
            }
        }
        List<FindStore.Stack> inside = remote.inside();
        Map<String, Integer> items = mine.items();
        if (inside != null) {
            Map<String, Integer> counted = new HashMap<>();
            inside.forEach(stack -> counted.merge(stack.id(), stack.count(), Integer::sum));
            items = counted;
        }
        List<FindStore.Stack> slots = inside == null ? mine.slots() : inside;
        boolean changed = !Objects.equals(items, mine.items()) || !Objects.equals(slots, mine.slots());
        FindStore.Find next = mine.told(message).filled(items, slots, changed ? who : mine.by());
        if (!name.isEmpty()) next = next.as(next.block(), name, next.half());
        store.put(next);
        return changed;
    }
}
