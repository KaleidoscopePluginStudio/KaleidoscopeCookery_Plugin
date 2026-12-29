package net.kaleidoscope.lib.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.recipe.PlayerStoragePlan;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/**
 * Atomic player inventory and overflow-drop transaction helper with rollback on failed source commit.
 */
public final class PreparedPlayerOutput {
    public record Plan(List<ItemStack> inventory, List<ItemStack> excess) { }

    private static final Set<UUID> CLAIMING = ConcurrentHashMap.newKeySet();

    private PreparedPlayerOutput() { }

    public static Plan plan(List<ItemStack> before, int selected, List<ItemStack> outputs,
                            int chargedSlot, boolean creative) {
        if (before.size() != 41 || selected < 0 || selected > 8
                || (chargedSlot != -1 && chargedSlot != selected && chargedSlot != 40)) {
            throw new IllegalArgumentException("Expected full player inventory and an optional charged hand");
        }
        List<ItemStack> next = new ArrayList<>(41);
        for (ItemStack stack : before) {
            next.add(stack.clone());
        }
        if (chargedSlot != -1 && !creative) {
            if (next.get(chargedSlot).isEmpty()) {
                throw new IllegalArgumentException("Missing charged container");
            }
            next.set(chargedSlot, next.get(chargedSlot).asQuantity(next.get(chargedSlot).getAmount() - 1));
        }
        List<ItemStack> storage = new ArrayList<>(next.subList(0, 36));
        storage.add(next.get(40));
        List<ItemStack> excess = new ArrayList<>();
        for (ItemStack output : outputs) {
            if (output == null) {
                throw new IllegalArgumentException("Missing output");
            }
            if (output.isEmpty()) {
                continue;
            }
            ItemStack remaining = PlayerStoragePlan.insert(storage, selected, output);
            if (!remaining.isEmpty()) excess.add(remaining);
        }
        for (int slot = 0; slot < 36; slot++) {
            next.set(slot, storage.get(slot));
        }
        next.set(40, storage.get(36));
        return new Plan(List.copyOf(next), List.copyOf(excess));
    }

    public static boolean claim(Player player, List<ItemStack> outputs, AddonPlugin plugin,
                                BooleanSupplier sourceValid, BooleanSupplier commit) {
        return transfer(player, outputs, null, false, null, null, plugin, sourceValid, commit);
    }

    public static boolean exchange(Player player, EquipmentSlot hand, ItemStack output, AddonPlugin plugin,
                                   BooleanSupplier sourceValid, BooleanSupplier commit) {
        checkHand(hand);
        return transfer(player, List.of(output), hand, false, null, null, plugin, sourceValid, commit);
    }

    public static boolean consume(Player player, EquipmentSlot hand, List<ItemStack> outputs, AddonPlugin plugin,
                                  BooleanSupplier sourceValid, BooleanSupplier commit) {
        checkHand(hand);
        return transfer(player, outputs, hand, true, null, null, plugin, sourceValid, commit);
    }

    public static boolean replaceHand(Player player, EquipmentSlot hand, ItemStack expected, ItemStack replacement,
                                      List<ItemStack> outputs, AddonPlugin plugin,
                                      BooleanSupplier sourceValid, BooleanSupplier commit) {
        checkHand(hand);
        return transfer(player, outputs, null, false, Map.of(hand, expected), Map.of(hand, replacement),
                plugin, sourceValid, commit);
    }

    public static boolean replaceHands(Player player, ItemStack main, ItemStack off, ItemStack nextMain, ItemStack nextOff,
                                       List<ItemStack> outputs, AddonPlugin plugin,
                                       BooleanSupplier sourceValid, BooleanSupplier commit) {
        return transfer(player, outputs, null, false,
                Map.of(EquipmentSlot.HAND, main, EquipmentSlot.OFF_HAND, off),
                Map.of(EquipmentSlot.HAND, nextMain, EquipmentSlot.OFF_HAND, nextOff),
                plugin, sourceValid, commit);
    }

    public static boolean exchangeInventory(Player player, List<ItemStack> expected, List<ItemStack> replacement,
                                            List<ItemStack> outputs, AddonPlugin plugin,
                                            BooleanSupplier sourceValid, BooleanSupplier commit) {
        if (expected.size() != 41 || replacement.size() != 41) {
            throw new IllegalArgumentException("Expected full inventory snapshots");
        }
        return transfer(player, outputs, null, false, null, null, plugin, sourceValid, commit, expected, replacement);
    }

