package net.kaleidoscope.lib.hud;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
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
    private static final BlockHudService INSTANCE = new BlockHudService();

    private static final class ReachAttributeHolder {
        static final Attribute INSTANCE = RegistryCompat.attribute(
                "block_interaction_range", "player.block_interaction_range");
    }

    private record ProviderEntry(Plugin owner, int priority, BlockHudProvider provider, AtomicBoolean errorReported) { }

    private static final class PlayerSession {
        final Player player;
        final Consumer<byte[]> sender = this::send;
        volatile ScheduledTask task;
        final BlockHudDelivery delivery = new BlockHudDelivery();
        final InspectionTarget inspection = new InspectionTarget();
        long tick;
        long revision;
        Location lastEye;
        Location lastHit;
        BlockFace lastFace;
        Locale locale;
        double lastReach;
        int idlePolls;
        boolean reported;

        void send(byte[] payload) {
            ClientEnhancedHandshake.instance().sendPayload(player, ClientEnhancedHandshake.BLOCK_HUD_PATH, payload);
        }

        void clear() {
            idlePolls = 0;
            lastEye = null;
            lastHit = null;
            inspection.clear(player);
            delivery.update(null, tick, sender);
        }

        PlayerSession(Player player) {
            this.player = player;
        }
    }

    private final CopyOnWriteArrayList<ProviderEntry> providers = new CopyOnWriteArrayList<>();
    private final Map<UUID, PlayerSession> sessions = new ConcurrentHashMap<>();
    private volatile Plugin owner;
    private volatile long providerRevision;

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
            this.providerRevision++;
        }
    }

    public void unregisterAll(Plugin owner) {
        if (owner == null) {
            return;
        }
        synchronized (this.providers) {
            if (this.providers.removeIf(entry -> entry.owner() == owner)) this.providerRevision++;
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
            // A global Folia shutdown thread cannot touch a foreign player. The client lease expires instead.
            clearSafely(session);
        }
        this.sessions.clear();
    }

    synchronized void onPlayerEnhanced(Player player) {
        Plugin activeOwner = this.owner;
        if (activeOwner == null || !activeOwner.isEnabled() || player == null
                || !Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline()) {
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
        try {
            session.task = SafeScheduler.runEntityAtFixedRate(
                    activeOwner, player, task -> tickSession(activeOwner, session, task),
                    () -> this.sessions.remove(id, session), TICK_INTERVAL, TICK_INTERVAL);
        } finally {
            // Quit or retirement can win before the scheduler returns its handle.
            if (session.task == null) this.sessions.remove(id, session);
            else if (this.sessions.get(id) != session) session.task.cancel();
        }
    }

    void onPlayerQuit(Player player) {
        if (player != null) detach(player);
    }

    private PlayerSession detach(Player player) {
        UUID id = player.getUniqueId();
        PlayerSession session = this.sessions.get(id);
        if (session == null || session.player != player || !this.sessions.remove(id, session)) return null;
        ScheduledTask task = session.task;
        if (task != null) task.cancel();
        return session;
    }

    void disable(Player player) {
        PlayerSession session = detach(player);
        if (session != null) clearSafely(session);
    }

    void invalidate(Player player) {
        PlayerSession session = this.sessions.get(player.getUniqueId());
        if (session != null && session.player == player) clearSafely(session);
    }

    private static void clearSafely(PlayerSession session) {
        try {
            if (Bukkit.isOwnedByCurrentRegion(session.player) && session.player.isOnline()) session.clear();
        } catch (RuntimeException | LinkageError ignored) {
            // A disconnect can race the transport. Do not kill a repeating task or abort shutdown.
        }
    }

    private void tickSession(Plugin activeOwner, PlayerSession session, ScheduledTask task) {
        Player player = session.player;
        if (this.owner != activeOwner || !activeOwner.isEnabled() || this.sessions.get(player.getUniqueId()) != session
                || !Bukkit.isOwnedByCurrentRegion(player) || !player.isOnline()
                || !ClientEnhancedHandshake.instance().isEnhanced(player)) {
            task.cancel();
            this.sessions.remove(player.getUniqueId(), session);
            return;
        }
        session.tick += TICK_INTERVAL;
        try {
            sample(session);
        } catch (RuntimeException | LinkageError error) {
            clearSafely(session);
            if (!session.reported) {
                session.reported = true;
                activeOwner.getLogger().log(Level.WARNING, "Block HUD sample failed; cleared card", error);
            }
        }
    }

    private void sample(PlayerSession session) {
        Player player = session.player;
        if (this.providers.isEmpty() || !player.isValid() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            session.clear();
            return;
        }
        double reach = blockReach(player);
        Location eye = player.getEyeLocation();
        long revision = providerRevision;
        boolean stationary = revision == session.revision && reach == session.lastReach && eye.equals(session.lastEye)
                && player.locale().equals(session.locale);
        // Only empty space can skip the ray entirely. Movement, rotation and provider changes bypass backoff.
        if (stationary && !session.delivery.visible() && !session.inspection.visible() && session.idlePolls > 0) {
            session.idlePolls--;
            return;
        }
        Vector direction = eye.getDirection();
        World world = player.getWorld();
        if (reach <= 0 || !isRayRegionOwned(world, eye, direction, reach)) {
            session.clear();
            return;
        }
        RayTraceResult blockHit = player.rayTraceBlocks(reach, FluidCollisionMode.NEVER);
        RayTraceResult furnitureHit = world.rayTraceEntities(eye, direction, reach, 0.05,
                entity -> entity instanceof Interaction && Bukkit.isOwnedByCurrentRegion(entity) && entity.isValid());
        int interactionId = 0;
        Block block;
        BlockFace face;
        Location hitLocation;
        if (furnitureHit != null && furnitureHit.getHitEntity() != null
                && (blockHit == null || distanceSquared(eye, furnitureHit.getHitPosition())
                        <= distanceSquared(eye, blockHit.getHitPosition()))) {
            var entity = furnitureHit.getHitEntity();
            if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid() || entity.getWorld() != world) {
                session.clear();
                return;
            }
            Location origin = entity.getLocation();
            if (!BlockHudAccess.owned(origin)) {
                session.clear();
                return;
            }
            interactionId = entity.getEntityId();
            block = origin.getBlock();
            face = BlockFace.SELF;
            hitLocation = furnitureHit.getHitPosition().toLocation(world);
        } else if (blockHit != null && blockHit.getHitBlock() != null) {
            block = blockHit.getHitBlock();
            face = blockHit.getHitBlockFace();
            hitLocation = blockHit.getHitPosition().toLocation(world);
        } else {
            session.clear();
            remember(session, eye, reach, revision);
            session.idlePolls = 2;
            return;
        }
        BlockHudAccess target = BlockHudAccess.target(player, block);
        if (this.sessions.get(player.getUniqueId()) != session) return;
        if (target == null) {
            // A protection hook may have moved the player before denying access.
            clearSafely(session);
            return;
        }
        // Re-trace and re-authorize visible cards every poll. Only defer expensive provider work for
        // one poll after two equal samples; never renew a lease from a skipped or failed query.
        if (stationary && session.idlePolls > 0 && face == session.lastFace && hitLocation.equals(session.lastHit)) {
            session.idlePolls--;
            return;
        }
        BlockHudSnapshot snapshot = target.dispatch(() -> queryProviders(session, target, block, face, hitLocation));
        if (this.sessions.get(player.getUniqueId()) != session) return;
        if (revision != providerRevision || !target.eligible()) {
            clearSafely(session);
            return;
        }
        if (ClientEnhancedHandshake.instance().inspecting(player)) {
            session.inspection.update(player, block, interactionId, target, snapshot, session.tick, revision);
        }
        boolean changed = session.delivery.update(snapshot, session.tick, session.sender);
        remember(session, eye, reach, revision);
        session.lastHit = hitLocation;
        session.lastFace = face;
        session.idlePolls = snapshot == null ? 2 : changed ? 0 : 1;
    }

    private static void remember(PlayerSession session, Location eye, double reach, long revision) {
        session.lastEye = eye;
        session.lastReach = reach;
        session.revision = revision;
        session.locale = session.player.locale();
    }

    private static double distanceSquared(Location eye, Vector hit) {
        double dx = eye.getX() - hit.getX(), dy = eye.getY() - hit.getY(), dz = eye.getZ() - hit.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private static boolean isRayRegionOwned(World world, Location eye, Vector direction, double reach) {
        double endX = eye.getX() + direction.getX() * reach;
        double endZ = eye.getZ() + direction.getZ() * reach;
        return BlockHudAccess.ownedSearchArea(world, Math.min(eye.getX(), endX) - 1, Math.min(eye.getZ(), endZ) - 1,
                Math.max(eye.getX(), endX) + 1, Math.max(eye.getZ(), endZ) + 1);
    }

    private BlockHudSnapshot queryProviders(PlayerSession session, BlockHudAccess target, Block block,
                                            BlockFace face, Location hitLocation) {
        Player player = session.player;
        for (ProviderEntry entry : this.providers) {
            if (!entry.owner().isEnabled()) {
                continue;
            }
            try {
                BlockHudSnapshot snapshot = entry.provider().provide(player, block, face, hitLocation);
                if (snapshot != null) {
                    return entry.owner().isEnabled() ? snapshot : null;
                }
                // A provider can teleport the player or invalidate this session before declining.
                if (!target.eligible() || this.sessions.get(player.getUniqueId()) != session) return null;
            } catch (RuntimeException | LinkageError error) {
                if (entry.errorReported().compareAndSet(false, true)) {
                    entry.owner().getLogger().log(Level.WARNING, "BlockHudProvider failed", error);
                }
                return null;
            }
        }
        return null;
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
        return Double.isFinite(value) ? Math.min(16.0, value) : 0.0;
    }
}
