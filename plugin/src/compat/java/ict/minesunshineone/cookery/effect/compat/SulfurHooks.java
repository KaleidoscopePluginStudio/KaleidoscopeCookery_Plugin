package ict.minesunshineone.cookery.effect.compat;

import java.lang.reflect.Method;
import java.util.function.BiConsumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import org.bukkit.event.entity.EntityTargetEvent;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Hooks Mob.setTarget across 1.21.1-26.3, gated by NativeHookRegistry.activeMask when 0 sulfur holders exist. */
public final class SulfurHooks implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:sulfur_target";

    private final NativeHookInstaller.SlottedHook hook;
    private boolean active;
    private boolean closed;

    public SulfurHooks(BiConsumer<Object, Object> callback) {
        int argCount;
        try {
            Method setTarget = resolveSetTarget();
            argCount = setTarget.getParameterCount();
            Mob.class.getDeclaredField("target");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native sulfur target binding changed", error);
        }
        int matchedArgCount = argCount;
        this.hook = NativeHookInstaller.installSlotted(
                Mob.class.getClassLoader(),
                HOOK_KEY,
                callback,
                named(Mob.class.getName()),
                1,
                false,
                false,
                slot -> (builder, type, loader, module, domain) ->
                        builder.visit(NativeHookInstaller.adviceForSlot(TargetAdvice.class, slot)
                                .on(named("setTarget").and(takesArguments(matchedArgCount)))));
    }

    public synchronized void setActive(boolean active) {
        if (this.closed || this.active == active) {
            return;
        }
        this.active = active;
        this.hook.setActive(active);
    }

    static Method resolveSetTarget() throws NoSuchMethodException {
        try {
            return Mob.class.getDeclaredMethod("setTarget", LivingEntity.class, EntityTargetEvent.TargetReason.class);
        } catch (NoSuchMethodException legacyThreeArg) {
            return Mob.class.getDeclaredMethod("setTarget", LivingEntity.class, EntityTargetEvent.TargetReason.class, boolean.class);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.active = false;
        this.hook.close();
    }

    public static final class TargetAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor,
                                @NativeHookInstaller.HookSlot int slot,
                                @Advice.FieldValue("target") Object target) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (callback instanceof BiConsumer consumer) {
                consumer.accept(actor, target);
            }
        }
    }
}
