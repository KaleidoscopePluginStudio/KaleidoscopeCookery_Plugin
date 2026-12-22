package ict.minesunshineone.cookery.enchant.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import net.kaleidoscope.cookery.api.ItemTags;
import net.kaleidoscope.lib.compat.EnchantmentCompat;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.enchantments.CraftEnchantment;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.java.JavaPlugin;

/** Bridges the source registry's item allowlists to CE identities across MC 1.21.1-26.3. */
public final class KitchenEnchantmentTable implements Listener, AutoCloseable {
    static final ResourceKey<Enchantment> QUICK_KNIFE = key("quick_knife");
    static final ResourceKey<Enchantment> SWEEP = key("sweep");
    private static final Key ENCHANTABLE_KNIVES = Key.of("kaleidoscopecookery:enchantable/kitchen_knives");
    private static final String SICKLE = "kaleidoscopecookery:sickle";
    private static final EnchantmentCompat.Values VALUES = EnchantmentCompat.Values.INSTANCE;
    private static final MethodHandle ENCHANTABLE_CTOR = resolveEnchantableCtor();
    private static final DataComponentType<?> ENCHANTABLE_TYPE = resolveEnchantableType();
    private static final EnchantmentCompat.Lookup LOOKUP = EnchantmentCompat.Lookup.INSTANCE;

    // Addons opt in with an exact CE item tag <namespace>:enchantable/<enchantment>.
    private record Binding(String id, Key tag, ResourceKey<Enchantment> key) { }
    private static volatile List<Binding> bindings = List.of();

    public KitchenEnchantmentTable(JavaPlugin owner) {
        bindings = net.kaleidoscope.lib.plugin.EnchantmentSettings.discoveredIds().stream().sorted()
                .filter(id -> !id.startsWith("kaleidoscope_cookery:"))
                .map(id -> {
                    Key name = Key.of(id);
                    return new Binding(id, Key.of(name.namespace(), "enchantable/" + name.value()), key(id));
                }).toList();
        Bukkit.getPluginManager().registerEvents(this, owner);
    }

    @SuppressWarnings("unchecked")
    static ResourceKey<Enchantment> key(String path) {
        try {
            Object id = path.contains(":") ? IdentifierCompat.parse(path) : IdentifierCompat.of("kaleidoscope_cookery", path);
            Method create = ResourceKey.class.getMethod("create", ResourceKey.class, IdentifierCompat.nativeClass());
            return (ResourceKey<Enchantment>) create.invoke(null, Registries.ENCHANTMENT, id);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create enchantment ResourceKey", error);
        }
    }

    private static MethodHandle resolveEnchantableCtor() {
        if (!VersionHelper.isOrAbove1_21_2) {
            return null;
        }
        try {
            Class<?> enchantableClass = Class.forName("net.minecraft.world.item.enchantment.Enchantable");
            Constructor<?> ctor = enchantableClass.getConstructor(int.class);
            return MethodHandles.publicLookup().unreflectConstructor(ctor);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot resolve Enchantable constructor", error);
        }
    }

