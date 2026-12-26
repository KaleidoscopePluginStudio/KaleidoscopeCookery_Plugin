package ict.minesunshineone.cookery.automation;

import net.kaleidoscope.lib.plugin.EnchantmentSettings;
import io.papermc.paper.event.block.BlockPreDispenseEvent;
import net.kaleidoscope.cookery.block.behavior.ChoppingBoardBehavior;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.item.behavior.KitchenToolEnchantments;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.Dispenser;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;
import java.util.Set;

/** Source dispenser entries only; no periodic task, no cross-region access or slot guessing. */
public final class ChoppingBoardDispenser implements Listener, AutoCloseable {
    private static final Key QUICK_KNIFE = Key.of("kaleidoscope_cookery:quick_knife");
    private static final String PREFIX = "kaleidoscopecookery:";
    private static final Set<String> KNIVES = Set.of(PREFIX + "iron_kitchen_knife", PREFIX + "gold_kitchen_knife",
            PREFIX + "diamond_kitchen_knife", PREFIX + "netherite_kitchen_knife");
    private static final Set<String> RAW = Set.of(PREFIX + "raw_dough", "minecraft:tropical_fish", "minecraft:cod",
            "minecraft:cooked_cod", "minecraft:salmon", "minecraft:cooked_salmon", "minecraft:mutton", "minecraft:cooked_mutton",
            "minecraft:beef", "minecraft:cooked_beef", "minecraft:porkchop", "minecraft:cooked_porkchop", "minecraft:chicken",
            "minecraft:cooked_chicken", "minecraft:rabbit", "minecraft:cooked_rabbit");
    private final JavaPlugin plugin;
    private volatile boolean closed;

    public ChoppingBoardDispenser(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dispense(BlockPreDispenseEvent event) {
        if (!active()) return;
        var source = event.getBlock();
        if (!owned(source) || source.getType() != Material.DISPENSER) return;
        var item = ItemStackUtils.wrap(event.getItemStack());
        String id = item.id().asString();
        boolean knife = KNIVES.contains(id);
        if (!knife && !RAW.contains(id)) return;

        // The original globally registers these entries and leaves the stack in an unrelated dispenser.
        var data = (Directional) source.getBlockData();
        var target = source.getRelative(data.getFacing());
        event.setCancelled(true);
        if (!owned(target)) return;
        var board = boardAt(target);
        if (board == null) {
            feedback(source, false);
            return;
        }
        if (!(source.getState() instanceof Dispenser dispenser)) return;
        Inventory inventory = dispenser.getInventory();
        ItemStack[] snapshot = Arrays.stream(inventory.getContents()).map(v -> v == null ? null : v.clone()).toArray(ItemStack[]::new);
        int slot = event.getSlot();
        if (slot < 0 || slot >= snapshot.length || snapshot[slot] == null || snapshot[slot].isEmpty()
                || !snapshot[slot].isSimilar(event.getItemStack())) return;
        Object sourceTile = tile(source);
        if (sourceTile == null) return;
        var placed = board.placedItem();
        int stage = board.currentStage();
        // Let the original pre-dispense event finish before performing the substitute operation.
        Bukkit.getRegionScheduler().run(plugin, source.getLocation(), task -> {
            if (!event.isCancelled() || !valid(source, target, data, sourceTile, inventory, snapshot, board, placed, stage)) return;
            var input = snapshot[slot].asOne();
            var dispense = new BlockDispenseEvent(source, input.clone(), target.getLocation().toVector());
            if (!dispense.callEvent() || !input.equals(dispense.getItem())
                    || !valid(source, target, data, sourceTile, inventory, snapshot, board, placed, stage)) return;

            boolean accepted;
            if (knife) {
                // Source dispenser cutting does not damage the knife or shrink its stack.
                int level = EnchantmentSettings.enabled(QUICK_KNIFE.asString())
                        ? ItemStackUtils.wrap(input).getEnchantment(QUICK_KNIFE).map(e -> e.level()).orElse(0) : 0;
                accepted = board.cut(KitchenToolEnchantments.chopStep(level), null, input) != ChoppingBoardController.CutResult.NOTHING;
            } else {
                // Debit and commit together on the same region. No inventory writes on a rejected recipe.
                ItemStack previous = snapshot[slot];
                var remainder = previous.getAmount() == 1 ? null : previous.asQuantity(previous.getAmount() - 1);
                accepted = board.placeFromDispenser(ItemStackUtils.wrap(input), () -> inventory.setItem(slot, remainder));
            }
            feedback(source, accepted);
        });
    }

    private boolean active() {
        return !closed && plugin.isEnabled() && !BukkitCraftEngine.instance().isReloading();
    }

    private boolean valid(Block source, Block target, BlockData data, Object sourceTile, Inventory inventory,
                          ItemStack[] snapshot, ChoppingBoardController board, Object placed, int stage) {
        return active() && owned(source) && owned(target) && tile(source) == sourceTile
                && source.getBlockData().equals(data) && Arrays.equals(snapshot, inventory.getContents())
                && boardAt(target) == board && board.placedItem() == placed && board.currentStage() == stage;
    }

    private static boolean owned(Block block) {
        return Bukkit.isOwnedByCurrentRegion(block.getLocation()) && block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private static Object tile(Block block) {
        var world = BukkitAdaptor.adapt(block.getWorld());
        var pos = LocationUtils.toBlockPos(new BlockPos(block.getX(), block.getY(), block.getZ()));
        return BlockGetterProxy.INSTANCE.getBlockEntity(world.minecraftWorld(), pos);
    }

    private static ChoppingBoardController boardAt(Block block) {
        var state = CraftEngineBlocks.getCustomBlockState(block);
        if (state == null) return null;
        var behavior = state.behavior().getFirst(ChoppingBoardBehavior.class);
        if (behavior == null) return null;
        var storage = BukkitAdaptor.adapt(block.getWorld()).storageWorld();
        return storage == null ? null : behavior.dispenserController(storage, new BlockPos(block.getX(), block.getY(), block.getZ()));
    }

    private static void feedback(Block source, boolean success) {
        source.getWorld().playSound(source.getLocation().add(.5, .5, .5),
                success ? Sound.BLOCK_DISPENSER_DISPENSE : Sound.BLOCK_DISPENSER_FAIL, 1, 1);
    }

    @Override public void close() {
        closed = true;
        HandlerList.unregisterAll(this);
    }
}
