package net.kaleidoscope.lib.scheduler;

import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Logger;
import net.kaleidoscope.lib.hud.BlockHudContracts;
import net.kaleidoscope.lib.util.OwnedEntityCleanup;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

/** Standalone JVM, API proxies only. Run against both the legacy and native client tick APIs. */
public final class SafeSchedulerContracts {
    private boolean enabled = true;
    private boolean owned = true;
    private boolean retireImmediately;
    private final UUID id = UUID.randomUUID();
    private final List<Listener> listeners = new ArrayList<>();
    private final List<Runnable> retired = new ArrayList<>();
    private final List<Runnable> queued = new ArrayList<>();
    private CompletableFuture<Boolean> teleport = new CompletableFuture<>();
    private int cancelled;
    private int calls;
    private double destinationX;

    private Plugin plugin(Path root) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        return proxy(Plugin.class, (self, method, args) -> switch (method.getName()) {
            case "getDataFolder" -> root.toFile();
            case "getLogger" -> logger;
            case "isEnabled" -> enabled;
            case "hashCode" -> System.identityHashCode(self);
            case "equals" -> self == args[0];
            default -> throw new AssertionError(method);
        });
    }

    @SuppressWarnings("unchecked")
    private Player player() {
        EntityScheduler scheduler = proxy(EntityScheduler.class, (self, method, args) -> {
            ScheduledTask task = proxy(ScheduledTask.class, (t, m, a) -> {
                check(m.getName().equals("cancel"), m.getName());
                cancelled++;
                return null;
            });
            switch (method.getName()) {
                case "runAtFixedRate" -> {
                    Runnable cleanup = (Runnable) args[2];
                    retired.add(cleanup);
                    if (retireImmediately) cleanup.run();
                }
                case "run" -> queued.add(() -> ((Consumer<ScheduledTask>) args[1]).accept(task));
                default -> throw new AssertionError(method);
            }
            return task;
        });
        return proxy(Player.class, (self, method, args) -> switch (method.getName()) {
            case "getScheduler" -> scheduler;
            case "getUniqueId" -> id;
            case "isOnline" -> { check(owned, "foreign player read"); yield true; }
            case "teleportAsync" -> {
                check(owned, "foreign teleport");
                destinationX = ((Location) args[0]).getX();
                yield teleport;
            }
            default -> throw new AssertionError(method);
        });
    }

    private void scheduling(Plugin owner, Player player) {
        enabled = false;
        SafeScheduler.runEntityOrNow(owner, player, () -> calls++);
        check(calls == 0 && queued.isEmpty(), "disabled inline callback");
        enabled = true;
        owned = false;
        Location target = new Location(null, 30, 0, 0);
        SafeScheduler.teleportThen(owner, player, target, () -> calls++);
        target.setX(99);
        check(queued.size() == 1, "schedule teleport on owner");
        owned = true;
        queued.removeFirst().run();
        check(destinationX == 30, "destination snapshot");
        enabled = false;
        teleport.complete(true);
        check(calls == 0 && queued.isEmpty(), "callback after disable");
        enabled = true;
        teleport = new CompletableFuture<>();
        SafeScheduler.teleportThen(owner, player, target, () -> calls++);
        owned = false;
        teleport.complete(true);
        check(calls == 0 && queued.size() == 1, "foreign completion must be rescheduled");
        owned = true;
        queued.removeFirst().run();
        check(calls == 1, "missing completion on owner");
        calls = 0;
    }

    private void ticks(Plugin owner, Player player) throws Exception {
        retireImmediately = true;
        try (var handle = ClientTickService.register(owner, () -> true, p -> calls++, p -> calls++)) {
            Object hub = listeners.getFirst();
            var dispatch = hub.getClass().getDeclaredMethod("dispatch", Player.class, boolean.class);
            dispatch.setAccessible(true);
            owned = false;
            dispatch.invoke(hub, player, false);
            check(calls == 0, "foreign tick");
            owned = true;
            dispatch.invoke(hub, player, false);
            check(calls == 1, "owned tick");
            calls = 0;
            var field = hub.getClass().getDeclaredField("fallbackTasks");
            field.setAccessible(true);
            Map<?, ?> tasks = (Map<?, ?>) field.get(hub);
            check(tasks.isEmpty(), "early retirement leaked a task");
            if (retired.isEmpty()) {
                check(Class.forName("io.papermc.paper.event.packet.ClientTickEndEvent") != null, "native tick API");
                System.out.println("Native tick registration");
            } else {
                check(cancelled == 1, "late handle not cancelled");
                retireImmediately = false;
                var join = hub.getClass().getMethod("onJoin", PlayerJoinEvent.class);
                var quit = hub.getClass().getMethod("onQuit", PlayerQuitEvent.class);
                join.invoke(hub, new PlayerJoinEvent(player, (net.kyori.adventure.text.Component) null));
                Runnable oldRetirement = retired.getLast();
                Player fresh = player();
                join.invoke(hub, new PlayerJoinEvent(fresh, (net.kyori.adventure.text.Component) null));
                oldRetirement.run();
                quit.invoke(hub, new PlayerQuitEvent(player, (net.kyori.adventure.text.Component) null, PlayerQuitEvent.QuitReason.DISCONNECTED));
                check(tasks.size() == 1 && calls == 0 && cancelled == 2, "stale retirement or quit");
                retired.getLast().run();
                check(tasks.isEmpty(), "retirement without quit");
                System.out.println("Fallback retirement and reconnect");
            }
            hub.getClass().getMethod("onDisable", PluginDisableEvent.class).invoke(hub, new PluginDisableEvent(owner));
            dispatch.invoke(hub, player, false);
            check(calls == 0, "subscriber retained after disable");
        }
        retireImmediately = true;
        int before = cancelled;
        BlockHudContracts.retireDuringStart(owner, player);
        check(cancelled == before + 2, "HUD retired before handle publication");
    }

    private void ledgers(Path root) throws Exception {
        listeners.clear();
        Plugin first = plugin(root.resolve("a")), second = plugin(root.resolve("b"));
        OwnedEntityCleanup.install(first);
        OwnedEntityCleanup.install(first);
        OwnedEntityCleanup.install(second);
        check(listeners.size() == 4, "per-owner listener installation");
        Entity drop = proxy(Entity.class, (self, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> id;
            case "remove" -> throw new IllegalStateException("failed removal");
            default -> throw new AssertionError(method);
        });
        check(!OwnedEntityCleanup.discard(drop, first.getLogger()), "rollback should fail");
        String ledger = "rollback-entities-v1.txt";
        check(Files.readString(root.resolve("a").resolve(ledger)).trim().equals(id.toString())
                && !Files.exists(root.resolve("b").resolve(ledger)), "cross-owner ledger");
        owned = false;
        Entity foreign = proxy(Entity.class, (self, method, args) -> {
            check(method.getName().equals("getUniqueId"), "foreign entity access: " + method);
            return id;
        });
        OwnedEntityCleanup.discard(foreign, second.getLogger());
        owned = true;
        check(Files.readString(root.resolve("b").resolve(ledger)).trim().equals(id.toString()), "foreign rollback");
        for (int i : new int[]{1, 3}) {
            Listener listener = listeners.get(i);
            var disabled = listener.getClass().getMethod("disabled", PluginDisableEvent.class);
            disabled.setAccessible(true);
            disabled.invoke(listener, new PluginDisableEvent(i == 1 ? first : second));
        }
        var registry = OwnedEntityCleanup.class.getDeclaredField("RECOVERIES");
        registry.setAccessible(true);
        check(((Map<?, ?>) registry.get(null)).isEmpty(), "disabled owner retained");
    }

    private void run() throws Exception {
        Player player = player();
        PluginManager manager = proxy(PluginManager.class, (self, method, args) -> {
            switch (method.getName()) {
                case "registerEvents" -> listeners.add((Listener) args[0]);
                case "registerEvent", "getPlugin" -> { }
                default -> throw new AssertionError(method);
            }
            return null;
        });
        Server server = proxy(Server.class, (self, method, args) -> switch (method.getName()) {
            case "isOwnedByCurrentRegion" -> owned;
            case "isPrimaryThread" -> true;
            case "getPluginManager" -> manager;
            case "getOnlinePlayers" -> List.of(player);
            default -> throw new AssertionError(method);
        });
        Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        check(field.get(null) == null, "standalone test only");
        Path root = Files.createTempDirectory("scheduler-contract-");
        field.set(null, server);
        try {
            Plugin owner = plugin(root);
            scheduling(owner, player);
            ticks(owner, player);
            ledgers(root);
        } finally {
            field.set(null, null);
            Files.deleteIfExists(root.resolve("a/rollback-entities-v1.txt"));
            Files.deleteIfExists(root.resolve("a"));
            Files.deleteIfExists(root.resolve("b/rollback-entities-v1.txt"));
            Files.deleteIfExists(root.resolve("b"));
            Files.deleteIfExists(root);
        }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        new SafeSchedulerContracts().run();
        System.out.println("SafeSchedulerContracts: ALL PASSED");
    }
}
