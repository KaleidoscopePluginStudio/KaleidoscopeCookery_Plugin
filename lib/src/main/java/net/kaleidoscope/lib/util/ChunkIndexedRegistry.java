package net.kaleidoscope.lib.util;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.Plugin;

/**
 * Writers serialize entry, world-membership and size changes on the registry monitor.
 * Hot reads are lock-free. Only readers rebuilding the same world's spatial snapshot
 * synchronize with one another. No user callback is invoked under either lock.
 */
public final class ChunkIndexedRegistry<T> {
    private static final Object[] EMPTY_VALUES = new Object[0];

    private record Entry<T>(long chunkKey, int chunkX, int chunkZ, T value) { }

    private static final class Snapshot {
        static final Snapshot EMPTY = new Snapshot(0, new Long2ObjectOpenHashMap<>(0),
                Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE);

        final long revision;
        final Long2ObjectOpenHashMap<Object[]> byChunk;
        final int minCx;
        final int maxCx;
        final int minCz;
        final int maxCz;

        Snapshot(long revision, Long2ObjectOpenHashMap<Object[]> byChunk, int minCx, int maxCx, int minCz, int maxCz) {
            this.revision = revision;
            this.byChunk = byChunk;
            this.minCx = minCx;
            this.maxCx = maxCx;
            this.minCz = minCz;
            this.maxCz = maxCz;
        }

        boolean isEmpty() {
            return this.byChunk.isEmpty();
        }
    }

    private static final class WorldState<T> {
        final Map<Long, Entry<T>> entries = new ConcurrentHashMap<>();
        volatile long revision;
        volatile Snapshot snapshot = Snapshot.EMPTY;

        Snapshot snapshot() {
            Snapshot current = this.snapshot;
            return current.revision == this.revision ? current : rebuild();
        }

        private synchronized Snapshot rebuild() {
            // Stamp the start, not the end: writes during a scan must invalidate its result.
            long start = this.revision;
            if (this.snapshot.revision == start) return this.snapshot;
            if (this.entries.isEmpty()) return Snapshot.EMPTY;
            Long2ObjectOpenHashMap<List<T>> grouped = new Long2ObjectOpenHashMap<>();
            int minCx = Integer.MAX_VALUE;
            int maxCx = Integer.MIN_VALUE;
            int minCz = Integer.MAX_VALUE;
            int maxCz = Integer.MIN_VALUE;
            for (Entry<T> entry : this.entries.values()) {
                int cx = entry.chunkX();
                int cz = entry.chunkZ();
                if (cx < minCx) minCx = cx;
                if (cx > maxCx) maxCx = cx;
                if (cz < minCz) minCz = cz;
                if (cz > maxCz) maxCz = cz;
                List<T> bucket = grouped.get(entry.chunkKey());
                if (bucket == null) {
                    bucket = new ArrayList<>(4);
                    grouped.put(entry.chunkKey(), bucket);
                }
                bucket.add(entry.value());
            }
            Long2ObjectOpenHashMap<Object[]> frozen = new Long2ObjectOpenHashMap<>(grouped.size());
            grouped.long2ObjectEntrySet().fastForEach(e ->
                    frozen.put(e.getLongKey(), e.getValue().toArray(EMPTY_VALUES)));
            Snapshot built = new Snapshot(start, frozen, minCx, maxCx, minCz, maxCz);
            this.snapshot = built;
            return built;
        }
    }

    private final Map<UUID, WorldState<T>> worlds = new ConcurrentHashMap<>();
    private volatile int activeCount;

