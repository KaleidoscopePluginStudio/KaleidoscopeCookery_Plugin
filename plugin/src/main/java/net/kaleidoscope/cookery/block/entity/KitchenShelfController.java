package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.block.behavior.KitchenShelfBehavior;
import net.kaleidoscope.cookery.block.entity.render.Particles;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.BlockStates;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.block.entity.tick.SleepingBlockEntityTicker;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.sound.SoundSource;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.BrewingStand;
import org.bukkit.block.Chest;
import org.bukkit.block.Dispenser;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.Dropper;
import org.bukkit.block.Furnace;
import org.bukkit.block.Hopper;
import org.bukkit.block.Lockable;
import org.bukkit.block.ShulkerBox;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Kitchen shelf block entity controller:
 * - Single-type storage up to 256 items with full component/NBT preservation.
 * - Auto-restocks up to 16 items every 83 ticks (coordinate-staggered) from non-front adjacent vanilla containers.
 * - Redstone rising edge dispenses 1 item from every connected shelf simultaneously after a 4-tick delay.
 * - Recipe dispensing pops the required quantity of each ingredient across connected shelves.
 */
public final class KitchenShelfController extends BlockEntityController {
    public static final int CAPACITY = 256;
    private static final int RESTOCK_INTERVAL = 83;
    private static final int RESTOCK_MAX_PER_CYCLE = 16;
    private static final Key SOUND_DISPENSE = Key.of("kaleidoscopecookery:block.kitchen_shelf");

    private static final String DATA_KEY = "kaleidoscopecookery:kitchen_shelf";
    private static final String K_DATA_VERSION = "data_version";
    private static final String K_ITEM = "item";
    private static final String K_COUNT = "count";
    private static final String K_WAS_POWERED = "was_powered";
    private static final String K_SNEAK_PLACED = "sneak_placed";

    private static final Comparator<BlockPos> BLOCK_POS_ORDER = Comparator
            .comparingInt(BlockPos::y)
            .thenComparingInt(BlockPos::z)
            .thenComparingInt(BlockPos::x);

    private final KitchenShelfBehavior behavior;
    private final KitchenShelfElement element;

    private Item storedItem = Item.empty();
    private int storedCount = 0;
    private boolean wasPowered = false;
    private boolean sneakPlaced = false;
    private boolean removed = false;
    private boolean hasAdjacentContainer = false;
    private Inventory eventTarget;
    private final SleepingBlockEntityTicker<KitchenShelfController> ticker =
            new SleepingBlockEntityTicker<>((level, pos, state, controller) -> controller.tick());
    private int dispenseDelay = -1;

    public KitchenShelfController(BlockEntity blockEntity, KitchenShelfBehavior behavior) {
        super(blockEntity);
        this.behavior = behavior;
        this.element = new KitchenShelfElement(this);
    }

    @Override
    public void onLoad() {
        refreshAdjacentContainerFlag();
        syncTicker();
        if (super.blockEntity.world != null) {
            World world = (World) super.blockEntity.world.world().platformWorld();
            if (this.behavior.consumePendingSneakPlaced(world.getUID(), super.blockEntity.pos)) {
                this.sneakPlaced = true;
                markChanged();
            }
        }
    }

    public void onNeighborChanged() {
        refreshAdjacentContainerFlag();
        syncTicker();
    }

    public boolean isSneakPlaced() {
        return this.sneakPlaced;
    }

    @Override
    public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(
            CEWorld world, ImmutableBlockState blockState) {
        return createTickerHelper(ticker);
    }

    @Override
    public boolean hasElement() {
        return true;
    }

    @Override
    public void gatherElements(Consumer<BlockEntityElement> consumer) {
        consumer.accept(this.element);
    }

    public BlockPos pos() {
        return super.blockEntity.pos;
    }

    public Direction facing() {
        return BlockStates.value(super.blockEntity.blockState, this.behavior.facingProperty(), Direction.NORTH);
    }

    public Item storedItem() {
        return this.storedCount > 0 ? this.storedItem.copyWithCount(1) : Item.empty();
    }

    public int storedCount() {
        return this.storedCount;
    }

    public boolean updatePower(boolean powered) {
        if (powered == this.wasPowered) {
            return false;
        }
        this.wasPowered = powered;
        markChanged();
        return powered;
    }

    public void scheduleDispense(int delayTicks) {
        this.dispenseDelay = Math.max(1, delayTicks);
        ticker.wakeUp();
    }

