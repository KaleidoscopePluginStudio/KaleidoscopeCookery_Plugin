package ict.minesunshineone.cookery.effect.compat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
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
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.java.JavaPlugin;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** After Bukkit listeners, before native callers cache final damage and apply absorption. */
public final class SatiatedShieldHooks implements AutoCloseable {
    public static final String HOOK_KEY = "kitchen:satiated_shield";

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface HookSlot { }

    private final ClassLoader serverLoader;
    private final int slot;
    private final BiConsumer<Object, EntityDamageEvent> callback;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Listener fallbackListener;
    private volatile boolean active;
    private boolean closed;

    public SatiatedShieldHooks(JavaPlugin plugin, BiConsumer<Object, EntityDamageEvent> callback) {
        this.serverLoader = LivingEntity.class.getClassLoader();
        this.callback = callback;
        boolean hasNativeHook = hasHandleEntityDamage();
        if (!hasNativeHook) {
            this.slot = -1;
            this.instrumentation = null;
            this.transformer = null;
            this.fallbackListener = new Listener() {
                @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
                public void onDamage(EntityDamageEvent event) {
                    if (SatiatedShieldHooks.this.active && event.getEntity() instanceof Player player) {
                        callback.accept(CraftEntityProxy.INSTANCE.getEntity(player), event);
                    }
                }
            };
            Bukkit.getPluginManager().registerEvents(this.fallbackListener, plugin);
            return;
        }
        this.fallbackListener = null;
        this.slot = NativeHookInstaller.allocateSlot(this.serverLoader, HOOK_KEY);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean applied = new AtomicBoolean();
        int boundSlot = this.slot;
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
                }).type(named(LivingEntity.class.getName()))
                .transform((builder, type, loader, module, domain) ->
                        builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundSlot).to(DamageAdvice.class)
                                .on(named("handleEntityDamage").and(takesArguments(3)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || !applied.get()) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native satiated shield damage hook not installed", failure.get());
        }
    }

    public synchronized void setActive(boolean active) {
        if (this.closed || this.active == active) {
            return;
        }
        this.active = active;
        if (this.slot >= 0) {
            if (active) {
                NativeHookInstaller.bindSlot(this.serverLoader, this.slot, this.callback);
            } else {
                NativeHookInstaller.unbindSlot(this.serverLoader, this.slot, this.callback);
            }
        }
    }

    private static boolean hasHandleEntityDamage() {
        try {
            LivingEntity.class.getDeclaredMethod("handleEntityDamage", DamageSource.class, float.class, float.class);
            return true;
        } catch (NoSuchMethodException absent) {
            return false;
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.active = false;
        if (this.fallbackListener != null) {
            HandlerList.unregisterAll(this.fallbackListener);
            return;
        }
        NativeHookInstaller.unbindSlot(this.serverLoader, this.slot, this.callback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native satiated shield reset rejected");
        }
    }

    public static final class DamageAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor, @HookSlot int slot, @Advice.Return EntityDamageEvent event) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L
                    || event == null || event.isCancelled() || !(event.getEntity() instanceof Player)) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (callback instanceof BiConsumer consumer) {
                consumer.accept(actor, event);
            }
        }
    }
}
