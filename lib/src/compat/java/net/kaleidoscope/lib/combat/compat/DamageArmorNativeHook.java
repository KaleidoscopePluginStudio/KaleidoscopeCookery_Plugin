package net.kaleidoscope.lib.combat.compat;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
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
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native ByteBuddy hook for LivingEntity armor and magic damage absorption,
 * dispatching through {@link NativeHookRegistry#activeMask} and zero-alloc {@link MethodHandle} slots.
 */
public final class DamageArmorNativeHook implements AutoCloseable {
    private static final String TARGET = "net.minecraft.world.entity.LivingEntity";
    private static final MethodType HANDLE_TYPE = MethodType.methodType(Float.class, Object.class, Object.class, float.class);

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final MethodHandle armorHandle;
    private final MethodHandle magicHandle;
    private boolean armorActive;
    private boolean magicActive;
    private boolean closed;

    private DamageArmorNativeHook(MethodHandle armorHandle, MethodHandle magicHandle, boolean armorActive, boolean magicActive) {
        try {
            LivingEntity.class.getDeclaredMethod("getDamageAfterArmorAbsorb", DamageSource.class, float.class);
            LivingEntity.class.getDeclaredMethod("getDamageAfterMagicAbsorb", DamageSource.class, float.class);
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Native LivingEntity armor/magic reduction methods unavailable", error);
        }
        this.serverLoader = LivingEntity.class.getClassLoader();
        this.armorHandle = armorHandle.asType(HANDLE_TYPE);
        this.magicHandle = magicHandle.asType(HANDLE_TYPE);
        this.armorActive = armorActive;
        this.magicActive = magicActive;
        NativeHookInstaller.bindSlot(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_ARMOR, this.armorHandle);
        NativeHookInstaller.bindSlot(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_MAGIC, this.magicHandle);
        NativeHookInstaller.setSlotActive(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_ARMOR, armorActive);
        NativeHookInstaller.setSlotActive(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_MAGIC, magicActive);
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
                .transform((builder, type, loader, module, domain) -> builder
                        .visit(Advice.to(ArmorAdvice.class).on(named("getDamageAfterArmorAbsorb").and(takesArguments(2))))
                        .visit(Advice.to(MagicAdvice.class).on(named("getDamageAfterMagicAbsorb").and(takesArguments(2)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.get() != 1) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbindSlot(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_ARMOR, this.armorHandle);
            NativeHookInstaller.unbindSlot(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_MAGIC, this.magicHandle);
            throw new IllegalStateException("DamageArmorNativeHook failed to install", failure.get());
        }
    }

    public static AutoCloseable install(MethodHandle armorHandle, MethodHandle magicHandle, boolean armorActive, boolean magicActive) {
        return new DamageArmorNativeHook(armorHandle, magicHandle, armorActive, magicActive);
    }

    public static AutoCloseable install(
            Function<Object[], Float> armorCallback,
            Function<Object[], Float> magicCallback) {
        return new DamageArmorNativeHook(adaptLegacy(armorCallback), adaptLegacy(magicCallback), true, true);
    }

    private static MethodHandle adaptLegacy(Function<Object[], Float> callback) {
        try {
            MethodHandle target = MethodHandles.lookup().findStatic(
                    DamageArmorNativeHook.class,
                    "invokeLegacy",
                    MethodType.methodType(Float.class, Function.class, Object.class, Object.class, float.class));
            return target.bindTo(callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot adapt legacy DamageArmorNativeHook callback", error);
        }
    }

    @SuppressWarnings("unused")
    private static Float invokeLegacy(Function<Object[], Float> callback, Object target, Object source, float damage) {
        return callback.apply(new Object[] {target, source, damage});
    }

    public synchronized void setActive(boolean armorActive, boolean magicActive) {
        if (this.closed) {
            return;
        }
        if (this.armorActive != armorActive) {
            this.armorActive = armorActive;
            NativeHookInstaller.setSlotActive(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_ARMOR, armorActive);
        }
        if (this.magicActive != magicActive) {
            this.magicActive = magicActive;
            NativeHookInstaller.setSlotActive(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_MAGIC, magicActive);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.armorActive = false;
        this.magicActive = false;
        NativeHookInstaller.unbindSlot(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_ARMOR, this.armorHandle);
        NativeHookInstaller.unbindSlot(this.serverLoader, NativeHookRegistry.SLOT_DAMAGE_MAGIC, this.magicHandle);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("DamageArmorNativeHook reset was rejected");
        }
    }

    public static final class ArmorAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Float enter(@Advice.This Object target,
                                  @Advice.Argument(0) Object source,
                                  @Advice.Argument(1) float damage) throws Throwable {
            if ((NativeHookRegistry.activeMask & (1L << NativeHookRegistry.SLOT_DAMAGE_ARMOR)) == 0L) {
                return null;
            }
            Object callback = NativeHookRegistry.getSlot(NativeHookRegistry.SLOT_DAMAGE_ARMOR);
            if (callback instanceof MethodHandle handle) {
                return (Float) handle.invokeExact(target, source, damage);
            }
            return null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Float replacement, @Advice.Return(readOnly = false) float result) {
            if (replacement != null) {
                result = replacement;
            }
        }
    }

    public static final class MagicAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Float enter(@Advice.This Object target,
                                  @Advice.Argument(0) Object source,
                                  @Advice.Argument(1) float damage) throws Throwable {
            if ((NativeHookRegistry.activeMask & (1L << NativeHookRegistry.SLOT_DAMAGE_MAGIC)) == 0L) {
                return null;
            }
            Object callback = NativeHookRegistry.getSlot(NativeHookRegistry.SLOT_DAMAGE_MAGIC);
            if (callback instanceof MethodHandle handle) {
                return (Float) handle.invokeExact(target, source, damage);
            }
            return null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Float replacement, @Advice.Return(readOnly = false) float result) {
            if (replacement != null) {
                result = replacement;
            }
        }
    }
}
