package net.kaleidoscope.lib.hud;

import io.netty.buffer.Unpooled;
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
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.plugin.user.BukkitServerPlayer;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.ClientboundCustomPayloadPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.common.custom.DiscardedPayloadProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * Shared capability handshake and custom-payload transport for enhanced clients across MC 1.21.1-26.3.
 * Sends a 0-byte offer on {@code ict_kaleidoscope:client_enhanced/v1} and marks players as enhanced
 * upon receiving a 0-byte client ACK.
 */
public final class ClientEnhancedHandshake implements Listener, PluginMessageListener {
    public static final String NAMESPACE = "ict_kaleidoscope";
    public static final String HANDSHAKE_PATH = "client_enhanced/v1";
    public static final String HANDSHAKE_CHANNEL = NAMESPACE + ":" + HANDSHAKE_PATH;
    public static final String EFFECT_SYNC_PATH = "effect_sync/v1";
    public static final String BLOCK_HUD_PATH = "block_hud/v1";

    private static final byte[] EMPTY = new byte[0];
    private static final ClientEnhancedHandshake INSTANCE = new ClientEnhancedHandshake();

    private record CallbackEntry(Plugin owner, Consumer<Player> callback) { }

    private final Map<String, Object> channelIds = new ConcurrentHashMap<>();
    private final Map<UUID, Player> offered = new ConcurrentHashMap<>();
    private final Map<UUID, Player> enhanced = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<CallbackEntry> callbacks = new CopyOnWriteArrayList<>();
    private volatile Plugin owner;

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
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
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
        HandlerList.unregisterAll(this);
        try {
            plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, HANDSHAKE_CHANNEL, this);
        } catch (RuntimeException ignored) {
        }
        BlockHudService.instance().stop(plugin);
        this.offered.clear();
        this.enhanced.clear();
    }

    public boolean isEnhanced(Player player) {
        return player != null && this.enhanced.get(player.getUniqueId()) == player;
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
        if (user == null || DiscardedPayloadProxy.CONSTRUCTOR == null) {
            return;
        }
        byte[] bytes = data == null ? EMPTY : data;
        Object channelId = this.channelIds.computeIfAbsent(channelPath,
                path -> IdentifierCompat.of(NAMESPACE, path));
        Object body = DiscardedPayloadProxy.PAPER_PATCH ? bytes : Unpooled.wrappedBuffer(bytes);
        Object payload = DiscardedPayloadProxy.CONSTRUCTOR.newInstance(channelId, body);
        user.sendPacket(ClientboundCustomPayloadPacketProxy.INSTANCE.newInstance(payload), false);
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
        this.offered.put(player.getUniqueId(), player);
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
        this.offered.remove(id, player);
        this.enhanced.remove(id, player);
        BlockHudService.instance().onPlayerQuit(player);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] data) {
        Plugin activeOwner = this.owner;
        if (activeOwner == null || !activeOwner.isEnabled() || !HANDSHAKE_CHANNEL.equals(channel)
                || data == null || data.length != 0 || this.offered.get(player.getUniqueId()) != player) {
            return;
        }
        SafeScheduler.runEntity(activeOwner, player, () -> activate(activeOwner, player));
    }

    private void activate(Plugin activeOwner, Player player) {
        if (this.owner != activeOwner || !activeOwner.isEnabled() || !player.isOnline()) {
            return;
        }
        UUID id = player.getUniqueId();
        if (this.offered.get(id) != player) {
            return;
        }
        if (this.enhanced.put(id, player) == player) {
            return;
        }
        try {
            EffectService.instance().refreshHud(player);
        } catch (RuntimeException | LinkageError error) {
            activeOwner.getLogger().log(Level.WARNING, "Failed to sync effects after enhanced client handshake", error);
        }
        BlockHudService.instance().onPlayerEnhanced(player);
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
