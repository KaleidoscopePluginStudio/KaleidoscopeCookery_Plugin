package net.kaleidoscope.cookery.block.behavior;

import io.papermc.paper.event.block.BlockPreDispenseEvent;
import java.util.Arrays;
import net.kaleidoscope.cookery.block.entity.*;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.item.KitchenShovel;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.recipe.SoupBaseRegistry;
import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.DataComponentTypes;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockHitResult;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.ListTag;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.Dispenser;
import org.bukkit.block.data.Directional;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.inventory.ItemStack;

public final class KitchenDispenser implements Listener {
    private static final Key BASKET = Key.of("kaleidoscopecookery:fruit_basket");
    private static Object tile(Block block) {
        return BlockGetterProxy.INSTANCE.getBlockEntity(BukkitAdaptor.adapt(block.getWorld()).minecraftWorld(),
                LocationUtils.toBlockPos(BlockControllers.pos(block.getLocation())));
    }
    private static boolean owned(Block b) { return BlockControllers.owned(b.getLocation()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dispense(BlockPreDispenseEvent event) {
        Block source = event.getBlock();
        if (source.getType() != Material.DISPENSER || !owned(source)) return;
        var facing = ((Directional) source.getBlockData()).getFacing();
        var target = source.getRelative(facing);
        if (!owned(target)) return;
        var held = ItemStackUtils.wrap(event.getItemStack().asOne());
        Key id = held.id();
        boolean basket = BASKET.equals(id);
        var state = CraftEngineBlocks.getCustomBlockState(target);
        var pot = state == null || state.isEmpty() ? null : state.behavior().getFirst(PotBehavior.class);
        var soup = state == null || state.isEmpty() ? null : state.behavior().getFirst(StockpotBehavior.class);
        boolean shovel = pot != null && KitchenShovel.is(held, pot.shovelItem);
        boolean base = soup != null && SoupBaseRegistry.instance().isSoupBase(id);
        boolean lid = soup != null && soup.lidItem.equals(id);
        var at = target.getLocation();
        var stock = soup == null ? null : BlockControllers.interactive(at, StockpotController.class);
        var wok = pot == null ? null : BlockControllers.interactive(at, PotController.class);
        if (!basket && !shovel && !base && !lid && !(wok != null && wok.resultCarrier() != null
                && PotServing.matches(wok.resultCarrier(), wok.resultCarrierTag(), id))
                && !(stock != null && (id.equals(stock.resultCarrier()) || stock.syrupUses() > 0 && !stock.peekSyrupResult(id).isEmpty()))) return;
        event.setCancelled(true);
        if (!(source.getState() instanceof Dispenser dispenser)) return;
        var inventory = dispenser.getInventory();
        int slot = event.getSlot();
        var snapshot = Arrays.stream(inventory.getContents()).map(x -> x == null ? null : x.clone()).toArray(ItemStack[]::new);
        if (slot < 0 || slot >= snapshot.length || snapshot[slot] == null || !snapshot[slot].isSimilar(event.getItemStack())) return;
        var token = tile(source);
        var expected = source.getBlockData();
        var targetData = target.getBlockData();
        var output = target.getRelative(facing);
        var plugin = KaleidoscopeCookeryPlugin.instance();
        // Defer past the native dispenser's writeback. Check tile identity and storage again after callbacks.
        Bukkit.getRegionScheduler().run(plugin, source.getLocation(), task -> {
            if (!event.isCancelled() || !owned(source) || !owned(target) || token == null || tile(source) != token || !Arrays.equals(snapshot, inventory.getContents())) return;
            var one = snapshot[slot].asOne();
            var action = new BlockDispenseEvent(source, one.clone(), at.toVector());
            if (!action.callEvent() || !one.equals(action.getItem()) || !owned(source) || !owned(target)
                    || !expected.equals(source.getBlockData()) || !targetData.equals(target.getBlockData())
                    || tile(source) != token || !Arrays.equals(snapshot, inventory.getContents()) || !ItemPolicy.usable(one)) return;
            if (wok != null && BlockControllers.interactive(at, PotController.class) != wok
                    || stock != null && BlockControllers.interactive(at, StockpotController.class) != stock) return;
            if (!basket && !lid && !base && !owned(output)) return;
            Item product = Item.empty();
            boolean debit = true;
            if (basket) {
                if (!ItemPolicy.placeable(one) || snapshot[slot].getAmount() != 1 || !target.getType().isAir()) return;
                var pos = BlockControllers.pos(at);
                var ctx = new BlockPlaceContext(BukkitAdaptor.adapt(source.getWorld()), null, InteractionHand.MAIN_HAND,
                        ItemStackUtils.wrap(one), new BlockHitResult(Vec3d.atCenterOf(pos), Direction.UP, pos, false));
                if (!pos.equals(ctx.getClickedPos()) || !ctx.canPlace()) return;
                var placement = new BlockItemBehavior(BASKET) {
                    @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState s, Item item) {
                        Direction dir = facing.getModY() == 0 ? Direction.valueOf(facing.name()) : Direction.NORTH;
                        return s.with(s.<Direction>getProperty("facing"), dir);
                    }
                };
                inventory.setItem(slot, null);
                try {
                    if (!placement.place(ctx).success()) {
                        if (owned(source) && token == tile(source)) deliver(source, inventory, snapshot[slot]);
                    }
                } catch (RuntimeException failure) {
                    if (owned(source) && token == tile(source) && target.getType().isAir()) deliver(source, inventory, snapshot[slot]);
                    throw failure;
                }
                return;
            } else if (stock != null) {
                if (lid) {
                    if (!ItemPolicy.placeable(one) || !stock.addLid(held)) return;
                    KitchenPort.setLid(stock, true);
                } else if (base) {
                    if (!stock.addSoupBase(id, stock.isHeated())) return;
                } else {
                    if (stock.hasLid() || stock.stage() != StockpotStage.FINISHED) return;
                    product = stock.syrupUses() > 0 ? stock.takeOutSyrupResult(id)
                            : id.equals(stock.resultCarrier()) ? stock.takeOutResult() : Item.empty();
                    if (product.isEmpty()) return;
                }
            } else if (wok != null) {
                if (wok.stage() != PotStage.DONE && wok.stage() != PotStage.BURNT) return;
                if (wok.resultCarrier() == null ? !shovel : !PotServing.matches(wok.resultCarrier(), wok.resultCarrierTag(), id)) return;
                debit = wok.resultCarrier() != null;
                product = wok.peekResult();
                if (product.isEmpty()) return;
                int count = !debit && wok.stage() == PotStage.DONE ? wok.resultCount() : 1;
                product = product.copyWithCount(count);
                wok.consumeResult(wok.stage() == PotStage.BURNT ? wok.resultCount() : count);
            } else return;
            if (debit) inventory.setItem(slot, snapshot[slot].getAmount() == 1 ? null : snapshot[slot].asQuantity(snapshot[slot].getAmount() - 1));
            if (base) deliver(source, inventory, new ItemStack(Material.BUCKET));
            if (!product.isEmpty()) {
                var stack = ItemStackUtils.getBukkitStack(product).clone();
                if (output.getState() instanceof org.bukkit.block.Container box && switch (output.getType()) {
                    case CHEST, TRAPPED_CHEST, BARREL, HOPPER, DROPPER, DISPENSER -> true;
                    default -> false;
                }) deliver(output, box.getInventory(), stack);
                else output.getWorld().dropItemNaturally(output.getLocation().add(.5,.5,.5), stack);
            }
            source.getWorld().playSound(source.getLocation(), Sound.BLOCK_DISPENSER_DISPENSE, 1, 1);
        });
    }
    private static void deliver(Block block, org.bukkit.inventory.Inventory inventory, ItemStack item) {
        inventory.addItem(item).values().forEach(rest -> block.getWorld().dropItemNaturally(block.getLocation().add(.5,.5,.5), rest));
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void destroyed(EntityRemoveEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.Item drop) || event.getCause() != EntityRemoveEvent.Cause.DEATH && event.getCause() != EntityRemoveEvent.Cause.EXPLODE) return;
        var basket = ItemStackUtils.wrap(drop.getItemStack());
        if (!BASKET.equals(basket.id()) || !(basket.getComponentAsSparrowTag(DataComponentTypes.CONTAINER) instanceof ListTag slots)) return;
        var location = drop.getLocation();
        for (var entry : slots) if (entry instanceof CompoundTag slot && slot.get("item") != null) {
            var parsed = ItemStackUtils.parseMinecraftItem(slot.get("item"), Config.itemDataFixerUpperFallbackVersion());
            if (parsed != null) location.getWorld().dropItemNaturally(location, ItemStackUtils.getBukkitStack(parsed).clone());
        }
    }
}
