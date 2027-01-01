package net.kaleidoscope.lib.ui.input.compat;

import io.papermc.paper.event.packet.UncheckedSignChangeEvent;
import io.papermc.paper.math.Position;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.PacketTransport;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.ui.input.SignTextPrompt;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/** A private preview in air, never a replacement for a real sign or a structure's anchor. */
public final class SignPromptCompat implements SignTextPrompt.Backend, Listener {
    private final Plugin host;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final MethodHandle openFront = signPacket();

    private record Session(Plugin owner, Player player, Location position, List<String> initial,
                           Consumer<String> submit, ScheduledTask timeout) { }

    public SignPromptCompat(Plugin host) {
        this.host = host;
        Bukkit.getPluginManager().registerEvents(this, host);
    }

    // CE 26.12.2+ exposes the packet factory, but SignEditor itself requires a real CE sign controller.
    // Bind the front slot once; the 26.3 constructor takes a SignTextSlot instead of a boolean.
    private static MethodHandle signPacket() {
        String prefix = "net.momirealms.craftengine.proxy.minecraft.";
        ClassLoader loader = BukkitAdaptor.class.getClassLoader();
        try {
            Class<?> packet = Class.forName(prefix + "network.protocol.game.ClientboundOpenSignEditorPacketProxy", true, loader);
            Object front = true;
            if (VersionHelper.isOrAbove26_3) {
                Class<?> slot = Class.forName(prefix + "world.level.block.entity.SignTextSlotProxy", true, loader);
                front = slot.getMethod("getFront").invoke(slot.getField("INSTANCE").get(null));
            }
            var constructor = packet.getMethod("newInstance", Object.class, VersionHelper.isOrAbove26_3 ? Object.class : boolean.class);
            var factory = MethodHandles.publicLookup().unreflect(constructor).bindTo(packet.getField("INSTANCE").get(null));
            return MethodHandles.insertArguments(factory, 1, front);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null; // Earlier CE: Paper provides the same virtual editor.
        }
    }

    @Override public boolean open(Plugin owner, Player player, List<String> lines, Consumer<String> submit) {
        UUID id = player.getUniqueId();
        if (sessions.containsKey(id)) return true;
        Location at = player.getLocation().toBlockLocation();
        int base = at.getBlockY();
        for (int dy : new int[]{2, 3, 1, 0}) {
            at.setY(base + dy);
            if (at.getY() < player.getWorld().getMinHeight() || at.getY() >= player.getWorld().getMaxHeight()
                    || !at.getBlock().getType().isAir()) continue;
            ScheduledTask timeout = SafeScheduler.runEntityDelayed(host, player, () -> cancel(player), 2400);
            if (timeout == null) return false;
            sessions.put(id, new Session(owner, player, at, lines, submit, timeout));
            try {
                player.sendBlockChange(at, Material.OAK_SIGN.createBlockData());
                player.sendSignChange(at, lines.stream().map(Component::text).toList());
                openEditor(player, at);
                return true;
            } catch (RuntimeException | LinkageError failure) {
                cancel(player);
                host.getLogger().warning("Cannot open virtual sign, using the original editor: " + failure);
                return false;
            }
        }
        return false;
    }

    private void openEditor(Player player, Location at) {
        var user = BukkitAdaptor.adapt(player);
        if (openFront == null || user == null) {
            player.openVirtualSign(Position.block(at), Side.FRONT);
            return;
        }
        try {
            Object pos = LocationUtils.toBlockPos(at.getBlockX(), at.getBlockY(), at.getBlockZ());
            PacketTransport.send(user, openFront.invokeExact(pos));
        } catch (Throwable failure) {
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException("Cannot send CE sign editor packet", failure);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void changed(UncheckedSignChangeEvent event) {
        Player player = event.getPlayer();
        Session session = sessions.get(player.getUniqueId());
        if (session == null || session.player != player || session.position.getWorld() != player.getWorld()) return;
        var pos = event.getEditedBlockPosition();
        if (pos.blockX() != session.position.getBlockX() || pos.blockY() != session.position.getBlockY()
                || pos.blockZ() != session.position.getBlockZ() || event.getSide() != Side.FRONT) return;
        boolean denied = event.isCancelled();
        event.setCancelled(true);
        if (!finish(session) || denied || !session.owner.isEnabled() || player.isDead()
                || event.lines().size() != 4 || player.getLocation().distanceSquared(session.position) > 64) return;
        var lines = event.lines().stream().map(PlainTextComponentSerializer.plainText()::serialize).toList();
        if (lines.equals(session.initial) || lines.stream().anyMatch(line -> line.length() > 384
                || line.codePoints().anyMatch(c -> c == '§' || Character.isISOControl(c)))) return;
        int end = 4;
        while (end > 0 && lines.get(end - 1).isEmpty()) end--;
        session.submit.accept(String.join("\n", lines.subList(0, end)));
    }

    private boolean finish(Session session) {
        Player player = session.player;
        if (!sessions.remove(player.getUniqueId(), session)) return false;
        session.timeout.cancel();
        SafeScheduler.runEntityOrNow(host, player, () -> {
            Location at = session.position;
            if (player.isOnline() && player.getWorld() == at.getWorld() && Bukkit.isOwnedByCurrentRegion(at)
                    && at.isChunkLoaded() && at.getBlock().getType().isAir()) player.sendBlockChange(at, at.getBlock().getBlockData());
        });
        return true;
    }

    private void cancel(Player player) {
        Session session = sessions.get(player.getUniqueId());
        if (session != null && session.player == player) finish(session);
    }

    @EventHandler public void quit(PlayerQuitEvent event) { cancel(event.getPlayer()); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) { cancel(event.getPlayer()); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) { cancel(event.getEntity()); }
    @EventHandler public void reload(CraftEngineReloadEvent event) { sessions.values().forEach(this::finish); }
    @EventHandler public void disable(PluginDisableEvent event) {
        for (Session session : sessions.values()) if (session.owner == event.getPlugin()) finish(session);
    }
    @Override public void close() {
        HandlerList.unregisterAll(this);
        sessions.values().forEach(this::finish);
    }
}