    private static DataComponentType<?> resolveEnchantableType() {
        if (!VersionHelper.isOrAbove1_21_2) {
            return null;
        }
        try {
            return (DataComponentType<?>) DataComponents.class.getField("ENCHANTABLE").get(null);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot resolve DataComponents.ENCHANTABLE", error);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void applyEnchantable(ItemStack stack, int value) {
        if (ENCHANTABLE_CTOR == null || ENCHANTABLE_TYPE == null) {
            return;
        }
        try {
            stack.set((DataComponentType) ENCHANTABLE_TYPE, ENCHANTABLE_CTOR.invoke(value));
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot set ENCHANTABLE component", error);
        }
    }

    static ResourceKey<Enchantment> allowed(String id) {
        if (SICKLE.equals(id)) {
            return SWEEP;
        }
        // Match the exact CE identity, never the underlying sword or the broader chopping-board tag.
        if (id == null) return null;
        Key item = Key.of(id);
        if (ItemTags.instance().matchesId(ENCHANTABLE_KNIVES, item)) return QUICK_KNIFE;
        for (Binding binding : bindings) {
            if (ItemTags.instance().matchesId(binding.tag(), item)) return binding.key();
        }
        return null;
    }

    private static ResourceKey<Enchantment> allowed(org.bukkit.inventory.ItemStack stack) {
        Key id = BukkitItemManager.instance().customId(stack);
        ResourceKey<Enchantment> key = id == null ? null : allowed(id.asString());
        return key != null && enabled(key) ? key : null;
    }

    static boolean enabled(ResourceKey<Enchantment> key) {
        for (Binding binding : bindings) {
            if (binding.key().equals(key)) return net.kaleidoscope.lib.plugin.EnchantmentSettings.enabled(binding.id());
        }
        return net.kaleidoscope.lib.plugin.EnchantmentSettings.enabled(key == SWEEP
                ? "kaleidoscope_cookery:sweep" : "kaleidoscope_cookery:quick_knife");
    }

    static ResourceKey<Enchantment> specialKey(Holder<Enchantment> enchant) {
        if (enchant.is(SWEEP)) return SWEEP;
        if (enchant.is(QUICK_KNIFE)) return QUICK_KNIFE;
        for (Binding binding : bindings) {
            if (enchant.is(binding.key()) && ItemTags.instance().exists(binding.tag())) return binding.key();
        }
        return null;
    }

    private static EnchantmentMenu menu(Player player, InventoryView view) {
        if (!(player instanceof CraftPlayer craft) || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid() || player.isDead()) {
            return null;
        }
        return craft.getHandle().containerMenu instanceof EnchantmentMenu menu && menu.getBukkitView() == view ? menu : null;
    }

    private static boolean customFuel(InventoryView view) {
        var fuel = view.getTopInventory().getItem(1);
        return fuel != null && !fuel.isEmpty() && BukkitItemManager.instance().customId(fuel) != null;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void prepare(PrepareItemEnchantEvent event) {
        ResourceKey<Enchantment> key = allowed(event.getItem());
        if (key == null || (key != SWEEP && customFuel(event.getView()))) {
            return;
        }
        EnchantmentMenu menu = menu(event.getEnchanter(), event.getView());
        if (menu == null) {
            return;
        }
        ItemStack nativeStack = ((ItemStack) ItemStackUtils.unwrap(event.getItem())).copy();
        Projection projected = Projection.create(access(event.getEnchanter()), key, nativeStack);
        if (projected == null) {
            return;
        }
        EnchantmentOffer[] offers = event.getOffers();
        for (int slot = 0; slot < offers.length; slot++) {
            int cost = menu.costs[slot];
            Roll roll = projected.roll(menu.getEnchantmentSeed(), slot, cost);
            EnchantmentInstance clue = roll.clue();
            offers[slot] = clue == null ? null : new EnchantmentOffer(
                    CraftEnchantment.minecraftHolderToBukkit(VALUES.enchantmentOf(clue)), VALUES.levelOf(clue), cost);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void apply(EnchantItemEvent event) {
        ResourceKey<Enchantment> key = allowed(event.getItem());
        if (key == null) {
            return;
        }
        EnchantmentMenu menu = menu(event.getEnchanter(), event.getView());
        int slot = event.whichButton();
        if (menu == null || slot < 0 || slot >= menu.costs.length) {
            return;
        }
        ItemStack nativeStack = ((ItemStack) ItemStackUtils.unwrap(event.getItem())).copy();
        Projection projected = Projection.create(access(event.getEnchanter()), key, nativeStack);
        if (projected == null) {
            return;
        }
        Roll roll = projected.roll(menu.getEnchantmentSeed(), slot, menu.costs[slot]);
        Map<org.bukkit.enchantments.Enchantment, Integer> result = event.getEnchantsToAdd();
        if (key != SWEEP && customFuel(event.getView())) {
            // The fuel provider owns the native roll. Add only the virtual knife enchantment.
            for (EnchantmentInstance choice : roll.enchantments()) {
                Holder<Enchantment> enchantment = VALUES.enchantmentOf(choice);
                if (enchantment.is(key)) {
                    result.merge(CraftEnchantment.minecraftHolderToBukkit(enchantment), VALUES.levelOf(choice), Math::max);
                }
            }
            return;
        }
        if (roll.enchantments().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        result.clear();
        for (EnchantmentInstance choice : roll.enchantments()) {
            result.put(CraftEnchantment.minecraftHolderToBukkit(VALUES.enchantmentOf(choice)), VALUES.levelOf(choice));
        }
    }

    private static RegistryAccess access(Player player) {
        return ((net.minecraft.world.entity.Entity) ((CraftPlayer) player).getHandle()).level().registryAccess();
    }

    record Roll(List<EnchantmentInstance> enchantments, EnchantmentInstance clue) {
        static final Roll NONE = new Roll(List.of(), null);
    }

    record Projection(HolderSet<Enchantment> group, Holder<Enchantment> registered,
                      Holder<Enchantment> virtual, ItemStack stack) {
        static Projection create(RegistryAccess access, ResourceKey<Enchantment> key, ItemStack item) {
            Registry<Enchantment> enchants = LOOKUP.registry(access);
            Holder.Reference<Enchantment> original = LOOKUP.enchantment(enchants, key);
            HolderSet.Named<Enchantment> group = LOOKUP.tag(enchants, EnchantmentTags.IN_ENCHANTING_TABLE);
            if (original == null || group == null || !group.contains(original)) {
                return null;
            }
            Enchantment source = original.value();
            ItemStack projected = item;
            if (key.equals(SWEEP)) {
                projected = item.transmuteCopy(Items.IRON_SWORD);
                applyEnchantable(projected, 5);
            }
            HolderSet.Direct<Item> holder = HolderSet.direct(VALUES.itemHolder(projected));
            Enchantment.EnchantmentDefinition def = source.definition();
            Enchantment.EnchantmentDefinition adapted = Enchantment.definition(holder, holder, def.weight(), def.maxLevel(),
                    def.minCost(), def.maxCost(), def.anvilCost(), def.slots().toArray(EquipmentSlotGroup[]::new));
            Holder<Enchantment> virtual = Holder.direct(new Enchantment(source.description(), adapted, source.exclusiveSet(), source.effects()));
            return new Projection(group, original, virtual, projected);
        }

        Roll roll(int seed, int slot, int levelCost) {
            if (levelCost <= 0) {
                return Roll.NONE;
            }
            RandomSource random = RandomSource.create((long) (seed + slot));
            List<EnchantmentInstance> selected = EnchantmentHelper.selectEnchantment(random, this.stack, levelCost,
                    this.group.stream().map(v -> v.equals(this.registered) ? this.virtual : v));
            if (selected.isEmpty()) {
                return Roll.NONE;
            }
            int clueIndex = random.nextInt(selected.size());
            List<EnchantmentInstance> stored = selected.stream().map(v -> VALUES.enchantmentOf(v) == this.virtual
                    ? new EnchantmentInstance(this.registered, VALUES.levelOf(v)) : v).toList();
            return new Roll(stored, stored.get(clueIndex));
        }
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
    }
}
