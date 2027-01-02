package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.recipe.StationRecipe;
import net.kaleidoscope.lib.util.PreparedPlayerOutput;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.block.entity.tick.SleepingBlockEntityTicker;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Base CraftEngine BlockEntityController for recipe-driven workstations with transactional item transfers.
 */
public class WorkstationController extends BlockEntityController {
    protected final AddonPlugin plugin;
    protected final String station;
    protected final List<ItemStack> inputs = new ArrayList<>();
    protected final List<ItemStack> outputs = new ArrayList<>();
    protected ItemStack pending;
    protected ItemStack remainder;
    protected int remaining;
    private final int chunkX;
    private final int chunkZ;
    private int tickCounter;
    private boolean delivering;
    private boolean removed;
    private boolean suppressDrops;
    private long revision;
    private final SleepingBlockEntityTicker<WorkstationController> ticker =
            new SleepingBlockEntityTicker<>((level, pos, block, controller) -> controller.tick());

    public WorkstationController(BlockEntity entity, AddonPlugin plugin, String station) {
        super(entity);
        this.plugin = plugin;
        this.station = station;
        this.chunkX = entity.pos.x() >> 4;
        this.chunkZ = entity.pos.z() >> 4;
    }

    public InteractionResult use(Player player) {
        interact(player);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    public void interact(Player player) {
        if (this.delivering || this.removed || player == null || player.getGameMode() == GameMode.SPECTATOR
                || !sourceOwned() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand().clone();
        if (held.isEmpty()) {
            if (!this.outputs.isEmpty()) {
                returnItems(player, this.outputs, this.outputs.size());
            } else if (this.pending != null) {
                message(player, LibLang.text(player, "workstation.processing", (this.remaining + 19) / 20));
            } else if (player.isSneaking()) {
                if (!begin()) {
                    if (returnItems(player, this.inputs, this.inputs.size())) {
                        message(player, LibLang.text(player, "workstation.mismatch", this.plugin.commandName(), this.station));
                    }
                } else {
                    message(player, LibLang.text(player, "workstation.started"));
                }
            } else {
                message(player, LibLang.text(player, "workstation.loaded_hint", this.inputs.size()));
            }
        } else {
            ItemStack added = prepareInsertion(held);
            if (added == null) {
                message(player, LibLang.text(player, "workstation.busy_or_rejected"));
                return;
            }
            List<ItemStack> before = copyItems(this.inputs);
            ItemStack remainingStack = player.getGameMode() == GameMode.CREATIVE
                    ? held
                    : held.asQuantity(held.getAmount() - 1);
            boolean placed = replaceHand(
                    player, EquipmentSlot.HAND, held, remainingStack,
                    () -> this.pending == null && this.outputs.isEmpty() && before.equals(this.inputs)
                            && this.blockEntity.world.getBlockEntityAtIfLoaded(this.blockEntity.pos, false) == this.blockEntity
                            && this.blockEntity.world.getBlockStateAtIfLoaded(this.blockEntity.pos) == this.blockEntity.blockState,
                    () -> {
                        this.inputs.add(added);
                        return true;
                    });
            if (placed) {
                message(player, LibLang.text(player, "workstation.loaded", this.inputs.size()));
            }
        }
    }

    public boolean insert(ItemStack item) {
        if (this.removed || !sourceOwned()) {
            return false;
        }
        ItemStack prepared = prepareInsertion(item);
        if (prepared == null) {
            return false;
        }
        this.inputs.add(prepared);
        changed();
        return true;
    }

    protected ItemStack prepareInsertion(ItemStack item) {
        if (this.delivering || this.pending != null || !this.outputs.isEmpty() || this.inputs.size() >= 16
                || item == null || item.isEmpty() || !this.plugin.recipes().accepts(this.station, Items.id(item))) {
            return null;
        }
        return item.asOne();
    }

    public boolean begin() {
        if (this.delivering || this.pending != null || !this.outputs.isEmpty()) {
            return false;
        }
        if (this.inputs.isEmpty()) return false;
        var recipes = this.plugin.recipes();
        StationRecipe recipe = this.inputs.size() == 1
                ? recipes.matchSingle(this.station, Items.id(this.inputs.getFirst()))
                : recipes.match(this.station, this.inputs.stream().map(Items::id).toList());
        if (recipe == null) {
            return false;
        }
        ItemStack result = Items.create(recipe.result(), recipe.count());
        ItemStack extra = recipe.remainder().isEmpty() ? null : Items.create(recipe.remainder(), 1);
        if (result == null || (!recipe.remainder().isEmpty() && extra == null)) {
            return false;
        }
        this.pending = result;
        this.remainder = extra;
        this.remaining = recipe.ticks();
        wakeTicker();
        changed();
        return true;
    }

    protected final void wakeTicker() {
        this.ticker.wakeUp();
    }

    protected final void sleepTicker() {
        this.ticker.sleep();
    }

    public void tick() {
        if (this.pending == null || this.delivering || !this.plugin.isEnabled()) {
            if (this.pending == null && getClass() == WorkstationController.class) {
                this.ticker.sleep();
            }
            return;
        }
        this.remaining--;
        if (this.remaining <= 0) {
            finish();
        } else if (++this.tickCounter >= 20) {
            this.tickCounter = 0;
            changed();
        }
    }

    protected final boolean isIdle() {
        return this.pending == null && this.inputs.isEmpty() && this.outputs.isEmpty();
    }

    protected void finish() {
        this.outputs.add(this.pending);
        if (this.remainder != null) {
            this.outputs.add(this.remainder);
        }
        this.inputs.clear();
        this.pending = null;
        this.remainder = null;
        this.remaining = 0;
        changed();
    }

    protected final void changed() {
        this.revision++;
        if (this.blockEntity.world != null) {
            this.blockEntity.world.blockEntityChanged(this.blockEntity.pos);
        }
        processChanged();
    }

    protected void processChanged() { }

    protected final boolean delivering() {
        return this.delivering;
    }

    protected final boolean sourceOwned() {
        if (this.blockEntity.world == null || !this.blockEntity.isValid() || !this.plugin.isEnabled()) {
            return false;
        }
        World world = (World) this.blockEntity.world.world().platformWorld();
        return world.isChunkLoaded(this.chunkX, this.chunkZ)
                && Bukkit.isOwnedByCurrentRegion(world, this.chunkX, this.chunkZ);
    }

    private boolean claimAllowed(Player player, boolean breaking) {
        if (!sourceOwned() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return false;
        }
        World world = (World) this.blockEntity.world.world().platformWorld();
        Location location = new Location(world, this.blockEntity.pos.x() + 0.5, this.blockEntity.pos.y() + 0.5, this.blockEntity.pos.z() + 0.5);
        if (player.getWorld() != world || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, location)) {
            return false;
        }
        if (!sourceOwned() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return false;
        }
        if (breaking && !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.BREAK, location)) {
            return false;
        }
        return sourceOwned() && Bukkit.isOwnedByCurrentRegion(player);
    }

