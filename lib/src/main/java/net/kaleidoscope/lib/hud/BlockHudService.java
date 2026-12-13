package net.kaleidoscope.lib.hud;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import net.kaleidoscope.lib.compat.RegistryCompat;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * Generic, Folia-safe look-at block HUD dispatcher for enhanced clients.
 * Schedules a lightweight 2-tick raycast task ONLY for players who have completed
 * {@link ClientEnhancedHandshake}, incurring zero CPU cost for vanilla players.
 */
public final class BlockHudService {
    private static final long TICK_INTERVAL = 2L;
    private static final byte[] EMPTY = new byte[0];
    private static final BlockHudService INSTANCE = new BlockHudService();

    private static final class ReachAttributeHolder {
        static final Attribute INSTANCE = RegistryCompat.attribute(
                "block_interaction_range", "player.block_interaction_range");
    }

    private record ProviderEntry(Plugin owner, int priority, BlockHudProvider provider, AtomicBoolean errorReported) { }

    private static final class PlayerSession {
        final Player player;
        volatile ScheduledTask task;
        byte[] lastPayload = EMPTY;

        PlayerSession(Player player) {
            this.player = player;
        }
    }

    private final CopyOnWriteArrayList<ProviderEntry> providers = new CopyOnWriteArrayList<>();
    private final Map<UUID, PlayerSession> sessions = new ConcurrentHashMap<>();
    private volatile Plugin owner;

    private BlockHudService() { }

    public static BlockHudService instance() {
        return INSTANCE;
    }

    public void register(Plugin owner, BlockHudProvider provider) {
        register(owner, 0, provider);
    }

