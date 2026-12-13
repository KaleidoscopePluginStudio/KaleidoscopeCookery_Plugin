package net.kaleidoscope.lib.scheduler;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Shared Paper 1.21.2+ ClientTickEndEvent / 1.21.1 entity-scheduler player tick multiplexer.
 * All per-tick player subsystems share one listener/fallback task per plugin.
 */
public final class ClientTickService {
    private static final Map<Plugin, Hub> HUBS = new ConcurrentHashMap<>();

    private record Subscriber(BooleanSupplier hasWork, Consumer<Player> onTick, Consumer<Player> onQuit,
                              AtomicBoolean failed) { }

    private ClientTickService() { }

    public static void unregisterAll(Plugin plugin) {
        synchronized (HUBS) {
            Hub hub = HUBS.remove(plugin);
            if (hub != null) hub.close();
        }
    }

    public static AutoCloseable register(Plugin plugin, BooleanSupplier hasWork, Consumer<Player> onTick) {
        return register(plugin, hasWork, onTick, null);
    }

    public static AutoCloseable register(
            Plugin plugin,
            BooleanSupplier hasWork,
            Consumer<Player> onTick,
            Consumer<Player> onQuit
    ) {
        Subscriber subscriber = new Subscriber(hasWork, onTick, onQuit, new AtomicBoolean());
        Hub hub;
        synchronized (HUBS) {
            hub = HUBS.computeIfAbsent(plugin, Hub::new);
            hub.subscribers.add(subscriber);
        }
        return () -> {
            synchronized (HUBS) {
                hub.subscribers.remove(subscriber);
                if (hub.subscribers.isEmpty() && HUBS.remove(plugin, hub)) {
                    hub.close();
                }
            }
        };
    }

    private static final class Hub implements Listener, AutoCloseable {
        private final Plugin plugin;
        private final CopyOnWriteArrayList<Subscriber> subscribers = new CopyOnWriteArrayList<>();
        private final Map<UUID, ScheduledTask> fallbackTasks = new ConcurrentHashMap<>();
        private final boolean nativeClientTick;
        private volatile boolean closed;

        Hub(Plugin plugin) {
            this.plugin = plugin;
            this.nativeClientTick = registerClientTickHook();
            Bukkit.getPluginManager().registerEvents(this, plugin);
            if (!this.nativeClientTick) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    startFallbackTicker(player);
                }
            }
        }

        private void dispatch(Player player, boolean quitting) {
            if (closed || !plugin.isEnabled()) return;
            for (Subscriber subscriber : subscribers) {
                try {
                    if (quitting) {
                        if (subscriber.onQuit != null) subscriber.onQuit.accept(player);
                    } else if (subscriber.hasWork.getAsBoolean()) {
                        subscriber.onTick.accept(player);
                    }
                } catch (RuntimeException error) {
                    if (subscriber.failed.compareAndSet(false, true)) {
                        plugin.getLogger().log(Level.SEVERE, "Client tick subscriber failed (reported once)", error);
                    }
                }
            }
        }

        @SuppressWarnings("unchecked")
        private boolean registerClientTickHook() {
            try {
                Class<? extends Event> eventClass = (Class<? extends Event>)
                        Class.forName("io.papermc.paper.event.packet.ClientTickEndEvent");
                MethodHandle getPlayer = MethodHandles.publicLookup()
                        .unreflect(eventClass.getMethod("getPlayer"))
                        .asType(MethodType.methodType(Player.class, Event.class));
                Bukkit.getPluginManager().registerEvent(eventClass, this, EventPriority.MONITOR, (listener, event) -> {
                    if (this.closed || !eventClass.isInstance(event)) {
                        return;
                    }
                    try {
                        Player player = (Player) getPlayer.invokeExact(event);
                        if (player != null) {
                            dispatch(player, false);
                        }
                    } catch (Throwable error) {
                        if (error instanceof Error fatal) {
                            throw fatal;
                        }
                        throw new IllegalStateException("Cannot dispatch ClientTickEndEvent", error);
                    }
                }, this.plugin, false);
                return true;
            } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException legacyPaper1211) {
                return false;
            }
        }

        private void startFallbackTicker(Player player) {
            if (this.closed || this.nativeClientTick) {
                return;
            }
            UUID id = player.getUniqueId();
            ScheduledTask task = SafeScheduler.runEntityAtFixedRate(this.plugin, player, scheduled -> {
                if (this.closed || !player.isOnline()) {
                    scheduled.cancel();
                    this.fallbackTasks.remove(id, scheduled);
                    return;
                }
                dispatch(player, false);
            }, null, 1L, 1L);
            if (task != null) {
                ScheduledTask previous = this.fallbackTasks.put(id, task);
                if (previous != null) {
                    previous.cancel();
                }
                if (this.closed) {
                    task.cancel();
                    this.fallbackTasks.remove(id, task);
                }
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onJoin(PlayerJoinEvent event) {
            if (!this.nativeClientTick) {
                startFallbackTicker(event.getPlayer());
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onQuit(PlayerQuitEvent event) {
            Player player = event.getPlayer();
            ScheduledTask task = this.fallbackTasks.remove(player.getUniqueId());
            if (task != null) {
                task.cancel();
            }
            dispatch(player, true);
        }

        @Override
        public void close() {
            this.closed = true;
            this.subscribers.clear();
            HandlerList.unregisterAll(this);
            for (ScheduledTask task : this.fallbackTasks.values()) {
                task.cancel();
            }
            this.fallbackTasks.clear();
        }
    }
}
