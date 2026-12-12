package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import net.kyori.adventure.key.Key;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.item.recipe.remainder.CraftRemainder;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.inventory.CraftItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackTemplateProxy;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Multi-version (1.21.1-26.3) ItemStack conversion, crafting remainder, and player cooldown helpers.
 * Bridges 26.3 ItemInstance / 26.1+ ItemStackTemplate / 1.21.1-1.21.11 ItemStack seamlessly.
 */
public final class ItemCompat {
    private static volatile MethodHandle asBukkitCopyHandle;
    private static final MethodHandle HAS_ITEM_COOLDOWN = resolveOptional(HumanEntity.class, "hasCooldown", ItemStack.class);
    private static final MethodHandle GET_ITEM_COOLDOWN = resolveOptional(HumanEntity.class, "getCooldown", ItemStack.class);
    private static final MethodHandle SET_ITEM_COOLDOWN = resolveOptional(HumanEntity.class, "setCooldown", ItemStack.class, int.class);
    private static final MethodHandle GET_KEY_COOLDOWN = resolveOptional(HumanEntity.class, "getCooldown", Key.class);
    private static final MethodHandle SET_KEY_COOLDOWN = resolveOptional(HumanEntity.class, "setCooldown", Key.class, int.class);

    private ItemCompat() { }

    private static MethodHandle resolveOptional(Class<?> owner, String name, Class<?>... params) {
        try {
            return MethodHandles.publicLookup().unreflect(owner.getMethod(name, params));
        } catch (ReflectiveOperationException absentOnOlderPaper) {
            return null;
        }
    }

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

    public static boolean hasCooldown(Player player, ItemStack item) {
        if (player == null || item == null || item.isEmpty()) {
            return false;
        }
        if (HAS_ITEM_COOLDOWN != null) {
            try {
                return (boolean) HAS_ITEM_COOLDOWN.invoke(player, item);
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot query item cooldown", error);
            }
        }
        return player.hasCooldown(item.getType());
    }

    public static int getCooldown(Player player, ItemStack item) {
        if (player == null || item == null || item.isEmpty()) {
            return 0;
        }
        if (GET_ITEM_COOLDOWN != null) {
            try {
                return (int) GET_ITEM_COOLDOWN.invoke(player, item);
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot read item cooldown", error);
            }
        }
        return player.getCooldown(item.getType());
    }

    public static void setCooldown(Player player, ItemStack item, int ticks) {
        if (player == null || item == null || item.isEmpty()) {
            return;
        }
        if (SET_ITEM_COOLDOWN != null) {
            try {
                SET_ITEM_COOLDOWN.invoke(player, item, ticks);
                return;
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot set item cooldown", error);
            }
        }
        player.setCooldown(item.getType(), ticks);
    }

    public static boolean hasKeyCooldown(Player player, String namespacedKey, Material fallbackMaterial) {
        if (player == null) {
            return false;
        }
        if (GET_KEY_COOLDOWN != null) {
            try {
                return (int) GET_KEY_COOLDOWN.invoke(player, Key.key(namespacedKey)) > 0;
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot query key cooldown", error);
            }
        }
        return fallbackMaterial != null && player.hasCooldown(fallbackMaterial);
    }

    public static void setKeyCooldown(Player player, String namespacedKey, Material fallbackMaterial, int ticks) {
        if (player == null) {
            return;
        }
        if (SET_KEY_COOLDOWN != null) {
            try {
                SET_KEY_COOLDOWN.invoke(player, Key.key(namespacedKey), ticks);
                return;
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot set key cooldown", error);
            }
        }
        if (fallbackMaterial != null) {
            player.setCooldown(fallbackMaterial, ticks);
        }
    }

    public static Object craftingRemainder(net.momirealms.craftengine.core.util.Key recipeId, Object nmsStack) {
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
