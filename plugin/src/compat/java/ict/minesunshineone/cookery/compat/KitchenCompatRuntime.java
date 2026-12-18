package ict.minesunshineone.cookery.compat;

import com.destroystokyo.paper.entity.ai.Goal;
import ict.minesunshineone.cookery.effect.KitchenCompatBridge;
import ict.minesunshineone.cookery.effect.KitchenEffects;
import ict.minesunshineone.cookery.effect.compat.DodgeLanding;
import ict.minesunshineone.cookery.effect.compat.InstantSmelting;
import ict.minesunshineone.cookery.effect.compat.EffectClearHook;
import ict.minesunshineone.cookery.effect.compat.SatiatedShield;
import ict.minesunshineone.cookery.effect.compat.SatiatedShieldHooks;
import ict.minesunshineone.cookery.effect.compat.SulfurHooks;
import ict.minesunshineone.cookery.effect.compat.TundraHooks;
import ict.minesunshineone.cookery.effect.compat.TundraSnowProjection;
import ict.minesunshineone.cookery.effect.compat.TundraTrackedProjection;
import ict.minesunshineone.cookery.effect.compat.WarmthHeatSources;
import ict.minesunshineone.cookery.effect.compat.WarmthPulse;
import ict.minesunshineone.cookery.enchant.compat.KitchenEnchantmentAnvil;
import ict.minesunshineone.cookery.enchant.compat.KitchenEnchantmentTable;
import ict.minesunshineone.cookery.enchant.compat.LegacySickleMigration;
import ict.minesunshineone.cookery.entity.compat.VillagerWantedHooks;
import ict.minesunshineone.cookery.oaktable.compat.OakTablePistonSync;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Isolated compat implementation of {@link KitchenCompatBridge} supporting MC 1.21.1-26.3.
 */
public final class KitchenCompatRuntime implements KitchenCompatBridge {
    private static final Map<Block, Float> COLD_SPEEDS = buildColdSpeeds();
    private static final Method MOB_SET_TARGET = resolveMobSetTarget();
    private static final Method AS_PAPER_GOAL = resolveAsPaperGoal();

    private final DodgeLanding dodgeLanding = new DodgeLanding();
    private final WarmthHeatSources warmthHeatSources = new WarmthHeatSources();
    private final WarmthPulse warmthPulse = new WarmthPulse();
    private volatile TundraHooks tundraHooks;
    private volatile SatiatedShieldHooks satiatedShieldHooks;
    private volatile SulfurHooks sulfurHooks;

    private static Map<Block, Float> buildColdSpeeds() {
        Map<Block, Float> speeds = new IdentityHashMap<>();
        for (Block block : List.of(
                Blocks.SNOW, Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW,
                Blocks.PACKED_ICE, Blocks.ICE, Blocks.FROSTED_ICE, Blocks.BLUE_ICE)) {
            speeds.put(block, KitchenEffects.tundraSpeed(block.getFriction()));
        }
        return Collections.unmodifiableMap(speeds);
    }

    private static Method resolveMobSetTarget() {
        try {
            return Mob.class.getDeclaredMethod("setTarget", net.minecraft.world.entity.LivingEntity.class, EntityTargetEvent.TargetReason.class);
        } catch (NoSuchMethodException legacyThreeArg) {
            try {
                return Mob.class.getDeclaredMethod("setTarget", net.minecraft.world.entity.LivingEntity.class, EntityTargetEvent.TargetReason.class, boolean.class);
            } catch (NoSuchMethodException error) {
                throw new IllegalStateException("Cannot resolve Mob.setTarget", error);
            }
        }
    }

    private static Method resolveAsPaperGoal() {
        Class<?> goalClass = net.minecraft.world.entity.ai.goal.Goal.class;
        for (String name : new String[]{"asPaperGoal", "asPaperVanillaGoal"}) {
            try {
                return goalClass.getMethod(name);
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            }
        }
        throw new IllegalStateException("Cannot resolve Goal.asPaperGoal/asPaperVanillaGoal");
    }

    @Override
    public AutoCloseable startInstantSmelting(JavaPlugin plugin, ToIntFunction<LivingEntity> amplifier) {
        InstantSmelting smelting = new InstantSmelting(plugin, amplifier);
        smelting.start(plugin);
        return smelting;
    }

