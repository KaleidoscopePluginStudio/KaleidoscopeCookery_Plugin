package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.momirealms.craftengine.bukkit.util.RegistryUtils;

/** Shared native enchanting bindings. Cache accessors only, never a world's registry or holders. */
public final class EnchantmentCompat {
    private EnchantmentCompat() { }

    /** Bound separately from registry lookups so callers can initialize item components first. */
    public static final class Values {
        public static final Values INSTANCE = new Values();
        private final MethodHandle itemHolder = resolveItemHolder();
        private final MethodHandle enchantment = resolveMember("enchantment");
        private final MethodHandle level = resolveMember("level");

        private Values() { }

        private static MethodHandle resolveItemHolder() {
            for (String name : new String[]{"typeHolder", "getItemHolder"}) {
                try {
                    return MethodHandles.publicLookup().unreflect(ItemStack.class.getMethod(name));
                } catch (NoSuchMethodException ignored) {
                    // Try the legacy accessor.
                } catch (IllegalAccessException error) {
                    throw new IllegalStateException("Cannot unreflect ItemStack holder accessor", error);
                }
            }
            throw new IllegalStateException("Cannot resolve ItemStack item holder accessor");
        }

        private static MethodHandle resolveMember(String name) {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            try {
                return lookup.unreflect(EnchantmentInstance.class.getMethod(name));
            } catch (NoSuchMethodException legacyField) {
                try {
                    return lookup.unreflectGetter(EnchantmentInstance.class.getField(name));
                } catch (ReflectiveOperationException error) {
                    throw new IllegalStateException("Cannot resolve EnchantmentInstance." + name, error);
                }
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect EnchantmentInstance." + name, error);
            }
        }

        @SuppressWarnings("unchecked")
        public Holder<Item> itemHolder(ItemStack stack) {
            try {
                return (Holder<Item>) itemHolder.invoke(stack);
            } catch (Throwable error) {
                throw failure("Cannot read ItemStack holder", error);
            }
        }

        @SuppressWarnings("unchecked")
        public Holder<Enchantment> enchantmentOf(EnchantmentInstance instance) {
            try {
                return (Holder<Enchantment>) enchantment.invoke(instance);
            } catch (Throwable error) {
                throw failure("Cannot read EnchantmentInstance enchantment", error);
            }
        }

        public int levelOf(EnchantmentInstance instance) {
            try {
                return (int) level.invoke(instance);
            } catch (Throwable error) {
                throw failure("Cannot read EnchantmentInstance level", error);
            }
        }
    }

    public static final class Lookup {
        public static final Lookup INSTANCE = new Lookup();
        // On 1.21.1 the inherited lookupOrThrow returns RegistryLookup, not Registry.
        private final MethodHandle registry = resolve(RegistryAccess.class, ResourceKey.class, Registry.class,
                "lookupOrThrow", "registryOrThrow");
        private final MethodHandle tag = resolve(Registry.class, TagKey.class, Optional.class, "get", "getTag");

        private Lookup() { }

        private static MethodHandle resolve(Class<?> owner, Class<?> parameter, Class<?> result, String... names) {
            for (String name : names) {
                try {
                    Method method = owner.getMethod(name, parameter);
                    if (result.isAssignableFrom(method.getReturnType())) {
                        return MethodHandles.publicLookup().unreflect(method);
                    }
                } catch (NoSuchMethodException ignored) {
                    // Try the legacy name.
                } catch (IllegalAccessException error) {
                    throw new IllegalStateException("Cannot unreflect " + owner.getSimpleName() + "." + name, error);
                }
            }
            throw new IllegalStateException("Cannot resolve " + owner.getSimpleName() + "." + String.join("/", names)
                    + (owner == Registry.class ? "(TagKey)" : ""));
        }

        @SuppressWarnings("unchecked")
        public Registry<Enchantment> registry(RegistryAccess access) {
            try {
                return (Registry<Enchantment>) registry.invoke(access, Registries.ENCHANTMENT);
            } catch (Throwable error) {
                throw failure("Cannot resolve enchantment registry", error);
            }
        }

        @SuppressWarnings("unchecked")
        public Holder.Reference<Enchantment> enchantment(Registry<Enchantment> registry, ResourceKey<Enchantment> key) {
            try {
                return (Holder.Reference<Enchantment>) RegistryUtils.getHolder(registry, key);
            } catch (Throwable error) {
                throw failure("Cannot look up enchantment holder " + key, error);
            }
        }

        @SuppressWarnings("unchecked")
        public HolderSet.Named<Enchantment> tag(Registry<Enchantment> registry, TagKey<Enchantment> key) {
            try {
                Optional<HolderSet.Named<Enchantment>> found = (Optional<HolderSet.Named<Enchantment>>) tag.invoke(registry, key);
                return found.orElse(null);
            } catch (Throwable error) {
                throw failure("Cannot look up enchantment tag " + key, error);
            }
        }
    }

    private static IllegalStateException failure(String message, Throwable error) {
        if (error instanceof Error err) {
            throw err;
        }
        return new IllegalStateException(message, error);
    }
}
