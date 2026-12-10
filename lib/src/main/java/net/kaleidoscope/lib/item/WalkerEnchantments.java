package net.kaleidoscope.lib.item;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.EquipmentChangeCompat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Equipment-driven boot walker enchantment runtime (lava-walking or void-walking) with zero timers.
 */
public final class WalkerEnchantments implements Listener, AutoCloseable {
    public enum Mode {
        LAVA,
        VOID
    }

    private static final int[][] LAVA_OFFSETS = {
            {1, 0, 1}, {1, 0, 0}, {1, -1, 0}, {1, 0, -1},
            {0, 0, 1}, {0, 0, 0}, {0, -1, 0}, {0, 0, -1},
            {-1, 0, 1}, {-1, 0, 0}, {-1, -1, 0}, {-1, 0, -1}
    };

    private static volatile Method uuidMethod;
    private static volatile Method movementYMethod;
    private static volatile Method withYMethod;
    private static volatile Method setOnGroundMethod;
    private static volatile Method collideWithBlockMethod;

    private final Mode mode;
    private final Enchantment enchantment;
    private final AutoCloseable hooks;
    private final Listener equipmentListener;
    private final Map<UUID, LivingEntity> holders = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public WalkerEnchantments(JavaPlugin plugin, NamespacedKey enchantmentKey, Mode mode) {
        this.mode = Objects.requireNonNull(mode, "mode");
        this.enchantment = Objects.requireNonNull(
                Registry.ENCHANTMENT.get(Objects.requireNonNull(enchantmentKey, "enchantmentKey")),
                "Missing walker enchantment: " + enchantmentKey);
        BiFunction<Object, Object, Object> callback = this::modify;
        this.hooks = createCompat("kaleidoscope:walker:" + enchantmentKey, mode == Mode.LAVA, callback);
        this.equipmentListener = EquipmentChangeCompat.register(plugin, EquipmentSlot.FEET, this::update);
    }

    private static AutoCloseable createCompat(String key, boolean lava, BiFunction<Object, Object, Object> callback) {
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.item.compat.WalkerCompat");
            ensureCompat(compat);
            Constructor<?> ctor = compat.getConstructor(String.class, boolean.class, BiFunction.class);
            return (AutoCloseable) ctor.newInstance(key, lava, callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot initialize WalkerCompat", error);
        }
    }

    private static void ensureCompat(Class<?> compat) throws NoSuchMethodException {
        if (uuidMethod == null) {
            uuidMethod = compat.getMethod("entityUuid", Object.class);
            movementYMethod = compat.getMethod("movementY", Object.class);
            withYMethod = compat.getMethod("withY", Object.class, double.class);
            setOnGroundMethod = compat.getMethod("setOnGround", Object.class, boolean.class);
            collideWithBlockMethod = compat.getMethod("collideWithBlock", Object.class, Object.class, int.class, int.class, int.class);
        }
    }

    public boolean active() {
        return !this.closed && !this.holders.isEmpty();
    }

    private void update(LivingEntity actor) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        EntityEquipment gear = actor.getEquipment();
        ItemStack boots = gear == null ? null : gear.getBoots();
        if (boots != null && boots.getEnchantmentLevel(this.enchantment) > 0) {
            this.holders.put(actor.getUniqueId(), actor);
        } else {
            this.holders.remove(actor.getUniqueId());
        }
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity actor) {
            update(actor);
        }
    }

    @EventHandler
    public void loaded(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof LivingEntity actor) {
                update(actor);
            }
        }
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        this.holders.remove(event.getEntity().getUniqueId());
    }

    private static Block loaded(World world, int x, int y, int z) {
        if (world != null && world.isChunkLoaded(x >> 4, z >> 4) && Bukkit.isOwnedByCurrentRegion(world, x >> 4, z >> 4)) {
            return world.getBlockAt(x, y, z);
        }
        return null;
    }

    public Object modify(Object nativeActor, Object input) {
        UUID entityId;
        try {
            entityId = (UUID) uuidMethod.invoke(null, nativeActor);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot resolve walker entity UUID", error);
        }
        LivingEntity actor = this.holders.get(entityId);
        if (actor == null || this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return null;
        }
        Location location = actor.getLocation();
        World world = location.getWorld();
        if (input instanceof String action) {
            if ("jump".equals(action)) {
                Block below = loaded(world, location.getBlockX(), (int) Math.floor(location.getY() - 0.3), location.getBlockZ());
                return this.mode == Mode.VOID && below != null && below.getType().isAir() ? Boolean.TRUE : null;
            }
            if (this.mode == Mode.LAVA && !actor.isSneaking()) {
                Vector velocity = actor.getVelocity();
                boolean in = actor.isInLava();
                Block below = loaded(world, location.getBlockX(), (int) Math.floor(location.getY() - 0.2), location.getBlockZ());
                boolean ground = actor.isOnGround() && below != null && below.getType() == Material.LAVA;
                if (in && velocity.getY() < 0.3) {
                    actor.setVelocity(velocity.clone().add(new Vector(0.0, 0.1, 0.0)));
                }
                if ((in || ground) && velocity.lengthSquared() > 0.0001 && actor.getTicksLived() % 5 == 0) {
                    world.spawnParticle(Particle.LAVA, location.add(0.0, 0.1, 0.0), 3, 0.2, 0.1, 0.2, 1.5);
                }
            }
            return null;
        }
        if (actor.isSneaking()) {
            return null;
        }
        try {
            if (this.mode == Mode.VOID) {
                int belowY = (int) Math.floor(location.getY() - 0.3);
                Block below = loaded(world, location.getBlockX(), belowY, location.getBlockZ());
                if (below == null || !below.getType().isAir()) {
                    return null;
                }
                return collideWithBlockMethod.invoke(null, nativeActor, input, location.getBlockX(), belowY, location.getBlockZ());
            }
            double moveY = (double) movementYMethod.invoke(null, input);
            if (moveY > 0.0) {
                return null;
            }
            double highest = moveY;
            BoundingBox expanded = actor.getBoundingBox().expand(0.5);
            boolean found = false;
            for (int[] offset : LAVA_OFFSETS) {
                int bx = location.getBlockX() + offset[0];
                int by = location.getBlockY() + offset[1];
                int bz = location.getBlockZ() + offset[2];
                Block block = loaded(world, bx, by, bz);
                if (block == null || block.getType() != Material.LAVA) {
                    continue;
                }
                double height = (8 - (((Levelled) block.getBlockData()).getLevel() & 7)) / 9.0;
                if (expanded.overlaps(new BoundingBox(bx, by + height, bz, bx + 1.0, by + height + 1.0, bz + 1.0))
                        && highest < by + height - location.getY()) {
                    highest = by + height - location.getY();
                    found = true;
                }
            }
            if (!found) {
                return null;
            }
            actor.setFallDistance(0.0f);
            setOnGroundMethod.invoke(null, nativeActor, true);
            return withYMethod.invoke(null, input, highest);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot apply walker movement", error);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        EquipmentChangeCompat.unregister(this.equipmentListener);
        HandlerList.unregisterAll(this);
        this.holders.clear();
        try {
            this.hooks.close();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot close WalkerCompat", error);
        }
    }
}
