package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.ListTag;
import net.momirealms.craftengine.libraries.nbt.Tag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The four physical slots of one broken basket, not the working-table's fixed prefill. */
public final class SteamerLayerItem {
    public static final int SLOTS = 4;
    private static final Key STEAMER = Key.of("kaleidoscopecookery:steamer");
    private static final Key LOOT = Key.of("kaleidoscopecookery:steamer_layer");
    private static final String TAG = "kaleidoscopecookery:steamer_layer";
    private static final int FORMAT = 1;

    // Survival destroys the CE controller before evaluating native loot. The short-lived
    // receipt bridges that exact synchronous operation, never sending or spawning items itself.
    private static final ConcurrentHashMap<BreakKey, BeforeBreak> BREAKS = new ConcurrentHashMap<>();

    private SteamerLayerItem() {}

    public static boolean isMarked(Item item) {
        return STEAMER.equals(item.id()) && item.getSparrowTag(TAG) != null;
    }

    static Item write(Item item, List<Slot> layer) {
        if (layer.isEmpty()) return item;
        CompoundTag payload = BlockEntityNbt.newData();
        payload.putInt("version", FORMAT);
        ListTag entries = new ListTag();
        for (Slot value : layer) {
            var entry = new CompoundTag();
            entry.putInt("slot", value.index());
            BlockEntityNbt.putItem(entry, "item", value.item());
            entry.putInt("time", value.time());
            entry.putInt("progress", value.progress());
            if (value.plan() != null) entry.put("plan", value.plan().save());
            if (value.blocked()) entry.putBoolean("blocked", true);
            entries.add(entry);
        }
        payload.put("slots", entries);
        item.setSparrowTag(payload, TAG);
        return item;
    }

    public static List<Slot> read(Item basket) {
        if (!STEAMER.equals(basket.id()) || !(basket.getSparrowTag(TAG) instanceof CompoundTag payload)) return null;
        if (payload.getInt("version", -1) != FORMAT) return null;
        ListTag entries = payload.getList("slots");
        if (entries == null || entries.isEmpty() || entries.size() > SLOTS) return null;
        int version = BlockEntityNbt.dataVersion(payload);
        var result = new ArrayList<Slot>(entries.size());
        int seen = 0;
        for (Tag raw : entries) {
            if (!(raw instanceof CompoundTag entry)) return null;
            int index = entry.getInt("slot", -1);
            if (index < 0 || index >= SLOTS || (seen & (1 << index)) != 0) return null;
            seen |= 1 << index;
            int time = entry.getInt("time", 0), progress = entry.getInt("progress", -1);
            boolean blocked = entry.getBoolean("blocked", false);
            if ((time != -1 && time <= 0) || progress < 0 || (time == -1 ? progress != 0 || blocked : progress > time)) return null;
            Item item = BlockEntityNbt.getItem(entry, "item", version);
            if (item.isEmpty() || (time > 0 ? item.count() != 1 : item.count() > item.maxStackSize()) || STEAMER.equals(item.id())) return null;
            CookingPlan plan = entry.containsKey("plan") ? CookingPlan.load(entry.getCompound("plan")) : null;
            if (time > 0 && plan != null && plan.workRequired() != time && !blocked) return null;
            result.add(new Slot(index, item, time, progress, plan, blocked));
        }
        return List.copyOf(result);
    }

    public static void captureBreak(Plugin plugin, Player breaker, Location at, ImmutableBlockState state,
                                    SteamerController controller) {
        if (plugin == null || breaker == null || !Bukkit.isOwnedByCurrentRegion(at)) return;
        var key = new BreakKey(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        BREAKS.remove(key);
        if (breaker.getGameMode() != org.bukkit.GameMode.SURVIVAL && breaker.getGameMode() != org.bukkit.GameMode.ADVENTURE) return;
        int count = controller.capacity() / SLOTS;
        var layers = new ArrayList<Item>(count);
        for (int layer = 0; layer < count; layer++) {
            Item basket = InventoryUtils.createOrEmpty(STEAMER);
            if (basket.isEmpty()) return;
            layers.add(controller.packLayer(basket, layer));
        }
        var capture = new BeforeBreak(breaker.getUniqueId(), state, layers);
        BREAKS.put(key, capture);
        try {
            Bukkit.getRegionScheduler().runDelayed(plugin, at, task -> BREAKS.remove(key, capture), 1L);
        } catch (RuntimeException schedulingFailed) {
            BREAKS.remove(key, capture);
            throw schedulingFailed;
        }
    }

    private static Item claimDroppedLayer(BreakKey key, UUID player, ImmutableBlockState state, Item defaultItem, int layer) {
        var before = BREAKS.get(key);
        if (before == null || !before.breaker.equals(player) || (state != null && before.state != state)) {
            return layer == 0 ? defaultItem : Item.empty();
        }
        Item packed = before.claim(layer);
        if (packed == null || packed.isEmpty()) return Item.empty();
        // Keep the original loot entry's visual/metadata build context; transplant only the owned payload.
        if (packed.getSparrowTag(TAG) instanceof CompoundTag content) defaultItem.setSparrowTag(content, TAG);
        return defaultItem;
    }

    private record BreakKey(UUID world, int x, int y, int z) {}

    private static final class BeforeBreak {
        final UUID breaker;
        final ImmutableBlockState state;
        final List<Item> layers;
        int used;

        BeforeBreak(UUID breaker, ImmutableBlockState state, List<Item> layers) {
            this.breaker = breaker;
            this.state = state;
            this.layers = List.copyOf(layers);
        }

        synchronized Item claim(int slot) {
            if (slot >= layers.size() || (used & (1 << slot)) != 0) return null;
            used |= 1 << slot;
            return layers.get(slot);
        }

    }

    public static void registerLoot() {
        if (BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(LOOT) != null) return;
        LootFunctions.register(LOOT, section -> {
            int layer = section.getInt("layer", -1);
            if (layer < 0 || layer > 1) throw new IllegalArgumentException("Invalid steamer loot layer: " + layer);
            return (basket, context) -> {
                var block = context.getParameterOrThrow(DirectContextParameters.POSITION).getBlock();
                BlockEntity entity = block.world().storageWorld().getBlockEntityAtIfLoaded(new BlockPos(block.x(), block.y(), block.z()));
                var controller = entity == null ? null : entity.controller.get(SteamerController.class, 0);
                if (controller != null) return controller.packLayer(basket, layer);
                var player = context.player();
                if (!(block.world().platformWorld() instanceof org.bukkit.World world) || player == null ||
                        !(player.platformPlayer() instanceof Player breaker)) return layer == 0 ? basket : Item.empty();
                return claimDroppedLayer(new BreakKey(world.getUID(), block.x(), block.y(), block.z()), breaker.getUniqueId(),
                        context.getOptionalParameter(DirectContextParameters.CUSTOM_BLOCK_STATE).orElse(null), basket, layer);
            };
        });
    }

    public record Slot(int index, Item item, int time, int progress, CookingPlan plan, boolean blocked) {}
}
