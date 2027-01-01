package net.kaleidoscope.lib.block;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.logging.Level;
import net.kaleidoscope.lib.hud.ClientEnhancedHandshake;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.chunk.CEChunk;
import net.momirealms.craftengine.core.world.chunk.CESection;
import net.momirealms.craftengine.core.world.chunk.PackedIntegerArray;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/** Optional near-field prediction. No client can request coordinates or change authoritative geometry. */
public final class ClientShapes implements Listener, PluginMessageListener {
    private static final ClientShapes INSTANCE = new ClientShapes();
    private static final ClientEnhancedHandshake HANDSHAKE = ClientEnhancedHandshake.instance();
    private static final String ACK = ClientEnhancedHandshake.NAMESPACE + ":" + ShapeWire.OFFER;
    private static final String APPEND = ClientEnhancedHandshake.NAMESPACE + ":" + ShapeWire.APPEND;
    private static final byte[] EMPTY = new byte[0];
    // Cover vanilla block reach plus movement between samples. Do not send a whole world's geometry.
    private static final int RADIUS = 7, PERIOD = 4;
    private static final int SIDE = 2 * RADIUS + 1, CAPACITY = SIDE * SIDE * SIDE;
    private static final long RENEW = 1_000_000_000L, SNAPSHOT = 2_500_000_000L;
    private record Provider(Plugin owner, Predicate<ImmutableBlockState> matches) { }
    private static final class Sent {
        final int[] cells;
        final long snapshot;
        long sent, observed;
        Sent(int[] cells, long snapshot, long now) {
            this.cells = cells; this.snapshot = snapshot; this.sent = this.observed = now;
        }
    }
    private final List<Provider> providers = new CopyOnWriteArrayList<>();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicLong generation = new AtomicLong();
    private volatile ShapePalette palette = ShapePalette.EMPTY;
    private volatile Plugin owner;
    private volatile boolean loaded;

    private ClientShapes() { }
    public static ClientShapes instance() { return INSTANCE; }

