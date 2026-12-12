package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.plugin.Plugin;

/**
 * Abstracts Paper 1.21.3+ PlayerInputEvent vs 1.21.1-1.21.2 PlayerToggleSneakEvent
 * for sneak-press detection without linking 1.21.3+ Paper classes in main bytecode.
 */
public final class InputCompat {
    private InputCompat() { }

    @SuppressWarnings("unchecked")
    public static AutoCloseable onSneakPress(Plugin plugin, Consumer<Player> callback) {
        if (VersionHelper.isOrAbove1_21_3) {
            try {
                Class<? extends Event> eventClass = (Class<? extends Event>) Class.forName("org.bukkit.event.player.PlayerInputEvent");
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                MethodHandle getPlayer = lookup.unreflect(eventClass.getMethod("getPlayer"));
                Method getInputMethod = eventClass.getMethod("getInput");
                MethodHandle getInput = lookup.unreflect(getInputMethod);
                MethodHandle getCurrentInput = lookup.unreflect(Player.class.getMethod("getCurrentInput"));
                Class<?> inputClass = getInputMethod.getReturnType();
                MethodHandle isSneak = lookup.unreflect(inputClass.getMethod("isSneak"));
                Listener holder = new Listener() { };
                Bukkit.getPluginManager().registerEvent(eventClass, holder, EventPriority.MONITOR, (listener, event) -> {
                    if (!eventClass.isInstance(event)) {
                        return;
                    }
                    try {
                        Player player = (Player) getPlayer.invoke(event);
                        boolean nextSneak = (boolean) isSneak.invoke(getInput.invoke(event));
                        boolean currentSneak = (boolean) isSneak.invoke(getCurrentInput.invoke(player));
                        if (nextSneak && !currentSneak) {
                            callback.accept(player);
                        }
                    } catch (Throwable error) {
                        if (error instanceof Error err) {
                            throw err;
                        }
                        throw new IllegalStateException("Cannot inspect PlayerInputEvent", error);
                    }
                }, plugin);
                return () -> HandlerList.unregisterAll(holder);
            } catch (ReflectiveOperationException fallbackToLegacy) {
                // Fall through to PlayerToggleSneakEvent
            }
        }
        Listener legacy = new Listener() { };
        Bukkit.getPluginManager().registerEvent(PlayerToggleSneakEvent.class, legacy, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof PlayerToggleSneakEvent sneak && sneak.isSneaking()) {
                callback.accept(sneak.getPlayer());
            }
        }, plugin);
        return () -> HandlerList.unregisterAll(legacy);
    }
}
