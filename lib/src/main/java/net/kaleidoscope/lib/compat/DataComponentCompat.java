package net.kaleidoscope.lib.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Multi-version (1.21.1-26.3) data component queries backed by CraftEngine's Item/DataComponentKeys API
 * so main bytecode never links Paper 1.21.4+ DataComponentTypes.
 */
public final class DataComponentCompat {
    private DataComponentCompat() { }

    public static Item wrap(ItemStack stack) {
        return stack == null ? null : BukkitItemManager.instance().wrap(stack);
    }

    public static boolean hasComponent(ItemStack stack, Key componentKey) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = wrap(stack);
        return item != null && item.hasComponent(componentKey);
    }

    public static Object getJavaComponent(ItemStack stack, Key componentKey) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        Item item = wrap(stack);
        return item == null ? null : item.getComponentAsJava(componentKey);
    }

    public static boolean hasFood(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = wrap(stack);
        if (item != null && item.hasComponent(DataComponentKeys.FOOD)) {
            return true;
        }
        if (!VersionHelper.isOrAbove1_21_4) {
            ItemMeta meta = stack.getItemMeta();
            return meta != null && meta.hasFood();
        }
        return false;
    }

    public static boolean hasConsumable(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (VersionHelper.isOrAbove1_21_2) {
            return hasComponent(stack, DataComponentKeys.CONSUMABLE);
        }
        return hasFood(stack);
    }

    public static boolean hasUseRemainder(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !VersionHelper.isOrAbove1_21_2) {
            return false;
        }
        return hasComponent(stack, DataComponentKeys.USE_REMAINDER);
    }

    public static boolean hasEquippable(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !VersionHelper.isOrAbove1_21_2) {
            return false;
        }
        return hasComponent(stack, DataComponentKeys.EQUIPPABLE);
    }

    public static Key potionId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        return potionId(wrap(stack));
    }

    public static Key potionId(Item item) {
        if (item == null || item.isEmpty()) {
            return null;
        }
        Object value = item.getComponentAsJava(DataComponentKeys.POTION_CONTENTS);
        if (value instanceof String text) {
            return Key.of(text);
        }
        if (value instanceof Map<?, ?> map && map.get("potion") instanceof String text) {
            return Key.of(text);
        }
        return null;
    }

    /**
     * Returns all status effect IDs declared in the item's native consumable/food component across 1.21.1-26.3.
     */
    public static List<String> consumeEffectIds(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        if (VersionHelper.isOrAbove1_21_2) {
            Object consumable = getJavaComponent(stack, DataComponentKeys.CONSUMABLE);
            if (consumable instanceof Map<?, ?> map && map.get("on_consume_effects") instanceof List<?> effects) {
                for (Object raw : effects) {
                    if (!(raw instanceof Map<?, ?> effectMap)) {
                        continue;
                    }
                    Object applied = effectMap.get("effects");
                    if (applied instanceof List<?> potions) {
                        for (Object potion : potions) {
                            if (potion instanceof Map<?, ?> potionMap && potionMap.get("id") instanceof String id) {
                                result.add(id);
                            }
                        }
                    }
                }
            }
        } else {
            Object food = getJavaComponent(stack, DataComponentKeys.FOOD);
            if (food instanceof Map<?, ?> map && map.get("effects") instanceof List<?> effects) {
                for (Object raw : effects) {
                    if (raw instanceof Map<?, ?> effectMap
                            && effectMap.get("effect") instanceof Map<?, ?> potionMap
                            && potionMap.get("id") instanceof String id) {
                        result.add(id);
                    }
                }
            }
        }
        return List.copyOf(result);
    }
}
