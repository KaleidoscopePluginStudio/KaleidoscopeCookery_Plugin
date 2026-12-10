package ict.minesunshineone.cookery.enchant;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/** Makes native anvil semantics available to actual CE tools without widening vanilla item eligibility. */
public final class KitchenEnchantmentAnvil implements Listener, AutoCloseable {
    private static final StackWalker STACK = StackWalker.getInstance();
    private final Map<AnvilMenu, Preview> offered = Collections.synchronizedMap(new WeakHashMap<>());

    public KitchenEnchantmentAnvil(JavaPlugin owner) {
        Bukkit.getPluginManager().registerEvents(this, owner);
    }

    // On 26.3 both CraftEventFactory calls dispatch the same Bukkit event class for AnvilView.
    // AnvilMenu may overwrite the repair price with -1 after the first PrepareAnvilEvent.
    // The second call is synchronous, after that write, on the same owning entity thread.
    enum Phase { NATIVE_PREPARE, FINAL_RESULT, OTHER }
    private static Phase phase() {
        return STACK.walk(frames -> frames.filter(f -> f.getClassName().equals("org.bukkit.craftbukkit.event.CraftEventFactory"))
                .map(f -> switch (f.getMethodName()) {
                    case "callPrepareAnvilEvent" -> Phase.NATIVE_PREPARE;
                    case "callPrepareResultEvent" -> Phase.FINAL_RESULT;
                    default -> Phase.OTHER;
                }).filter(p -> p != Phase.OTHER).findFirst().orElse(Phase.OTHER));
    }

    private static AnvilMenu menu(PrepareResultEvent event) {
        if (!(event.getView().getPlayer() instanceof CraftPlayer craft) || !Bukkit.isOwnedByCurrentRegion(craft)
                || !craft.isValid() || craft.isDead()) return null;
        return craft.getHandle().containerMenu instanceof AnvilMenu menu && menu.getBukkitView() == event.getView() ? menu : null;
    }

    private static String ceIdentity(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var id = BukkitItemManager.instance().customId(CraftItemStack.asBukkitCopy(stack));
        return id == null ? null : id.asString();
    }