    protected static List<ItemStack> copyItems(List<ItemStack> items) {
        return items.stream().map(ItemStack::clone).toList();
    }

    protected final boolean returnItems(Player player, List<ItemStack> source, int count) {
        List<ItemStack> before = copyItems(source);
        if (count < 0 || count > before.size()) {
            throw new IllegalArgumentException("Invalid workstation return count");
        }
        return claim(player, before.subList(0, count),
                () -> PreparedPlayerOutput.same(before, source),
                () -> source.subList(0, count).clear());
    }

    protected final boolean claim(Player player, List<ItemStack> rewards, BooleanSupplier valid, Runnable remove) {
        return transfer(player, rewards, null, false, false, valid, () -> {
            remove.run();
            return true;
        });
    }

    protected final boolean claimConfirmed(Player player, List<ItemStack> rewards, BooleanSupplier valid, BooleanSupplier remove) {
        return transfer(player, rewards, null, false, false, valid, remove);
    }

    protected final boolean exchange(Player player, EquipmentSlot hand, ItemStack reward, BooleanSupplier valid, Runnable remove) {
        return transfer(player, List.of(reward), hand, false, false, valid, () -> {
            remove.run();
            return true;
        });
    }

    /** Like exchange, but a stale source may veto the commit and roll the inventory back. */
    protected final boolean exchangeConfirmed(Player player, EquipmentSlot hand, ItemStack reward,
                                              BooleanSupplier valid, BooleanSupplier commit) {
        return transfer(player, List.of(reward), hand, false, false, valid, commit);
    }

    protected final boolean consume(Player player, EquipmentSlot hand, List<ItemStack> rewards, BooleanSupplier valid, Runnable remove) {
        return transfer(player, rewards, hand, true, false, valid, () -> {
            remove.run();
            return true;
        });
    }

    protected final boolean take(Player player, List<ItemStack> rewards, BooleanSupplier valid, BooleanSupplier remove) {
        return transfer(player, rewards, null, false, true, valid, remove);
    }

    private boolean transfer(Player player, List<ItemStack> rewards, EquipmentSlot hand,
                             boolean consumeCreative, boolean breaking, BooleanSupplier valid, BooleanSupplier remove) {
        return transfer(player, breaking, valid, remove, (allowed, commit) -> {
            if (hand == null) {
                return PreparedPlayerOutput.claim(player, rewards, this.plugin, allowed, commit);
            }
            if (consumeCreative) {
                return PreparedPlayerOutput.consume(player, hand, rewards, this.plugin, allowed, commit);
            }
            return PreparedPlayerOutput.exchange(player, hand, rewards.getFirst(), this.plugin, allowed, commit);
        });
    }

    protected final boolean replaceHand(Player player, EquipmentSlot hand, ItemStack before, ItemStack after,
                                        BooleanSupplier valid, BooleanSupplier remove) {
        return transfer(player, false, valid, remove, (allowed, commit) ->
                PreparedPlayerOutput.replaceHand(player, hand, before, after, List.of(), this.plugin, allowed, commit));
    }