    public void register(Plugin owner, int priority, BlockHudProvider provider) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(provider, "provider");
        synchronized (this.providers) {
            this.providers.add(new ProviderEntry(owner, priority, provider, new AtomicBoolean()));
            this.providers.sort(Comparator.comparingInt(ProviderEntry::priority).reversed());
        }
    }

    public void unregisterAll(Plugin owner) {
        if (owner == null) {
            return;
        }
        synchronized (this.providers) {
            this.providers.removeIf(entry -> entry.owner() == owner);
        }
    }

    synchronized void ensureStarted(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        Plugin current = this.owner;
        if (current != null && current.isEnabled()) {
            return;
        }
        if (current != null) {
            stopInternal();
        }
        this.owner = plugin;
    }

    synchronized void stop(Plugin plugin) {
        if (plugin != null && plugin == this.owner) {
            stopInternal();
        }
    }

    private void stopInternal() {
        this.owner = null;
        for (PlayerSession session : this.sessions.values()) {
            ScheduledTask task = session.task;
            if (task != null) {
                task.cancel();
            }
            if (session.lastPayload.length > 0 && session.player.isOnline()) {
                ClientEnhancedHandshake.instance().sendPayload(
                        session.player, ClientEnhancedHandshake.BLOCK_HUD_PATH, EMPTY);
            }
        }
        this.sessions.clear();
    }

    void onPlayerEnhanced(Player player) {
        Plugin activeOwner = this.owner;
        if (activeOwner == null || !activeOwner.isEnabled() || player == null || !player.isOnline()) {
            return;
        }
        UUID id = player.getUniqueId();
        PlayerSession existing = this.sessions.get(id);
        if (existing != null && existing.player == player) {
            return;
        }
        if (existing != null && existing.task != null) {
            existing.task.cancel();
        }
        PlayerSession session = new PlayerSession(player);
        this.sessions.put(id, session);
        session.task = SafeScheduler.runEntityAtFixedRate(
                activeOwner,
                player,
                task -> tickSession(activeOwner, session, task),
                () -> this.sessions.remove(id, session),
                TICK_INTERVAL,
                TICK_INTERVAL
        );
        if (session.task == null) {
            this.sessions.remove(id, session);
        }
    }

    void onPlayerQuit(Player player) {
        if (player == null) {
            return;
        }
        PlayerSession session = this.sessions.get(player.getUniqueId());
        if (session != null && session.player == player && this.sessions.remove(player.getUniqueId(), session)) {
            ScheduledTask task = session.task;
            if (task != null) {
                task.cancel();
            }
        }
    }

    private void tickSession(Plugin activeOwner, PlayerSession session, ScheduledTask task) {
        Player player = session.player;
        if (this.owner != activeOwner || !activeOwner.isEnabled()
                || !player.isOnline() || !ClientEnhancedHandshake.instance().isEnhanced(player)) {
            task.cancel();
            this.sessions.remove(player.getUniqueId(), session);
            return;
        }
        if (this.providers.isEmpty() || player.getGameMode() == GameMode.SPECTATOR) {
            sendDiff(session, EMPTY);
            return;
        }
        double reach = blockReach(player);
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        World world = player.getWorld();
        RayTraceResult blockHit = player.rayTraceBlocks(reach, FluidCollisionMode.NEVER);
        RayTraceResult furnitureHit = null;
        if (isRayRegionOwned(world, eye, direction, reach)) {
            furnitureHit = world.rayTraceEntities(eye, direction, reach, 0.05,
                    entity -> entity instanceof Interaction);
        }
        Block block;
        BlockFace face;
        Location hitLocation;
        if (furnitureHit != null && furnitureHit.getHitEntity() != null
                && (blockHit == null || furnitureHit.getHitPosition().distanceSquared(eye.toVector())
                        <= blockHit.getHitPosition().distanceSquared(eye.toVector()))) {
            block = furnitureHit.getHitEntity().getLocation().getBlock();
            face = BlockFace.SELF;
            hitLocation = furnitureHit.getHitPosition().toLocation(world);
        } else if (blockHit != null && blockHit.getHitBlock() != null) {
            block = blockHit.getHitBlock();
            face = blockHit.getHitBlockFace();
            hitLocation = blockHit.getHitPosition().toLocation(world);
        } else {
            sendDiff(session, EMPTY);
            return;
        }
        Location blockLocation = block.getLocation();
        if (!Bukkit.isOwnedByCurrentRegion(blockLocation)) {
            return;
        }
        BlockHudSnapshot snapshot = queryProviders(player, block, face, hitLocation);
        byte[] encoded = snapshot == null ? EMPTY : snapshot.encode();
        sendDiff(session, encoded);
    }

    private static boolean isRayRegionOwned(World world, Location eye, Vector direction, double reach) {
        double endX = eye.getX() + direction.getX() * reach;
        double endZ = eye.getZ() + direction.getZ() * reach;
        int minCx = (int) Math.floor(Math.min(eye.getX(), endX) - 1.0) >> 4;
        int maxCx = (int) Math.floor(Math.max(eye.getX(), endX) + 1.0) >> 4;
        int minCz = (int) Math.floor(Math.min(eye.getZ(), endZ) - 1.0) >> 4;
        int maxCz = (int) Math.floor(Math.max(eye.getZ(), endZ) + 1.0) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, cx, cz) || !world.isChunkLoaded(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    private BlockHudSnapshot queryProviders(Player player, Block block, BlockFace face, Location hitLocation) {
        for (ProviderEntry entry : this.providers) {
            if (!entry.owner().isEnabled()) {
                continue;
            }
            try {
                BlockHudSnapshot snapshot = entry.provider().provide(player, block, face, hitLocation);
                if (snapshot != null) {
                    return snapshot;
                }
            } catch (RuntimeException | LinkageError error) {
                if (entry.errorReported().compareAndSet(false, true)) {
                    entry.owner().getLogger().log(Level.WARNING, "BlockHudProvider failed", error);
                }
            }
        }
        return null;
    }

    private static void sendDiff(PlayerSession session, byte[] encoded) {
        if (Arrays.equals(session.lastPayload, encoded)) {
            return;
        }
        session.lastPayload = encoded;
        ClientEnhancedHandshake.instance().sendPayload(
                session.player, ClientEnhancedHandshake.BLOCK_HUD_PATH, encoded);
    }

    private static double blockReach(Player player) {
        double fallback = player.getGameMode() == GameMode.CREATIVE ? 5.0 : 4.5;
        Attribute attr = ReachAttributeHolder.INSTANCE;
        if (attr == null) {
            return fallback;
        }
        AttributeInstance instance = player.getAttribute(attr);
        if (instance == null) {
            return fallback;
        }
        double value = instance.getValue();
        if (!Double.isFinite(value) || value <= 0.0) {
            return fallback;
        }
        return Math.max(1.0, Math.min(16.0, value));
    }
}