    private boolean isShelfRegionReady() {
        if (super.blockEntity.world == null) {
            return false;
        }
        World world = (World) super.blockEntity.world.world().platformWorld();
        BlockPos pos = super.blockEntity.pos;
        int chunkX = pos.x() >> 4;
        int chunkZ = pos.z() >> 4;
        return world.isChunkLoaded(chunkX, chunkZ) && Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ);
    }

    public boolean interact(Player player, boolean all) {
        if (!isShelfRegionReady()) {
            return false;
        }
        Item held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.isEmpty()) {
            if (this.storedCount <= 0 || this.storedItem.isEmpty()) {
                return false;
            }
            int amount = all ? this.storedCount : 1;
            Item prototype = this.storedItem.copyWithCount(1);
            this.storedCount -= amount;
            if (this.storedCount <= 0) {
                this.storedCount = 0;
                this.storedItem = Item.empty();
            }
            refresh();
            dropToFront(prototype, amount);
            return true;
        }

        if (this.storedCount > 0 && !this.storedItem.isSimilar(held)) {
            return false;
        }
        int room = CAPACITY - this.storedCount;
        if (room <= 0) {
            return false;
        }
        int amount = all ? Math.min(held.count(), room) : 1;
        if (amount <= 0) {
            return false;
        }
        Item prototype = held.copyWithCount(1);
        if (!player.canInstabuild()) {
            InventoryUtils.shrinkHeld(player, held, amount);
        }
        if (this.storedCount == 0) {
            this.storedItem = prototype;
        }
        this.storedCount += amount;
        refresh();
        return true;
    }

    public void dispense() {
        dispense(1);
    }

    public int dispense(int requested) {
        if (requested <= 0 || this.storedCount <= 0 || this.storedItem.isEmpty() || !isShelfRegionReady()) {
            return 0;
        }
        int amount = Math.min(requested, this.storedCount);
        Item prototype = this.storedItem.copyWithCount(1);
        this.storedCount -= amount;
        if (this.storedCount <= 0) {
            this.storedCount = 0;
            this.storedItem = Item.empty();
        }
        refresh();
        dispenseItems(prototype, amount);
        return amount;
    }

    public boolean dispenseMatching(List<Key> ingredients) {
        if (!isShelfRegionReady() || ingredients == null || ingredients.isEmpty()) {
            return false;
        }
        World world = (World) super.blockEntity.world.world().platformWorld();
        List<BlockPos> connected = this.behavior.getConnectedShelves(world, super.blockEntity.pos);
        List<KitchenShelfController> shelves = new ArrayList<>(connected.size());
        List<KitchenShelfDispense.ShelfStock> stocks = new ArrayList<>(connected.size());
        for (BlockPos shelfPos : connected) {
            int chunkX = shelfPos.x() >> 4;
            int chunkZ = shelfPos.z() >> 4;
            if (!world.isChunkLoaded(chunkX, chunkZ) || !Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ)) {
                shelves.add(null);
                stocks.add(null);
                continue;
            }
            BlockEntity be = super.blockEntity.world.getBlockEntityAtIfLoaded(shelfPos);
            KitchenShelfController shelf = be == null
                    ? null
                    : be.controller.get(KitchenShelfController.class, this.behavior.controllerId());
            shelves.add(shelf);
            stocks.add(shelf != null && shelf.storedCount > 0 && !shelf.storedItem.isEmpty()
                    ? new KitchenShelfDispense.ShelfStock(shelf.storedItem.id(), shelf.storedCount)
                    : null);
        }
        int[] planned = net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin.instance().features()
                .enabled("shelf-exact-quantities", false) ? KitchenShelfDispense.plan(ingredients, stocks)
                : KitchenShelfDispense.onePerShelf(ingredients, stocks);
        boolean dispensed = false;
        for (int i = 0; i < planned.length; i++) {
            int count = planned[i];
            if (count > 0) {
                KitchenShelfController shelf = shelves.get(i);
                if (shelf != null && shelf.storedItem.id().equals(stocks.get(i).itemId()) && shelf.dispense(count) > 0) {
                    dispensed = true;
                }
            }
        }
        return dispensed;
    }

    private void tick() {
        if (super.blockEntity.world == null) {
            return;
        }
        World world = (World) super.blockEntity.world.world().platformWorld();
        BlockPos pos = super.blockEntity.pos;
        if (!Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)) {
            return;
        }

        if (this.dispenseDelay > 0) {
            this.dispenseDelay--;
            if (this.dispenseDelay == 0) {
                this.dispenseDelay = -1;
                executeGroupDispense(world, pos);
                syncTicker();
            }
        }

        long offsetTime = world.getGameTime() + posHash(pos);
        if (Math.floorMod(offsetTime, RESTOCK_INTERVAL) == 0 && this.storedCount < CAPACITY) {
            restock(world, pos);
        }
    }

    private static int posHash(BlockPos pos) {
        return (pos.y() + pos.z() * 31) * 31 + pos.x();
    }

    private void executeGroupDispense(World world, BlockPos pos) {
        List<BlockPos> group = this.behavior.getConnectedShelves(world, pos);
        BlockPos leader = null;
        for (BlockPos candidate : group) {
            int cx = candidate.x() >> 4;
            int cz = candidate.z() >> 4;
            if (!world.isChunkLoaded(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                continue;
            }
            if (KitchenShelfBehavior.isPowered(world, candidate)) {
                if (leader == null || BLOCK_POS_ORDER.compare(candidate, leader) < 0) {
                    leader = candidate;
                }
            }
        }
        if (pos.equals(leader)) {
            for (BlockPos shelfPos : group) {
                int cx = shelfPos.x() >> 4;
                int cz = shelfPos.z() >> 4;
                if (!world.isChunkLoaded(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                    continue;
                }
                BlockEntity be = super.blockEntity.world.getBlockEntityAtIfLoaded(shelfPos);
                if (be == null) {
                    continue;
                }
                KitchenShelfController shelf = be.controller.get(KitchenShelfController.class, this.behavior.controllerId());
                if (shelf != null) {
                    shelf.dispense();
                }
            }
        }
    }

    private static boolean isPullableContainer(BlockState state) {
        return state instanceof Chest
                || state instanceof Barrel
                || state instanceof ShulkerBox
                || state instanceof Hopper
                || state instanceof Dropper
                || state instanceof Dispenser
                || state instanceof Furnace
                || state instanceof BrewingStand;
    }

    private static boolean isSideAccessible(World world, Location loc) {
        if (loc == null || loc.getWorld() != world) {
            return false;
        }
        int cx = loc.getBlockX() >> 4;
        int cz = loc.getBlockZ() >> 4;
        if (!world.isChunkLoaded(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
            return false;
        }
        BlockState sideState = world.getBlockAt(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()).getState(false);
        return !(sideState instanceof Lockable lockable && lockable.isLocked());
    }

    private static boolean isSideHolderAccessible(World world, InventoryHolder sideHolder) {
        if (sideHolder instanceof BlockState bs) {
            return isSideAccessible(world, bs.getLocation());
        }
        return false;
    }

    private static boolean isDoubleChestAccessible(World world, Inventory inv) {
        if (inv instanceof DoubleChestInventory dci) {
            return isSideAccessible(world, dci.getLeftSide().getLocation())
                    && isSideAccessible(world, dci.getRightSide().getLocation());
        }
        if (inv.getHolder(false) instanceof DoubleChest dc) {
            return isSideHolderAccessible(world, dc.getLeftSide())
                    && isSideHolderAccessible(world, dc.getRightSide());
        }
        return true;
    }

    private void refreshAdjacentContainerFlag() {
        if (!isShelfRegionReady()) {
            this.hasAdjacentContainer = true;
            return;
        }
        World world = (World) super.blockEntity.world.world().platformWorld();
        BlockPos pos = super.blockEntity.pos;
        Direction front = facing();
        boolean found = false;
        for (Direction dir : Direction.values()) {
            if (dir == front) {
                continue;
            }
            BlockPos neighborPos = pos.relative(dir);
            int cx = neighborPos.x() >> 4;
            int cz = neighborPos.z() >> 4;
            if (!world.isChunkLoaded(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                found = true;
                break;
            }
            Block neighborBlock = world.getBlockAt(neighborPos.x(), neighborPos.y(), neighborPos.z());
            ImmutableBlockState custom = CraftEngineBlocks.getCustomBlockState(neighborBlock);
            if (custom != null && !custom.isEmpty() && custom.owner().value().id().equals(KitchenShelfBehavior.TYPE)) {
                continue;
            }
            BlockState state = neighborBlock.getState(false);
            if (isPullableContainer(state)) {
                found = true;
                break;
            }
        }
        this.hasAdjacentContainer = found;
    }

    private void restock(World world, BlockPos pos) {
        Direction front = facing();
        int budget = Math.min(RESTOCK_MAX_PER_CYCLE, CAPACITY - this.storedCount);
        if (budget <= 0) {
            return;
        }
        int pulled = 0;
        boolean foundPullableNeighbor = false;
        for (Direction dir : Direction.values()) {
            if (dir == front) {
                continue;
            }
            BlockPos neighborPos = pos.relative(dir);
            if (!world.isChunkLoaded(neighborPos.x() >> 4, neighborPos.z() >> 4)
                    || !Bukkit.isOwnedByCurrentRegion(world, neighborPos.x() >> 4, neighborPos.z() >> 4)) {
                foundPullableNeighbor = true;
                continue;
            }
            Block neighborBlock = world.getBlockAt(neighborPos.x(), neighborPos.y(), neighborPos.z());
            ImmutableBlockState custom = CraftEngineBlocks.getCustomBlockState(neighborBlock);
            if (custom != null && !custom.isEmpty() && custom.owner().value().id().equals(KitchenShelfBehavior.TYPE)) {
                continue;
            }
            BlockState state = neighborBlock.getState(false);
            if (!isPullableContainer(state)) {
                continue;
            }
            foundPullableNeighbor = true;
            if (state instanceof Lockable lockable && lockable.isLocked()) {
                continue;
            }
            if (!(state instanceof InventoryHolder holder)) {
                continue;
            }
            Inventory inv = holder.getInventory();
            if (!isDoubleChestAccessible(world, inv)) {
                continue;
            }
            int size = inv.getSize();
            int startSlot;
            int endSlot;
            if (state instanceof Furnace) {
                startSlot = 2;
                endSlot = Math.min(3, size);
            } else if (state instanceof BrewingStand) {
                startSlot = 0;
                endSlot = Math.min(3, size);
            } else {
                startSlot = 0;
                endSlot = size;
            }
            for (int slot = startSlot; slot < endSlot && budget > 0; slot++) {
                ItemStack candidate = inv.getItem(slot);
                if (candidate == null || candidate.getType().isAir() || candidate.getAmount() <= 0) {
                    continue;
                }
                Item wrapped = BukkitItemManager.instance().wrap(candidate);
                if (ItemUtils.isEmpty(wrapped)) {
                    continue;
                }
                if (this.storedCount > 0 && !this.storedItem.isSimilar(wrapped)) {
                    continue;
                }
                int take = Math.min(budget, candidate.getAmount());
                if (take <= 0) {
                    continue;
                }
                if (InventoryMoveItemEvent.getHandlerList().getRegisteredListeners().length > 0) {
                    Inventory target = this.eventTarget;
                    if (target == null) {
                        target = Bukkit.createInventory(null, 9);
                        this.eventTarget = target;
                    }
                    ItemStack movedStack = candidate.clone();
                    movedStack.setAmount(take);
                    InventoryMoveItemEvent moveEvent = new InventoryMoveItemEvent(inv, movedStack, target, false);
                    Bukkit.getPluginManager().callEvent(moveEvent);
                    if (moveEvent.isCancelled()) {
                        continue;
                    }
                    if (this.removed || !super.blockEntity.isValid() || !isShelfRegionReady()) {
                        return;
                    }
                    candidate = inv.getItem(slot);
                    if (candidate == null || candidate.getType().isAir() || candidate.getAmount() <= 0) {
                        continue;
                    }
                    wrapped = BukkitItemManager.instance().wrap(candidate);
                    if (ItemUtils.isEmpty(wrapped)
                            || (this.storedCount > 0 && !this.storedItem.isSimilar(wrapped))) {
                        continue;
                    }
                    take = Math.min(Math.min(take, candidate.getAmount()), Math.min(budget, CAPACITY - this.storedCount));
                    if (take <= 0) {
                        continue;
                    }
                }
                if (this.storedCount == 0) {
                    this.storedItem = wrapped.copyWithCount(1);
                }
                this.storedCount += take;
                pulled += take;
                budget -= take;
                int remaining = candidate.getAmount() - take;
                if (remaining <= 0) {
                    inv.setItem(slot, null);
                } else {
                    candidate.setAmount(remaining);
                    inv.setItem(slot, candidate);
                }
            }
            if (budget <= 0 || this.storedCount >= CAPACITY) {
                break;
            }
        }
        if (budget > 0 && this.storedCount < CAPACITY && this.hasAdjacentContainer != foundPullableNeighbor) {
            this.hasAdjacentContainer = foundPullableNeighbor;
            syncTicker();
        }
        if (pulled > 0) {
            refresh();
        }
    }

    private static Location frontSpawnLocation(World world, BlockPos pos, Direction front) {
        double x = pos.x() + 0.5 + front.stepX() * 0.65;
        double y = pos.y() + 0.45;
        double z = pos.z() + 0.5 + front.stepZ() * 0.65;
        int targetChunkX = Location.locToBlock(x) >> 4;
        int targetChunkZ = Location.locToBlock(z) >> 4;
        if (!world.isChunkLoaded(targetChunkX, targetChunkZ)
                || !Bukkit.isOwnedByCurrentRegion(world, targetChunkX, targetChunkZ)) {
            // Keep spawn coordinates inside the shelf's own owned chunk while preserving outward velocity.
            x = pos.x() + 0.5 + front.stepX() * 0.45;
            z = pos.z() + 0.5 + front.stepZ() * 0.45;
        }
        return new Location(world, x, y, z);
    }

    private void dispenseItems(Item prototype, int totalCount) {
        if (super.blockEntity.world == null || ItemUtils.isEmpty(prototype) || totalCount <= 0) {
            return;
        }
        Location spawnLoc = dropToFront(prototype, totalCount);
        if (spawnLoc == null) {
            return;
        }
        BlockPos pos = super.blockEntity.pos;
        super.blockEntity.world.world().playSound(
                Vec3d.atCenterOf(pos), SOUND_DISPENSE, 1.0f, 1.0f, SoundSource.BLOCK);
        Particles.emit(super.blockEntity.world, Particle.CLOUD,
                spawnLoc.getX(), spawnLoc.getY(), spawnLoc.getZ(), 6, 0.12, 0.08, 0.12, 0.01, null);
    }

    private Location dropToFront(Item prototype, int totalCount) {
        if (!isShelfRegionReady() || ItemUtils.isEmpty(prototype) || totalCount <= 0) {
            return null;
        }
        World world = (World) super.blockEntity.world.world().platformWorld();
        BlockPos pos = super.blockEntity.pos;
        Direction front = facing();
        Location spawnLoc = frontSpawnLocation(world, pos, front);
        for (int count : KitchenShelfDispense.splitStackCounts(totalCount, prototype.maxStackSize())) {
            ItemStack bukkitStack = ItemStackUtils.getBukkitStack(prototype.copyWithCount(count));
            org.bukkit.entity.Item entity = world.dropItem(spawnLoc, bukkitStack);
            entity.setVelocity(new Vector(front.stepX() * 0.2, 0.15, front.stepZ() * 0.2));
        }
        return spawnLoc;
    }

    public void refresh() {
        this.element.refresh();
        TrackedPlayers.forEach(super.blockEntity, this.element::update);
        markChanged();
    }

    private void syncTicker() {
        if (this.dispenseDelay > 0 || (this.storedCount < CAPACITY && this.hasAdjacentContainer)) {
            this.ticker.wakeUp();
        } else {
            this.ticker.sleep();
        }
    }

    private void markChanged() {
        syncTicker();
        if (super.blockEntity.world != null) {
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
    }

    @Override
    public void onRemove() {
        if (this.removed) {
            return;
        }
        this.removed = true;
        Item itemToDrop = this.storedItem;
        int countToDrop = this.storedCount;
        this.storedCount = 0;
        this.storedItem = Item.empty();
        if (countToDrop > 0 && !itemToDrop.isEmpty()) {
            int maxStack = Math.max(1, itemToDrop.maxStackSize());
            int remaining = countToDrop;
            while (remaining > 0) {
                int dropCount = Math.min(remaining, maxStack);
                DropUtils.dropOnRemove(super.blockEntity, itemToDrop.copyWithCount(dropCount));
                remaining -= dropCount;
            }
        }
        super.onRemove();
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putInt(K_DATA_VERSION, VersionHelper.WORLD_VERSION);
        BlockEntityNbt.putItem(data, K_ITEM, this.storedCount > 0 ? this.storedItem.copyWithCount(1) : Item.empty());
        data.putInt(K_COUNT, this.storedCount);
        data.putBoolean(K_WAS_POWERED, this.wasPowered);
        if (this.sneakPlaced) {
            data.putBoolean(K_SNEAK_PLACED, true);
        }
        tag.put(DATA_KEY, data);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        this.storedItem = Item.empty();
        this.storedCount = 0;
        this.wasPowered = false;
        this.sneakPlaced = false;
        this.dispenseDelay = -1;
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data != null) {
            int version = BlockEntityNbt.dataVersion(data);
            Item loaded = BlockEntityNbt.getItem(data, K_ITEM, version);
            int count = Math.max(0, Math.min(CAPACITY, data.getInt(K_COUNT, 0)));
            if (!ItemUtils.isEmpty(loaded) && count > 0) {
                this.storedItem = loaded.copyWithCount(1);
                this.storedCount = count;
            }
            this.wasPowered = data.getBoolean(K_WAS_POWERED, false);
            this.sneakPlaced = data.getBoolean(K_SNEAK_PLACED, false);
        }
        this.element.refresh();
    }
}
