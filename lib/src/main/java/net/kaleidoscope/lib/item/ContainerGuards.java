package net.kaleidoscope.lib.item;

import net.kaleidoscope.lib.compat.DataComponentCompat;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.util.ItemUtils;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * Shared nested-container anti-exploit guards usable across all Kaleidoscope plugins.
 */
public final class ContainerGuards {
    private ContainerGuards() { }

    /**
     * Returns {@code true} if the CraftEngine item is a shulker box, bundle, or carries a
     * {@code minecraft:container} or {@code minecraft:bundle_contents} data component.
     */
    public static boolean isNestedContainer(Item item) {
        if (ItemUtils.isEmpty(item)) {
            return false;
        }
        String vanillaPath = item.vanillaId().value();
        if (isContainerPath(vanillaPath)) {
            return true;
        }
        return item.hasComponent(DataComponentKeys.CONTAINER)
                || item.hasComponent(DataComponentKeys.BUNDLE_CONTENTS);
    }

    /**
     * Returns {@code true} if the Bukkit item is a shulker box, bundle, or carries a
     * {@code minecraft:container} or {@code minecraft:bundle_contents} data component.
     */
    public static boolean isNestedContainer(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (isContainerMaterial(stack.getType())) {
            return true;
        }
        return DataComponentCompat.hasComponent(stack, DataComponentKeys.CONTAINER)
                || DataComponentCompat.hasComponent(stack, DataComponentKeys.BUNDLE_CONTENTS);
    }

    public static boolean isContainerMaterial(Material type) {
        if (type == null || type.isAir()) {
            return false;
        }
        String name = type.name();
        return name.endsWith("SHULKER_BOX") || name.endsWith("BUNDLE");
    }

    private static boolean isContainerPath(String path) {
        return path != null && (path.endsWith("shulker_box") || path.endsWith("bundle"));
    }
}
