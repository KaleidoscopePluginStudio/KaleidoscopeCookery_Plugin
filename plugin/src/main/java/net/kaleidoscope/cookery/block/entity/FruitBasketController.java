package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.block.behavior.KitchenPort;
import net.kaleidoscope.cookery.block.behavior.FruitBasketBehavior;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.cookery.entity.cat.FruitBasketCatGoal;
import net.kaleidoscope.cookery.item.ItemMatch;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.lib.item.ContainerGuards;
import net.momirealms.craftengine.bukkit.item.DataComponentTypes;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.BlockStates;
import net.kaleidoscope.cookery.util.ChunkIndex;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.ListTag;
import net.momirealms.craftengine.libraries.nbt.Tag;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.component.ItemContainerContentsProxy;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

// 果篮方块实体 8 槽存物 放/取/破坏
public final class FruitBasketController extends BlockEntityController {
    private static final int SLOTS = 8;
    public static final int SLOT_COUNT = SLOTS;
    private static final Key FRUIT_BASKET_KEY = Key.of("kaleidoscopecookery:fruit_basket");
    private static final String DATA_KEY = "kaleidoscopecookery:fruit_basket";
    private static final String K_DATA_VERSION = "data_version";
    private static final String K_ITEMS = "items";
    private static final String K_SLOT = "slot";
    private static final String K_ITEM = "item";

    private final FruitBasketBehavior behavior;
    private final Item[] items = new Item[SLOTS];
    private final Item[] lastItems = new Item[SLOTS];
    private final FruitBasketElement element;
    private WorldPosition[] positions;
    private boolean positionsInitialized;
    private boolean creativeBreak;
    private boolean removed;
    private BasketPosition indexedPosition;

    public void markCreativeBreak() {
        this.creativeBreak = true;
    }

    private KitchenPort port;
    public KitchenPort automation() {
        if (port == null) port = new KitchenPort(this);
        return port;
    }

    public FruitBasketController(BlockEntity blockEntity, FruitBasketBehavior behavior) {
        super(blockEntity);
        this.behavior = behavior;
        Arrays.fill(this.items, Item.empty());
        Arrays.fill(this.lastItems, Item.empty());
        this.element = new FruitBasketElement(this);
    }

    @Override
    public boolean hasElement() {
        return true;
    }

    @Override
    public void gatherElements(Consumer<BlockEntityElement> consumer) {
        consumer.accept(this.element);
    }

    public Item[] items() {
        return this.items;
    }

    Item[] slotItems() {
        return this.items;
    }

    Item[] slotLastItems() {
        return this.lastItems;
    }

    private static final ChunkIndex<BasketPosition> INDEX = new ChunkIndex<>();
    public static final int SEARCH_RADIUS = 6;

    public static void forEachNear(World world, int blockX, int blockZ, Consumer<BasketPosition> action) {
        INDEX.forEach(world, blockX, blockZ, action);
    }

    void unregisterFromIndex() {
        if (this.indexedPosition != null) {
            INDEX.unregister(this.indexedPosition);
            this.indexedPosition = null;
        }
        this.positionsInitialized = false;
    }

    public static void clearIndex() {
        INDEX.clear();
    }

    public void ensurePositionsInitialized() {
        if (positionsInitialized || super.blockEntity.world == null) {
            return;
        }
        World world = (World) super.blockEntity.world.world().platformWorld();
        this.indexedPosition = new BasketPosition(
                super.blockEntity.pos.x, super.blockEntity.pos.y, super.blockEntity.pos.z);
        INDEX.register(this.indexedPosition, super.blockEntity::isValid, world,
                this.indexedPosition.x, this.indexedPosition.z, SEARCH_RADIUS);
        Direction facing = BlockStates.value(
                super.blockEntity.blockState,
                behavior.getFacingProperty(),
                Direction.SOUTH
        );
        int rotation = facing.data2d() * 90;
        Quaternionf facingRot = new Quaternionf().rotateY((float) Math.toRadians(-rotation));

        WorldPosition[] p = new WorldPosition[SLOTS];
        for (int i = 0; i < SLOTS; i++) {
            int row = i / 4;
            int col = i % 4;
            float localX = -0.4f + 0.15f * (col + 1);
            float localZ = -0.15f + 0.32f * row + (i % 2 == 0 ? -0.01f : 0.01f);
            Vector3f v = facingRot.transform(new Vector3f(localX, 0.3f, localZ));
            p[i] = new WorldPosition(super.blockEntity.world.world,
                    (float) (super.blockEntity.pos.x + 0.5 + v.x),
                    (float) (super.blockEntity.pos.y + v.y),
                    (float) (super.blockEntity.pos.z + 0.5 + v.z));
        }

        Quaternionf leftRot = new Quaternionf()
                .rotateY((float) Math.toRadians(-rotation - 90))
                .rotateX((float) Math.toRadians(30));

        this.positions = p;
        this.element.configure(p, leftRot);
        for (int i = 0; i < SLOTS; i++) {
            this.element.refreshItem(i, items[i]);
        }
        this.positionsInitialized = true;
    }

