package ict.minesunshineone.cookery.effect.compat;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.event.entity.EntityTargetEvent;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Hooks Mob.setTarget across 1.21.1-26.3 (probes both 2-arg and 3-arg Paper overloads). */
public final class SulfurHooks implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:sulfur_target";

    private final ClassLoader serverLoader;
    private final BiConsumer<Object, Object> callback;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;

    public SulfurHooks(BiConsumer<Object, Object> callback) {
        this.serverLoader = Mob.class.getClassLoader();
        this.callback = callback;
        int argCount;
        try {
            Method setTarget = resolveSetTarget();
            argCount = setTarget.getParameterCount();
            Mob.class.getDeclaredField("target");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native sulfur target binding changed", error);
        }
        NativeHookInstaller.bind(this.serverLoader, HOOK_KEY, callback);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean applied = new AtomicBoolean();
        int matchedArgCount = argCount;
        this.transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        applied.set(true);
                    }
                }).type(named(Mob.class.getName()))
                .transform((builder, type, loader, module, domain) ->
                        builder.visit(Advice.to(TargetAdvice.class).on(named("setTarget").and(takesArguments(matchedArgCount)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || !applied.get()) {
            NativeHookInstaller.unbind(this.serverLoader, HOOK_KEY, callback);
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native sulfur target index not installed", failure.get());
        }
    }

    static Method resolveSetTarget() throws NoSuchMethodException {
        try {
            return Mob.class.getDeclaredMethod("setTarget", LivingEntity.class, EntityTargetEvent.TargetReason.class);
        } catch (NoSuchMethodException legacyThreeArg) {
            return Mob.class.getDeclaredMethod("setTarget", LivingEntity.class, EntityTargetEvent.TargetReason.class, boolean.class);
        }
    }

    @Override
    public void close() {
        NativeHookInstaller.unbind(this.serverLoader, HOOK_KEY, this.callback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native sulfur reset rejected");
        }
    }

    public static final class TargetAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @Advice.FieldValue("target") Object target) {
            Object callback = NativeHookRegistry.get(HOOK_KEY);
            if (callback instanceof BiConsumer consumer) {
                consumer.accept(actor, target);
            }
        }
    }
}
