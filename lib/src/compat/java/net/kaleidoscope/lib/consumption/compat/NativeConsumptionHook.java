package net.kaleidoscope.lib.consumption.compat;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native ByteBuddy hook on ItemStack.finishUsingItem(Level, LivingEntity),
 * dispatching through {@link NativeHookRegistry} with zero plugin-manager scanning or reflection.
 */
public final class NativeConsumptionHook implements AutoCloseable {
    public static final String KEY_ENTER = "kaleidoscope:consume_enter";
    public static final String KEY_EXIT = "kaleidoscope:consume_exit";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final BiFunction<LivingEntity, ItemStack, Object> enterCallback;
    private final BiConsumer<LivingEntity, ItemStack> exitCallback;
    private boolean closed;

    private NativeConsumptionHook(
            BiFunction<LivingEntity, ItemStack, Object> enterCallback,
            BiConsumer<LivingEntity, ItemStack> exitCallback) {
        try {
            net.minecraft.world.item.ItemStack.class.getMethod(
                    "finishUsingItem", Level.class, net.minecraft.world.entity.LivingEntity.class);
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Native ItemStack.finishUsingItem API is unavailable", error);
        }
        this.serverLoader = net.minecraft.world.item.ItemStack.class.getClassLoader();
        this.enterCallback = enterCallback;
        this.exitCallback = exitCallback;
        NativeHookInstaller.bind(this.serverLoader, KEY_ENTER, enterCallback);
        NativeHookInstaller.bind(this.serverLoader, KEY_EXIT, exitCallback);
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
                        if ("net.minecraft.world.item.ItemStack".equals(type.getName())) {
                            applied.incrementAndGet();
                        }
                    }
                })
                .type(named("net.minecraft.world.item.ItemStack"))
                .transform((builder, type, loader, module, domain) -> builder.visit(
                        Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(2)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.get() != 1) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, KEY_ENTER, enterCallback);
            NativeHookInstaller.unbind(this.serverLoader, KEY_EXIT, exitCallback);
            throw new IllegalStateException("Native food completion advice was not fully installed", failure.get());
        }
    }

    public static AutoCloseable install(
            BiFunction<LivingEntity, ItemStack, Object> enterCallback,
            BiConsumer<LivingEntity, ItemStack> exitCallback) {
        return new NativeConsumptionHook(enterCallback, exitCallback);
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        NativeHookInstaller.unbind(this.serverLoader, KEY_ENTER, this.enterCallback);
        NativeHookInstaller.unbind(this.serverLoader, KEY_EXIT, this.exitCallback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native consumption advice reset was rejected");
        }
    }

    public static final class FinishAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This net.minecraft.world.item.ItemStack nativeStack,
                                    @Advice.Argument(1) Entity nativeActor,
                                    @Advice.Local("actor") LivingEntity actor,
                                    @Advice.Local("food") ItemStack food,
                                    @Advice.Local("replacement") ItemStack replacement) {
            org.bukkit.entity.Entity bukkit = nativeActor.getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                food = CraftItemStack.asBukkitCopy(nativeStack);
                Object callback = NativeHookRegistry.get(KEY_ENTER);
                if (callback instanceof BiFunction enterFn) {
                    Object outcome = enterFn.apply(actor, food);
                    if (Boolean.FALSE.equals(outcome)) {
                        return true;
                    }
                    if (outcome instanceof ItemStack stack) {
                        replacement = stack;
                        return true;
                    }
                }
            }
            return false;
        }

        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This net.minecraft.world.item.ItemStack nativeStack,
                                @Advice.Enter boolean cancelled,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result,
                                @Advice.Local("actor") LivingEntity actor,
                                @Advice.Local("food") ItemStack food,
                                @Advice.Local("replacement") ItemStack replacement) {
            if (cancelled) {
                result = replacement == null ? nativeStack : CraftItemStack.asNMSCopy(replacement);
                return;
            }
            if (actor == null || food == null) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_EXIT);
            if (callback instanceof BiConsumer exitFn) {
                exitFn.accept(actor, food);
            }
        }
    }
}
