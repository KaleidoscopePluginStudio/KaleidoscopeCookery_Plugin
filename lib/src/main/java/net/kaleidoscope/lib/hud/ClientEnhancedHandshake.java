package net.kaleidoscope.lib.hud;

import net.kaleidoscope.lib.compat.PacketTransport;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.recipe.GuideService;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.plugin.user.BukkitServerPlayer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * Shared capability handshake and custom-payload transport for enhanced clients across MC 1.21.1-26.3.
 * A zero-byte no-HUD capability precedes the original offer. Clients answer with exactly one empty
 * ACK (original = enabled, no-HUD = disabled), and may update it without repeating other callbacks.
 */
public final class ClientEnhancedHandshake implements Listener, PluginMessageListener {
    public static final String NAMESPACE = "ict_kaleidoscope";
    public static final String HANDSHAKE_PATH = "client_enhanced/v1";
    public static final String HANDSHAKE_CHANNEL = NAMESPACE + ":" + HANDSHAKE_PATH;
    public static final String NO_HUD_PATH = "client_enhanced_no_hud/v1";
    public static final String NO_HUD_CHANNEL = NAMESPACE + ":" + NO_HUD_PATH;
    public static final String EFFECT_SYNC_PATH = "effect_sync/v1";
    public static final String BLOCK_HUD_PATH = "block_hud/v1";

    static final String INSPECT_OFFER = "inspect_offer/v1";
    static final String INSPECT = "inspect/v1";
    private static final String INSPECT_ACK = NAMESPACE + ":" + INSPECT_OFFER;

    private static final byte[] EMPTY = new byte[0];
    private static final ClientEnhancedHandshake INSTANCE = new ClientEnhancedHandshake();

    private record CallbackEntry(Plugin owner, Consumer<Player> callback) { }

    private final Map<String, Object> channelIds = new ConcurrentHashMap<>();
    private static final class Offer {
        final Player player;
        Boolean requested;
        boolean queued;
        volatile boolean inspect;

        Offer(Player player) {
            this.player = player;
        }
    }

    private final Map<UUID, Offer> offered = new ConcurrentHashMap<>();
    private final Map<UUID, Player> enhanced = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<CallbackEntry> callbacks = new CopyOnWriteArrayList<>();
    private volatile Plugin owner;
    private volatile GuideService guide;

    private ClientEnhancedHandshake() { }

    public static ClientEnhancedHandshake instance() {
        return INSTANCE;
    }