    @Override
    public void smeltingChanged(AutoCloseable smelting, LivingEntity actor, boolean active) {
        ((InstantSmelting) smelting).changed(actor, active);
    }

    @Override
    public void smeltingForget(AutoCloseable smelting, LivingEntity actor) {
        ((InstantSmelting) smelting).forget(actor);
    }

    @Override
    public Location findDodgeLanding(LivingEntity actor, Location candidate) {
        return this.dodgeLanding.find(actor, candidate);
    }

    @Override
    public boolean isDodgeLandingSafe(LivingEntity actor, Location candidate) {
        return this.dodgeLanding.safe(actor, candidate);
    }

    @Override
    public void dodgeArrived(LivingEntity actor) {
        this.dodgeLanding.arrived(actor);
    }

    @Override
    public ItemStack finishUsingItem(Player player, ItemStack single) {
        net.minecraft.world.item.ItemStack raw = (net.minecraft.world.item.ItemStack) ItemStackUtils.unwrap(single);
        ServerPlayer nativePlayer = ((CraftPlayer) player).getHandle();
        net.minecraft.world.item.ItemStack result = raw.finishUsingItem(((Entity) nativePlayer).level(), nativePlayer);
        return ItemStackUtils.getBukkitStack(result);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Goal<Creeper> createMustardAvoidGoal(Creeper creeper, Predicate<UUID> carrierCheck) {
        PathfinderMob nativeMob = (PathfinderMob) BukkitAdaptor.adapt(creeper).minecraftEntity();
        AvoidEntityGoal<net.minecraft.world.entity.LivingEntity> nativeGoal = new AvoidEntityGoal<>(
                nativeMob,
                net.minecraft.world.entity.LivingEntity.class,
                6f,
                1d,
                1.2d,
                target -> carrierCheck.test(target.getUUID()));
        try {
            return (Goal<Creeper>) AS_PAPER_GOAL.invoke(nativeGoal);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot wrap native AvoidEntityGoal as Paper Goal", error);
        }
    }

    @Override
    public void clearPhantomTarget(Phantom phantom) {
        Object nativeMob = BukkitAdaptor.adapt(phantom).minecraftEntity();
        try {
            if (MOB_SET_TARGET.getParameterCount() == 2) {
                MOB_SET_TARGET.invoke(nativeMob, null, EntityTargetEvent.TargetReason.FORGOT_TARGET);
            } else {
                MOB_SET_TARGET.invoke(nativeMob, null, EntityTargetEvent.TargetReason.FORGOT_TARGET, true);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot clear Phantom target", error);
        }
    }

    @Override
    public boolean isAgeableMob(LivingEntity entity) {
        return CraftEntityProxy.INSTANCE.getEntity(entity) instanceof AgeableMob;
    }

    @Override
    public boolean rollVitalityVillager(LivingEntity victim) {
        return ((Entity) CraftEntityProxy.INSTANCE.getEntity(victim)).level().getRandom().nextInt(20) == 0;
    }

    @Override
    public void warmthTick(LivingEntity actor) {
        this.warmthPulse.tick(actor, this.warmthHeatSources);
    }

    @Override
    public AutoCloseable startTundraTracked(JavaPlugin plugin) {
        TundraTrackedProjection tracked = new TundraTrackedProjection(plugin);
        tracked.start();
        return tracked;
    }

    @Override
    public void tundraTrackedUpdate(AutoCloseable tracked, LivingEntity actor, boolean active) {
        ((TundraTrackedProjection) tracked).update(actor, active);
    }

    @Override
    public void tundraTrackedDeparted(AutoCloseable tracked, LivingEntity actor) {
        ((TundraTrackedProjection) tracked).departed(actor);
    }

    @Override
    public AutoCloseable startTundraSnow(JavaPlugin plugin) {
        return VersionHelper.isOrAbove26_1 ? new TundraSnowProjection(plugin) : () -> { };
    }

    @Override
    public void tundraSnowUpdate(AutoCloseable snow, Player player, boolean wanted) {
        if (snow instanceof TundraSnowProjection projection) {
            projection.update(player, wanted);
        }
    }

    @Override
    public void tundraSnowStop(AutoCloseable snow, Player player) {
        if (snow instanceof TundraSnowProjection projection) {
            projection.stop(player);
        }
    }

    @Override
    public Object tundraOverride(Object rawActor, String method, Predicate<UUID> coldCheck) {
        Entity nativeActor = (Entity) rawActor;
        if (!coldCheck.test(nativeActor.getUUID())) {
            return null;
        }
        if ("walk".equals(method)) {
            return Boolean.TRUE;
        }
        if (!(EntityProxy.INSTANCE.getBukkitEntity(nativeActor) instanceof LivingEntity actor)
                || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return null;
        }
        BlockPos pos = nativeActor.getBlockPosBelowThatAffectsMyMovement();
        int chunkX = pos.getX() >> 4;
        int chunkZ = pos.getZ() >> 4;
        World world = actor.getWorld();
        if (!world.isChunkLoaded(chunkX, chunkZ) || !Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ)) {
            return null;
        }
        BlockState state = nativeActor.level().getBlockState(pos);
        return COLD_SPEEDS.get(state.getBlock());
    }

    @Override
    public void setTundraActive(boolean active) {
        TundraHooks hooks = this.tundraHooks;
        if (hooks != null) {
            hooks.setActive(active);
        }
    }

    @Override
    public void setSatiatedActive(boolean active) {
        SatiatedShieldHooks hooks = this.satiatedShieldHooks;
        if (hooks != null) {
            hooks.setActive(active);
        }
    }

    @Override
    public void setSulfurActive(boolean active) {
        SulfurHooks hooks = this.sulfurHooks;
        if (hooks != null) {
            hooks.setActive(active);
        }
    }

    @Override
    public AutoCloseable createSatiatedShield(ConfigurationSection config) {
        return new SatiatedShield(config);
    }

    @Override
    public void reloadSatiatedShield(AutoCloseable shield, ConfigurationSection config) {
        ((SatiatedShield) shield).reload(config);
    }

    @Override
    public boolean isSatiatedShieldEnabled(AutoCloseable shield) {
        return ((SatiatedShield) shield).enabled();
    }

    @Override
    public void applySatiatedShieldDamage(AutoCloseable shield, Object rawPlayer, EntityDamageEvent event) {
        ((SatiatedShield) shield).damage(rawPlayer, event);
    }

    @Override
    public AutoCloseable installHooks(JavaPlugin plugin,
                                      BiFunction<Object, String, Object> tundraFn,
                                      BiConsumer<Object, Object> sulfurFn,
                                      BiConsumer<Object, EntityDamageEvent> satiatedFn) {
        List<AutoCloseable> hooks = new ArrayList<>();
        try {
            TundraHooks tundra = new TundraHooks(tundraFn);
            this.tundraHooks = tundra;
            hooks.add(tundra);
            SulfurHooks sulfur = new SulfurHooks(sulfurFn);
            this.sulfurHooks = sulfur;
            hooks.add(sulfur);
            SatiatedShieldHooks satiated = new SatiatedShieldHooks(plugin, satiatedFn);
            this.satiatedShieldHooks = satiated;
            hooks.add(satiated);
            hooks.add(EffectClearHook.install());
            hooks.add(new VillagerWantedHooks());
            hooks.add(new OakTablePistonSync(plugin));
            hooks.add(new KitchenEnchantmentTable(plugin));
            hooks.add(new KitchenEnchantmentAnvil(plugin));
            if (VersionHelper.isOrAbove1_21_2) {
                hooks.add(new LegacySickleMigration(plugin));
            }
            return () -> {
                this.tundraHooks = null;
                this.sulfurHooks = null;
                this.satiatedShieldHooks = null;
                RuntimeException failure = null;
                for (int index = hooks.size() - 1; index >= 0; index--) {
                    try {
                        hooks.get(index).close();
                    } catch (Exception error) {
                        if (failure == null) {
                            failure = new IllegalStateException("Cannot close kitchen compat hook", error);
                        } else {
                            failure.addSuppressed(error);
                        }
                    }
                }
                hooks.clear();
                if (failure != null) {
                    throw failure;
                }
            };
        } catch (RuntimeException | Error error) {
            this.tundraHooks = null;
            this.sulfurHooks = null;
            this.satiatedShieldHooks = null;
            for (int index = hooks.size() - 1; index >= 0; index--) {
                try {
                    hooks.get(index).close();
                } catch (Exception cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            throw error;
        }
    }
}
