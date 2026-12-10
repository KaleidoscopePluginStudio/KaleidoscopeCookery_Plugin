package net.kaleidoscope.lib.item.compat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.Plugin;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) sweep-attack suppression hook for custom knives:
 * uses ByteBuddy on Player.isSweepAttack (>=26.1) via NativeHookRegistry, with a Bukkit
 * ENTITY_SWEEP_ATTACK listener fallback on MC 1.21.1-1.21.11.
 */
public final class KnifeHooks implements AutoCloseable {
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface HookKey { }

    private final String hookKey;
    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Listener fallbackListener;
    private boolean closed;

    public KnifeHooks(Plugin plugin, String hookKey, Predicate<Object> noSweepPredicate) {
        this.hookKey = hookKey;
        Class<?> playerClass;
        boolean hasIsSweepAttack = false;
        try {
            playerClass = Class.forName("net.minecraft.world.entity.player.Player");
            for (Method method : playerClass.getDeclaredMethods()) {
                if ("isSweepAttack".equals(method.getName()) && method.getParameterCount() == 3) {
                    hasIsSweepAttack = true;
                    break;
                }
            }
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException("Native Player class unavailable", error);
        }
        if (hasIsSweepAttack) {
            this.serverLoader = playerClass.getClassLoader();
            NativeHookInstaller.bind(this.serverLoader, hookKey, noSweepPredicate);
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
                            applied.incrementAndGet();
                        }
                    })
                    .type(named("net.minecraft.world.entity.player.Player"))
                    .transform((builder, type, loader, module, domain) -> builder.visit(
                            Advice.withCustomMapping().bind(HookKey.class, hookKey).to(SweepAdvice.class)
                                    .on(named("isSweepAttack")
                                            .and(takesArguments(boolean.class, boolean.class, boolean.class))
                                            .and(returns(boolean.class)))))
                    .installOn(this.instrumentation);
            if (failure.get() != null || applied.get() == 0) {
                this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
                NativeHookInstaller.unbind(this.serverLoader, hookKey);
                throw new IllegalStateException("Native knife hook was not installed", failure.get());
            }
            this.fallbackListener = null;
        } else {
            this.serverLoader = null;
            this.instrumentation = null;
            this.transformer = null;
            this.fallbackListener = new Listener() {
                @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
                public void onSweepDamage(EntityDamageByEntityEvent event) {
                    if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK
                            && event.getDamager() instanceof Player player
                            && noSweepPredicate.test(CraftEntityProxy.INSTANCE.getEntity(player))) {
                        event.setCancelled(true);
                    }
                }
            };
            Bukkit.getPluginManager().registerEvents(this.fallbackListener, plugin);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        if (this.fallbackListener != null) {
            HandlerList.unregisterAll(this.fallbackListener);
        }
        if (this.serverLoader != null) {
            NativeHookInstaller.unbind(this.serverLoader, this.hookKey);
        }
        if (this.transformer != null
                && !this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native knife hook reset rejected");
        }
    }

    public static final class SweepAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookKey String hookKey,
                                @Advice.Return(readOnly = false) boolean result) {
            if (!result) {
                return;
            }
            Object callback = NativeHookRegistry.get(hookKey);
            if (callback instanceof Predicate predicate && predicate.test(actor)) {
                result = false;
            }
        }
    }
}
