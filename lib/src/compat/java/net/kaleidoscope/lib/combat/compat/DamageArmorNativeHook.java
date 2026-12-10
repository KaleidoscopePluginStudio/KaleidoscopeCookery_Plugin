package net.kaleidoscope.lib.combat.compat;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native ByteBuddy hook for LivingEntity armor and magic damage absorption,
 * dispatching through {@link NativeHookRegistry}.
 */
public final class DamageArmorNativeHook implements AutoCloseable {
    public static final String KEY_ARMOR = "kaleidoscope:damage_armor";
    public static final String KEY_MAGIC = "kaleidoscope:damage_magic";
    private static final String TARGET = "net.minecraft.world.entity.LivingEntity";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Function<Object[], Float> armorCallback;
    private final Function<Object[], Float> magicCallback;
    private boolean closed;

    private DamageArmorNativeHook(
            Function<Object[], Float> armorCallback,
            Function<Object[], Float> magicCallback) {
        try {
            LivingEntity.class.getDeclaredMethod("getDamageAfterArmorAbsorb", DamageSource.class, float.class);
            LivingEntity.class.getDeclaredMethod("getDamageAfterMagicAbsorb", DamageSource.class, float.class);
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Native LivingEntity armor/magic reduction methods unavailable", error);
        }
        this.serverLoader = LivingEntity.class.getClassLoader();
        this.armorCallback = armorCallback;
        this.magicCallback = magicCallback;
        NativeHookInstaller.bind(this.serverLoader, KEY_ARMOR, armorCallback);
        NativeHookInstaller.bind(this.serverLoader, KEY_MAGIC, magicCallback);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger applied = new AtomicInteger();
        this.transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                 boolean loaded, DynamicType dynamic) {
                        if (TARGET.equals(type.getName())) {
                            applied.incrementAndGet();
                        }
                    }
                })
                .type(named(TARGET))
                .transform((builder, type, loader, module, domain) -> builder.visit(
                        Advice.to(ReductionAdvice.class).on(
                                namedOneOf("getDamageAfterArmorAbsorb", "getDamageAfterMagicAbsorb").and(takesArguments(2)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.get() != 1) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, KEY_ARMOR, armorCallback);
            NativeHookInstaller.unbind(this.serverLoader, KEY_MAGIC, magicCallback);
            throw new IllegalStateException("DamageArmorNativeHook failed to install", failure.get());
        }
    }

    public static AutoCloseable install(
            Function<Object[], Float> armorCallback,
            Function<Object[], Float> magicCallback) {
        return new DamageArmorNativeHook(armorCallback, magicCallback);
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        NativeHookInstaller.unbind(this.serverLoader, KEY_ARMOR, this.armorCallback);
        NativeHookInstaller.unbind(this.serverLoader, KEY_MAGIC, this.magicCallback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("DamageArmorNativeHook reset was rejected");
        }
    }

    public static final class ReductionAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Float enter(@Advice.Origin("#m") String method,
                                  @Advice.This Object target,
                                  @Advice.Argument(0) Object source,
                                  @Advice.Argument(1) float damage) {
            String key = "getDamageAfterArmorAbsorb".equals(method) ? KEY_ARMOR : KEY_MAGIC;
            Object callback = NativeHookRegistry.get(key);
            if (!(callback instanceof Function function)) {
                return null;
            }
            return (Float) function.apply(new Object[] {target, source, damage});
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Float replacement, @Advice.Return(readOnly = false) float result) {
            if (replacement != null) {
                result = replacement;
            }
        }
    }
}
