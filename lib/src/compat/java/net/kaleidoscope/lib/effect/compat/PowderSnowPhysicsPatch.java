package net.kaleidoscope.lib.effect.compat;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.NamespacedKey;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native hook for PowderSnowBlock.canEntityWalkOnPowderSnow and LivingEntity.getBlockSpeedFactor.
 */
public final class PowderSnowPhysicsPatch implements AutoCloseable {
    public static final NamespacedKey WALK = new NamespacedKey("kaleidoscope_addons", "tundra_walk");

    private static volatile MethodHandle setActiveHandle;

    private final ResettableClassFileTransformer transformer;
    private final Instrumentation instrumentation;
    private boolean closed;

    public PowderSnowPhysicsPatch() {
        try {
            if (PowderSnowBlock.class.getDeclaredMethod("canEntityWalkOnPowderSnow", Entity.class).getReturnType() != boolean.class) {
                throw new IllegalStateException("Powder snow collision method is unavailable on this server");
            }
            if (LivingEntity.class.getDeclaredMethod("getBlockSpeedFactor").getReturnType() != float.class) {
                throw new IllegalStateException("Block speed method is unavailable on this server");
            }
            Class<?> bridge = NativeHookInstaller.injectClass(Entity.class.getClassLoader(), PowderSnowBridge.class);
            setActiveHandle = MethodHandles.publicLookup().unreflect(bridge.getMethod("setActive", boolean.class));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Server snow implementation is unavailable", error);
        }
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger changed = new AtomicInteger();
        this.transformer = new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        changed.incrementAndGet();
                    }
                })
                .type(named(PowderSnowBlock.class.getName()).or(named(LivingEntity.class.getName())))
                .transform((builder, type, loader, module, domain) -> type.getName().endsWith("PowderSnowBlock")
                        ? builder.visit(Advice.to(WalkAdvice.class).on(named("canEntityWalkOnPowderSnow").and(takesArguments(1)).and(returns(boolean.class))))
                        : builder.visit(Advice.to(SpeedAdvice.class).on(named("getBlockSpeedFactor").and(takesArguments(0)).and(returns(float.class)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || changed.get() != 2) {
            close();
            throw new IllegalStateException("Snow physics advice could not be applied", failure.get());
        }
    }

    public static void setActive(boolean active) {
        MethodHandle handle = setActiveHandle;
        if (handle == null) {
            return;
        }
        try {
            handle.invokeExact(active);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot toggle PowderSnowBridge active state", error);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        setActive(false);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Cannot restore powder snow physics");
        }
        this.closed = true;
    }

    public static final class WalkAdvice {
        @Advice.OnMethodExit(suppress = RuntimeException.class)
        public static void exit(@Advice.Argument(0) Object entity, @Advice.Return(readOnly = false) boolean result) {
            if (!result) {
                result = PowderSnowBridge.canWalk(entity);
            }
        }
    }

    public static final class SpeedAdvice {
        @Advice.OnMethodExit(suppress = RuntimeException.class)
        public static void exit(@Advice.This Object entity, @Advice.Return(readOnly = false) float result) {
            result = PowderSnowBridge.speedFactor(entity, result);
        }
    }
}
