package net.kaleidoscope.lib.effect;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.CraftWorldProxy;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.EntityGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

/**
 * Typed native entity queries on region-owned areas, with Folia-safe owner-dispatched delivery.
 */
public final class EffectEntities {
    public record Chunk(int x, int z) { }

    private EffectEntities() { }

    public static List<Chunk> chunks(BoundingBox box) {
        double[] coords = new double[] {
                box.getMinX(), box.getMinY(), box.getMinZ(),
                box.getMaxX(), box.getMaxY(), box.getMaxZ()
        };
        for (double value : coords) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Invalid effect query bounds");
            }
        }
        int minX = section(box.getMinX() - 2.0);
        int maxX = section(box.getMaxX() + 2.0);
        int minZ = section(box.getMinZ() - 2.0);
        int maxZ = section(box.getMaxZ() + 2.0);
        long width = (long) maxX - minX + 1L;
        long depth = (long) maxZ - minZ + 1L;
        long layers = (long) section(box.getMaxY() + 2.0) - section(box.getMinY() - 2.0) + 1L;
        if (width <= 0 || depth <= 0 || layers <= 0
                || width > 16384 || depth > 16384 || layers > 16384
                || width * depth > 16384 || width * depth * layers > 1_048_576) {
            throw new IllegalArgumentException("Oversized effect query bounds");
        }
        List<Chunk> result = new ArrayList<>((int) (width * depth));
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                result.add(new Chunk(x, z));
            }
        }
        return List.copyOf(result);
    }

    private static int section(double coordinate) {
        double value = Math.floor(coordinate / 16.0);
        if (value < Integer.MIN_VALUE || value >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Effect outside section coordinates");
        }
        return (int) value;
    }

    /**
     * Synchronous snapshot for event handlers and AI that cannot defer work to another region.
     * Native lookups search adjacent sections for overlapping hitboxes. At a boundary read only
     * resident entity slices, never a clipped AABB that could still reach a neighbour.
     */
    public static <T extends Entity> List<T> nearbyOwned(Entity source, BoundingBox area, Class<T> type) {
        if (!Bukkit.isOwnedByCurrentRegion(source)) {
            return List.of();
        }
        World world = source.getWorld();
        List<Chunk> covered = chunks(area);
        List<T> result = new ArrayList<>();
        if (allOwnedAndLoaded(world, covered)) {
            for (Entity entity : world.getNearbyEntities(area, type::isInstance)) {
                if (entity != source && ownedMatch(world, area, entity)) {
                    result.add(type.cast(entity));
                }
            }
            return result;
        }
        Set<UUID> seen = new HashSet<>();
        for (Chunk pos : covered) {
            if (!ownedAndLoaded(world, pos)) {
                continue;
            }
            org.bukkit.Chunk chunk = world.getChunkAt(pos.x(), pos.z(), false);
            if (!chunk.isEntitiesLoaded()) {
                continue;
            }
            for (Entity entity : chunk.getEntities()) {
                if (entity != source && type.isInstance(entity) && ownedMatch(world, area, entity)
                        && seen.add(entity.getUniqueId())) {
                    result.add(type.cast(entity));
                }
            }
        }
        return result;
    }

    private static boolean ownedMatch(World world, BoundingBox area, Entity entity) {
        return Bukkit.isOwnedByCurrentRegion(entity) && entity.isValid() && entity.getWorld() == world
                && area.overlaps(entity.getBoundingBox());
    }

    private static boolean ownedAndLoaded(World world, Chunk pos) {
        return Bukkit.isOwnedByCurrentRegion(world, pos.x(), pos.z()) && world.isChunkLoaded(pos.x(), pos.z());
    }

    private static boolean allOwnedAndLoaded(World world, List<Chunk> chunks) {
        for (Chunk pos : chunks) {
            if (!ownedAndLoaded(world, pos)) {
                return false;
            }
        }
        return true;
    }

    public static <T extends Entity> CompletableFuture<Void> visit(
            Plugin plugin, LivingEntity caster, BoundingBox box,
            Class<?> nativeType, Class<T> type, BooleanSupplier active, Consumer<T> action) {
        return visitAsync(plugin, caster, box, nativeType, type, active, entity -> {
            action.accept(entity);
            return CompletableFuture.completedFuture(null);
        });
    }

    public static <T extends Entity> CompletableFuture<Void> visitAsync(
            Plugin plugin, LivingEntity caster, BoundingBox box,
            Class<?> nativeType, Class<T> type, BooleanSupplier active, Function<T, CompletableFuture<Void>> action) {
        if (!Bukkit.isOwnedByCurrentRegion(caster)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Effect query requires the caster owner"));
        }
        Object level = EntityProxy.INSTANCE.getLevel(CraftEntityProxy.INSTANCE.getEntity(caster));
        return visitAsync(plugin, caster.getWorld(), level, box, nativeType, type, active, action);
    }

    public static <T extends Entity> CompletableFuture<Void> visit(
            Plugin plugin, Location origin, BoundingBox box,
            Class<?> nativeType, Class<T> type, BooleanSupplier active, Consumer<T> action) {
        if (!Bukkit.isOwnedByCurrentRegion(origin)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Block effect query requires the source owner"));
        }
        World world = Objects.requireNonNull(origin.getWorld(), "origin world");
        return visitAsync(plugin, world, CraftWorldProxy.INSTANCE.getWorld(world), box, nativeType, type, active, entity -> {
            action.accept(entity);
            return CompletableFuture.completedFuture(null);
        });
    }

    private static <T extends Entity> CompletableFuture<Void> visitAsync(
            Plugin plugin, World world, Object level, BoundingBox box,
            Class<?> nativeType, Class<T> type, BooleanSupplier active, Function<T, CompletableFuture<Void>> action) {
        BoundingBox area = box.clone();
        List<Chunk> chunkList = chunks(area);
        if (allOwnedAndLoaded(world, chunkList)) {
            try {
                if (!active.getAsBoolean()) {
                    return CompletableFuture.completedFuture(null);
                }
                List<CompletableFuture<Void>> work = new ArrayList<>();
                for (Object value : query(level, nativeType, area)) {
                    Entity entity = EntityProxy.INSTANCE.getBukkitEntity(value);
                    if (type.isInstance(entity)) {
                        work.add(deliver(plugin, world, area, type.cast(entity), active, action));
                    }
                }
                return all(work);
            } catch (RuntimeException | LinkageError error) {
                return CompletableFuture.failedFuture(error);
            }
        }
        Set<UUID> seen = ConcurrentHashMap.newKeySet();
        List<CompletableFuture<Void>> pending = new ArrayList<>();
        for (Chunk chunk : chunkList) {
            if (!world.isChunkLoaded(chunk.x(), chunk.z())) {
                continue;
            }
            CompletableFuture<Void> done = new CompletableFuture<>();
            pending.add(done);
            Runnable visit = () -> {
                try {
                    if (!active.getAsBoolean() || !world.isChunkLoaded(chunk.x(), chunk.z())) {
                        done.complete(null);
                        return;
                    }
                    BoundingBox part = part(area, chunk);
                    if (part == null) {
                        done.complete(null);
                        return;
                    }
                    List<CompletableFuture<Void>> work = new ArrayList<>();
                    for (Object value : query(level, nativeType, part)) {
                        Entity entity = EntityProxy.INSTANCE.getBukkitEntity(value);
                        if (type.isInstance(entity) && seen.add(entity.getUniqueId())) {
                            work.add(deliver(plugin, world, area, type.cast(entity), active, action));
                        }
                    }
                    all(work).whenComplete((ignored, error) -> {
                        if (error == null) {
                            done.complete(null);
                        } else {
                            done.completeExceptionally(error);
                        }
                    });
                } catch (RuntimeException | LinkageError error) {
                    done.completeExceptionally(error);
                }
            };
            try {
                if (Bukkit.isOwnedByCurrentRegion(world, chunk.x(), chunk.z())) {
                    visit.run();
                } else {
                    Bukkit.getRegionScheduler().execute(plugin, world, chunk.x(), chunk.z(), visit);
                }
            } catch (RuntimeException error) {
                done.completeExceptionally(error);
            }
        }
        return all(pending);
    }

    private static BoundingBox part(BoundingBox area, Chunk chunk) {
        double minX = Math.max(area.getMinX(), chunk.x() * 16.0);
        double maxX = Math.min(area.getMaxX(), chunk.x() * 16.0 + 16.0);
        double minZ = Math.max(area.getMinZ(), chunk.z() * 16.0);
        double maxZ = Math.min(area.getMaxZ(), chunk.z() * 16.0 + 16.0);
        if (minX < maxX && minZ < maxZ) {
            return new BoundingBox(minX, area.getMinY(), minZ, maxX, area.getMaxY(), maxZ);
        }
        return null;
    }

    private static Iterable<?> query(Object level, Class<?> type, BoundingBox area) {
        Object aabb = AABBProxy.INSTANCE.newInstance(
                area.getMinX(), area.getMinY(), area.getMinZ(),
                area.getMaxX(), area.getMaxY(), area.getMaxZ());
        return EntityGetterProxy.INSTANCE.getEntitiesOfClass(level, type, aabb, entity -> true);
    }

    private static <T extends Entity> CompletableFuture<Void> deliver(
            Plugin plugin, World world, BoundingBox area, T entity,
            BooleanSupplier active, Function<T, CompletableFuture<Void>> action) {
        Supplier<CompletableFuture<Void>> run = () -> {
            if (active.getAsBoolean() && ownedMatch(world, area, entity)) {
                return Objects.requireNonNull(action.apply(entity));
            }
            return CompletableFuture.completedFuture(null);
        };
        if (Bukkit.isOwnedByCurrentRegion(entity)) {
            try {
                return run.get();
            } catch (RuntimeException | LinkageError error) {
                return CompletableFuture.failedFuture(error);
            }
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        try {
            Object task = entity.getScheduler().run(plugin, ignored -> {
                try {
                    run.get().whenComplete((value, error) -> {
                        if (error == null) {
                            done.complete(null);
                        } else {
                            done.completeExceptionally(error);
                        }
                    });
                } catch (RuntimeException | LinkageError error) {
                    done.completeExceptionally(error);
                }
            }, () -> done.complete(null));
            if (task == null) {
                done.complete(null);
            }
        } catch (RuntimeException error) {
            done.completeExceptionally(error);
        }
        return done;
    }

    private static CompletableFuture<Void> all(List<CompletableFuture<Void>> work) {
        return CompletableFuture.allOf(work.toArray(CompletableFuture[]::new));
    }
}
