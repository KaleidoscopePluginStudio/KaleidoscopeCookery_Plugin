package net.kaleidoscope.lib.recipe;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kaleidoscope.lib.hud.ClientEnhancedHandshake;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/** Opt-in, section-delta catalog. The global builder is independent of the number of connected viewers. */
public final class GuideService implements PluginMessageListener, AutoCloseable {
    private static final String OFFER = "catalog_offer/v1";
    private static final String ACK = ClientEnhancedHandshake.NAMESPACE + ":" + OFFER;
    private static final String CHANNEL = "catalog/v1";
    private final Plugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final ScheduledTask poll;
    private volatile boolean closed;
    private volatile boolean building;
    private volatile Publication published;
    private volatile long retryAfter;
    private volatile List<java.lang.ref.WeakReference<RecipeIndex.View>> watched = List.of();

    private record Publication(Object epoch, Object policy, Map<String, GuideWire.Encoded> sections) {
        boolean current() { return epoch == RecipeIndex.revision() && policy == CraftingPolicy.revision(); }
    }

    public GuideService(Plugin plugin) {
        this.plugin = plugin;
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin, ACK, this);
        poll = SafeScheduler.runGlobalAtFixedRate(plugin, ignored -> refresh(), 10, 20);
    }

    public void offer(Player player) {
        ClientEnhancedHandshake.instance().sendIfEnhanced(player, OFFER, new byte[0]);
    }

    public void quit(Player player) {
        sessions.computeIfPresent(player.getUniqueId(), (id, s) -> s.player == player ? null : s);
    }

    @Override public void onPluginMessageReceived(String channel, Player player, byte[] data) {
        if (!ACK.equals(channel) || closed || data == null || data.length != 0
                || !ClientEnhancedHandshake.instance().isEnhanced(player)) return;
        var next = new Session(player);
        if (sessions.compute(player.getUniqueId(), (id, s) -> s != null && s.player == player ? s : next) == next) {
            next.schedule(1);
        }
    }

    private void refresh() {
        if (closed || building || sessions.isEmpty() || retryAfter != 0 && System.nanoTime() - retryAfter < 0) return;
        try {
            if (published != null && published.current() && stationsCurrent()) return;
            Object epoch = RecipeIndex.revision(), policy = CraftingPolicy.revision();
            building = true;
            capture(new GuideExport(plugin.getLogger()), epoch, policy);
        } catch (RuntimeException | LinkageError failure) {
            failed(failure);
        }
    }

    private boolean stationsCurrent() {
        for (var ref : watched) {
            var view = ref.get();
            if (view == null || !view.isCurrent()) return false;
        }
        return true;
    }

    private void capture(GuideExport export, Object epoch, Object policy) {
        if (closed || sessions.isEmpty() || epoch != RecipeIndex.revision() || policy != CraftingPolicy.revision()) {
            building = false;
            return;
        }
        try {
            if (!export.step()) {
                if (SafeScheduler.runGlobalDelayed(plugin, () -> capture(export, epoch, policy), 1) == null) building = false;
                return;
            }
            var versions = export.versions();
            if (versions.stream().anyMatch(v -> !v.isCurrent())) {
                building = false;
                return;
            }
            List<GuideWire.Section> frozen = export.finish();
            var previous = published == null ? Map.<String, GuideWire.Encoded>of() : published.sections();
            Bukkit.getAsyncScheduler().runNow(plugin, task -> {
                try {
                    Map<String, GuideWire.Encoded> sections = GuideWire.encodeAll(frozen, previous);
                    var next = new Publication(epoch, policy, sections);
                    if (!closed && next.current()) {
                        watched = versions.stream().map(java.lang.ref.WeakReference::new).toList();
                        published = next;
                        retryAfter = 0;
                        plugin.getLogger().info("Guide catalog: " + frozen.stream().mapToInt(s -> s.icons().size()).sum()
                                + " items, " + frozen.stream().flatMap(s -> s.groups().stream()).mapToInt(g -> g.recipes().size()).sum()
                                + " recipes, " + sections.size() + " sections, "
                                + sections.entrySet().stream().filter(e -> previous.get(e.getKey()) != e.getValue()).count() + " changed");
                    }
                } catch (IOException | RuntimeException error) {
                    failed(error);
                } finally {
                    building = false;
                }
            });
        } catch (RuntimeException | LinkageError failure) {
            failed(failure);
        }
    }

    private void failed(Throwable failure) {
        retryAfter = System.nanoTime() + 30_000_000_000L;
        building = false;
        plugin.getLogger().log(Level.WARNING, "Guide publication failed; retrying in 30 seconds", failure);
    }

    private final class Session {
        final Player player;
        final ArrayDeque<byte[]> queued = new ArrayDeque<>();
        Map<String, GuideWire.Encoded> sent = Map.of(), sending;
        boolean initialized;

        Session(Player player) { this.player = player; }

        void schedule(long delay) {
            Runnable retired = () -> sessions.remove(player.getUniqueId(), this);
            if (SafeScheduler.runEntityDelayed(plugin, player, this::tick, retired, delay) == null) retired.run();
        }

        void tick() {
            if (closed || sessions.get(player.getUniqueId()) != this || !player.isOnline()
                    || !ClientEnhancedHandshake.instance().isEnhanced(player)) {
                sessions.remove(player.getUniqueId(), this);
                return;
            }
            try {
                Publication snapshot = published;
                if (snapshot != null) {
                    boolean fresh = snapshot.current();
                    // Evaluate live permissions on the player's own region before each two-frame burst.
                    Map<String, GuideWire.Encoded> visible = new HashMap<>();
                    Map<String, Boolean> allowed = new HashMap<>();
                    snapshot.sections().forEach((key, section) -> {
                        if (allowed.computeIfAbsent(section.namespace(), ns -> RecipePermissions.canBrowse(player, ns, true))) {
                            // Even during a reload or an export failure, revoke promptly. Never grant stale data.
                            if (fresh) visible.put(key, section);
                            else if (sent.containsKey(key)) visible.put(key, sent.get(key));
                        }
                    });
                    if (!visible.equals(sending)) plan(visible);
                    for (int i = 0; i < 2 && !queued.isEmpty() && (!fresh || snapshot.current()); i++) {
                        byte[] packet = queued.getFirst();
                        ClientEnhancedHandshake.instance().sendPayload(player, CHANNEL, packet);
                        queued.removeFirst();
                        if (packet == GuideWire.COMMIT) {
                            sent = sending;
                            initialized = true;
                        }
                    }
                }
            } catch (RuntimeException | LinkageError failure) {
                plugin.getLogger().log(Level.WARNING, "Guide viewer sync failed", failure);
                sessions.remove(player.getUniqueId(), this);
                return;
            }
            schedule(queued.isEmpty() ? (initialized ? 20 : 5) : 1);
        }

        void plan(Map<String, GuideWire.Encoded> visible) {
            boolean interrupted = !queued.isEmpty();
            queued.clear();
            sending = visible;
            if (initialized && !interrupted && visible.equals(sent)) return;
            queued.add(GuideWire.BEGIN);
            sent.keySet().stream().filter(k -> !visible.containsKey(k)).forEach(k -> queued.add(GuideWire.remove(k)));
            visible.forEach((key, section) -> {
                if (sent.get(key) != section) queued.addAll(section.frames());
            });
            queued.add(GuideWire.COMMIT);
        }
    }

    @Override public void close() {
        closed = true;
        if (poll != null) poll.cancel();
        Bukkit.getMessenger().unregisterIncomingPluginChannel(plugin, ACK, this);
        sessions.clear();
        watched = List.of();
        published = null;
    }
}
