package ict.minesunshineone.cookery.enchant;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantable;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.enchantments.CraftEnchantment;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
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

import java.util.List;
import java.util.Set;

/** Bridges the source registry's item allowlists to CE identities, never to a public carrier item. */
public final class KitchenEnchantmentTable implements Listener, AutoCloseable {
    static final ResourceKey<Enchantment> QUICK_KNIFE = key("quick_knife");
    static final ResourceKey<Enchantment> SWEEP = key("sweep");
    private static final Set<String> KNIVES = Set.of("kaleidoscopecookery:iron_kitchen_knife",
            "kaleidoscopecookery:gold_kitchen_knife", "kaleidoscopecookery:diamond_kitchen_knife",
            "kaleidoscopecookery:netherite_kitchen_knife");
    private static final String SICKLE = "kaleidoscopecookery:sickle";

    public KitchenEnchantmentTable(JavaPlugin owner) {
        Bukkit.getPluginManager().registerEvents(this, owner);
    }

    static ResourceKey<Enchantment> key(String path) {
        return ResourceKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath("kaleidoscope_cookery", path));
    }

    static ResourceKey<Enchantment> allowed(String id) {
        if (SICKLE.equals(id)) return SWEEP;
        return id != null && KNIVES.contains(id) ? QUICK_KNIFE : null;
    }

    private static ResourceKey<Enchantment> allowed(org.bukkit.inventory.ItemStack stack) {
        var id = BukkitItemManager.instance().customId(stack);
        return id == null ? null : allowed(id.asString());
    }

    private static EnchantmentMenu menu(Player player, InventoryView view) {
        if (!(player instanceof CraftPlayer craft) || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid() || player.isDead()) return null;
        return craft.getHandle().containerMenu instanceof EnchantmentMenu menu && menu.getBukkitView() == view ? menu : null;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void prepare(PrepareItemEnchantEvent event) {
        var key = allowed(event.getItem());
        if (key == null) return;
        var menu = menu(event.getEnchanter(), event.getView());
        if (menu == null) return;
        var projected = Projection.create(access(event.getEnchanter()), key, CraftItemStack.asNMSCopy(event.getItem()));
        if (projected == null) return;
        EnchantmentOffer[] offers = event.getOffers();
        for (int slot = 0; slot < offers.length; slot++) {
            int cost = menu.costs[slot];
            Roll roll = projected.roll(menu.getEnchantmentSeed(), slot, cost);
            var clue = roll.clue();
            offers[slot] = clue == null ? null : new EnchantmentOffer(
                    CraftEnchantment.minecraftHolderToBukkit(clue.enchantment()), clue.level(), cost);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void apply(EnchantItemEvent event) {
        var key = allowed(event.getItem());
        if (key == null) return;
        var menu = menu(event.getEnchanter(), event.getView());
        int slot = event.whichButton();
        if (menu == null || slot < 0 || slot >= menu.costs.length) return;
        var projected = Projection.create(access(event.getEnchanter()), key, CraftItemStack.asNMSCopy(event.getItem()));
        if (projected == null) return;
        Roll roll = projected.roll(menu.getEnchantmentSeed(), slot, menu.costs[slot]);
        if (roll.enchantments().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        // Bukkit/NMS still commit the real stack, lapis, XP, statistics and new enchanting seed.
        var result = event.getEnchantsToAdd();
        result.clear();
        for (var choice : roll.enchantments()) {
            result.put(CraftEnchantment.minecraftHolderToBukkit(choice.enchantment()), choice.level());
        }
    }

    private static RegistryAccess access(Player player) {
        return ((CraftPlayer) player).getHandle().level().registryAccess();
    }

    record Roll(List<EnchantmentInstance> enchantments, EnchantmentInstance clue) {
        static final Roll NONE = new Roll(List.of(), null);
    }

    /** Native-only selection; the projected item and holder must never be written to inventory. */
    record Projection(HolderSet<Enchantment> group, Holder<Enchantment> registered,
                      Holder<Enchantment> virtual, ItemStack stack) {
        static Projection create(RegistryAccess access, ResourceKey<Enchantment> key, ItemStack item) {
            Registry<Enchantment> enchants = access.lookupOrThrow(Registries.ENCHANTMENT);
            var original = enchants.get(key).orElse(null);
            var group = enchants.get(EnchantmentTags.IN_ENCHANTING_TABLE).orElse(null);
            if (original == null || group == null || !group.contains(original)) return null;
            var source = original.value();
            // The original sickle is a SwordItem. Use its source enchantability and sword candidate
            // tags for selection, without changing the actual CE carrier in the menu or save.
            ItemStack projected = item;
            if (key.equals(SWEEP)) {
                projected = item.transmuteCopy(Items.IRON_SWORD);
                projected.set(DataComponents.ENCHANTABLE, new Enchantable(5));
            }
            var holder = HolderSet.direct(projected.typeHolder());
            var def = source.definition();
            var adapted = Enchantment.definition(holder, holder, def.weight(), def.maxLevel(),
                    def.minCost(), def.maxCost(), def.anvilCost(), def.slots().toArray(net.minecraft.world.entity.EquipmentSlotGroup[]::new));
            var virtual = Holder.direct(new Enchantment(source.description(), adapted, source.exclusiveSet(), source.effects()));
            return new Projection(group, original, virtual, projected);
        }

        Roll roll(int seed, int slot, int levelCost) {
            if (levelCost <= 0) return Roll.NONE;
            // Same (int) seed+slot, holder order, RNG and weight selection as EnchantmentMenu.
            RandomSource random = RandomSource.create((long)(seed + slot));
            List<EnchantmentInstance> selected = EnchantmentHelper.selectEnchantment(random, stack, levelCost,
                    group.stream().map(v -> v.equals(registered) ? virtual : v));
            if (selected.isEmpty()) return Roll.NONE;
            int clueIndex = random.nextInt(selected.size());
            var stored = selected.stream().map(v -> v.enchantment() == virtual
                    ? new EnchantmentInstance(registered, v.level()) : v).toList();
            return new Roll(stored, stored.get(clueIndex));
        }
    }

    @Override public void close() { HandlerList.unregisterAll(this); }
}