    private static ItemStack result(PrepareAnvilEvent event) {
        return event.getResult() == null ? ItemStack.EMPTY : CraftItemStack.asNMSCopy(event.getResult());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void prepare(PrepareAnvilEvent event) {
        AnvilMenu menu = menu(event);
        if (menu == null) return;
        ItemStack left = menu.getSlot(0).getItem(), right = menu.getSlot(1).getItem();
        if (left.isEmpty() || right.isEmpty()) { offered.remove(menu); return; }
        String leftId = ceIdentity(left), rightId = ceIdentity(right);
        if (KitchenEnchantmentTable.allowed(leftId) == null && KitchenEnchantmentTable.allowed(rightId) == null) { offered.remove(menu); return; }

        Phase phase = phase();
        if (phase == Phase.FINAL_RESULT) {
            Preview preview = offered.remove(menu);
            if (preview != null) {
                if (finalPriceAllowed(preview.approved(), preview.matches(left, right, menu.itemName),
                        !preview.plan().item().isEmpty(), ItemStack.matches(preview.plan().item(), result(event)), menu.getCost())) {
                    menu.cost.set(preview.plan().price());
                }
                // Do not recalculate a transaction already seen by early listeners, even if someone vetoed it.
                return;
            }
            // The retained Shiroha 26.3 runtime can emit only this final PrepareAnvilEvent.
            // It is then the first authoritative preview; publish here before higher-priority listeners.
        } else if (phase == Phase.NATIVE_PREPARE) {
            offered.remove(menu);
        } else {
            return;
        }
        var player = ((CraftPlayer) event.getView().getPlayer()).getHandle();
        Plan plan = plan(left, leftId, right, rightId, menu.itemName, menu.maximumRepairCost,
                menu.bypassEnchantmentLevelRestriction, player.hasInfiniteMaterials());
        if (plan == null) return;
        menu.cost.set(plan.price());
        menu.repairItemCountCost = 0; // These operations use a whole book or sacrificed tool, not repair materials.
        event.setResult(plan.item().isEmpty() ? null : CraftItemStack.asBukkitCopy(plan.item()));
        if (phase == Phase.NATIVE_PREPARE) {
            offered.put(menu, new Preview(left.copy(), right.copy(), menu.itemName, plan, false));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void respectOtherResultListeners(PrepareAnvilEvent event) {
        AnvilMenu menu = menu(event);
        if (menu == null) return;
        Preview preview = offered.get(menu);
        if (preview == null || phase() != Phase.NATIVE_PREPARE) return;
        if (menu.getCost() == preview.plan().price() && menu.repairItemCountCost == 0
                && ItemStack.matches(preview.plan().item(), result(event))
                && preview.matches(menu.getSlot(0).getItem(), menu.getSlot(1).getItem(), menu.itemName)) {
            offered.put(menu, new Preview(preview.left(), preview.right(), preview.name(), preview.plan(), true));
        }
        // A rejected/changed early preview stays in the map with approved=false until final dispatch.
    }

    static boolean finalPriceAllowed(boolean approved, boolean unchangedInputs, boolean nonempty,
                                     boolean unchangedOutput, int nativePrice) {
        return approved && unchangedInputs && nonempty && unchangedOutput && nativePrice == -1;
    }

    record Preview(ItemStack left, ItemStack right, String name, Plan plan, boolean approved) {
        boolean matches(ItemStack a, ItemStack b, String currentName) {
            return Objects.equals(name, currentName) && ItemStack.matches(left, a) && ItemStack.matches(right, b);
        }
    }

    record Plan(ItemStack item, int price) {
        private static final Plan DENIED = new Plan(ItemStack.EMPTY, -1);
    }

    /** A pure plan limited to enchanted-book input or an exact same-ID sacrificed CE tool. */
    static Plan plan(ItemStack left, String leftId, ItemStack right, String rightId, String rename,
                     int maxCost, boolean bypassMaxLevel, boolean creative) {
        if (left.isEmpty() || right.isEmpty()) return null;
        var leftTool = KitchenEnchantmentTable.allowed(leftId);
        var rightTool = KitchenEnchantmentTable.allowed(rightId);
        boolean book = right.has(DataComponents.STORED_ENCHANTMENTS);
        boolean sameCarrier = ItemStack.isSameItem(left, right);
        // The original items have distinct item holders; a plain carrier is never a donor or receiver
        // for a different physical Kitchen tool, even if CE maps both to the same vanilla Material.
        if (!book && sameCarrier && (leftTool != null || rightTool != null) && !Objects.equals(leftId, rightId)) return Plan.DENIED;
        if (leftTool == null || !EnchantmentHelper.canStoreEnchantments(left)) return null;
        if (left.isDamageableItem() && left.isValidRepairItem(right)) return null;
        if (!book && (rightTool == null || !Objects.equals(leftId, rightId) || !left.isDamageableItem())) return null;
        var incoming = EnchantmentHelper.getEnchantmentsForCrafting(right);
        // A knife has the same ordinary enchantment family as its sword carrier, and never needs
        // a projection if this operation contains neither of the source tool enchantments.
        if (leftTool != KitchenEnchantmentTable.SWEEP && incoming.keySet().stream().noneMatch(KitchenEnchantmentAnvil::special)) return null;

        ItemStack out = left.copy();
        int changes = 0;
        if (!book) {
            int max = out.getMaxDamage();
            long remaining = (long) left.getMaxDamage() - left.getDamageValue()
                    + right.getMaxDamage() - right.getDamageValue() + (long) max * 12 / 100;
            int combined = (int) Math.clamp((long) max - remaining, 0, Integer.MAX_VALUE);
            if (combined < out.getDamageValue()) { out.setDamageValue(combined); changes += 2; }
        }

        ItemStack eligibility = leftTool == KitchenEnchantmentTable.SWEEP ? left.transmuteCopy(Items.IRON_SWORD) : left;
        var combined = new ItemEnchantments.Mutable(EnchantmentHelper.getEnchantmentsForCrafting(left));
        boolean accepted = false, rejected = false;
        for (var entry : incoming.entrySet()) {
            var enchant = entry.getKey();
            var trait = enchant.value();
            int existing = combined.getLevel(enchant);
            int next = existing == entry.getIntValue() ? existing + 1 : Math.max(existing, entry.getIntValue());
            boolean allowed = creative || (special(enchant) ? enchant.is(leftTool) : trait.canEnchant(eligibility));
            for (var prior : combined.keySet()) {
                if (!prior.equals(enchant) && !Enchantment.areCompatible(enchant, prior)) {
                    allowed = false;
                    changes++;
                }
            }
            if (!allowed) { rejected = true; continue; }
            accepted = true;
            if (!bypassMaxLevel) next = Math.min(next, trait.getMaxLevel());
            combined.set(enchant, next);
            int cost = trait.getAnvilCost();
            changes += (book ? Math.max(1, cost / 2) : cost) * next;
            if (left.getCount() > 1) changes = 40;
        }
        if (rejected && !accepted) return Plan.DENIED;
        // A rename-only case need not alter the native onlyRenaming flag, price cap or anvil wear.
        if (changes == 0) return null;
        if (!StringUtil.isBlank(rename)) {
            if (!rename.equals(left.getHoverName().getString())) { out.set(DataComponents.CUSTOM_NAME, Component.literal(rename)); changes++; }
        } else if (left.has(DataComponents.CUSTOM_NAME)) {
            out.remove(DataComponents.CUSTOM_NAME); changes++;
        }
        int pastLeft = left.getOrDefault(DataComponents.REPAIR_COST, 0);
        int pastRight = right.getOrDefault(DataComponents.REPAIR_COST, 0);
        int price = (int) Math.clamp((long) pastLeft + pastRight + changes, 0, Integer.MAX_VALUE);
        if (!creative && price >= maxCost) return new Plan(ItemStack.EMPTY, price);
        out.set(DataComponents.REPAIR_COST, AnvilMenu.calculateIncreasedRepairCost(Math.max(pastLeft, pastRight)));
        EnchantmentHelper.setEnchantments(out, combined.toImmutable());
        return new Plan(out, price);
    }

    private static boolean special(Holder<Enchantment> key) {
        return key.is(KitchenEnchantmentTable.QUICK_KNIFE) || key.is(KitchenEnchantmentTable.SWEEP);
    }

    @Override public void close() { HandlerList.unregisterAll(this); offered.clear(); }
}
