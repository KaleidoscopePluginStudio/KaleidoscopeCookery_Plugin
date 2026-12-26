package net.kaleidoscope.lib.consumption.compat;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native ByteBuddy hook on ItemStack.finishUsingItem(Level, LivingEntity),
 * dispatching raw NMS stacks through {@link NativeHookRegistry} without referencing CraftItemStack
 * (avoiding 26.3 ItemInstance descriptor mismatch on 1.21.1-26.2).
 */
public final class NativeConsumptionHook implements AutoCloseable {
    public static final String KEY_ENTER = "kaleidoscope:consume_enter";
    public static final String KEY_EXIT = "kaleidoscope:consume_exit";

    private final ClassLoader serverLoader;
    private final NativeHookInstaller.InstalledHook hook;
    private final Object[] callbacks;
    private boolean closed;

    private NativeConsumptionHook(
            BiFunction<LivingEntity, Object, Object[]> enterCallback,
            BiConsumer<LivingEntity, ItemStack> exitCallback) {
        try {
            net.minecraft.world.item.ItemStack.class.getMethod(
                    "finishUsingItem", Level.class, net.minecraft.world.entity.LivingEntity.class);
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Native ItemStack.finishUsingItem API is unavailable", error);
        }
        this.serverLoader = net.minecraft.world.item.ItemStack.class.getClassLoader();
        this.callbacks = new Object[] {enterCallback, exitCallback};
        NativeHookInstaller.bindSlot(this.serverLoader, NativeHookRegistry.SLOT_CONSUMPTION, this.callbacks);
        try {
            this.hook = NativeHookInstaller.retransform(
                    "NativeConsumptionHook",
                    named("net.minecraft.world.item.ItemStack"),
                    1,
                    (builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(2)))));
        } catch (Throwable error) {
            NativeHookInstaller.unbindSlot(this.serverLoader, NativeHookRegistry.SLOT_CONSUMPTION, this.callbacks);
            throw error;
        }
    }

    public static AutoCloseable install(
            BiFunction<LivingEntity, Object, Object[]> enterCallback,
            BiConsumer<LivingEntity, ItemStack> exitCallback) {
        return new NativeConsumptionHook(enterCallback, exitCallback);
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        NativeHookInstaller.unbindSlot(this.serverLoader, NativeHookRegistry.SLOT_CONSUMPTION, this.callbacks);
        this.hook.close();
    }

    public static final class FinishAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object nativeStack,
                                    @Advice.Argument(1) Entity nativeActor,
                                    @Advice.Local("actor") LivingEntity actor,
                                    @Advice.Local("food") ItemStack food,
                                    @Advice.Local("replacement") Object replacement) {
            if ((NativeHookRegistry.activeMask & (1L << NativeHookRegistry.SLOT_CONSUMPTION)) == 0L) {
                return false;
            }
            org.bukkit.entity.Entity bukkit = nativeActor.getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                Object pair = NativeHookRegistry.getSlot(NativeHookRegistry.SLOT_CONSUMPTION);
                if (pair instanceof Object[] arr && arr.length >= 2 && arr[0] instanceof BiFunction enterFn) {
                    Object outcome = enterFn.apply(actor, nativeStack);
                    if (outcome instanceof Object[] tuple && tuple.length >= 3) {
                        food = (ItemStack) tuple[2];
                        if (Boolean.TRUE.equals(tuple[0])) {
                            replacement = tuple[1];
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object nativeStack,
                                @Advice.Enter boolean cancelled,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result,
                                @Advice.Local("actor") LivingEntity actor,
                                @Advice.Local("food") ItemStack food,
                                @Advice.Local("replacement") Object replacement) {
            if (cancelled) {
                result = replacement == null ? nativeStack : replacement;
                return;
            }
            if (actor == null || food == null
                    || (NativeHookRegistry.activeMask & (1L << NativeHookRegistry.SLOT_CONSUMPTION)) == 0L) {
                return;
            }
            Object pair = NativeHookRegistry.getSlot(NativeHookRegistry.SLOT_CONSUMPTION);
            if (pair instanceof Object[] arr && arr.length >= 2 && arr[1] instanceof BiConsumer exitFn) {
                exitFn.accept(actor, food);
            }
        }
    }
}
