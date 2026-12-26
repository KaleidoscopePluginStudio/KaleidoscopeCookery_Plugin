package net.kaleidoscope.cookery.block.behavior;

import java.util.Arrays;
import java.util.List;
import net.kaleidoscope.cookery.block.entity.*;
import net.kaleidoscope.cookery.util.BlockStates;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.item.ContainerGuards;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.bukkit.world.BukkitContainer;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.WorldlyContainer;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.inventory.CraftInventoryProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** A region-local adapter. Native hoppers push into one empty slot at a time; only baskets allow pulls. */
public final class KitchenPort implements BukkitContainer, WorldlyContainer, InventoryHolder {
    private static final int[] NONE = {};
    private final BlockEntityController owner;
    private final BlockEntity be;
    private static final int[] BASKET_SLOTS = java.util.stream.IntStream.range(0, 8).toArray();
    private static final int[] POT_SLOTS = java.util.stream.IntStream.range(0, 9).toArray();
    private final int[] slots;
    private Object container;
    private Inventory inventory;
    private boolean powered;

    public KitchenPort(BlockEntityController owner) {
        this.owner = owner;
        be = owner.blockEntity();
        slots = owner instanceof FruitBasketController ? BASKET_SLOTS : POT_SLOTS;
    }
    private World world() { return (World) be.world.world().platformWorld(); }
    private boolean live() { return be.world != null && be.isValid() && BlockControllers.owned(world(), be.pos); }
    public Object container() {
        if (!live()) return null;
        if (container == null) {
            container = CraftEngine.instance().platform().createContainer(this);
            inventory = CraftInventoryProxy.INSTANCE.newInstance(container);
        }
        return container;
    }
    public static void notifyComparators(BlockEntityController controller) {
        var be = controller.blockEntity();
        if (be.world == null || !be.isValid() || !BlockControllers.owned((World) be.world.world().platformWorld(), be.pos)) return;
        LevelProxy.INSTANCE.updateNeighbourForOutputSignal(be.world.world().minecraftWorld(), LocationUtils.toBlockPos(be.pos),
                BlockStateUtils.getBlockOwner(be.blockState.customBlockState().minecraftState()));
    }
    public int signal() {
        if (owner instanceof PotController pot) return switch (pot.stage()) {
            case IDLE -> pot.hasOil() ? 1 + pot.ingredients().size() : 0;
            case COOKING -> 12;
            case DONE -> 15;
            case BURNT -> 14;
        };
        if (owner instanceof StockpotController pot) return switch (pot.stage()) {
            case PUT_SOUP_BASE -> 0;
            case PUT_INGREDIENT -> 1 + pot.ingredients().size();
            case COOKING -> 12;
            case FINISHED -> 15;
        };
        double fill = 0;
        for (Item item : ((FruitBasketController) owner).items()) if (!item.isEmpty()) fill += (double) item.count() / item.maxStackSize();
        return fill == 0 ? 0 : Math.min(15, 1 + (int) (14 * fill / slots.length));
    }
    public void samplePower() { powered = live() && KitchenShelfBehavior.isPowered(world(), be.pos); }
    public void powerChanged() {
        if (!live()) return;
        boolean before = powered;
        samplePower();
        if (before || !powered) return;
        if (owner instanceof PotController pot) pot.stirByRedstone();
        if (owner instanceof StockpotController pot && pot.hasLid()) {
            var lid = pot.removeLid();
            setLid(pot, false);
            if (lid != null && !lid.isEmpty()) DropUtils.dropAtHeight(be, lid, 1.1);
        }
    }
    public static void setLid(StockpotController pot, boolean closed) {
        var be = pot.blockEntity();
        var state = be.blockState;
        var behavior = state.behavior().getFirst(StockpotBehavior.class);
        BlockStates.sync(be, BlockStates.with(state, behavior.getHasLidProperty(), closed));
    }
    private boolean accepts(Item item) {
        if (item == null || item.isEmpty() || !ItemPolicy.usable(item.id().asString())) return false;
        if (owner instanceof PotController pot) return pot.canAutomate(item);
        if (owner instanceof StockpotController pot) return pot.canAutomate(item);
        return !net.kaleidoscope.cookery.item.LunchBagContents.isLunchBag(item)
                && !item.id().asString().equals("kaleidoscopecookery:fruit_basket") && !ContainerGuards.isNestedContainer(item);
    }
    private boolean offer(Item item) {
        if (owner instanceof PotController pot) return pot.automate(item);
        return ((StockpotController) owner).addIngredient(item.copyWithCount(1));
    }
    public void absorb(org.bukkit.entity.Item drop) {
        if (!live() || !Bukkit.isOwnedByCurrentRegion(drop) || !drop.isValid() || drop.isDead() || drop.getOwner() != null) return;
        var stack = drop.getItemStack().clone();
        Item item = ItemStackUtils.wrap(stack);
        if (!accepts(item)) return;
        int moved = 0;
        if (owner instanceof FruitBasketController basket) moved = basket.insertItem(item);
        else while (moved < Math.min(9, stack.getAmount()) && accepts(item) && offer(item)) moved++;
        if (moved == 0) return;
        if (moved >= stack.getAmount()) drop.remove();
        else drop.setItemStack(stack.asQuantity(stack.getAmount() - moved));
    }
    @Override public int containerSize() { return slots.length; }
    @Override public boolean isEmpty() {
        if (!live()) return true;
        if (owner instanceof FruitBasketController b) return b.isEmpty();
        return inputs().isEmpty();
    }
    private List<Item> inputs() { return owner instanceof PotController p ? p.ingredients() : ((StockpotController) owner).ingredients(); }
    private boolean valid(int slot) { return slot >= 0 && slot < slots.length && live(); }
    @Override public Item getItem(int slot) {
        if (!valid(slot)) return Item.empty();
        if (owner instanceof FruitBasketController b) return b.items()[slot];
        return slot < inputs().size() ? inputs().get(slot).copy() : Item.empty();
    }
    @Override public Item removeItem(int slot, int count) {
        return valid(slot) && owner instanceof FruitBasketController b ? b.extractSlot(slot, count) : Item.empty();
    }
    @Override public Item removeItemNoUpdate(int slot) { return removeItem(slot, Integer.MAX_VALUE); }
    @Override public void setItem(int slot, Item item) {
        if (!valid(slot)) return;
        if (owner instanceof FruitBasketController b) {
            if (item.isEmpty() || accepts(item)) b.setSlot(slot, item);
        }
        else if (canPlaceItem(slot, item)) offer(item);
    }
    @Override public int maxStackSize() { return owner instanceof FruitBasketController ? 64 : 1; }
    @Override public void setMaxStackSize(int ignored) { }
    @Override public void setChanged() { if (live() && owner instanceof FruitBasketController b) b.refreshDisplay(); }
    @Override public boolean stillValid(Player player) { return live(); }
    @Override public void clearContent() {
        if (live() && owner instanceof FruitBasketController b) { Arrays.fill(b.items(), Item.empty()); b.refreshDisplay(); }
    }
    @Override public List<Item> contents() { return Arrays.stream(slots).mapToObj(this::getItem).toList(); }
    @Override public WorldPosition position() { return be.world == null ? null : new WorldPosition(be.world.world(), be.pos.x(), be.pos.y(), be.pos.z()); }
    @Override public int[] getSlotsForFace(Direction side) { return live() ? slots : NONE; }
    @Override public boolean canPlaceItem(int slot, Item item) {
        return valid(slot) && (owner instanceof FruitBasketController || slot == inputs().size()) && accepts(item);
    }
    @Override public boolean canPlaceItemThroughFace(int slot, Item item, Direction side) { return canPlaceItem(slot, item); }
    @Override public boolean canTakeItemThroughFace(int slot, Item item, Direction side) { return owner instanceof FruitBasketController && valid(slot); }
    @Override public void onOpen(HumanEntity player) { }
    @Override public void onClose(HumanEntity player) { }
    @Override public List<HumanEntity> getViewers() { return List.of(); }
    @Override public InventoryHolder getOwner() { return this; }
    @Override public Inventory getInventory() { return inventory; }
}
