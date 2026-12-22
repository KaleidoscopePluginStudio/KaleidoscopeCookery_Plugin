package ict.minesunshineone.cookery.enchant.compat;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringUtil;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Makes native anvil semantics available to actual CE tools across MC 1.21.1-26.3. */
public final class KitchenEnchantmentAnvil implements Listener, AutoCloseable {
    private static final StackWalker STACK = StackWalker.getInstance();
    private static final Method STACK_REPAIR_CHECK = findMethod(ItemStack.class, "isValidRepairItem", ItemStack.class);
    private static final Method ITEM_REPAIR_CHECK = findMethod(Item.class, "isValidRepairItem", ItemStack.class, ItemStack.class);

    private final Map<AnvilMenu, Preview> offered = Collections.synchronizedMap(new WeakHashMap<>());

    public KitchenEnchantmentAnvil(JavaPlugin owner) {
        Bukkit.getPluginManager().registerEvents(this, owner);
    }

    private static Method findMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    private static boolean isValidRepairItem(ItemStack left, ItemStack right) {
        try {
            if (STACK_REPAIR_CHECK != null) {
                return (boolean) STACK_REPAIR_CHECK.invoke(left, right);
            }
            if (ITEM_REPAIR_CHECK != null) {
                return (boolean) ITEM_REPAIR_CHECK.invoke(left.getItem(), left, right);
            }
            return false;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot check repair eligibility", error);
        }
    }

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
                || !craft.isValid() || craft.isDead()) {
            return null;
        }
        return craft.getHandle().containerMenu instanceof AnvilMenu menu && menu.getBukkitView() == event.getView() ? menu : null;
    }

    private static String ceIdentity(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        Key id = BukkitItemManager.instance().customId(ItemStackUtils.asCraftMirror(stack));
        return id == null ? null : id.asString();
    }

    private static ItemStack result(PrepareAnvilEvent event) {
        return event.getResult() == null ? ItemStack.EMPTY : ((ItemStack) ItemStackUtils.unwrap(event.getResult())).copy();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void prepare(PrepareAnvilEvent event) {
        AnvilMenu menu = menu(event);
        if (menu == null) {
            return;
        }
        ItemStack left = menu.getSlot(0).getItem();
        ItemStack right = menu.getSlot(1).getItem();
        if (left.isEmpty() || right.isEmpty()) {
            this.offered.remove(menu);
            return;
        }
        String leftId = ceIdentity(left);
        String rightId = ceIdentity(right);
        if (KitchenEnchantmentTable.allowed(leftId) == null && KitchenEnchantmentTable.allowed(rightId) == null) {
            this.offered.remove(menu);
            return;
        }

        Phase phase = phase();
        if (phase == Phase.FINAL_RESULT) {
            Preview preview = this.offered.remove(menu);
            if (preview != null) {
                if (finalPriceAllowed(preview.approved(), preview.matches(left, right, menu.itemName),
                        !preview.plan().item().isEmpty(), ItemStack.matches(preview.plan().item(), result(event)), menu.getCost())) {
                    menu.cost.set(preview.plan().price());
                }
                return;
            }
        } else if (phase == Phase.NATIVE_PREPARE) {
            this.offered.remove(menu);
        } else {
            return;
        }
        ServerPlayer player = ((CraftPlayer) event.getView().getPlayer()).getHandle();
        Plan plan = plan(left, leftId, right, rightId, menu.itemName, menu.maximumRepairCost,
                menu.bypassEnchantmentLevelRestriction, player.hasInfiniteMaterials());
        if (plan == null) {
            return;
        }
        menu.cost.set(plan.price());
        menu.repairItemCountCost = 0;
        event.setResult(plan.item().isEmpty() ? null : ItemStackUtils.getBukkitStack(plan.item()).clone());
        if (phase == Phase.NATIVE_PREPARE) {
            this.offered.put(menu, new Preview(left.copy(), right.copy(), menu.itemName, plan, false));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void respectOtherResultListeners(PrepareAnvilEvent event) {
        AnvilMenu menu = menu(event);
        if (menu == null) {
            return;
        }
        Preview preview = this.offered.get(menu);
        if (preview == null || phase() != Phase.NATIVE_PREPARE) {
            return;
        }
        if (menu.getCost() == preview.plan().price() && menu.repairItemCountCost == 0
                && ItemStack.matches(preview.plan().item(), result(event))
                && preview.matches(menu.getSlot(0).getItem(), menu.getSlot(1).getItem(), menu.itemName)) {
            this.offered.put(menu, new Preview(preview.left(), preview.right(), preview.name(), preview.plan(), true));
        }
    }

    static boolean finalPriceAllowed(boolean approved, boolean unchangedInputs, boolean nonempty,
                                     boolean unchangedOutput, int nativePrice) {
        return approved && unchangedInputs && nonempty && unchangedOutput && nativePrice == -1;
    }

    record Preview(ItemStack left, ItemStack right, String name, Plan plan, boolean approved) {
        boolean matches(ItemStack a, ItemStack b, String currentName) {
            return Objects.equals(this.name, currentName) && ItemStack.matches(this.left, a) && ItemStack.matches(this.right, b);
        }
    }

    record Plan(ItemStack item, int price) {
        private static final Plan DENIED = new Plan(ItemStack.EMPTY, -1);
    }

    static Plan plan(ItemStack left, String leftId, ItemStack right, String rightId, String rename,
                     int maxCost, boolean bypassMaxLevel, boolean creative) {
        if (left.isEmpty() || right.isEmpty()) {
            return null;
        }
        ResourceKey<Enchantment> leftTool = KitchenEnchantmentTable.allowed(leftId);
        ResourceKey<Enchantment> rightTool = KitchenEnchantmentTable.allowed(rightId);
        boolean book = right.has(DataComponents.STORED_ENCHANTMENTS);
        boolean sameCarrier = ItemStack.isSameItem(left, right);
        if (!book && sameCarrier && (leftTool != null || rightTool != null) && !Objects.equals(leftId, rightId)) {
            return Plan.DENIED;
        }
        if (leftTool == null || !EnchantmentHelper.canStoreEnchantments(left)) {
            return null;
        }
        if (left.isDamageableItem() && isValidRepairItem(left, right)) {
            return null;
        }
        if (!book && (rightTool == null || !Objects.equals(leftId, rightId) || !left.isDamageableItem())) {
            return null;
        }
        ItemEnchantments incoming = EnchantmentHelper.getEnchantmentsForCrafting(right);
        if (leftTool != KitchenEnchantmentTable.SWEEP && incoming.keySet().stream().noneMatch(KitchenEnchantmentAnvil::special)) {
            return null;
        }

        ItemStack out = left.copy();
        int changes = 0;
        if (!book) {
            int max = out.getMaxDamage();
            long remaining = (long) left.getMaxDamage() - left.getDamageValue()
                    + right.getMaxDamage() - right.getDamageValue() + (long) max * 12 / 100;
            int combined = (int) Math.clamp((long) max - remaining, 0, Integer.MAX_VALUE);
            if (combined < out.getDamageValue()) {
                out.setDamageValue(combined);
                changes += 2;
            }
        }

        ItemStack eligibility = leftTool == KitchenEnchantmentTable.SWEEP ? left.transmuteCopy(Items.IRON_SWORD) : left;
        ItemEnchantments.Mutable combined = new ItemEnchantments.Mutable(EnchantmentHelper.getEnchantmentsForCrafting(left));
        boolean accepted = false;
        boolean rejected = false;
        for (it.unimi.dsi.fastutil.objects.Object2IntMap.Entry<Holder<Enchantment>> entry : incoming.entrySet()) {
            Holder<Enchantment> enchant = entry.getKey();
            Enchantment trait = enchant.value();
            int existing = combined.getLevel(enchant);
            int next = existing == entry.getIntValue() ? existing + 1 : Math.max(existing, entry.getIntValue());
            boolean allowed = special(enchant)
                    ? KitchenEnchantmentTable.enabled(enchant.is(KitchenEnchantmentTable.SWEEP)
                            ? KitchenEnchantmentTable.SWEEP : KitchenEnchantmentTable.QUICK_KNIFE) && (creative || enchant.is(leftTool))
                    : creative || trait.canEnchant(eligibility);
            for (Holder<Enchantment> prior : combined.keySet()) {
                if (!prior.equals(enchant) && !Enchantment.areCompatible(enchant, prior)) {
                    allowed = false;
                    changes++;
                }
            }
            if (!allowed) {
                rejected = true;
                continue;
            }
            accepted = true;
            if (!bypassMaxLevel) {
                next = Math.min(next, trait.getMaxLevel());
            }
            combined.set(enchant, next);
            int cost = trait.getAnvilCost();
            changes += (book ? Math.max(1, cost / 2) : cost) * next;
            if (left.getCount() > 1) {
                changes = 40;
            }
        }
        if (rejected && !accepted) {
            return Plan.DENIED;
        }
        if (changes == 0) {
            return null;
        }
        if (!StringUtil.isBlank(rename)) {
            if (!rename.equals(left.getHoverName().getString())) {
                out.set(DataComponents.CUSTOM_NAME, Component.literal(rename));
                changes++;
            }
        } else if (left.has(DataComponents.CUSTOM_NAME)) {
            out.remove(DataComponents.CUSTOM_NAME);
            changes++;
        }
        int pastLeft = left.getOrDefault(DataComponents.REPAIR_COST, 0);
        int pastRight = right.getOrDefault(DataComponents.REPAIR_COST, 0);
        int price = (int) Math.clamp((long) pastLeft + pastRight + changes, 0, Integer.MAX_VALUE);
        if (!creative && price >= maxCost) {
            return new Plan(ItemStack.EMPTY, price);
        }
        out.set(DataComponents.REPAIR_COST, AnvilMenu.calculateIncreasedRepairCost(Math.max(pastLeft, pastRight)));
        EnchantmentHelper.setEnchantments(out, combined.toImmutable());
        return new Plan(out, price);
    }

    private static boolean special(Holder<Enchantment> key) {
        return key.is(KitchenEnchantmentTable.QUICK_KNIFE) || key.is(KitchenEnchantmentTable.SWEEP);
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        this.offered.clear();
    }
}