    public synchronized void start(Plugin plugin) {
        if (owner != null) throw new IllegalStateException("Shape service already started");
        owner = plugin;
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, ACK, this);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, APPEND, this);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        HANDSHAKE.onEnhanced(plugin, this::offer);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (HANDSHAKE.isEnhanced(player)) SafeScheduler.runEntity(plugin, player, () -> offer(player));
        }
    }

    /** Optional finite set of native shapes selected by already-loaded block entity data.
     * Return cached selection shapes; non-solid displays can override the collision separately. */
    public interface Variants {
        List<Object> shapes(ImmutableBlockState state);
        Object current(BlockEntity entity);
        default Object collision(Object outline) { return outline; }
        default Object collision(ImmutableBlockState state, Object outline) { return collision(outline); }
    }

    /** Opt in state-only geometry or delegates providing a finite dictionary of variants. */
    public AutoCloseable register(Plugin plugin, Class<?>... behaviors) {
        var types = List.of(behaviors);
        return register(plugin, state -> types.stream().anyMatch(t -> state.behavior().getFirst(t) != null));
    }

    /** Select one block when its behavior is shared with unrelated workstations. */
    public AutoCloseable registerBlock(Plugin plugin, String id) {
        var key = net.momirealms.craftengine.core.util.Key.of(id);
        return register(plugin, state -> state.owner().matchesKey(key));
    }

    private AutoCloseable register(Plugin plugin, Predicate<ImmutableBlockState> matches) {
        var provider = new Provider(plugin, matches);
        providers.add(provider);
        if (loaded) rebuild();
        return () -> { if (providers.remove(provider) && loaded) rebuild(); };
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reload(CraftEngineReloadEvent event) {
        loaded = true;
        rebuild();
    }

    private void rebuild() {
        long ticket = generation.incrementAndGet();
        Plugin plugin = owner;
        if (plugin == null) return;
        // Native shape listeners also run at MONITOR. Read their completed bindings on the next global tick.
        SafeScheduler.runGlobalDelayed(plugin, () -> {
            if (ticket != generation.get() || owner != plugin) return;
            if (CraftEngine.instance().isReloading()) { rebuild(); return; }
            ShapePalette next;
            try {
                var active = providers.stream().filter(p -> p.owner.isEnabled()).toList();
                next = ShapePalette.build(state -> active.stream().anyMatch(p -> p.matches.test(state)), plugin.getLogger());
            } catch (RuntimeException | LinkageError error) {
                plugin.getLogger().log(Level.WARNING, "Could not resolve native shapes; reverting to vanilla prediction", error);
                next = ShapePalette.EMPTY;
            }
            if (ticket == generation.get() && owner == plugin) {
                palette = next;
                plugin.getLogger().info("Client shapes: " + next.ids().size() + " states, "
                        + next.definitions().size() + " shapes (per-player dictionary)");
            }
        }, 1);
    }

    private synchronized void offer(Player player) {
        if (owner == null || !HANDSHAKE.isEnhanced(player)) return;
        Session old = sessions.put(player.getUniqueId(), new Session(player));
        if (old != null) old.stop();
        HANDSHAKE.sendIfEnhanced(player, ShapeWire.OFFER, EMPTY);
    }

    @Override public synchronized void onPluginMessageReceived(String channel, Player player, byte[] data) {
        if (owner == null || data.length != 0 || !HANDSHAKE.isEnhanced(player)) return;
        UUID id = player.getUniqueId();
        Session session = sessions.get(id);
        if (session == null || session.actor != player || session.task != null) return;
        // Capability precedes the ordinary empty ACK. Without it we stay on the original v1 stream.
        if (APPEND.equals(channel)) session.pages = true;
        else if (ACK.equals(channel)) startSync(id, session);
    }

    private void startSync(UUID id, Session session) {
        Player player = session.actor;
        session.task = SafeScheduler.runEntityAtFixedRate(owner, player, task -> {
            if (sessions.get(id) != session || !HANDSHAKE.isEnhanced(player) || !player.isOnline()) {
                task.cancel();
                sessions.remove(id, session);
                return;
            }
            try {
                if (!CraftEngine.instance().isReloading()) session.update(palette);
            } catch (RuntimeException | LinkageError failure) {
                task.cancel();
                sessions.remove(id, session);
                Plugin active = owner;
                if (active != null) active.getLogger().log(Level.WARNING, "Shape sync stopped for " + id, failure);
            }
        }, null, 1, PERIOD);
        if (session.task == null) sessions.remove(id, session);
    }

    private void invalidate(Player player) {
        Session session = sessions.get(player.getUniqueId());
        if (session != null && session.actor == player) session.reset = true;
    }
    // Shape ACKs are connection-scoped. Keep the negotiated session through entity retirement;
    // quit/stop remove it, and respawn starts a fresh task and dictionary for the new entity.
    @EventHandler public synchronized void respawn(PlayerPostRespawnEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Session old = sessions.get(id);
        if (old == null || old.actor != player || old.task == null || !HANDSHAKE.isEnhanced(player)) return;
        old.stop();
        Session next = new Session(player);
        next.pages = old.pages;
        sessions.put(id, next);
        startSync(id, next);
    }
    @EventHandler public void changeWorld(PlayerChangedWorldEvent event) { invalidate(event.getPlayer()); }
    @EventHandler public synchronized void quit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Session session = sessions.get(player.getUniqueId());
        if (session != null && session.actor == player && sessions.remove(player.getUniqueId(), session)) session.stop();
    }

    public synchronized void stop(Plugin plugin) {
        if (owner != plugin) return;
        owner = null;
        loaded = false;
        generation.incrementAndGet();
        HandlerList.unregisterAll(this);
        plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, ACK, this);
        plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, APPEND, this);
        sessions.values().forEach(Session::stop);
        sessions.clear();
        providers.clear();
        palette = ShapePalette.EMPTY;
    }

    private static final class Session {
        final Player actor;
        ScheduledTask task;
        volatile boolean reset;
        boolean pages;
        // Region-thread confined, lazily allocated after both handshakes.
        private int[] cells, delta;
        private final ShapeWire.Section[] sections = new ShapeWire.Section[8];
        private final int[] ends = new int[8];
        private ShapeWire.LocalDictionary dictionary;
        private final java.util.function.Consumer<byte[]> transmit = this::send;
        // Scratch belongs to one player and one section read. Never reuse a palette ID across scans.
        private int[] shapeIds;
        private final Map<ShapeWire.Section, Sent> sent = new HashMap<>();
        private final Location cursor = new Location(null, 0, 0, 0);
        private ShapePalette known;
        private World world;

        Session(Player actor) { this.actor = actor; }
        void stop() { if (task != null) task.cancel(); }
        void send(byte[] packet) { HANDSHAKE.sendIfEnhanced(actor, ShapeWire.SECTION, packet); }

        void update(ShapePalette palette) {
            actor.getLocation(cursor);
            if (reset || world != cursor.getWorld() || known != palette) {
                reset = false;
                world = cursor.getWorld();
                known = palette;
                sent.clear();
                dictionary = null;
                send(EMPTY);
            }
            if (known.ids().isEmpty()) return;
            var storage = BukkitAdaptor.adapt(world).storageWorld();
            int x = cursor.getBlockX(), y = cursor.getBlockY(), z = cursor.getBlockZ();
            long now = System.nanoTime();
            int count = 0, used = 0;
            // At most eight neighboring sections. Empty sections and unrelated palettes never scan cells.
            for (int cx = (x-RADIUS)>>4; cx <= (x+RADIUS)>>4; cx++) {
                for (int cz = (z-RADIUS)>>4; cz <= (z+RADIUS)>>4; cz++) {
                    if (storage == null || !BlockControllers.ownedChunk(world, cx, cz)) continue;
                    var chunk = storage.getChunkAtIfLoaded(cx, cz);
                    if (chunk == null || !chunk.isActivated()) continue;
                    for (int cy = Math.max(y-RADIUS, world.getMinHeight())>>4;
                         cy <= Math.min(y+RADIUS, world.getMaxHeight()-1)>>4; cy++) {
                        var section = chunk.sectionById(cy);
                        if (section == null || section.isEmpty() || !section.statesContainer.hasAny(known)) continue;
                        int end = read(chunk, cy, section, x-(cx<<4), y-(cy<<4), z-(cz<<4), used);
                        if (end > used) {
                            sections[count] = new ShapeWire.Section(cx, cy, cz);
                            ends[count++] = used = end;
                        }
                    }
                }
            }
            if (used > 0) {
                if (dictionary == null) dictionary = new ShapeWire.LocalDictionary(known.definitions(), pages);
                if (dictionary.prepare(cells, used, transmit)) sent.clear();
                for (int i = 0; i < count; i++) {
                    // Compact toward index zero after each publish; unread ranges start beyond the output.
                    int size = dictionary.encode(cells, i == 0 ? 0 : ends[i-1], ends[i], cells);
                    if (size > 0) publish(sections[i], size, now);
                }
            }
            // Only retain sections observed during this pass, including immediately after a teleport.
            var iterator = sent.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (entry.getValue().observed != now) {
                    send(entry.getKey().clear());
                    iterator.remove();
                }
            }
        }

        private int read(CEChunk chunk, int cy, CESection section, int x, int y, int z, int size) {
            if (cells == null) { cells = new int[CAPACITY]; delta = new int[CAPACITY]; }
            var data = section.statesContainer.dataAcquire();
            var palette = data.palette();
            int entries = palette.getSize();
            boolean localPalette = entries <= 256 && !(palette instanceof net.momirealms.craftengine.core.world.chunk.IdListPalette<?>);
            if (localPalette) {
                if (shapeIds == null) shapeIds = new int[256];
                Arrays.fill(shapeIds, 0, entries, Integer.MIN_VALUE);
            }
            // CE packs whole palette entries per long. Skip empty runs only when index zero
            // has no shape; a non-empty zero, global palette or singular storage uses get().
            var storage = data.storage();
            long[] words = localPalette && entries > 0 && storage instanceof PackedIntegerArray
                    && known.id(palette.get(0)) == 0 ? storage.getData() : null;
            int stride = words == null ? 0 : Long.SIZE / storage.getElementBits();
            int minX = Math.max(0, x - RADIUS), maxX = Math.min(15, x + RADIUS);
            int wordEnd = -1;
            boolean skip = false;
            for (int iy = Math.max(0,y-RADIUS); iy <= Math.min(15,y+RADIUS); iy++) {
                for (int iz = Math.max(0,z-RADIUS); iz <= Math.min(15,z+RADIUS); iz++) {
                    int row = (iy<<8) | (iz<<4);
                    for (int ix = minX; ix <= maxX; ix++) {
                        int local = row | ix;
                        if (words != null) {
                            if (local > wordEnd) {
                                int word = local / stride;
                                wordEnd = (word + 1) * stride - 1;
                                skip = words[word] == 0;
                            }
                            if (skip) { ix = wordEnd - row; continue; }
                        }
                        int index = storage.get(local);
                        int id;
                        if (localPalette && index >= 0 && index < entries) {
                            id = shapeIds[index];
                            if (id == Integer.MIN_VALUE) shapeIds[index] = id = known.id(palette.get(index));
                        } else id = known.id(palette.get(index));
                        // Only the selector is palette-wide. Joined shapes differ at each position.
                        if (id < 0) {
                            long pos = BlockPos.asLong((chunk.chunkPos().x() << 4) + ix, (cy << 4) + iy,
                                    (chunk.chunkPos().z() << 4) + iz);
                            id = known.resolve(id, chunk.getBlockEntity(pos));
                        }
                        if (id != 0) cells[size++] = (local << 16) | id;
                    }
                }
            }
            return size;
        }

        private void publish(ShapeWire.Section section, int size, long now) {
            Sent old = sent.get(section);
            if (old != null) old.observed = now;
            boolean full = old == null || now - old.snapshot >= SNAPSHOT;
            byte[] update = ShapeWire.update(section, full ? null : old.cells, cells, size, delta);
            if (update != null) {
                send(update);
                sent.put(section, new Sent(Arrays.copyOf(cells, size), full ? now : old.snapshot, now));
            } else if (now - old.sent >= RENEW) {
                send(section.renew());
                old.sent = now;
            }
        }
    }
}
