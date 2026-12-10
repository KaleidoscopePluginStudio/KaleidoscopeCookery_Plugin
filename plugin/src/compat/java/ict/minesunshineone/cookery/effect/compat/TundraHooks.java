package ict.minesunshineone.cookery.effect.compat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) Tundra Strider speed and powder-snow walking hooks via NativeHookRegistry slot & activeMask. */
public final class TundraHooks implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:tundra";

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface HookSlot { }

    private final ClassLoader serverLoader;
    private final int slot;
    private final BiFunction<Object, String, Object> callback;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private boolean active;
    private boolean closed;

    public TundraHooks(BiFunction<Object, String, Object> callback) {
        this.serverLoader = Entity.class.getClassLoader();
        this.callback = callback;
        try {
            Entity.class.getDeclaredMethod("getBlockSpeedFactor");
            PowderSnowBlock.class.getDeclaredMethod("canEntityWalkOnPowderSnow", Entity.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Tundra native signatures changed", error);
        }
        this.slot = NativeHookInstaller.allocateSlot(this.serverLoader, HOOK_KEY);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        int boundSlot = this.slot;
        this.transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        applied.add(type.getName());
                    }
                }).type(namedOneOf("net.minecraft.world.entity.Entity", "net.minecraft.world.level.block.PowderSnowBlock"))
                .transform((builder, type, loader, module, domain) -> type.getName().endsWith(".Entity")
                        ? builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundSlot).to(SpeedAdvice.class)
                                .on(named("getBlockSpeedFactor").and(takesArguments(0))))
                        : builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundSlot).to(WalkAdvice.class)
                                .on(named("canEntityWalkOnPowderSnow").and(takesArguments(1)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.size() != 2) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native tundra effects not fully installed: " + applied, failure.get());
        }
    }

    public synchronized void setActive(boolean active) {
        if (this.closed || this.active == active) {
            return;
        }
        this.active = active;
        if (active) {
            NativeHookInstaller.bindSlot(this.serverLoader, this.slot, this.callback);
        } else {
            NativeHookInstaller.unbindSlot(this.serverLoader, this.slot, this.callback);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.active = false;
        NativeHookInstaller.unbindSlot(this.serverLoader, this.slot, this.callback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native tundra reset rejected");
        }
    }

    public static final class SpeedAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Float enter(@Advice.This Object actor, @HookSlot int slot) {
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
        public static Boolean enter(@Advice.Argument(0) Object actor, @HookSlot int slot) {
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
