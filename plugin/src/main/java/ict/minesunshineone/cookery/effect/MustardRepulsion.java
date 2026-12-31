package ict.minesunshineone.cookery.effect;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

/** Source AvoidEntityGoal, with a world-level empty-holder fast path and no separate AI timer. */
public final class MustardRepulsion implements AutoCloseable {
    public static final GoalKey<Creeper> KEY = GoalKey.of(Creeper.class, new NamespacedKey("kaleidoscopecookery", "mustard_avoid"));

    private record Carrier(UUID world, LivingEntity actor) { }

    private final JavaPlugin plugin;
    private final KitchenCompatBridge compat;
    private final Map<UUID, Carrier> carriers = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> worlds = new ConcurrentHashMap<>();
    // The creeper owns its goal. Kept when it leaves the world: the same one may come back with its goals.
    private final Map<Creeper, WeakReference<Avoid>> installed = Collections.synchronizedMap(new WeakHashMap<>());
    private volatile boolean closed;

    public MustardRepulsion(JavaPlugin plugin, KitchenCompatBridge compat) {
        this.plugin = plugin;
        this.compat = compat;
    }

    public void carrier(LivingEntity actor, boolean active) {
        if (this.closed) {
            return;
        }
        if (active && !Bukkit.isOwnedByCurrentRegion(actor)) {
            throw new IllegalStateException("Mustard world membership requires the entity region");
        }
        UUID id = actor.getUniqueId();
        UUID world = active ? actor.getWorld().getUID() : null;
        Carrier old = active ? this.carriers.put(id, new Carrier(world, actor)) : this.carriers.remove(id);
        if (old != null && !old.world.equals(world)) {
            this.worlds.computeIfPresent(old.world, (key, ids) -> {
                ids.remove(id);
                return ids.isEmpty() ? null : ids;
            });
        }
        if (world != null) {
            this.worlds.compute(world, (key, ids) -> {
                if (ids == null) {
                    ids = ConcurrentHashMap.newKeySet();
                }
                ids.add(id);
                return ids;
            });
        }
    }

    public void departed(LivingEntity actor) {
        this.carrier(actor, false);
    }

    public void install(LivingEntity entity) {
        if (this.closed || !(entity instanceof Creeper creeper) || !Bukkit.isOwnedByCurrentRegion(creeper)) {
            return;
        }
        Goal<Creeper> delegate = this.compat.createMustardAvoidGoal(creeper, this.carriers::containsKey);
        Avoid goal = new Avoid(creeper, delegate);
        WeakReference<Avoid> previous = this.installed.put(creeper, new WeakReference<>(goal));
        Avoid old = previous == null ? null : previous.get();
        if (old != null) {
            // Not by key: that wraps every goal of the mob, which throws for mobs and goals that other plugins implement natively.
            Bukkit.getMobGoals().removeGoal(creeper, old);
        }
        Bukkit.getMobGoals().addGoal(creeper, 3, goal);
    }

    private final class Avoid implements Goal<Creeper> {
        private final Creeper actor;
        private final Goal<Creeper> delegate;
        private boolean running;

        Avoid(Creeper actor, Goal<Creeper> delegate) {
            this.actor = actor;
            this.delegate = delegate;
        }

        @Override
        public boolean shouldActivate() {
            if (MustardRepulsion.this.closed || !MustardRepulsion.this.plugin.isEnabled()) {
                return false;
            }
            World world = this.actor.getWorld();
            Set<UUID> holders = MustardRepulsion.this.worlds.get(world.getUID());
            if (holders == null) {
                return false;
            }
            BoundingBox bounds = this.actor.getBoundingBox().expand(6, 3, 6);
            boolean nearby = false;
            for (UUID id : holders) {
                Carrier holder = MustardRepulsion.this.carriers.get(id);
                if (holder != null && holder.actor != this.actor && Bukkit.isOwnedByCurrentRegion(holder.actor)
                        && holder.actor.isValid() && holder.actor.getWorld() == world && holder.actor.getBoundingBox().overlaps(bounds)) {
                    nearby = true;
                    break;
                }
            }
            if (!nearby) {
                return false;
            }
            boolean ready = this.delegate.shouldActivate();
            return !MustardRepulsion.this.closed && MustardRepulsion.this.plugin.isEnabled() && ready;
        }

        @Override
        public boolean shouldStayActive() {
            return !MustardRepulsion.this.closed && MustardRepulsion.this.plugin.isEnabled() && this.delegate.shouldStayActive();
        }

        @Override
        public void start() {
            if (!MustardRepulsion.this.closed && MustardRepulsion.this.plugin.isEnabled()) {
                this.running = true;
                this.delegate.start();
            }
        }

        @Override
        public void stop() {
            boolean active = this.running;
            this.running = false;
            this.delegate.stop();
            if (MustardRepulsion.this.closed && active) {
                this.actor.getPathfinder().stopPathfinding();
            }
        }

        @Override
        public void tick() {
            if (!MustardRepulsion.this.closed && MustardRepulsion.this.plugin.isEnabled()) {
                this.delegate.tick();
            }
        }

        @Override
        public GoalKey<Creeper> getKey() {
            return KEY;
        }

        @Override
        public EnumSet<GoalType> getTypes() {
            return this.delegate.getTypes();
        }
    }

    @Override
    public void close() {
        this.closed = true;
        this.carriers.clear();
        this.worlds.clear();
        Plugin schedulerOwner = Bukkit.getPluginManager().getPlugin("CraftEngine");
        List<Avoid> goals;
        synchronized (this.installed) {
            goals = this.installed.values().stream().map(WeakReference::get).filter(Objects::nonNull).toList();
            this.installed.clear();
        }
        for (Avoid goal : goals) {
            Creeper actor = goal.actor;
            Runnable remove = () -> {
                if (!actor.isValid()) {
                    return;
                }
                boolean running = goal.running;
                Bukkit.getMobGoals().removeGoal(actor, goal);
                if (running) {
                    actor.getPathfinder().stopPathfinding();
                }
            };
            if (Bukkit.isOwnedByCurrentRegion(actor)) {
                remove.run();
            } else if (schedulerOwner != null && schedulerOwner.isEnabled()) {
                actor.getScheduler().run(schedulerOwner, task -> remove.run(), null);
            }
        }
    }
}