    // 放入 先合并到相同物品 再填空槽
    public int putOn(Item held) {
        int placed=insert(items,held);
        if(placed>0)refresh();
        return placed;
    }

    private static int insert(Item[] items,Item held) {
        if (held.isEmpty() || ContainerGuards.isNestedContainer(held) || ItemMatch.is(held, FRUIT_BASKET_KEY)) {
            return 0;
        }
        int remaining = held.count();
        int placed = 0;
        for (int i = 0; i < SLOTS && remaining > 0; i++) {
            if (!items[i].isEmpty() && items[i].isSimilar(held)) {
                int room = items[i].maxStackSize() - items[i].count();
                if (room > 0) {
                    int move = Math.min(room, remaining);
                    items[i] = items[i].copyWithCount(items[i].count() + move);
                    remaining -= move;
                    placed += move;
                }
            }
        }
        for (int i = 0; i < SLOTS && remaining > 0; i++) {
            if (items[i].isEmpty()) {
                int move = Math.min(held.maxStackSize(), remaining);
                items[i] = held.copyWithCount(move);
                remaining -= move;
                placed += move;
            }
        }
        return placed;
    }

    public boolean transferLunchBag(Item bag) {
        if(!blockEntity.isValid()||!org.bukkit.Bukkit.isOwnedByCurrentRegion(new org.bukkit.Location((World)blockEntity.world.world().platformWorld(),blockEntity.pos.x(),blockEntity.pos.y(),blockEntity.pos.z())))return false;
        if(bag.count()!=1||!net.kaleidoscope.cookery.item.LunchBagContents.isLunchBag(bag))return false;
        Item nextBag=bag.copy();var contents=net.kaleidoscope.cookery.item.LunchBagContents.read(nextBag);
        if(contents.size()>net.kaleidoscope.cookery.item.LunchBagContents.MAX_SLOTS||contents.stream().anyMatch(item->item.count()>item.maxStackSize()))return false;
        Item[] next=Arrays.stream(items).map(Item::copy).toArray(Item[]::new);int moved=0;
        boolean empty=Arrays.stream(items).allMatch(Item::isEmpty);
        if(empty) {
            for(Item item:contents)if(net.kaleidoscope.cookery.item.LunchBagContents.canAdd(item)) {
                int count=insert(next,item);item.shrink(count);moved+=count;
            }
            net.kaleidoscope.cookery.item.LunchBagContents.write(nextBag,contents);
        }else {
            for(Item item:next) {
                int count=net.kaleidoscope.cookery.item.LunchBagContents.add(nextBag,item);item.shrink(count);moved+=count;
            }
        }
        if(moved==0)return false;
        bag.setExactComponent(DataComponentTypes.BUNDLE_CONTENTS,nextBag.getExactComponent(DataComponentTypes.BUNDLE_CONTENTS));
        System.arraycopy(next,0,items,0,SLOTS);refresh();return true;
    }

    // 取出最后放入的 后放先出
    public Item takeOut() {
        for (int i = SLOTS - 1; i >= 0; i--) {
            if (!items[i].isEmpty()) {
                Item taken = items[i];
                items[i] = Item.empty();
                refresh();
                return taken;
            }
        }
        return Item.empty();
    }

    /** Returns total number of slots in this fruit basket. */
    public int slotCount() {
        return SLOTS;
    }

