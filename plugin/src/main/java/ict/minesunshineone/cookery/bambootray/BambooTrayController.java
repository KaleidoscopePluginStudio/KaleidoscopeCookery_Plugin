package ict.minesunshineone.cookery.bambootray;

import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.recipe.DeviceCrafting;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.world.BukkitContainer;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.block.entity.tick.SleepingBlockEntityTicker;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.WorldlyContainer;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.inventory.CraftInventoryProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static ict.minesunshineone.cookery.bambootray.BambooTrayRules.Stage;

final class BambooTrayController extends BlockEntityController implements InventoryHolder {
    private static final String DATA="kaleidoscopecookery:bamboo_tray";
    private static final long SNAPSHOT_TTL_NANOS = 1_000_000_000L;
    private static final int SNAPSHOT_PRUNE_THRESHOLD = 64;
    private static final ConcurrentHashMap<PosKey, RemovedSnapshot> REMOVED = new ConcurrentHashMap<>();

    private record PosKey(UUID world, int x, int y, int z) { }

    private static final class RemovedSnapshot {
        final Item[] slots;
        final long createdNanos;
        int claimedMask;

        RemovedSnapshot(Item[] slots, long createdNanos) {
            this.slots = slots;
            this.createdNanos = createdNanos;
        }

        synchronized Item claim(int slot) {
            if (slot < 0 || slot >= slots.length || (claimedMask & (1 << slot)) != 0) {
                return Item.empty();
            }
            claimedMask |= (1 << slot);
            Item item = slots[slot];
            slots[slot] = Item.empty();
            return item == null ? Item.empty() : item;
        }

        synchronized boolean allClaimed() {
            return claimedMask == ((1 << slots.length) - 1);
        }
    }

    static Item claimRemovedSlot(World world, int x, int y, int z, int slot) {
        if (world == null) {
            return Item.empty();
        }
        PosKey key = new PosKey(world.getUID(), x, y, z);
        RemovedSnapshot snap = REMOVED.get(key);
        if (snap == null) {
            return Item.empty();
        }
        if ((System.nanoTime() - snap.createdNanos) > SNAPSHOT_TTL_NANOS) {
            REMOVED.remove(key, snap);
            return Item.empty();
        }
        Item claimed = snap.claim(slot);
        if (snap.allClaimed()) {
            REMOVED.remove(key, snap);
        }
        return claimed;
    }

    private final Item[] items={Item.empty(),Item.empty(),Item.empty(),Item.empty()};
    private final int[] ticks=new int[BambooTrayRules.SLOT_COUNT];
    private final Stage[] stages={Stage.NONE,Stage.NONE,Stage.NONE,Stage.NONE};
    private final BambooTrayElement element;
    private final Object container;
    private final Inventory inventory;
    private final SleepingBlockEntityTicker<BambooTrayController> ticker =
            new SleepingBlockEntityTicker<>((level, pos, state, controller) -> controller.tick());
    private boolean unavailable;
    private boolean removed;