    /**
     * Ensures the handshake listener and {@link BlockHudService} are running.
     * Safe to call from multiple plugins; only the first active caller owns registration.
     */
    public synchronized void ensureStarted(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        Plugin current = this.owner;
        if (current != null && current.isEnabled()) {
            return;
        }
        if (current != null) {
            stopInternal(current);
        }
        this.owner = plugin;
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, HANDSHAKE_CHANNEL, this);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, NO_HUD_CHANNEL, this);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, INSPECT_ACK, this);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        this.guide = new GuideService(plugin);
        BlockHudService.instance().ensureStarted(plugin);
        for (Player player : Bukkit.getOnlinePlayers()) {
            SafeScheduler.runEntity(plugin, player, () -> offer(player));
        }
    }

    /**
     * Stops the handshake service if {@code plugin} is the active owner.
     */
    public synchronized void stop(Plugin plugin) {
        if (plugin != null && plugin == this.owner) {
            stopInternal(plugin);
        }
    }

    private void stopInternal(Plugin plugin) {
        this.owner = null;
        GuideService currentGuide = this.guide;
        this.guide = null;
        if (currentGuide != null) currentGuide.close();
        HandlerList.unregisterAll(this);
        try {
            plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, HANDSHAKE_CHANNEL, this);
        } catch (RuntimeException ignored) {
        }
        try {
            plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, NO_HUD_CHANNEL, this);
        } catch (RuntimeException ignored) {
        }
        plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, INSPECT_ACK, this);
        BlockHudService.instance().stop(plugin);
        this.offered.clear();
        this.enhanced.clear();
    }

    public boolean isEnhanced(Player player) {
        return player != null && this.enhanced.get(player.getUniqueId()) == player;
    }

    boolean inspecting(Player player) {
        Offer offer = this.offered.get(player.getUniqueId());
        return offer != null && offer.player == player && offer.inspect;
    }

    public boolean isEnhanced(UUID playerId) {
        return playerId != null && this.enhanced.containsKey(playerId);
    }

    public void onEnhanced(Plugin owner, Consumer<Player> callback) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(callback, "callback");
        this.callbacks.add(new CallbackEntry(owner, callback));
    }

    public void unregisterCallbacks(Plugin owner) {
        if (owner == null) {
            return;
        }
        this.callbacks.removeIf(entry -> entry.owner() == owner);
    }

    /**
     * Sends a custom payload on {@code ict_kaleidoscope:<channelPath>} directly via CraftEngine proxies.
     */
    public void sendPayload(Player player, String channelPath, byte[] data) {
        if (player == null || channelPath == null || channelPath.isEmpty() || !player.isOnline()) {
            return;
        }
        BukkitServerPlayer user = BukkitAdaptor.adapt(player);
        if (user == null) {
            return;
        }
        Object channelId = this.channelIds.computeIfAbsent(channelPath,
                path -> IdentifierCompat.of(NAMESPACE, path));
        PacketTransport.sendCustomPayload(user, channelId, data == null ? EMPTY : data);
    }

    /**
     * Sends a custom payload on {@code ict_kaleidoscope:<channelPath>} only if the player has completed
     * the enhanced client capability handshake.
     */
    public void sendIfEnhanced(Player player, String channelPath, byte[] data) {
        if (isEnhanced(player)) {
            sendPayload(player, channelPath, data);
        }
    }

    private void offer(Player player) {
        Plugin activeOwner = this.owner;
        if (activeOwner == null || !activeOwner.isEnabled() || player == null || !player.isOnline()) {
            return;
        }
        this.offered.put(player.getUniqueId(), new Offer(player));
        sendPayload(player, NO_HUD_PATH, EMPTY);
        sendPayload(player, HANDSHAKE_PATH, EMPTY);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        offer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Offer offer = this.offered.get(id);
        if (offer != null && offer.player == player) this.offered.remove(id, offer);
        this.enhanced.remove(id, player);
        GuideService currentGuide = this.guide;
        if (currentGuide != null) currentGuide.quit(player);
        BlockHudService.instance().onPlayerQuit(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerPostRespawnEvent event) {
        Player player = event.getPlayer();
        Offer offer = this.offered.get(player.getUniqueId());
        if (offer == null || offer.player != player || !isEnhanced(player)) return;
        synchronized (offer) {
            if (!Boolean.TRUE.equals(offer.requested)) return;
        }
        // Death can retire the entity task without ending the play connection or triggering a new ACK.
        BlockHudService hud = BlockHudService.instance();
        hud.disable(player);
        hud.onPlayerEnhanced(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        BlockHudService.instance().invalidate(event.getPlayer());
    }

    static Boolean blockHudPreference(String channel, byte[] data) {
        if (data == null || data.length != 0) return null;
        if (HANDSHAKE_CHANNEL.equals(channel)) return true;
        if (NO_HUD_CHANNEL.equals(channel)) return false;
        return null;
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] data) {
        Plugin activeOwner = this.owner;
        if (INSPECT_ACK.equals(channel)) {
            if (data != null && data.length == 0 && isEnhanced(player)) {
                Offer offer = this.offered.get(player.getUniqueId());
                if (offer != null && offer.player == player) offer.inspect = true;
            }
            return;
        }
        Boolean enabled = blockHudPreference(channel, data);
        if (activeOwner == null || !activeOwner.isEnabled() || player == null || enabled == null) return;
        Offer offer = this.offered.get(player.getUniqueId());
        if (offer == null || offer.player != player) return;
        synchronized (offer) {
            if (Objects.equals(offer.requested, enabled)) return;
            offer.requested = enabled;
            if (offer.queued) return;
            offer.queued = true;
            if (!SafeScheduler.runEntity(activeOwner, player, () -> activate(activeOwner, offer))) {
                offer.queued = false;
                offer.requested = null;
            }
        }
    }

    private void activate(Plugin activeOwner, Offer offer) {
        Player player = offer.player;
        UUID id = player.getUniqueId();
        boolean enabled;
        synchronized (offer) {
            offer.queued = false;
            enabled = offer.requested;
        }
        if (this.owner != activeOwner || !activeOwner.isEnabled() || !player.isOnline() || this.offered.get(id) != offer) return;
        boolean first = this.enhanced.put(id, player) != player;
        if (enabled) BlockHudService.instance().onPlayerEnhanced(player);
        else BlockHudService.instance().disable(player);
        if (!first) return;
        try {
            EffectService.instance().refreshHud(player);
        } catch (RuntimeException | LinkageError error) {
            activeOwner.getLogger().log(Level.WARNING, "Failed to sync effects after enhanced client handshake", error);
        }
        sendPayload(player, INSPECT_OFFER, EMPTY);
        GuideService currentGuide = this.guide;
        if (currentGuide != null) currentGuide.offer(player);
        for (CallbackEntry entry : this.callbacks) {
            if (!entry.owner().isEnabled()) {
                continue;
            }
            try {
                entry.callback().accept(player);
            } catch (RuntimeException | LinkageError error) {
                entry.owner().getLogger().log(Level.WARNING, "Enhanced client callback failed", error);
            }
        }
    }
}