    public static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX & 0xFFFFFFFFL) | ((long) chunkZ << 32);
    }

    public boolean isEmpty() {
        return this.activeCount == 0;
    }

    public int size() {
        return this.activeCount;
    }

    public boolean isEmpty(World world) {
        if (world == null || isEmpty()) {
            return true;
        }
        WorldState<T> state = this.worlds.get(world.getUID());
        return state == null || state.entries.isEmpty();
    }

    public void put(World world, BlockPos pos, T value) {
        Objects.requireNonNull(pos, "pos");
        put(world, BlockPos.asLong(pos.x(), pos.y(), pos.z()), pos.x() >> 4, pos.z() >> 4, value);
    }

    public synchronized void put(World world, long posKey, int chunkX, int chunkZ, T value) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(value, "value");
        WorldState<T> state = this.worlds.computeIfAbsent(world.getUID(), ignored -> new WorldState<>());
        Entry<T> entry = new Entry<>(chunkKey(chunkX, chunkZ), chunkX, chunkZ, value);
        Entry<T> previous = state.entries.put(posKey, entry);
        if (previous == null) {
            this.activeCount++;
        }
        state.revision++;
    }

    public T get(World world, BlockPos pos) {
        return pos == null ? null : get(world, BlockPos.asLong(pos.x(), pos.y(), pos.z()));
    }

    public T get(World world, long posKey) {
        if (world == null || isEmpty()) {
            return null;
        }
        WorldState<T> state = this.worlds.get(world.getUID());
        if (state == null) {
            return null;
        }
        Entry<T> entry = state.entries.get(posKey);
        return entry == null ? null : entry.value();
    }

    public T remove(World world, BlockPos pos) {
        return pos == null ? null : remove(world, BlockPos.asLong(pos.x(), pos.y(), pos.z()));
    }

    public T remove(World world, long posKey) {
        if (world == null) {
            return null;
        }
        return remove(world.getUID(), posKey);
    }

    public synchronized T remove(UUID worldId, long posKey) {
        if (worldId == null) {
            return null;
        }
        WorldState<T> state = this.worlds.get(worldId);
        if (state == null) {
            return null;
        }
        Entry<T> removed = state.entries.remove(posKey);
        if (removed == null) {
            return null;
        }
        this.activeCount--;
        state.revision++;
        if (state.entries.isEmpty()) {
            this.worlds.remove(worldId, state);
        }
        return removed.value();
    }

    public synchronized void removeWorld(UUID worldId) {
        if (worldId == null) {
            return;
        }
        WorldState<T> removed = this.worlds.remove(worldId);
        if (removed != null) this.activeCount -= removed.entries.size();
    }

    public synchronized void clear() {
        this.worlds.clear();
        this.activeCount = 0;
    }

    public boolean hasInChunkRange(World world, int centerCx, int centerCz, int chunkRadius) {
        if (world == null || chunkRadius < 0 || isEmpty()) {
            return false;
        }
        WorldState<T> state = this.worlds.get(world.getUID());
        if (state == null) {
            return false;
        }
        Snapshot snapshot = state.snapshot();
        if (snapshot.isEmpty()) {
            return false;
        }
        int minCx = Math.max(centerCx - chunkRadius, snapshot.minCx);
        int maxCx = Math.min(centerCx + chunkRadius, snapshot.maxCx);
        int minCz = Math.max(centerCz - chunkRadius, snapshot.minCz);
        int maxCz = Math.min(centerCz + chunkRadius, snapshot.maxCz);
        if (minCx > maxCx || minCz > maxCz) {
            return false;
        }
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (snapshot.byChunk.containsKey(chunkKey(cx, cz))) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean hasInChunkRange(Player player, int chunkRadius) {
        if (player == null || chunkRadius < 0 || isEmpty()) {
            return false;
        }
        World world = player.getWorld();
        WorldState<T> state = this.worlds.get(world.getUID());
        if (state == null) {
            return false;
        }
        Snapshot snapshot = state.snapshot();
        if (snapshot.isEmpty()) {
            return false;
        }
        int centerCx = ((int) Math.floor(player.getX())) >> 4;
        int centerCz = ((int) Math.floor(player.getZ())) >> 4;
        int minCx = Math.max(centerCx - chunkRadius, snapshot.minCx);
        int maxCx = Math.min(centerCx + chunkRadius, snapshot.maxCx);
        int minCz = Math.max(centerCz - chunkRadius, snapshot.minCz);
        int maxCz = Math.min(centerCz + chunkRadius, snapshot.maxCz);
        if (minCx > maxCx || minCz > maxCz) {
            return false;
        }
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                long key = chunkKey(cx, cz);
                if (snapshot.byChunk.containsKey(key) && player.isChunkSent(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public void forEachInChunk(World world, int chunkX, int chunkZ, Consumer<T> action) {
        if (world == null || action == null || isEmpty()) {
            return;
        }
        WorldState<T> state = this.worlds.get(world.getUID());
        if (state == null) {
            return;
        }
        Snapshot snapshot = state.snapshot();
        if (snapshot.isEmpty() || chunkX < snapshot.minCx || chunkX > snapshot.maxCx
                || chunkZ < snapshot.minCz || chunkZ > snapshot.maxCz) {
            return;
        }
        Object[] bucket = snapshot.byChunk.get(chunkKey(chunkX, chunkZ));
        if (bucket == null) {
            return;
        }
        for (Object item : bucket) {
            action.accept((T) item);
        }
    }

    @SuppressWarnings("unchecked")
    public void forEachInChunkRange(World world, int centerCx, int centerCz, int chunkRadius, Consumer<T> action) {
        if (world == null || action == null || chunkRadius < 0 || isEmpty()) {
            return;
        }
        WorldState<T> state = this.worlds.get(world.getUID());
        if (state == null) {
            return;
        }
        Snapshot snapshot = state.snapshot();
        if (snapshot.isEmpty()) {
            return;
        }
        int minCx = Math.max(centerCx - chunkRadius, snapshot.minCx);
        int maxCx = Math.min(centerCx + chunkRadius, snapshot.maxCx);
        int minCz = Math.max(centerCz - chunkRadius, snapshot.minCz);
        int maxCz = Math.min(centerCz + chunkRadius, snapshot.maxCz);
        if (minCx > maxCx || minCz > maxCz) {
            return;
        }
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                Object[] bucket = snapshot.byChunk.get(chunkKey(cx, cz));
                if (bucket == null) {
                    continue;
                }
                for (Object item : bucket) {
                    action.accept((T) item);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public void forEachInChunkRange(Player player, int chunkRadius, Consumer<T> action) {
        if (player == null || action == null || chunkRadius < 0 || isEmpty()) {
            return;
        }
        World world = player.getWorld();
        WorldState<T> state = this.worlds.get(world.getUID());
        if (state == null) {
            return;
        }
        Snapshot snapshot = state.snapshot();
        if (snapshot.isEmpty()) {
            return;
        }
        int centerCx = ((int) Math.floor(player.getX())) >> 4;
        int centerCz = ((int) Math.floor(player.getZ())) >> 4;
        int minCx = Math.max(centerCx - chunkRadius, snapshot.minCx);
        int maxCx = Math.min(centerCx + chunkRadius, snapshot.maxCx);
        int minCz = Math.max(centerCz - chunkRadius, snapshot.minCz);
        int maxCz = Math.min(centerCz + chunkRadius, snapshot.maxCz);
        if (minCx > maxCx || minCz > maxCz) {
            return;
        }
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                long key = chunkKey(cx, cz);
                Object[] bucket = snapshot.byChunk.get(key);
                if (bucket == null || !player.isChunkSent(key)) {
                    continue;
                }
                for (Object item : bucket) {
                    action.accept((T) item);
                }
            }
        }
    }

    /**
     * Registers a {@link WorldUnloadEvent} listener that purges unloaded worlds from this registry.
     */
    public AutoCloseable registerWorldUnloadCleanup(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        Listener listener = new Listener() {
            @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
            public void onWorldUnload(WorldUnloadEvent event) {
                removeWorld(event.getWorld().getUID());
            }
        };
        Bukkit.getPluginManager().registerEvents(listener, plugin);
        return () -> HandlerList.unregisterAll(listener);
    }
}
