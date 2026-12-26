package ict.minesunshineone.cookery.entity.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) Villager wantsToPickUp hook (probes npc.villager.Villager vs npc.Villager & 1/2 args). */
public final class VillagerWantedHooks implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:villager_wanted";
    private static final Set<Key> WANTED = Set.of(
            "tomato", "tomato_seed", "red_chili", "green_chili", "chili_seed", "lettuce", "lettuce_seed")
            .stream().map(id -> Key.of("kaleidoscopecookery:" + id)).collect(Collectors.toUnmodifiableSet());

    private final MethodHandle getInventoryHandle;
    private final MethodHandle canAddItemHandle;
    private final NativeHookInstaller.SlottedHook hook;

    public VillagerWantedHooks() {
        Class<?> villagerClass = resolveVillagerClass();
        Method getInventoryMethod = resolveGetInventory(villagerClass);
        Method canAddItemMethod = resolveCanAddItem(getInventoryMethod.getReturnType());
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            this.getInventoryHandle = lookup.unreflect(getInventoryMethod)
                    .asType(MethodType.methodType(Object.class, Object.class));
            this.canAddItemHandle = lookup.unreflect(canAddItemMethod)
                    .asType(MethodType.methodType(boolean.class, Object.class, ItemStack.class));
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot unreflect villager inventory methods", error);
        }
        BiPredicate<Object, Object> callback = this::wantedForVillager;
        Method targetMethod = resolveWantsToPickUp(villagerClass);
        int argCount = targetMethod.getParameterCount();
        Class<?> adviceClass = argCount == 2 ? WantedTwoArg.class : WantedOneArg.class;
        this.hook = NativeHookInstaller.installSlotted(
                villagerClass.getClassLoader(),
                HOOK_KEY,
                callback,
                named(villagerClass.getName()),
                1,
                slot -> (builder, type, loader, module, domain) ->
                        builder.visit(NativeHookInstaller.adviceForSlot(adviceClass, slot)
                                .on(named("wantsToPickUp").and(takesArguments(argCount)))));
    }

    private static Class<?> resolveVillagerClass() {
        for (String name : new String[]{
                "net.minecraft.world.entity.npc.villager.Villager",
                "net.minecraft.world.entity.npc.Villager"}) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException ignored) {
                // try next
            }
        }
        throw new IllegalStateException("Cannot resolve NMS Villager class");
    }

    private static Method resolveWantsToPickUp(Class<?> villagerClass) {
        try {
            return villagerClass.getDeclaredMethod("wantsToPickUp", ServerLevel.class, ItemStack.class);
        } catch (NoSuchMethodException legacyOneArg) {
            try {
                return villagerClass.getDeclaredMethod("wantsToPickUp", ItemStack.class);
            } catch (NoSuchMethodException error) {
                throw new IllegalStateException("Villager pickup native signature changed", error);
            }
        }
    }

    private static Method resolveGetInventory(Class<?> villagerClass) {
        try {
            return villagerClass.getMethod("getInventory");
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Villager.getInventory signature changed", error);
        }
    }

    private static Method resolveCanAddItem(Class<?> inventoryClass) {
        try {
            return inventoryClass.getMethod("canAddItem", ItemStack.class);
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Villager inventory canAddItem signature changed", error);
        }
    }

    public static boolean wanted(Object stack) {
        if (!(stack instanceof ItemStack nms) || nms.isEmpty() || !nms.has(DataComponents.CUSTOM_DATA)) {
            return false;
        }
        return WANTED.contains(ItemStackUtils.wrap(ItemStackUtils.asCraftMirror(nms)).id());
    }

    private boolean wantedForVillager(Object villager, Object stack) {
        if (!(stack instanceof ItemStack nms) || nms.isEmpty() || !nms.has(DataComponents.CUSTOM_DATA)) {
            return false;
        }
        if (!WANTED.contains(ItemStackUtils.wrap(ItemStackUtils.asCraftMirror(nms)).id())) {
            return false;
        }
        if (villager == null) {
            return false;
        }
        try {
            Object inventory = this.getInventoryHandle.invokeExact(villager);
            return inventory != null && (boolean) this.canAddItemHandle.invokeExact(inventory, nms);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            return false;
        }
    }

    @Override
    public void close() {
        this.hook.close();
    }

    public static final class WantedTwoArg {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object villager,
                                @Advice.Argument(1) Object stack,
                                @NativeHookInstaller.HookSlot int slot,
                                @Advice.Return(readOnly = false) boolean result) {
            if (!result && (NativeHookRegistry.activeMask & (1L << slot)) != 0L) {
                Object callback = NativeHookRegistry.getSlot(slot);
                if (callback instanceof BiPredicate predicate && predicate.test(villager, stack)) {
                    result = true;
                }
            }
        }
    }

    public static final class WantedOneArg {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object villager,
                                @Advice.Argument(0) Object stack,
                                @NativeHookInstaller.HookSlot int slot,
                                @Advice.Return(readOnly = false) boolean result) {
            if (!result && (NativeHookRegistry.activeMask & (1L << slot)) != 0L) {
                Object callback = NativeHookRegistry.getSlot(slot);
                if (callback instanceof BiPredicate predicate && predicate.test(villager, stack)) {
                    result = true;
                }
            }
        }
    }
}
