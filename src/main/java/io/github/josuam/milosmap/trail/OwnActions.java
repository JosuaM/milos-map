package io.github.josuam.milosmap.trail;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Was der Spieler selbst tut, soweit das Spiel es eindeutig zeigt: Blöcke setzen und abbauen und was er aus einer Kiste
 * (Fass, Ofen …) nimmt oder hineinlegt. Es wird nur zugeschaut: kein Klick, keine Bewegung, kein Paket.
 */
final class OwnActions {
    /** Wohin eine gesehene Handlung geht. */
    interface Sink {
        void done(String type, Level level, BlockPos pos, Block block, String details, boolean unsure);
    }

    /** Ein Block wird nach ½ s noch einmal angesehen; so viele warten höchstens. So lange darf eine Kiste zum Öffnen brauchen. */
    private static final int BLOCK_TICKS = 10, CHECKS = 100, OPEN_TICKS = 40, CONTENT_TICKS = 10;

    /** {@code before}: was beim Abbauen dort stand; {@code held}: was beim Setzen in der Hand lag. */
    private record Check(Level level, BlockPos pos, Block block, boolean placed, int due, BlockState before, ItemStack held) {}

    private record Used(Level level, BlockPos pos, Block block, int at) {}

    private record Counts(Map<String, Integer> box, Map<String, Integer> own) {}

    private static final class Open {
        final AbstractContainerMenu menu;
        final Used used;
        final int since;
        Counts before;

        Open(AbstractContainerMenu menu, Used used, int since) {
            this.menu = menu;
            this.used = used;
            this.since = since;
        }
    }

    private final BooleanSupplier wanted;
    private final Sink sink;
    BlockWatcher watcher;
    private final Deque<Check> checks = new ArrayDeque<>();
    private Used used;
    private Open open;
    private int ticks;

    OwnActions(BooleanSupplier wanted, Sink sink) {
        this.wanted = wanted;
        this.sink = sink;
    }

    private boolean wanted() {
        return wanted.getAsBoolean() || watcher != null && watcher.wants();
    }

    /** Ob hier der Block steht, den dieser Gegenstand setzt (auch die Wandfackel zur Fackel). */
    private static boolean is(BlockState state, BlockItem item) {
        return state.is(item.getBlock()) || state.getBlock().asItem() == item;
    }

    void init() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() && player == Minecraft.getInstance().player && wanted()) {
                ItemStack held = player.getItemInHand(hand);
                // Geduckt mit etwas in der Hand wird gesetzt, sonst öffnet sich die Kiste.
                if (level.getBlockEntity(hit.getBlockPos()) instanceof BaseContainerBlockEntity
                        && !(player.isSecondaryUseActive() && !held.isEmpty())) {
                    used = new Used(level, hit.getBlockPos().immutable(), level.getBlockState(hit.getBlockPos()).getBlock(), ticks);
                } else if (held.getItem() instanceof BlockItem item) {
                    for (BlockPos pos : new BlockPos[] {hit.getBlockPos(), hit.getBlockPos().relative(hit.getDirection())}) {
                        if (!is(level.getBlockState(pos), item)) check(level, pos, item.getBlock(), true, null, held.copy());
                    }
                }
            }
            return InteractionResult.PASS;
        });
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
            if (wanted()) check(level, pos, state.getBlock(), false, state, ItemStack.EMPTY);
        });
    }

    private void check(Level level, BlockPos pos, Block block, boolean placed, BlockState before, ItemStack held) {
        if (checks.size() < CHECKS) checks.add(new Check(level, pos.immutable(), block, placed, ticks + BLOCK_TICKS, before, held));
    }

    void tick(Minecraft mc) {
        ticks++;
        while (!checks.isEmpty() && checks.peek().due <= ticks) {
            Check c = checks.poll();
            if (mc.level == null || c.level != mc.level) continue;
            // Es zählt nur, was ½ s später wirklich so ist: Der Server kann es abgelehnt haben.
            BlockState now = mc.level.getBlockState(c.pos);
            if ((c.placed ? is(now, (BlockItem) c.held.getItem()) : now.is(c.block)) != c.placed) continue;
            if (watcher != null) {
                if (c.placed) watcher.placed(c.level, c.pos, now, c.held);
                else watcher.broken(c.level, c.pos, c.before);
            }
            sink.done(c.placed ? History.PLACED : History.BROKEN, c.level, c.pos, c.placed ? now.getBlock() : c.block, "", false);
        }
        watchBox(mc);
    }

    private void watchBox(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            used = null;
            open = null;
            return;
        }
        if (open == null) {
            if (used == null) return;
            if (ticks - used.at > OPEN_TICKS || used.level != mc.level) {
                used = null;
            } else if (player.containerMenu != player.inventoryMenu && mc.gui.screen() instanceof AbstractContainerScreen<?>) {
                open = new Open(player.containerMenu, used, ticks);
                used = null;
            }
            return;
        }
        boolean closed = player.containerMenu != open.menu;
        // Der Inhalt kommt kurz nach dem Fenster; erst dann ist der Stand vorher bekannt.
        if (open.before == null && !closed && (open.menu.getStateId() != 0 || ticks - open.since >= CONTENT_TICKS)) {
            open.before = count(open.menu, player);
        }
        if (!closed) return;
        // Das geschlossene Fenster zeigt noch den letzten Stand.
        if (open.before != null) {
            Counts after = count(open.menu, player);
            String moved = History.moved(open.before.box, after.box, open.before.own, after.own);
            if (moved != null) sink.done(History.ACTION, open.used.level, open.used.pos, open.used.block, moved, true);
            if (watcher != null) {
                watcher.box(open.used.level, open.used.pos, open.menu.slots.stream()
                        .filter(slot -> slot.container != player.getInventory()).map(Slot::getItem).toList());
            }
        }
        open = null;
    }

    private static Counts count(AbstractContainerMenu menu, LocalPlayer player) {
        Counts counts = new Counts(new HashMap<>(), new HashMap<>());
        for (Slot slot : menu.slots) add(slot.container == player.getInventory() ? counts.own : counts.box, slot.getItem());
        // Was am Mauszeiger hängt, hat der Spieler schon in der Hand.
        add(counts.own, menu.getCarried());
        return counts;
    }

    private static void add(Map<String, Integer> counts, ItemStack stack) {
        if (stack.isEmpty()) return;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        counts.merge(id.startsWith("minecraft:") ? id.substring(10) : id, stack.getCount(), Integer::sum);
    }
}
