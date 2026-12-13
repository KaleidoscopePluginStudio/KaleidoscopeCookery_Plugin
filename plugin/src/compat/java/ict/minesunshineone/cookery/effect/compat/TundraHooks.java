package ict.minesunshineone.cookery.effect.compat;

import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) Tundra Strider speed and powder-snow walking hooks via NativeHookRegistry slot & activeMask. */
public final class TundraHooks implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:tundra";

    private final NativeHookInstaller.SlottedHook hook;
    private boolean active;
    private boolean closed;

    public TundraHooks(BiFunction<Object, String, Object> callback) {
        try {
            Entity.class.getDeclaredMethod("getBlockSpeedFactor");
            PowderSnowBlock.class.getDeclaredMethod("canEntityWalkOnPowderSnow", Entity.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Tundra native signatures changed", error);
        }
        this.hook = NativeHookInstaller.installSlotted(
                Entity.class.getClassLoader(),
                HOOK_KEY,
                callback,
                namedOneOf("net.minecraft.world.entity.Entity", "net.minecraft.world.level.block.PowderSnowBlock"),
                2,
                false,
                false,
                slot -> (builder, type, loader, module, domain) -> type.getName().endsWith(".Entity")
                        ? builder.visit(NativeHookInstaller.adviceForSlot(SpeedAdvice.class, slot)
                                .on(named("getBlockSpeedFactor").and(takesArguments(0))))
                        : builder.visit(NativeHookInstaller.adviceForSlot(WalkAdvice.class, slot)
                                .on(named("canEntityWalkOnPowderSnow").and(takesArguments(1)))));
    }

    public synchronized void setActive(boolean active) {
        if (this.closed || this.active == active) {
            return;
        }
        this.active = active;
        this.hook.setActive(active);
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

    public static final class SpeedAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Float enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return null;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            return callback instanceof BiFunction function ? (Float) function.apply(actor, "speed") : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Float override, @Advice.Return(readOnly = false) float result) {
            if (override != null) {
                result = override;
            }
        }
    }

    public static final class WalkAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Boolean enter(@Advice.Argument(0) Object actor, @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return null;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            return callback instanceof BiFunction function ? (Boolean) function.apply(actor, "walk") : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Boolean override, @Advice.Return(readOnly = false) boolean result) {
            if (override != null) {
                result = override;
            }
        }
    }
}
