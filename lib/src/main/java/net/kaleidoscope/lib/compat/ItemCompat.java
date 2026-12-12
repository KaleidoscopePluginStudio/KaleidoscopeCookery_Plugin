package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.item.recipe.remainder.CraftRemainder;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.inventory.CraftItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackTemplateProxy;
import org.bukkit.inventory.ItemStack;

/**
 * Multi-version (1.21.1-26.3) ItemStack conversion and crafting remainder helpers.
 * Bridges 26.3 ItemInstance / 26.1+ ItemStackTemplate / 1.21.1-1.21.11 ItemStack seamlessly.
 */
public final class ItemCompat {
    private static volatile MethodHandle asBukkitCopyHandle;

    private ItemCompat() { }

    public static Object unwrap(ItemStack bukkitStack) {
        return ItemStackUtils.unwrap(bukkitStack);
    }

    public static Object asNMSCopy(ItemStack bukkitStack) {
        return CraftItemStackProxy.INSTANCE.asNMSCopy(bukkitStack);
    }

    public static ItemStack asCraftMirror(Object nmsStack) {
        return ItemStackUtils.asCraftMirror(nmsStack);
    }

    public static ItemStack asBukkitCopy(Object nmsStack) {
        if (nmsStack == null) {
            return null;
        }
        MethodHandle handle = resolveAsBukkitCopy();
        try {
            return (ItemStack) handle.invoke(nmsStack);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot copy native ItemStack to Bukkit ItemStack", error);
        }
    }

    public static Object craftingRemainder(Key recipeId, Object nmsStack) {
        if (nmsStack == null || ItemStackProxy.INSTANCE.isEmpty(nmsStack)) {
            return ItemStackProxy.EMPTY;
        }
        Item wrapped = BukkitItemManager.instance().wrap(nmsStack);
        ItemDefinition definition = wrapped.getDefinition().orElse(null);
        if (definition != null) {
            CraftRemainder remainder = definition.settings().craftRemainder();
            if (remainder != null) {
                Item remaining = remainder.remainder(recipeId, wrapped);
                return remaining == null ? ItemStackProxy.EMPTY : remaining.minecraftItem();
            }
        }
        Object nativeItem = ItemStackProxy.INSTANCE.getItem(nmsStack);
        if (VersionHelper.isOrAbove26_1) {
            Object template = ItemProxy.INSTANCE.getCraftingRemainderTemplate(nativeItem);
            return template == null ? ItemStackProxy.EMPTY : ItemStackTemplateProxy.INSTANCE.create(template);
        }
        if (VersionHelper.isOrAbove1_21_2) {
            return ItemProxy.INSTANCE.getCraftingRemainder(nativeItem);
        }
        Object remaining = ItemProxy.INSTANCE.getCraftingRemainingItem(nativeItem);
        return remaining == null ? ItemStackProxy.EMPTY : ItemStackProxy.INSTANCE.newInstance(remaining, 1);
    }

    private static MethodHandle resolveAsBukkitCopy() {
        MethodHandle cached = asBukkitCopyHandle;
        if (cached != null) {
            return cached;
        }
        synchronized (ItemCompat.class) {
            if (asBukkitCopyHandle != null) {
                return asBukkitCopyHandle;
            }
            Method method = null;
            for (Class<?> candidate : new Class<?>[]{
                    ItemStackProxy.CLASS,
                    EntityClassResolver.resolveOptional("net.minecraft.world.item.ItemInstance")}) {
                if (candidate == null) {
                    continue;
                }
                try {
                    method = CraftItemStackProxy.CLASS.getMethod("asBukkitCopy", candidate);
                    break;
                } catch (NoSuchMethodException ignored) {
                    // Try next candidate
                }
            }
            if (method == null) {
                throw new IllegalStateException("Cannot resolve CraftItemStack.asBukkitCopy");
            }
            try {
                asBukkitCopyHandle = MethodHandles.publicLookup().unreflect(method);
                return asBukkitCopyHandle;
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect CraftItemStack.asBukkitCopy", error);
            }
        }
    }
}
