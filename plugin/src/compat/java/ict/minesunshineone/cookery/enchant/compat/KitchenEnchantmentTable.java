package ict.minesunshineone.cookery.enchant.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.tags.TagKey;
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
    private static final Set<String> KNIVES = Set.of(
            "kaleidoscopecookery:iron_kitchen_knife",
            "kaleidoscopecookery:gold_kitchen_knife",
            "kaleidoscopecookery:diamond_kitchen_knife",
            "kaleidoscopecookery:netherite_kitchen_knife");
    private static final String SICKLE = "kaleidoscopecookery:sickle";
    private static final MethodHandle ITEM_HOLDER_HANDLE = resolveItemHolderHandle();
    private static final MethodHandle ENCHANTMENT_INSTANCE_ENCHANTMENT = resolveEnchantmentInstanceEnchantment();
    private static final MethodHandle ENCHANTMENT_INSTANCE_LEVEL = resolveEnchantmentInstanceLevel();
    private static final MethodHandle ENCHANTABLE_CTOR = resolveEnchantableCtor();
    private static final DataComponentType<?> ENCHANTABLE_TYPE = resolveEnchantableType();
    private static final MethodHandle REGISTRY_LOOKUP = resolveRegistryLookup();
    private static final MethodHandle REGISTRY_GET_KEY = resolveRegistryGetKey();
    private static final MethodHandle REGISTRY_GET_TAG = resolveRegistryGetTag();

    public KitchenEnchantmentTable(JavaPlugin owner) {
        Bukkit.getPluginManager().registerEvents(this, owner);
    }

    @SuppressWarnings("unchecked")
    static ResourceKey<Enchantment> key(String path) {
        try {
            Class<?> idClass = findClass("net.minecraft.resources.Identifier", "net.minecraft.resources.ResourceLocation");
            Object id = idClass.getMethod("fromNamespaceAndPath", String.class, String.class)
                    .invoke(null, "kaleidoscope_cookery", path);
            Method create = ResourceKey.class.getMethod("create", ResourceKey.class, idClass);
            return (ResourceKey<Enchantment>) create.invoke(null, Registries.ENCHANTMENT, id);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create enchantment ResourceKey", error);
        }
    }

    private static Class<?> findClass(String... names) throws ClassNotFoundException {
        for (String name : names) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException ignored) {
                // try next
            }
        }
        throw new ClassNotFoundException(names[0]);
    }

    private static MethodHandle resolveItemHolderHandle() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"typeHolder", "getItemHolder"}) {
            try {
                return lookup.unreflect(ItemStack.class.getMethod(name));
            } catch (NoSuchMethodException ignored) {
                // try next
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect ItemStack holder accessor", error);
            }
        }
        throw new IllegalStateException("Cannot resolve ItemStack item holder accessor");
    }

    private static MethodHandle resolveEnchantmentInstanceEnchantment() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            return lookup.unreflect(EnchantmentInstance.class.getMethod("enchantment"));
        } catch (NoSuchMethodException legacyField) {
            try {
                Field field = EnchantmentInstance.class.getField("enchantment");
                return lookup.unreflectGetter(field);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot resolve EnchantmentInstance.enchantment", error);
            }
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot unreflect EnchantmentInstance.enchantment", error);
        }
    }

    private static MethodHandle resolveEnchantmentInstanceLevel() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            return lookup.unreflect(EnchantmentInstance.class.getMethod("level"));
        } catch (NoSuchMethodException legacyField) {
            try {
                Field field = EnchantmentInstance.class.getField("level");
                return lookup.unreflectGetter(field);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot resolve EnchantmentInstance.level", error);
            }
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot unreflect EnchantmentInstance.level", error);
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

    private static MethodHandle resolveRegistryLookup() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"lookupOrThrow", "registryOrThrow"}) {
            try {
                Method method = RegistryAccess.class.getMethod(name, ResourceKey.class);
                if (Registry.class.isAssignableFrom(method.getReturnType())) {
                    return lookup.unreflect(method);
                }
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect RegistryAccess." + name, error);
            }
        }
        throw new IllegalStateException("Cannot resolve RegistryAccess.lookupOrThrow/registryOrThrow");
    }

    private static MethodHandle resolveRegistryGetKey() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"get", "getHolder"}) {
            try {
                Method method = Registry.class.getMethod(name, ResourceKey.class);
                if (Optional.class.isAssignableFrom(method.getReturnType())) {
                    return lookup.unreflect(method);
                }
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect Registry." + name, error);
            }
        }
        throw new IllegalStateException("Cannot resolve Registry.get/getHolder(ResourceKey)");
    }

    private static MethodHandle resolveRegistryGetTag() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"get", "getTag"}) {
            try {
                Method method = Registry.class.getMethod(name, TagKey.class);
                if (Optional.class.isAssignableFrom(method.getReturnType())) {
                    return lookup.unreflect(method);
                }
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect Registry." + name, error);
            }
        }
        throw new IllegalStateException("Cannot resolve Registry.get/getTag(TagKey)");
    }

    @SuppressWarnings("unchecked")
    private static Registry<Enchantment> enchantmentRegistry(RegistryAccess access) {
        try {
            return (Registry<Enchantment>) REGISTRY_LOOKUP.invoke(access, Registries.ENCHANTMENT);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot resolve enchantment registry", error);
        }
    }

    @SuppressWarnings("unchecked")
    private static Holder.Reference<Enchantment> lookupEnchantment(Registry<Enchantment> registry, ResourceKey<Enchantment> key) {
        try {
            Optional<Holder.Reference<Enchantment>> found = (Optional<Holder.Reference<Enchantment>>) REGISTRY_GET_KEY.invoke(registry, key);
            return found.orElse(null);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot look up enchantment holder " + key, error);
        }
    }

    @SuppressWarnings("unchecked")
    private static HolderSet.Named<Enchantment> lookupTag(Registry<Enchantment> registry, TagKey<Enchantment> tag) {
        try {
            Optional<HolderSet.Named<Enchantment>> found = (Optional<HolderSet.Named<Enchantment>>) REGISTRY_GET_TAG.invoke(registry, tag);
            return found.orElse(null);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot look up enchantment tag " + tag, error);
        }
    }

    @SuppressWarnings("unchecked")
    private static Holder<Enchantment> enchantmentOf(EnchantmentInstance instance) {
        try {
            return (Holder<Enchantment>) ENCHANTMENT_INSTANCE_ENCHANTMENT.invoke(instance);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read EnchantmentInstance enchantment", error);
        }
    }

    private static int levelOf(EnchantmentInstance instance) {
        try {
            return (int) ENCHANTMENT_INSTANCE_LEVEL.invoke(instance);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read EnchantmentInstance level", error);
        }
    }

    @SuppressWarnings("unchecked")
    private static Holder<Item> itemHolder(ItemStack stack) {
        try {
            return (Holder<Item>) ITEM_HOLDER_HANDLE.invoke(stack);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read ItemStack holder", error);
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
        return id != null && KNIVES.contains(id) ? QUICK_KNIFE : null;
    }

    private static ResourceKey<Enchantment> allowed(org.bukkit.inventory.ItemStack stack) {
        Key id = BukkitItemManager.instance().customId(stack);
        return id == null ? null : allowed(id.asString());
    }

    private static EnchantmentMenu menu(Player player, InventoryView view) {
        if (!(player instanceof CraftPlayer craft) || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid() || player.isDead()) {
            return null;
        }
        return craft.getHandle().containerMenu instanceof EnchantmentMenu menu && menu.getBukkitView() == view ? menu : null;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void prepare(PrepareItemEnchantEvent event) {
        ResourceKey<Enchantment> key = allowed(event.getItem());
        if (key == null) {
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
                    CraftEnchantment.minecraftHolderToBukkit(enchantmentOf(clue)), levelOf(clue), cost);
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
        if (roll.enchantments().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        Map<org.bukkit.enchantments.Enchantment, Integer> result = event.getEnchantsToAdd();
        result.clear();
        for (EnchantmentInstance choice : roll.enchantments()) {
            result.put(CraftEnchantment.minecraftHolderToBukkit(enchantmentOf(choice)), levelOf(choice));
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
            Registry<Enchantment> enchants = enchantmentRegistry(access);
            Holder.Reference<Enchantment> original = lookupEnchantment(enchants, key);
            HolderSet.Named<Enchantment> group = lookupTag(enchants, EnchantmentTags.IN_ENCHANTING_TABLE);
            if (original == null || group == null || !group.contains(original)) {
                return null;
            }
            Enchantment source = original.value();
            ItemStack projected = item;
            if (key.equals(SWEEP)) {
                projected = item.transmuteCopy(Items.IRON_SWORD);
                applyEnchantable(projected, 5);
            }
            HolderSet.Direct<Item> holder = HolderSet.direct(itemHolder(projected));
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
            List<EnchantmentInstance> stored = selected.stream().map(v -> enchantmentOf(v) == this.virtual
                    ? new EnchantmentInstance(this.registered, levelOf(v)) : v).toList();
            return new Roll(stored, stored.get(clueIndex));
        }
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
    }
}
