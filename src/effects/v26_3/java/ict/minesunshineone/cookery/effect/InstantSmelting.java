package ict.minesunshineone.cookery.effect;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.ToIntFunction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.item.recipe.BukkitRecipeManager;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import org.bukkit.*;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/** Native recipe lookup, with the ChineseFood block-budget override when that addon is enabled. */
public final class InstantSmelting implements Listener, AutoCloseable {
    private record Budget(LivingEntity actor, int remaining) { }

    private final ToIntFunction<LivingEntity> amplifier;
    private final BooleanSupplier chinesefood;
    private final Map<UUID, Budget> budgets = new ConcurrentHashMap<>();
    private final Map<UUID, LivingEntity> carriers = new ConcurrentHashMap<>();
    private volatile InstantSmeltingHooks hooks;
    private volatile boolean closed;

    public InstantSmelting(JavaPlugin plugin, ToIntFunction<LivingEntity> amplifier, BooleanSupplier chinesefood) {
        this.amplifier = amplifier;
        this.chinesefood = chinesefood;
    }

    public void start(JavaPlugin plugin) {
        synchronized (this.carriers) {
            this.hooks = new InstantSmeltingHooks(this::nativeDrops);
            this.hooks.active(!this.carriers.isEmpty());
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public void changed(LivingEntity actor, boolean active) {
        if (actor instanceof Player) {
            return;
        }
        synchronized (this.carriers) {
            if (this.closed) {
                return;
            }
            if (active) {
                this.carriers.put(actor.getUniqueId(), actor);
            } else {
                this.carriers.remove(actor.getUniqueId(), actor);
            }
            if (this.hooks != null) {
                this.hooks.active(!this.carriers.isEmpty());
            }
        }
    }

    public void forget(LivingEntity actor) {
        Budget before = this.budgets.get(actor.getUniqueId());
        if (before != null && before.actor == actor) {
            this.budgets.remove(actor.getUniqueId(), before);
        }
        this.changed(actor, false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void click(PlayerInteractEvent event) {
        if (this.closed || event.getAction() != Action.LEFT_CLICK_BLOCK || !Bukkit.isOwnedByCurrentRegion(event.getPlayer())) {
            return;
        }
        Player actor = event.getPlayer();
        int level = this.amplifier.applyAsInt(actor);
        if (level < 0 || !this.chinesefood.getAsBoolean()) {
            this.forget(actor);
            return;
        }
        synchronized (this.carriers) {
            if (!this.closed) {
                this.budgets.put(actor.getUniqueId(), new Budget(actor, Math.multiplyExact(16, level + 1)));
            }
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        this.forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drops(BlockDropItemEvent event) {
        if (this.closed) {
            return;
        }
        Player actor = event.getPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(event.getBlock())) {
            return;
        }
        int level = this.amplifier.applyAsInt(actor);
        if (level < 0) {
            this.forget(actor);
            return;
        }
        boolean override = this.chinesefood.getAsBoolean();
        int remaining = level + 1;
        if (override) {
            Budget budget = this.budgets.get(actor.getUniqueId());
            remaining = budget != null && budget.actor == actor ? budget.remaining : Math.multiplyExact(16, level + 1);
        } else if (!ore(event.getBlockState().getType())) {
            return;
        }
        if (remaining <= 0) {
            return;
        }
        Map<org.bukkit.entity.Item, ItemStack> changes = new LinkedHashMap<>();
        List<org.bukkit.entity.Item> additional = new ArrayList<>();
        for (org.bukkit.entity.Item entity : event.getItems()) {
            if (!Bukkit.isOwnedByCurrentRegion(entity.getLocation())) {
                continue;
            }
            ItemStack before = entity.getItemStack();
            if (before.isEmpty()) {
                continue;
            }
            ItemStack result = this.result(actor.getWorld(), before);
            if (result == null || result.isEmpty()) {
                continue;
            }
            int count = override ? before.getAmount() : Math.min(remaining, before.getAmount());
            long total = (long) result.getAmount() * count;
            if (total < 1 || total > Integer.MAX_VALUE) {
                continue;
            }
            int first = (int) Math.min(total, result.getMaxStackSize());
            result.setAmount(first);
            changes.put(entity, result);
            for (long left = total - first; left > 0;) {
                int amount = (int) Math.min(left, result.getMaxStackSize());
                ItemStack extra = result.clone();
                extra.setAmount(amount);
                additional.add(copyDrop(entity, extra));
                left -= amount;
            }
            if (count < before.getAmount()) {
                ItemStack remainder = before.clone();
                remainder.setAmount(before.getAmount() - count);
                additional.add(copyDrop(entity, remainder));
            }
            if (!override) {
                remaining -= count;
                if (remaining <= 0) {
                    break;
                }
            }
        }
        synchronized (this.carriers) {
            if (this.closed) {
                return;
            }
            changes.forEach(org.bukkit.entity.Item::setItemStack);
            event.getItems().addAll(additional);
            if (override && !changes.isEmpty()) {
                this.budgets.put(actor.getUniqueId(), new Budget(actor, remaining - 1));
            }
        }
    }

    private ItemStack result(World world, ItemStack stack) {
        SingleRecipeInput single = new SingleRecipeInput((net.minecraft.world.item.ItemStack) ItemStackUtils.unwrap(stack));
        RecipeManager manager = (RecipeManager) BukkitRecipeManager.minecraftRecipeManager();
        Level level = (Level) BukkitAdaptor.adapt(world).minecraftWorld();
        Optional<RecipeHolder<SmeltingRecipe>> recipe = manager.getRecipeFor(RecipeType.SMELTING, single, level);
        if (recipe.isEmpty()) {
            return null;
        }
        return ItemStackUtils.getBukkitStack(recipe.get().value().assemble(single)).clone();
    }

    @SuppressWarnings("unchecked")
    private List<?> nativeDrops(Object[] context) {
        List<Object> original = (List<Object>) context[4];
        if (this.closed) {
            return original;
        }
        org.bukkit.entity.Entity entity = ((Entity) context[3]).getBukkitEntity();
        if (!(entity instanceof LivingEntity actor) || actor instanceof Player || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()
                || this.carriers.get(actor.getUniqueId()) != actor || BukkitAdaptor.adapt(actor.getWorld()).minecraftWorld() != context[1]) {
            return original;
        }
        net.momirealms.craftengine.core.world.BlockPos pos = LocationUtils.fromBlockPos(context[2]);
        Location at = new Location(actor.getWorld(), pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(at) || !Boolean.TRUE.equals(actor.getWorld().getGameRuleValue(GameRule.DO_TILE_DROPS))) {
            return original;
        }
        int level = this.amplifier.applyAsInt(actor);
        if (level < 0) {
            return original;
        }
        boolean override = this.chinesefood.getAsBoolean();
        int remaining = level + 1;
        if (override) {
            Budget budget = this.budgets.get(actor.getUniqueId());
            remaining = budget != null && budget.actor == actor ? budget.remaining : 16 * (level + 1);
        } else if (!ore(BlockStateUtils.fromBlockData(context[0]).getMaterial())) {
            return original;
        }
        if (remaining <= 0) {
            return original;
        }
        List<Object> output = new ArrayList<>();
        boolean changed = false;
        for (Object raw : original) {
            ItemStack before = ItemStackUtils.getBukkitStack(raw);
            ItemStack result = remaining > 0 && !before.isEmpty() ? this.result(actor.getWorld(), before) : null;
            if (result == null || result.isEmpty()) {
                output.add(raw);
                continue;
            }
            int count = override ? before.getAmount() : Math.min(remaining, before.getAmount());
            long total = (long) result.getAmount() * count;
            if (total < 1 || total > Integer.MAX_VALUE) {
                output.add(raw);
                continue;
            }
            for (long left = total; left > 0;) {
                int amount = (int) Math.min(left, result.getMaxStackSize());
                ItemStack next = result.clone();
                next.setAmount(amount);
                output.add(ItemStackUtils.unwrap(next));
                left -= amount;
            }
            if (count < before.getAmount()) {
                ItemStack remainder = before.clone();
                remainder.setAmount(before.getAmount() - count);
                output.add(ItemStackUtils.unwrap(remainder));
            }
            if (!override) {
                remaining -= count;
            }
            changed = true;
        }
        if (!changed) {
            return original;
        }
        synchronized (this.carriers) {
            if (this.closed || this.carriers.get(actor.getUniqueId()) != actor) {
                return original;
            }
            if (override) {
                this.budgets.put(actor.getUniqueId(), new Budget(actor, remaining - 1));
            }
            return output;
        }
    }

    private static org.bukkit.entity.Item copyDrop(org.bukkit.entity.Item source, ItemStack stack) {
        Location at = source.getLocation();
        Level level = (Level) BukkitAdaptor.adapt(at.getWorld()).minecraftWorld();
        ItemEntity nativeItem = new ItemEntity(level, at.getX(), at.getY(), at.getZ(), (net.minecraft.world.item.ItemStack) ItemStackUtils.unwrap(stack));
        org.bukkit.entity.Item item = (org.bukkit.entity.Item) nativeItem.getBukkitEntity();
        item.setVelocity(source.getVelocity());
        item.setPickupDelay(source.getPickupDelay());
        item.setOwner(source.getOwner());
        item.setThrower(source.getThrower());
        source.getPersistentDataContainer().copyTo(item.getPersistentDataContainer(), true);
        return item;
    }

    private static boolean ore(Material material) {
        Tag<Material> common = Bukkit.getTag(Tag.REGISTRY_BLOCKS, NamespacedKey.fromString("c:ores"), Material.class);
        return common != null && common.isTagged(material) || Tag.COAL_ORES.isTagged(material) || Tag.COPPER_ORES.isTagged(material)
                || Tag.DIAMOND_ORES.isTagged(material) || Tag.EMERALD_ORES.isTagged(material) || Tag.GOLD_ORES.isTagged(material)
                || Tag.IRON_ORES.isTagged(material) || Tag.LAPIS_ORES.isTagged(material) || Tag.REDSTONE_ORES.isTagged(material)
                || material == Material.NETHER_QUARTZ_ORE || material == Material.ANCIENT_DEBRIS;
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        InstantSmeltingHooks previous;
        synchronized (this.carriers) {
            this.closed = true;
            previous = this.hooks;
            this.hooks = null;
            this.carriers.clear();
            this.budgets.clear();
        }
        if (previous != null) {
            previous.close();
        }
    }
}
