package net.kaleidoscope.lib.effect;

import com.destroystokyo.paper.entity.Pathfinder;
import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Creeper;
import org.bukkit.util.Vector;

/**
 * Paper AI goal making creepers flee nearby entities carrying the Mustard effect.
 */
public final class MustardAvoidGoal implements Goal<Creeper> {
    public static final GoalKey<Creeper> KEY = GoalKey.of(Creeper.class, new NamespacedKey("kaleidoscope_addons", "avoid_mustard"));

    public record Position(UUID world, double x, double y, double z) { }

    private final Creeper creeper;
    private final BooleanSupplier running;
    private final Supplier<Collection<Position>> positions;
    private Position target;
    private Pathfinder.PathResult path;

    public MustardAvoidGoal(Creeper creeper, BooleanSupplier running, Supplier<Collection<Position>> positions) {
        this.creeper = creeper;
        this.running = running;
        this.positions = positions;
    }

    @Override
    public GoalKey<Creeper> getKey() {
        return KEY;
    }

    @Override
    public EnumSet<GoalType> getTypes() {
        return EnumSet.of(GoalType.MOVE);
    }

    @Override
    public boolean shouldActivate() {
        if (!this.running.getAsBoolean()) {
            return false;
        }
        Location position = this.creeper.getLocation();
        if (position.getWorld() == null) {
            return false;
        }
        UUID worldId = position.getWorld().getUID();
        this.target = this.positions.get().stream()
                .filter(candidate -> candidate.world().equals(worldId))
                .filter(candidate -> distanceSquared(position, candidate) <= 36.0)
                .min(Comparator.comparingDouble(candidate -> distanceSquared(position, candidate)))
                .orElse(null);
        if (this.target == null) {
            return false;
        }
        Vector away = position.toVector().subtract(new Vector(this.target.x(), this.target.y(), this.target.z())).setY(0);
        if (away.lengthSquared() < 0.001) {
            away = new Vector(1, 0, 0);
        }
        away.normalize();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 10; attempt++) {
            Location destination = position.clone()
                    .add(away.clone().multiply(random.nextDouble(8.0, 17.0)))
                    .add(random.nextDouble(-3.0, 3.0), random.nextInt(-7, 8), random.nextDouble(-3.0, 3.0));
            if (!Bukkit.isOwnedByCurrentRegion(destination)
                    || !destination.getWorld().isChunkLoaded(destination.getBlockX() >> 4, destination.getBlockZ() >> 4)) {
                continue;
            }
            if (distanceSquared(destination, this.target) <= distanceSquared(position, this.target)) {
                continue;
            }
            this.path = this.creeper.getPathfinder().findPath(destination);
            if (this.path != null) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean shouldStayActive() {
        return this.running.getAsBoolean() && this.creeper.getPathfinder().hasPath();
    }

    @Override
    public void start() {
        this.creeper.getPathfinder().moveTo(this.path, 1.0);
    }

    @Override
    public void stop() {
        this.creeper.getPathfinder().stopPathfinding();
        this.path = null;
        this.target = null;
    }

    @Override
    public void tick() {
        if (this.target != null && this.path != null) {
            double speed = distanceSquared(this.creeper.getLocation(), this.target) < 49.0 ? 1.2 : 1.0;
            this.creeper.getPathfinder().moveTo(this.path, speed);
        }
    }

    private static double distanceSquared(Location position, Position target) {
        double x = position.getX() - target.x();
        double y = position.getY() - target.y();
        double z = position.getZ() - target.z();
        return x * x + y * y + z * z;
    }
}
