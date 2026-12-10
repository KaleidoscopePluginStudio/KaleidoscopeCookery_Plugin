package ict.minesunshineone.cookery.effect;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import com.destroystokyo.paper.entity.ai.PaperGoal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.*;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

/** Source AvoidEntityGoal, with a world-level empty-holder fast path and no separate AI timer. */
public final class MustardRepulsion implements AutoCloseable {
    public static final GoalKey<Creeper> KEY = GoalKey.of(Creeper.class, new NamespacedKey("kaleidoscope_chinesefood", "mustard_avoid"));
    private final JavaPlugin plugin;

    private record Carrier(UUID world, LivingEntity actor) { }
    private record Binding(Creeper actor, Avoid goal) { }

    private final Map<UUID, Carrier> carriers = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> worlds = new ConcurrentHashMap<>();
    private final Map<UUID, Binding> bindings = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public MustardRepulsion(JavaPlugin plugin) {
        this.plugin = plugin;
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
        if (actor instanceof Creeper) {
            this.bindings.remove(actor.getUniqueId());
        }
    }

    public void install(LivingEntity entity) {
        if (this.closed || !(entity instanceof Creeper creeper) || !Bukkit.isOwnedByCurrentRegion(creeper)) {
            return;
        }
        // The key belongs only to this addon; vanilla cat/ocelot avoidance goals remain untouched.
        Bukkit.getMobGoals().removeGoal(creeper, KEY);
        PathfinderMob nativeMob = (PathfinderMob) BukkitAdaptor.adapt(creeper).minecraftEntity();
        AvoidEntityGoal<net.minecraft.world.entity.LivingEntity> nativeGoal = new AvoidEntityGoal<>(
                nativeMob,
                net.minecraft.world.entity.LivingEntity.class,
                6f,
                1d,
                1.2d,
                target -> this.carriers.containsKey(target.getUUID()));
        Goal<Creeper> delegate = new PaperGoal<>(nativeGoal);
        Avoid goal = new Avoid(creeper, delegate);
        Bukkit.getMobGoals().addGoal(creeper, 3, goal);
        this.bindings.put(creeper.getUniqueId(), new Binding(creeper, goal));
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
        for (Binding binding : List.copyOf(this.bindings.values())) {
            Runnable remove = () -> {
                if (!binding.actor.isValid()) {
                    return;
                }
                boolean running = binding.goal.running;
                Bukkit.getMobGoals().removeGoal(binding.actor, binding.goal);
                if (running) {
                    binding.actor.getPathfinder().stopPathfinding();
                }
            };
            if (Bukkit.isOwnedByCurrentRegion(binding.actor)) {
                remove.run();
            } else if (schedulerOwner != null && schedulerOwner.isEnabled()) {
                binding.actor.getScheduler().run(schedulerOwner, task -> remove.run(), null);
            }
        }
        this.bindings.clear();
    }
}