    private boolean transfer(Player player, boolean breaking, BooleanSupplier valid, BooleanSupplier remove,
                             BiFunction<BooleanSupplier, BooleanSupplier, Boolean> publish) {
        if (this.delivering || !sourceOwned()) {
            return false;
        }
        this.delivering = true;
        long version = this.revision;
        CEWorld world = this.blockEntity.world;
        ImmutableBlockState state = this.blockEntity.blockState;
        BooleanSupplier same = () -> sourceOwned()
                && this.revision == version
                && this.blockEntity.world == world
                && this.blockEntity.blockState == state
                && valid.getAsBoolean();
        BooleanSupplier commit = () -> same.getAsBoolean() && remove.getAsBoolean();
        BooleanSupplier allowed = () -> claimAllowed(player, breaking) && same.getAsBoolean();
        try {
            boolean done = publish.apply(allowed, commit);
            if (done && this.blockEntity.isValid()) {
                changed();
            }
            return done;
        } finally {
            this.delivering = false;
        }
    }

    protected final void message(Player player, String text) {
        player.sendActionBar(Component.text(text));
    }

    public List<ItemStack> contents() {
        return this.inputs.isEmpty() ? List.of() : List.copyOf(this.inputs);
    }

    public List<ItemStack> results() {
        return this.outputs.isEmpty() ? List.of() : List.copyOf(this.outputs);
    }

    public int remainingTicks() {
        return this.remaining;
    }

    @Override
    public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world, ImmutableBlockState state) {
        if (this.pending == null && getClass() == WorkstationController.class) {
            this.ticker.sleep();
        }
        return createTickerHelper(this.ticker);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.pending != null || getClass() != WorkstationController.class) {
            this.ticker.wakeUp();
        } else {
            this.ticker.sleep();
        }
    }

    public void suppressDrops() {
        this.suppressDrops = true;
    }

    @Override
    public void onRemove() {
        if (this.removed) {
            return;
        }
        this.removed = true;
        this.revision++;
        List<ItemStack> toDrop = null;
        if (!this.suppressDrops && (!this.inputs.isEmpty() || !this.outputs.isEmpty())) {
            toDrop = new ArrayList<>(this.inputs.size() + this.outputs.size());
            toDrop.addAll(this.inputs);
            toDrop.addAll(this.outputs);
        }
        this.inputs.clear();
        this.outputs.clear();
        this.pending = null;
        this.remainder = null;
        this.remaining = 0;
        if (toDrop == null || this.blockEntity.world == null) {
            return;
        }
        World world = (World) this.blockEntity.world.world().platformWorld();
        if (GameRuleCompat.blockDrops(world)) {
            Location location = new Location(world, this.blockEntity.pos.x() + 0.5, this.blockEntity.pos.y() + 0.5, this.blockEntity.pos.z() + 0.5);
            for (ItemStack item : toDrop) {
                if (item != null && !item.isEmpty()) {
                    world.dropItem(location, item);
                }
            }
        }
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putInt("version", 1);
        data.putInt("remaining", this.remaining);
        saveItems(data, "input", this.inputs);
        saveItems(data, "output", this.outputs);
        if (this.pending != null) {
            data.putString("pending", encode(this.pending));
        }
        if (this.remainder != null) {
            data.putString("remainder", encode(this.remainder));
        }
        saveProcess(data);
        tag.put("ict:" + this.plugin.namespace(), data);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        this.revision++;
        CompoundTag data = tag.getCompound("ict:" + this.plugin.namespace());
        if (data == null) {
            return;
        }
        loadItems(data, "input", this.inputs);
        loadItems(data, "output", this.outputs);
        this.pending = data.containsKey("pending") ? decode(data.getString("pending")) : null;
        this.remainder = data.containsKey("remainder") ? decode(data.getString("remainder")) : null;
        this.remaining = Math.max(0, data.getInt("remaining", 0));
        if (this.pending != null || getClass() != WorkstationController.class) {
            this.ticker.wakeUp();
        } else {
            this.ticker.sleep();
        }
        loadProcess(data);
    }

    protected void saveProcess(CompoundTag data) { }

    protected void loadProcess(CompoundTag data) { }

    private static void saveItems(CompoundTag data, String key, List<ItemStack> items) {
        data.putInt(key + "_count", items.size());
        for (int i = 0; i < items.size(); i++) {
            data.putString(key + i, encode(items.get(i)));
        }
    }

    private static void loadItems(CompoundTag data, String key, List<ItemStack> items) {
        items.clear();
        int count = data.getInt(key + "_count", 0);
        if (count < 0 || count > 16) {
            throw new IllegalArgumentException("Invalid workstation inventory size: " + count);
        }
        for (int i = 0; i < count; i++) {
            items.add(decode(data.getString(key + i)));
        }
    }

    private static String encode(ItemStack item) {
        return Items.encodeBytes(item);
    }

    private static ItemStack decode(String value) {
        return Items.decodeBytes(value);
    }
}