    private static void checkHand(EquipmentSlot hand) {
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) {
            throw new IllegalArgumentException("Expected a player hand");
        }
    }

    private static boolean active(Player player, PlayerInventory inventory, AddonPlugin plugin,
                                  long activation, long generation) {
        return plugin.isEnabled()
                && plugin.activation() == activation
                && plugin.contentGeneration() == generation
                && !CraftEngine.instance().isReloading()
                && Bukkit.isOwnedByCurrentRegion(player)
                && player.isOnline()
                && !player.isDead()
                && Bukkit.getPlayer(player.getUniqueId()) == player
                && player.getInventory() == inventory;
    }

    private static boolean transfer(Player player, List<ItemStack> outputs, EquipmentSlot hand, boolean consumeCreative,
                                    Map<EquipmentSlot, ItemStack> expected, Map<EquipmentSlot, ItemStack> replacement,
                                    AddonPlugin plugin, BooleanSupplier sourceValid, BooleanSupplier commit) {
        return transfer(player, outputs, hand, consumeCreative, expected, replacement, plugin, sourceValid, commit, null, null);
    }

    private static boolean transfer(Player player, List<ItemStack> outputs, EquipmentSlot hand, boolean consumeCreative,
                                    Map<EquipmentSlot, ItemStack> expected, Map<EquipmentSlot, ItemStack> replacement,
                                    AddonPlugin plugin, BooleanSupplier sourceValid, BooleanSupplier commit,
                                    List<ItemStack> expectedInventory, List<ItemStack> replacementInventory) {
        if (!plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(player) || player.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        PlayerInventory inventory = player.getInventory();
        long activation = plugin.activation();
        long generation = plugin.contentGeneration();
        if (!active(player, inventory, plugin, activation, generation)) {
            return false;
        }
        UUID id = player.getUniqueId();
        if (!CLAIMING.add(id)) {
            return false;
        }
        List<Item> offered = new ArrayList<>();
        boolean committed = false;
        try {
            Location origin = player.getLocation();
            GameMode mode = player.getGameMode();
            int selected = inventory.getHeldItemSlot();
            List<ItemStack> before = snapshot(inventory);
            BooleanSupplier ready = () -> active(player, inventory, plugin, activation, generation)
                    && player.getWorld() == origin.getWorld() && player.getLocation().distanceSquared(origin) == 0
                    && mode == player.getGameMode()
                    && selected == inventory.getHeldItemSlot();
            if (!sourceValid.getAsBoolean() || !ready.getAsBoolean() || !matchesInventory(inventory, before)) {
                return false;
            }
            int handSlot = hand == null ? -1 : (hand == EquipmentSlot.HAND ? selected : 40);
            List<ItemStack> base = before;
            if (expectedInventory != null) {
                if (!same(before, expectedInventory)) {
                    return false;
                }
                base = replacementInventory;
            }
            if (replacement != null) {
                base = new ArrayList<>(before);
                for (Map.Entry<EquipmentSlot, ItemStack> entry : replacement.entrySet()) {
                    int slot = entry.getKey() == EquipmentSlot.HAND ? selected : 40;
                    if (!before.get(slot).equals(expected.get(entry.getKey()))) {
                        return false;
                    }
                    base.set(slot, entry.getValue());
                }
            }
            Plan plan = plan(base, selected, outputs, replacement == null ? handSlot : -1,
                    mode == GameMode.CREATIVE && !consumeCreative);
            for (ItemStack excess : plan.excess()) {
                if (!ready.getAsBoolean()) {
                    return false;
                }
                Item drop = origin.getWorld().dropItem(origin, excess, offered::add);
                if (!ready.getAsBoolean()
                        || !Bukkit.isOwnedByCurrentRegion(drop)
                        || !drop.isValid()
                        || !drop.getItemStack().equals(excess)) {
                    return false;
                }
            }
            if (!ready.getAsBoolean() || !sourceValid.getAsBoolean()
                    || !ready.getAsBoolean() || !matchesInventory(inventory, before)) {
                return false;
            }
            if (!dropsValid(offered, plan.excess())) {
                return false;
            }
            BooleanSupplier owned = () -> Bukkit.isOwnedByCurrentRegion(player) && player.getInventory() == inventory;
            committed = commitSource(inventory, before, plan.inventory(), owned, () -> {
                if (!ready.getAsBoolean() || !matchesInventory(inventory, plan.inventory())
                        || !dropsValid(offered, plan.excess())) {
                    return false;
                }
                return commit.getAsBoolean();
            });
            return committed;
        } finally {
            try {
                if (!committed) {
                    for (Item drop : offered) {
                        OwnedEntityCleanup.discard(drop, plugin.getLogger());
                    }
                }
            } finally {
                CLAIMING.remove(id);
            }
        }
    }

    private static boolean dropsValid(List<Item> offered, List<ItemStack> expected) {
        if (offered.size() != expected.size()) {
            return false;
        }
        for (int index = 0; index < offered.size(); index++) {
            Item drop = offered.get(index);
            if (!Bukkit.isOwnedByCurrentRegion(drop) || !drop.isValid() || !drop.getItemStack().equals(expected.get(index))) {
                return false;
            }
        }
        return true;
    }

    public static List<ItemStack> snapshot(PlayerInventory inventory) {
        List<ItemStack> result = new ArrayList<>(41);
        for (int slot = 0; slot < 41; slot++) {
            ItemStack item = inventory.getItem(slot);
            result.add(item == null ? ItemStack.empty() : item.clone());
        }
        return List.copyOf(result);
    }

    // Read live slots without cloning another 41 stacks for each pre/post-callback check.
    private static boolean matchesInventory(PlayerInventory inventory, List<ItemStack> expected) {
        for (int slot = 0; slot < expected.size(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null ? !expected.get(slot).isEmpty() : !sameItem(expected.get(slot), item)) return false;
        }
        return true;
    }

    public static boolean same(List<ItemStack> first, List<ItemStack> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int slot = 0; slot < first.size(); slot++) {
            if (!sameItem(first.get(slot), second.get(slot))) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameItem(ItemStack first, ItemStack second) {
        if (first == second) {
            return true;
        }
        if (first == null || second == null) {
            return false;
        }
        return (first.isEmpty() && second.isEmpty()) || first.equals(second);
    }

    public static void commitInventory(PlayerInventory inventory, List<ItemStack> before,
                                       List<ItemStack> after, BooleanSupplier owned) {
        applyInventory(inventory, before, after, owned);
    }

    private static List<Integer> applyInventory(PlayerInventory inventory, List<ItemStack> before,
                                                List<ItemStack> after, BooleanSupplier owned) {
        if (before.size() < 41 || after.size() != before.size() || !owned.getAsBoolean()) {
            throw new IllegalStateException("Output inventory commit requires its owner region");
        }
        List<Integer> applied = new ArrayList<>();
        try {
            for (int slot = 0; slot < 41; slot++) {
                if (!sameItem(before.get(slot), after.get(slot))) {
                    if (!owned.getAsBoolean()) {
                        throw new IllegalStateException("Output inventory owner changed");
                    }
                    applied.add(slot);
                    inventory.setItem(slot, after.get(slot));
                }
            }
            return applied;
        } catch (RuntimeException failure) {
            try {
                rollback(inventory, before, after, owned, applied);
            } catch (RuntimeException rollbackError) {
                failure.addSuppressed(rollbackError);
            }
            throw failure;
        }
    }

    public static boolean commitSource(PlayerInventory inventory, List<ItemStack> before,
                                       List<ItemStack> after, BooleanSupplier owned, BooleanSupplier source) {
        List<Integer> changed = applyInventory(inventory, before, after, owned);
        try {
            if (!owned.getAsBoolean()) {
                throw new IllegalStateException("Output lost inventory owner before source commit");
            }
            if (source.getAsBoolean()) {
                return true;
            }
        } catch (RuntimeException failure) {
            try {
                rollback(inventory, before, after, owned, changed);
            } catch (RuntimeException rollbackError) {
                failure.addSuppressed(rollbackError);
            }
            throw failure;
        }
        rollback(inventory, before, after, owned, changed);
        return false;
    }

    private static void rollback(PlayerInventory inventory, List<ItemStack> before,
                                 List<ItemStack> after, BooleanSupplier owned, List<Integer> changed) {
        RuntimeException failure = null;
        for (int slot : changed.reversed()) {
            if (owned.getAsBoolean()) {
                try {
                    ItemStack current = inventory.getItem(slot);
                    if (current == null) {
                        current = ItemStack.empty();
                    }
                    if (sameItem(current, after.get(slot))) {
                        inventory.setItem(slot, before.get(slot));
                    }
                } catch (RuntimeException error) {
                    if (failure == null) {
                        failure = error;
                    } else {
                        failure.addSuppressed(error);
                    }
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
