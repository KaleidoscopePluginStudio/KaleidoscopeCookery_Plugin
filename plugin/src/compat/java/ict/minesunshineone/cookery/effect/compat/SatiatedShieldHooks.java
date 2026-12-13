package ict.minesunshineone.cookery.effect.compat;

import java.util.function.BiConsumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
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

    private final NativeHookInstaller.SlottedHook hook;
    private final Listener fallbackListener;
    private volatile boolean active;
    private boolean closed;

    public SatiatedShieldHooks(JavaPlugin plugin, BiConsumer<Object, EntityDamageEvent> callback) {
        boolean hasNativeHook = hasHandleEntityDamage();
        if (!hasNativeHook) {
            this.hook = null;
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
        this.hook = NativeHookInstaller.installSlotted(
                LivingEntity.class.getClassLoader(),
                HOOK_KEY,
                callback,
                named(LivingEntity.class.getName()),
                1,
                false,
                false,
                slot -> (builder, type, loader, module, domain) ->
                        builder.visit(NativeHookInstaller.adviceForSlot(DamageAdvice.class, slot)
                                .on(named("handleEntityDamage").and(takesArguments(3)))));
    }

    public synchronized void setActive(boolean active) {
        if (this.closed || this.active == active) {
            return;
        }
        this.active = active;
        if (this.hook != null) {
            this.hook.setActive(active);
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
        this.hook.close();
    }

    public static final class DamageAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object actor,
                                @NativeHookInstaller.HookSlot int slot,
                                @Advice.Return EntityDamageEvent event) {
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
