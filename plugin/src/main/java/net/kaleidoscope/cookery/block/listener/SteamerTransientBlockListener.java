package net.kaleidoscope.cookery.block.listener;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import net.kaleidoscope.cookery.block.behavior.SteamerBehavior;
import net.momirealms.craftengine.bukkit.plugin.network.BukkitNetworkManager;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.plugin.network.NetWorkUser;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.BundlePacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundBundlePacketProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.kaleidoscope.cookery.block.behavior.SteamerBehavior;

/** Remaps the 26.3 falling-block source packet that older CE builds leave untouched. */
public final class SteamerTransientBlockListener implements Listener, AutoCloseable {
    private static final String HANDLER = "kaleidoscopecookery_transient_steamer";
    private static final long FALL_GRACE_NANOS = 2_000_000_000L;
    private static final AtomicInteger IN_FLIGHT_FALLS = new AtomicInteger();
    private static volatile long lastFallNanos;
    private final Bindings bindings;
    private final Set<Channel> channels = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public static void beginFall() {
        IN_FLIGHT_FALLS.incrementAndGet();
        lastFallNanos = System.nanoTime();
    }

    public static void endFall() {
        lastFallNanos = System.nanoTime();
        IN_FLIGHT_FALLS.decrementAndGet();
    }

    private static boolean mayHaveTransientSteamer() {
        if (IN_FLIGHT_FALLS.get() > 0 || !SteamerBehavior.pendingData.isEmpty()) {
            return true;
        }
        long last = lastFallNanos;
        return last != 0L && (System.nanoTime() - last) < FALL_GRACE_NANOS;
    }

    public SteamerTransientBlockListener(Plugin plugin) {
        this.bindings = Bindings.find();
        if (bindings != null) {
            Bukkit.getPluginManager().registerEvents(this, plugin);
            Bukkit.getOnlinePlayers().forEach(this::install);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        install(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Channel channel = BukkitNetworkManager.instance().getChannel(event.getPlayer());
        if (channel != null) uninstall(channel);
    }

    private void install(Player player) {
        Channel channel = BukkitNetworkManager.instance().getChannel(player);
        if (channel != null) install(channel);
    }

    private void install(Channel channel) {
        onChannel(channel, () -> {
            if (closed || bindings == null || channel.pipeline().get(HANDLER) != null
                    || channel.pipeline().get("packet_handler") == null) return;
            channel.pipeline().addBefore("packet_handler", HANDLER, new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext context, Object packet, ChannelPromise promise) throws Exception {
                    if (!mayHaveTransientSteamer()
                            || (!bindings.packetClass.isInstance(packet) && !ClientboundBundlePacketProxy.CLASS.isInstance(packet))) {
                        context.write(packet, promise);
                        return;
                    }
                    try {
                        context.write(remap(packet, context.channel()), promise);
                    } catch (Throwable error) {
                        if (error instanceof Exception ex) throw ex;
                        if (error instanceof Error err) throw err;
                        throw new IllegalStateException("Cannot remap transient steamer packet", error);
                    }
                }
            });
            channels.add(channel);
            channel.closeFuture().addListener(future -> channels.remove(channel));
        });
    }

    private void uninstall(Channel channel) {
        onChannel(channel, () -> {
            if (channel.pipeline().get(HANDLER) != null) channel.pipeline().remove(HANDLER);
            channels.remove(channel);
        });
    }

    private Object remap(Object packet, Channel channel) throws Throwable {
        if (bindings.packetClass.isInstance(packet)) {
            return remapSingle(packet, channel);
        }
        if (ClientboundBundlePacketProxy.CLASS.isInstance(packet)) {
            Iterable<Object> children = BundlePacketProxy.INSTANCE.getPackets(packet);
            ArrayList<Object> packets = null;
            int index = 0;
            for (Object child : children) {
                Object mapped = bindings.packetClass.isInstance(child) ? remapSingle(child, channel) : child;
                if (packets != null) {
                    packets.add(mapped);
                } else if (mapped != child) {
                    packets = new ArrayList<>();
                    int i = 0;
                    for (Object prev : children) {
                        if (i++ >= index) break;
                        packets.add(prev);
                    }
                    packets.add(mapped);
                }
                index++;
            }
            return packets != null ? ClientboundBundlePacketProxy.INSTANCE.newInstance(packets) : packet;
        }
        return packet;
    }

    private Object remapSingle(Object packet, Channel channel) throws Throwable {
        Object state = bindings.state.invokeExact(packet);
        int stateId = BlockStateUtils.blockStateToId(state);
        if (BlockStateUtils.isVanillaBlock(stateId)) return packet;
        var custom = BlockStateUtils.getNullableCustomBlockState(state);
        if (custom == null || custom.behavior().getFirst(SteamerBehavior.class) == null) return packet;
        NetWorkUser user = BukkitNetworkManager.instance().getUser(channel);
        boolean customClient = user != null && user.clientCustomBlockEnabled();
        int mappedId = BukkitNetworkManager.instance().remapBlockState(stateId, customClient);
        if (mappedId == stateId) return packet;
        return bindings.constructor.invokeExact(bindings.pos.invokeExact(packet), BlockStateUtils.idToBlockState(mappedId));
    }

    private static void onChannel(Channel channel, Runnable action) {
        if (channel.eventLoop().inEventLoop()) action.run();
        else channel.eventLoop().execute(action);
    }

    @Override
    public void close() {
        closed = true;
        HandlerList.unregisterAll(this);
        for (Channel channel : channels.toArray(Channel[]::new)) uninstall(channel);
    }

    private record Bindings(Class<?> packetClass, MethodHandle pos, MethodHandle state, MethodHandle constructor) {
        private static Bindings find() {
            try {
                Class<?> type = Class.forName("net.minecraft.network.protocol.game.ClientboundAddTransientBlockPacket");
                Method posMethod = type.getMethod("getPos");
                Method stateMethod = type.getMethod("getBlockState");
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                MethodHandle pos = lookup.unreflect(posMethod)
                        .asType(MethodType.methodType(Object.class, Object.class));
                MethodHandle state = lookup.unreflect(stateMethod)
                        .asType(MethodType.methodType(Object.class, Object.class));
                MethodHandle ctor = lookup.unreflectConstructor(
                                type.getConstructor(posMethod.getReturnType(), stateMethod.getReturnType()))
                        .asType(MethodType.methodType(Object.class, Object.class, Object.class));
                return new Bindings(type, pos, state, ctor);
            } catch (ClassNotFoundException absentOnOlderServers) {
                return null;
            } catch (ReflectiveOperationException incompatiblePacket) {
                throw new IllegalStateException("Cannot bind the transient steamer packet remapper", incompatiblePacket);
            }
        }
    }
}