    /** Returns whether all slots in this basket are empty. */
    public boolean isEmpty() {
        for (Item item : this.items) {
            if (!item.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** Returns whether every slot is non-empty and at max stack size. */
    public boolean isFull() {
        for (Item item : this.items) {
            if (item.isEmpty() || item.count() < item.maxStackSize()) {
                return false;
            }
        }
        return true;
    }

    /** Returns a defensive copy of the item in {@code slot}, or {@link Item#empty()} if out of bounds/empty. */
    public Item getSlot(int slot) {
        if (slot < 0 || slot >= SLOTS || this.items[slot].isEmpty()) {
            return Item.empty();
        }
        return this.items[slot].copy();
    }

    /** Returns an immutable snapshot of defensive copies of all 8 slots. */
    public List<Item> snapshotSlots() {
        List<Item> out = new ArrayList<>(SLOTS);
        for (Item item : this.items) {
            out.add(item.isEmpty() ? Item.empty() : item.copy());
        }
        return List.copyOf(out);
    }

    /** Inserts as many items as fit (merging similar stacks first, then empty slots) and refreshes displays. */
    public int insertItem(Item item) {
        if (!isOwnedByRegion() || ItemUtils.isEmpty(item)) {
            return 0;
        }
        return putOn(item);
    }

    /** Region-local, one-shot transaction. Stage both directions without changing a live slot or display. */
    public final class Batch {
        private final List<Item> before = snapshotSlots();
        // insert() replaces, never mutates, occupied stacks. Keep the initial copies for the stale check.
        private final Item[] next = before.toArray(Item[]::new);
        private boolean committed;
        private boolean changed;

        private Batch() { }

        public int insert(Item stack) {
            int moved = FruitBasketController.insert(next, stack);
            changed |= moved > 0;
            return moved;
        }

        public Item get(int slot) {
            return next[slot].isEmpty() ? Item.empty() : next[slot].copy();
        }

        public void take(int slot, int count) {
            Item stack = next[slot];
            if (count <= 0 || count > stack.count()) throw new IllegalArgumentException("Invalid basket debit");
            next[slot] = count == stack.count() ? Item.empty() : stack.copyWithCount(stack.count() - count);
            changed = true;
        }

        public boolean ready() {
            if (!changed || committed || removed || !isOwnedByRegion()) return false;
            for (int i = 0; i < SLOTS; i++) {
                Item expected = before.get(i), actual = items[i];
                if (expected.isEmpty() ? !actual.isEmpty() : actual.isEmpty()
                        || expected.count() != actual.count() || !expected.isSimilar(actual)) return false;
            }
            return true;
        }

        public boolean commit() {
            if (!ready()) return false;
            committed = true;
            System.arraycopy(next, 0, items, 0, SLOTS);
            refresh();
            return true;
        }
    }

    public Batch beginBatch() {
        return !removed && isOwnedByRegion() ? new Batch() : null;
    }

    /** Extracts up to {@code maxAmount} items from {@code slot} and refreshes displays. */
    public Item extractSlot(int slot, int maxAmount) {
        if (!isOwnedByRegion() || slot < 0 || slot >= SLOTS || maxAmount <= 0 || this.items[slot].isEmpty()) {
            return Item.empty();
        }
        Item current = this.items[slot];
        int take = Math.min(maxAmount, current.count());
        Item taken = current.copyWithCount(take);
        int remaining = current.count() - take;
        this.items[slot] = remaining <= 0 ? Item.empty() : current.copyWithCount(remaining);
        refresh();
        return taken;
    }

    /** Replaces the contents of {@code slot} with a copy of {@code item} (or empty) and refreshes displays. */
    public boolean setSlot(int slot, Item item) {
        if (!isOwnedByRegion() || slot < 0 || slot >= SLOTS) {
            return false;
        }
        this.items[slot] = ItemUtils.isEmpty(item) ? Item.empty() : item.copy();
        refresh();
        return true;
    }

    /** Refreshes displayed items and marks this block entity dirty on the owning region thread. */
    public void refreshDisplay() {
        if (isOwnedByRegion()) {
            refresh();
        }
    }

    private boolean isOwnedByRegion() {
        if (!super.blockEntity.isValid() || super.blockEntity.world == null) {
            return false;
        }
        World world = (World) super.blockEntity.world.world().platformWorld();
        return org.bukkit.Bukkit.isOwnedByCurrentRegion(world, super.blockEntity.pos.x() >> 4, super.blockEntity.pos.z() >> 4);
    }

    private void refresh() {
        ensurePositionsInitialized();
        for (int i = 0; i < SLOTS; i++) {
            if (items[i].isSimilar(lastItems[i])) {
                continue;
            }
            element.refreshItem(i, items[i]);
            int slot = i;
            if (lastItems[i].isEmpty()) {
                TrackedPlayers.forEach(super.blockEntity, p -> element.showSlot(p, slot));
            } else if (items[i].isEmpty()) {
                TrackedPlayers.forEach(super.blockEntity, p -> element.removeSlot(p, slot));
            } else {
                TrackedPlayers.forEach(super.blockEntity, p -> element.metaSlot(p, slot));
            }
        }
        if (super.blockEntity.world != null) {
            KitchenPort.notifyComparators(this);
            super.blockEntity.world.blockEntityChanged(super.blockEntity.pos);
        }
        System.arraycopy(items, 0, lastItems, 0, SLOTS);
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putInt(K_DATA_VERSION, VersionHelper.WORLD_VERSION);
        data.put(K_ITEMS, BlockEntityNbt.saveItems(items));
        tag.put(DATA_KEY, data);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        Arrays.fill(items, Item.empty());
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data != null) {
            BlockEntityNbt.loadItems(data.getList(K_ITEMS), BlockEntityNbt.dataVersion(data), items);
        }
        for (int i = 0; i < SLOTS; i++) {
            element.refreshItem(i, items[i]);
        }
        System.arraycopy(items, 0, lastItems, 0, SLOTS);
    }

    @Override
    public void loadCustomDataFromItem(Item item) {
        Arrays.fill(items, Item.empty());
        Tag container = item.getComponentAsSparrowTag(DataComponentTypes.CONTAINER);
        if (container instanceof ListTag list) {
            int version = Config.itemDataFixerUpperFallbackVersion();
            for (Tag entry : list) {
                if (!(entry instanceof CompoundTag c)) {
                    continue;
                }
                int slot = c.getInt(K_SLOT, -1);
                Tag itemTag = c.get(K_ITEM);
                if (slot < 0 || slot >= SLOTS || itemTag == null) {
                    continue;
                }
                Object nms = ItemStackUtils.parseMinecraftItem(itemTag, version);
                if (nms != null) {
                    items[slot] = ItemStackUtils.wrap(nms);
                }
            }
        }
        ensurePositionsInitialized();
        for (int i = 0; i < SLOTS; i++) {
            element.refreshItem(i, items[i]);
            if (!items[i].isEmpty()) {
                int slot = i;
                TrackedPlayers.forEach(super.blockEntity, p -> element.showSlot(p, slot));
            }
        }
        System.arraycopy(items, 0, lastItems, 0, SLOTS);
    }

    @Override
    public void onRemove() {
        if (this.removed) {
            return;
        }
        this.removed = true;
        unregisterFromIndex();
        if (super.blockEntity.world != null) {
            FruitBasketCatGoal.releaseClaim(super.blockEntity.world.world().uuid(),
                    super.blockEntity.pos.x, super.blockEntity.pos.y, super.blockEntity.pos.z);
        }
        Item[] snapshot = Arrays.copyOf(items, SLOTS);
        Arrays.fill(items, Item.empty());
        if (creativeBreak) {
            for (Item item : snapshot) {
                if (!item.isEmpty()) {
                    DropUtils.dropOnRemove(super.blockEntity, item);
                }
            }
        } else {
            Key key = super.blockEntity.blockState.owner().value().id();
            Item basket = InventoryUtils.createOrEmpty(key);
            if (!ItemUtils.isEmpty(basket)) {
                List<Object> nmsItems = new ArrayList<>(SLOTS);
                for (Item item : snapshot) {
                    nmsItems.add(item.isEmpty() ? ItemStackProxy.EMPTY : item.minecraftItem());
                }
                basket.setExactComponent(DataComponentTypes.CONTAINER, ItemContainerContentsProxy.INSTANCE.fromItems(nmsItems));
                DropUtils.dropOnRemove(super.blockEntity, basket);
            }
        }
        super.onRemove();
    }

    public static final class BasketPosition {
        private final int x;
        private final int y;
        private final int z;

        private BasketPosition(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public int x() {
            return this.x;
        }

        public int y() {
            return this.y;
        }

        public int z() {
            return this.z;
        }
    }
}