    BambooTrayController(BlockEntity entity) {
        super(entity); element=new BambooTrayElement(this);
        container=CraftEngine.instance().platform().createContainer(new TrayInventory());
        inventory=CraftInventoryProxy.INSTANCE.newInstance(container);
    }
    private World world(){return (World)blockEntity.world.world().platformWorld();}
    Location location(){var p=blockEntity.pos;return new Location(world(),p.x(),p.y(),p.z());}
    private boolean owned(){return !unavailable && blockEntity.world!=null && Bukkit.isOwnedByCurrentRegion(world(), blockEntity.pos.x() >> 4, blockEntity.pos.z() >> 4);}
    Object container(){return owned()?container:null;}
    @Override public Inventory getInventory(){return inventory;}
    Item item(int slot){return items[slot];}
    private boolean empty(){
        for (Item item : items) if (!item.isEmpty()) return false;
        return true;
    }
    private void syncTicker() {
        // The tray table is fixed. Display-only cargo never needs a weather or dripstone query.
        for (int s = 0; s < items.length; s++) {
            if (items[s].isEmpty()) continue;
            var id = items[s].id();
            if (ticks[s] > 0 || BambooTrayRecipes.find(Stage.DRYING, id) != null
                    || BambooTrayRecipes.find(Stage.WETTING, id) != null) {
                ticker.wakeUp();
                return;
            }
        }
        ticker.sleep();
    }
    private static boolean same(Item a,Item b){return !a.isEmpty()&&!b.isEmpty()&&ItemStackUtils.getBukkitStack(a).isSimilar(ItemStackUtils.getBukkitStack(b));}
    private void reset(int slot){stages[slot]=Stage.NONE;ticks[slot]=0;}
    private void changed(boolean render){
        if (render) syncTicker();
        blockEntity.world.blockEntityChanged(blockEntity.pos);
        if(render){element.refresh();TrackedPlayers.forEach(blockEntity,element::update);}
    }
    private int capacity(int s,Item item){
        if(item.isEmpty())return 0;
        Item old=items[s];
        if(old.isEmpty())return item.maxStackSize();
        if(stages[s]!=Stage.NONE||!same(old,item))return 0;
        return Math.max(0,old.maxStackSize()-old.count());
    }
    int put(int s,Item item){
        if(!owned())return 0;
        int n=Math.min(capacity(s,item),item.count());if(n==0)return 0;
        if(items[s].isEmpty()){items[s]=item.copyWithCount(n);reset(s);}
        else items[s].grow(n);
        changed(true);return n;
    }
    Item take(int slot,int n){
        if(!owned()||items[slot].isEmpty()||n<=0)return Item.empty();
        Item old=items[slot];int amount=Math.min(n,old.count());Item removed=old.copyWithCount(amount);
        if(amount==old.count()){items[slot]=Item.empty();reset(slot);}else old.shrink(amount);
        changed(true);return removed;
    }
    @Override public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world,ImmutableBlockState state){
        return createTickerHelper(ticker);
    }
    private void tick(){
        if(!owned())return;
        var p=blockEntity.pos;
        if(!BambooTrayRules.due(world().getGameTime(),p.x(),p.y(),p.z()))return;
        Stage mode=BambooTrayWeather.at(blockEntity.world.world(),p);if(mode==Stage.NONE)return;
        boolean dirty=false,render=false;
        for(int s=0;s<items.length;s++){
            Item before=items[s];if(before.isEmpty()||mode==stages[s])continue;
            var recipe=BambooTrayRecipes.find(mode,before.id());
            // The fixed tray table has no recipe IDs. Pause instead of resetting progress or removing cargo.
            if (recipe != null && !DeviceCrafting.allowedResult(recipe.output())) continue;
            var result=BambooTrayRules.advance(stages[s],ticks[s],mode,recipe==null?0:recipe.duration());
            if(result.converted()){
                var output=InventoryUtils.createOrEmpty(recipe.output());
                if(output.isEmpty())continue; // leave the original stack intact if a pack's output failed to load
                items[s]=output.copyWithCount(BambooTrayRules.batchCount(before.count(),recipe.count(),output.maxStackSize()));render=true;
            }
            if(stages[s]!=result.completion()||ticks[s]!=result.ticks()){stages[s]=result.completion();ticks[s]=result.ticks();dirty=true;}
        }
        if(dirty||render)changed(render);
    }
    @Override public void saveCustomData(CompoundTag tag){
        var data=BlockEntityNbt.newData(); data.put("slots",BlockEntityNbt.saveSlots(items));
        for(int i=0;i<items.length;i++){data.putInt("progress"+i,ticks[i]); data.putString("completion"+i,stages[i].name());}
        tag.put(DATA,data);
    }
    @Override public void loadCustomData(CompoundTag tag){
        var data=tag.getCompound(DATA);if(data==null)return;
        BlockEntityNbt.loadSlots(data.getList("slots"),BlockEntityNbt.dataVersion(data),items);
        for(int i=0;i<items.length;i++){
            reset(i);if(items[i].isEmpty())continue;
            ticks[i]=Math.max(0,data.getInt("progress"+i,0));
            try{stages[i]=Stage.valueOf(data.getString("completion"+i,"NONE"));}catch(IllegalArgumentException ignored){stages[i]=Stage.NONE;}
        }
    }
    @Override public boolean hasElement(){return true;}
    @Override public void gatherElements(Consumer<BlockEntityElement> accept){accept.accept(element);}
    @Override public void onLoad(){
        unavailable=false;
        if (blockEntity.world != null) {
            BlockPos p = blockEntity.pos;
            REMOVED.remove(new PosKey(world().getUID(), p.x(), p.y(), p.z()));
        }
        syncTicker();
    }
    @Override public void onUnload(){unavailable=true;}
    @Override public void onRemove(){
        if (this.removed) {
            return;
        }
        this.removed = true;
        this.unavailable = true;
        Item[] snapshot = new Item[items.length];
        boolean any = false;
        for (int i = 0; i < items.length; i++) {
            if (!items[i].isEmpty()) {
                snapshot[i] = items[i].copy();
                items[i] = Item.empty();
                any = true;
            } else {
                snapshot[i] = Item.empty();
            }
            reset(i);
        }
        if (any && blockEntity.world != null) {
            World w = world();
            BlockPos p = blockEntity.pos;
            PosKey key = new PosKey(w.getUID(), p.x(), p.y(), p.z());
            long now = System.nanoTime();
            if (REMOVED.size() >= SNAPSHOT_PRUNE_THRESHOLD) {
                REMOVED.entrySet().removeIf(e -> (now - e.getValue().createdNanos) > SNAPSHOT_TTL_NANOS);
            }
            RemovedSnapshot receipt = new RemovedSnapshot(snapshot, now);
            REMOVED.put(key, receipt);
            var plugin = KaleidoscopeCookeryPlugin.instance();
            if (plugin != null && plugin.isEnabled()) {
                Location at = new Location(w, p.x(), p.y(), p.z());
                try {
                    Bukkit.getRegionScheduler().runDelayed(plugin, at, task -> REMOVED.remove(key, receipt), 1L);
                } catch (RuntimeException ignored) {
                }
            }
        }
        super.onRemove();
    }

    private record NativeReturn(Item original, Stage stage, int progress, long tick) { }

    private final class TrayInventory implements BukkitContainer, WorldlyContainer {
        private final NativeReturn[] nativeReturns=new NativeReturn[4];
        private boolean valid(int n){return n>=0&&n<items.length&&owned();}
        @Override public int containerSize(){return items.length;}
        @Override public boolean isEmpty(){return !owned()||empty();}
        @Override public Item getItem(int slot){return valid(slot)?items[slot]:Item.empty();}
        @Override public Item removeItem(int slot,int n){
            if(!valid(slot))return Item.empty();
            Item before=items[slot];
            nativeReturns[slot]=!before.isEmpty() && stages[slot]!=Stage.NONE && n>=before.count()
                    ?new NativeReturn(before.copy(),stages[slot],ticks[slot],world().getGameTime()):null;
            return take(slot,n);
        }
        @Override public Item removeItemNoUpdate(int slot){return valid(slot)?take(slot,items[slot].count()):Item.empty();}
        @Override public void setItem(int slot,Item item){
            if(!valid(slot))return;
            var rollback=nativeReturns[slot];nativeReturns[slot]=null;
            boolean sameComponents=same(items[slot],item);
            if(rollback!=null && items[slot].isEmpty() && same(rollback.original(),item)
                    && BambooTrayRules.restoresNativeLastItem(rollback.tick(),world().getGameTime(),rollback.original().count(),item.count())){
                // A full/cancelled destination returned the last completed item in the same native transfer.
                stages[slot]=rollback.stage();ticks[slot]=rollback.progress();
            }else if(item.isEmpty()||!sameComponents){
                reset(slot);
            }
            // Paper replaces the source stack after a successful partial pull. Completed stacks cannot
            // receive inserts, so a nonempty same-component replacement is the native remainder.
            items[slot]=item;changed(true);
        }
        @Override public int maxStackSize(){return 64;}
        @Override public void setMaxStackSize(int ignored){}
        @Override public void setChanged(){if(owned()){Arrays.fill(nativeReturns,null);changed(true);}}
        @Override public boolean stillValid(Player player){return owned()&&blockEntity.isValid();}
        @Override public void clearContent(){if(owned()){Arrays.fill(nativeReturns,null);for(int i=0;i<items.length;i++){items[i]=Item.empty();reset(i);}changed(true);}}
        @Override public List<Item> contents(){return List.of(getItem(0),getItem(1),getItem(2),getItem(3));}
        @Override public WorldPosition position(){var p=blockEntity.pos;return blockEntity.world==null?null:new WorldPosition(blockEntity.world.world(),p.x(),p.y(),p.z());}
        @Override public int[] getSlotsForFace(Direction facing){return owned()?new int[]{0,1,2,3}:new int[0];}
        @Override public boolean canPlaceItem(int slot,Item value){return valid(slot)&&capacity(slot,value)>0;}
        @Override public boolean canPlaceItemThroughFace(int slot,Item value,Direction side){return side!=Direction.DOWN&&canPlaceItem(slot,value);}
        @Override public boolean canTakeItemThroughFace(int slot,Item value,Direction side){return valid(slot)&&side==Direction.DOWN&&stages[slot]!=Stage.NONE;}
        @Override public void onOpen(HumanEntity player){}
        @Override public void onClose(HumanEntity player){}
        @Override public List<HumanEntity> getViewers(){return List.of();}
        @Override public InventoryHolder getOwner(){return BambooTrayController.this;}
    }
}
