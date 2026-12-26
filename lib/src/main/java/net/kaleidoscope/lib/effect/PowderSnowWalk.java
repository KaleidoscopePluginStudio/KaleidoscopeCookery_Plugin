package net.kaleidoscope.lib.effect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Per-viewer powder-snow collision prediction; world terrain and other viewers' views are never modified.
 */
public final class PowderSnowWalk {
    private record Pos(int x, int y, int z) { }

    private record ChunkKey(int x, int z) { }

    private static final class State {
        World world;
        long generation;
        Set<Pos> shown = Set.of();
    }

    private static final class PhysicsGateHolder {
        static final MethodHandle SET_ACTIVE = resolve();

        private static MethodHandle resolve() {
            try {
                Class<?> patch = Class.forName("net.kaleidoscope.lib.effect.compat.PowderSnowPhysicsPatch");
                return MethodHandles.publicLookup().unreflect(patch.getMethod("setActive", boolean.class));
            } catch (ReflectiveOperationException unavailable) {
                return null;
            }
        }
    }

    private final Plugin plugin;
    private final Key surfaceBlockId;
    private final Predicate<UUID> activeCheck;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private boolean gateActive;

    public PowderSnowWalk(Plugin plugin, Key surfaceBlockId, Predicate<UUID> activeCheck) {
        this.plugin = plugin;
        this.surfaceBlockId = surfaceBlockId;
        this.activeCheck = activeCheck;
    }

    public void update(Player player) {
        if (player.isSneaking() || player.getFallDistance() > 2.5f) {
            clear(player);
            return;
        }
        BlockDefinition surface = CraftEngineBlocks.byId(this.surfaceBlockId);
        if (surface == null || surface.defaultState().visualBlockState() == null) {
            return;
        }
        BlockData visual = BlockStateUtils.fromBlockData(surface.defaultState().visualBlockState().minecraftState());
        Location origin = player.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }
        State state = this.states.computeIfAbsent(player.getUniqueId(), uuid -> new State());
        syncPhysicsGate();
        long generation = ++state.generation;
        int y = origin.getBlockY() - 1;
        Map<ChunkKey, List<Pos>> chunks = new HashMap<>();
        for (int x = origin.getBlockX() - 2; x <= origin.getBlockX() + 2; x++) {
            for (int z = origin.getBlockZ() - 2; z <= origin.getBlockZ() + 2; z++) {
                chunks.computeIfAbsent(new ChunkKey(x >> 4, z >> 4), ignored -> new ArrayList<>()).add(new Pos(x, y, z));
            }
        }
        Set<Pos> desired = ConcurrentHashMap.newKeySet();
        AtomicInteger pending = new AtomicInteger(chunks.size());
        for (Map.Entry<ChunkKey, List<Pos>> entry : chunks.entrySet()) {
            ChunkKey chunk = entry.getKey();
            SafeScheduler.runRegion(this.plugin, world, chunk.x(), chunk.z(), () -> {
                if (world.isChunkLoaded(chunk.x(), chunk.z()) && y >= world.getMinHeight() && y < world.getMaxHeight()) {
                    for (Pos pos : entry.getValue()) {
                        if (world.getBlockAt(pos.x(), pos.y(), pos.z()).getType() == Material.POWDER_SNOW) {
                            desired.add(pos);
                        }
                    }
                }
                if (pending.decrementAndGet() == 0) {
                    SafeScheduler.runEntity(this.plugin, player, () -> {
                        if (this.states.get(player.getUniqueId()) != state || state.generation != generation) {
                            return;
                        }
                        if (!this.activeCheck.test(player.getUniqueId()) || player.isSneaking() || !player.getWorld().equals(world)) {
                            clear(player);
                            return;
                        }
                        boolean sameWorld = world.equals(state.world);
                        Set<Pos> previousShown = sameWorld ? state.shown : Set.of();
                        if (sameWorld && previousShown.equals(desired)) {
                            return;
                        }
                        if (sameWorld) {
                            for (Pos previous : previousShown) {
                                if (!desired.contains(previous)) {
                                    restore(player, state.world, previous);
                                }
                            }
                        }
                        state.world = world;
                        state.shown = Set.copyOf(desired);
                        for (Pos pos : desired) {
                            if (!previousShown.contains(pos)) {
                                player.sendBlockChange(new Location(world, pos.x(), pos.y(), pos.z()), visual);
                            }
                        }
                    });
                }
            });
        }
    }

    public void clear(Player player) {
        State state = this.states.remove(player.getUniqueId());
        syncPhysicsGate();
        if (state != null && state.world != null) {
            for (Pos pos : state.shown) {
                restore(player, state.world, pos);
            }
        }
    }

    public void quit(Player player) {
        this.states.remove(player.getUniqueId());
        syncPhysicsGate();
    }

    private void syncPhysicsGate() {
        synchronized (this.states) {
            boolean needed = !this.states.isEmpty();
            if (this.gateActive != needed) {
                this.gateActive = needed;
                MethodHandle handle = PhysicsGateHolder.SET_ACTIVE;
                if (handle != null) {
                    try {
                        handle.invokeExact(needed);
                    } catch (Throwable error) {
                        if (error instanceof Error err) {
                            throw err;
                        }
                    }
                }
            }
        }
    }

    private void restore(Player player, World world, Pos pos) {
        Plugin owner = this.plugin.isEnabled() ? this.plugin : Bukkit.getPluginManager().getPlugin("CraftEngine");
        if (owner == null || !owner.isEnabled()) {
            return;
        }
        SafeScheduler.runRegion(owner, world, pos.x() >> 4, pos.z() >> 4, () -> {
            if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                return;
            }
            BlockData actual = world.getBlockAt(pos.x(), pos.y(), pos.z()).getBlockData();
            if (!owner.isEnabled()) {
                return;
            }
            SafeScheduler.runEntity(owner, player, () -> {
                State current = this.states.get(player.getUniqueId());
                if (player.getWorld().equals(world)
                        && (current == null || !world.equals(current.world) || !current.shown.contains(pos))) {
                    player.sendBlockChange(new Location(world, pos.x(), pos.y(), pos.z()), actual);
                }
            });
        });
    }
}
