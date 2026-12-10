package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.addons.effect.KitchenEffectMigration;
import ict.minesunshineone.addons.effect.LivingEffects;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Referenced kitchen effects share the addon's existing clock and CE provider ABI. */
public final class KitchenEffects extends LivingEffects {
    public static final String TUNDRA = "kaleidoscopecookery:tundra_strider";
    public static final String HINDER = "kaleidoscopecookery:hinder";
    public static final String WARMTH = "kaleidoscopecookery:warmth";
    public static final String VIGOR = "kaleidoscopecookery:vigor";
    public static final String PRESERVATION = "kaleidoscopecookery:preservation";
    public static final String DODGE = "kaleidoscopecookery:projectile_dodge";
    public static final String MUSTARD = "kaleidoscopecookery:mustard";
    public static final String SULFUR = "kaleidoscopecookery:sulfur";
    public static final String FLATULENCE = "kaleidoscopecookery:flatulence";
    public static final String SATIATED = "kaleidoscopecookery:satiated_shield";
    public static final String SMELTING = "kaleidoscopecookery:instant_smelting";
    public static final String VITALITY = "kaleidoscopecookery:vitality";
    private static final Set<String> SUPPORTED = Set.of(TUNDRA, HINDER, WARMTH, VIGOR, PRESERVATION, DODGE, MUSTARD, SULFUR, FLATULENCE, SATIATED, SMELTING, VITALITY);
    private static final Map<Block, Float> COLD_SPEEDS = buildColdSpeeds();

    private final InstantSmelting smelting;
    private final VitalityRebirth vitality;
    private final SatiatedShield satiated;
    private final Set<UUID> satiatedUsers = ConcurrentHashMap.newKeySet();
    private final SulfurRepulsion sulfur = new SulfurRepulsion();
    private final MustardRepulsion mustard;
    private final ProjectileDodge dodge;
    private final WarmthHeatSources warmth = new WarmthHeatSources();
    private final WarmthPulse warmthPulse = new WarmthPulse();
    private final TundraSnowProjection coldClient;
    private final TundraTrackedProjection coldTracked;
    private final Set<UUID> coldUsers = ConcurrentHashMap.newKeySet();

    private static Map<Block, Float> buildColdSpeeds() {
        Map<Block, Float> speeds = new IdentityHashMap<>();
        for (Block block : List.of(Blocks.SNOW, Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW, Blocks.PACKED_ICE, Blocks.ICE, Blocks.FROSTED_ICE, Blocks.BLUE_ICE)) {
            speeds.put(block, tundraSpeed(block.getFriction()));
        }
        return Collections.unmodifiableMap(speeds);
    }

    public KitchenEffects(JavaPlugin plugin) {
        super(plugin, "kaleidoscopecookery");
        if (!KitchenEffectColors.RGB.keySet().equals(SUPPORTED)) {
            throw new IllegalStateException("Kitchen effect colors differ from supported effects");
        }
        this.vitality = new VitalityRebirth(id -> this.has(id, VITALITY));
        this.smelting = new InstantSmelting(plugin, actor -> this.amplifier(actor, SMELTING),
                () -> Bukkit.getPluginManager().isPluginEnabled("KaleidoscopeChineseFoodPlugin"));
        this.satiated = new SatiatedShield(plugin.getConfig());
        this.dodge = new ProjectileDodge(plugin);
        this.mustard = new MustardRepulsion(plugin);
        this.coldClient = new TundraSnowProjection(plugin);
        this.coldTracked = new TundraTrackedProjection(plugin);
    }

    @Override
    protected void beforeRestore(LivingEntity actor) {
        KitchenEffectMigration.migrate(actor);
    }

    @Override
    protected boolean hasSavedEffects(LivingEntity actor) {
        return super.hasSavedEffects(actor) || actor.getPersistentDataContainer().has(KitchenEffectMigration.LEGACY);
    }

    @Override
    protected Set<String> supported() {
        return SUPPORTED;
    }

    @Override
    public String category(String id) {
        return SUPPORTED.contains(id) ? "beneficial" : "unknown";
    }

    @Override
    protected int effectColor(String id) {
        Integer rgb = KitchenEffectColors.RGB.get(id);
        return rgb == null ? -1 : rgb;
    }

    @Override
    protected void changed(LivingEntity actor) {
        this.smelting.changed(actor, this.has(actor, SMELTING));
        boolean cold = this.has(actor, TUNDRA);
        if (cold) {
            this.coldUsers.add(actor.getUniqueId());
        } else {
            this.coldUsers.remove(actor.getUniqueId());
        }
        this.coldTracked.update(actor, cold);
        if (actor instanceof Player player) {
            this.coldClient.update(player, cold);
        }
        this.mustard.carrier(actor, this.has(actor, MUSTARD));
        if (actor instanceof Player && this.has(actor, SATIATED)) {
            this.satiatedUsers.add(actor.getUniqueId());
        } else {
            this.satiatedUsers.remove(actor.getUniqueId());
        }
    }

    @Override
    protected void departed(LivingEntity actor) {
        if (actor instanceof Player player) {
            this.coldClient.stop(player);
        }
        this.smelting.forget(actor);
        this.coldUsers.remove(actor.getUniqueId());
        this.coldTracked.departed(actor);
        this.satiatedUsers.remove(actor.getUniqueId());
        this.mustard.departed(actor);
        this.sulfur.departed(actor);
    }

    @Override
    protected void ended(LivingEntity actor, String id, boolean expired) {
        if (id.equals(SMELTING)) {
            this.smelting.forget(actor);
        }
    }

    @Override
    public void start() {
        super.start();
        this.smelting.start(this.plugin);
        Bukkit.getPluginManager().registerEvents(this.vitality, this.plugin);
        this.coldTracked.start();
    }

    public void reloadSettings() {
        this.satiated.reload(this.plugin.getConfig());
    }

    public boolean satiatedNeeded() {
        return this.satiated.enabled() && !this.satiatedUsers.isEmpty();
    }

    public void satiatedDamage(Object actor, EntityDamageEvent event) {
        if (this.has(event.getEntity().getUniqueId(), SATIATED)) {
            this.satiated.damage(actor, event);
        }
    }

    @Override
    protected void loaded(LivingEntity actor) {
        this.mustard.install(actor);
        this.sulfur.loaded(actor);
    }

    public void sulfurTarget(Object actor, Object target) {
        this.sulfur.nativeTarget(actor, target);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void input(PlayerInputEvent event) {
        Player player = event.getPlayer();
        if (this.has(player.getUniqueId(), FLATULENCE) && Bukkit.isOwnedByCurrentRegion(player) && player.isValid() && !player.isDead()) {
            FlatulenceBoost.input(player, event.getInput());
        }
    }

    @EventHandler
    public void worldChanged(PlayerChangedWorldEvent event) {
        Player actor = event.getPlayer();
        Runnable refresh = () -> {
            this.mustard.carrier(actor, this.has(actor, MUSTARD));
            this.coldClient.update(actor, this.has(actor, TUNDRA));
        };
        if (Bukkit.isOwnedByCurrentRegion(actor)) {
            refresh.run();
        } else {
            actor.getScheduler().run(this.plugin, task -> refresh.run(), null);
        }
    }

    @Override
    protected void tick(LivingEntity actor, int tick) {
        int sulfurTicks = this.remainingTicks(actor, SULFUR);
        if (sulfurTicks > 0 && sulfurTicks % 5 == 0) {
            this.sulfur.pulse(actor);
        }
        if (this.has(actor, VIGOR)) {
            clearSprintExhaustion(actor);
        }
        int remaining = this.remainingTicks(actor, WARMTH);
        if (remaining > 0 && remaining % 20 == 0) {
            this.warmthPulse.tick(actor, this.warmth);
        }
    }

    static void clearSprintExhaustion(LivingEntity actor) {
        if (actor instanceof Player player && player.isSprinting()) {
            player.setExhaustion(0);
        }
    }

    public boolean tundraNeeded() {
        return !this.coldUsers.isEmpty();
    }

    public static float tundraSpeed(float friction) {
        return ict.minesunshineone.kaleido.tundra.TundraPredictionWire.speed(friction);
    }

    public Object tundraOverride(Object rawActor, String method) {
        Entity nativeActor = (Entity) rawActor;
        if (!this.coldUsers.contains(nativeActor.getUUID())) {
            return null;
        }
        if (method.equals("walk")) {
            return true;
        }
        if (!(nativeActor.getBukkitEntity() instanceof LivingEntity actor) || !Bukkit.isOwnedByCurrentRegion(actor)) {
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
        // Native identity avoids treating CE carrier blocks as tagged vanilla ice; friction is immutable per block.
        return COLD_SPEEDS.get(state.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hinder(EntityDamageEvent event) {
        LivingEntity attacker = ict.minesunshineone.addons.util.RangedActors.attacker(event.getDamageSource());
        if (!(event.getEntity() instanceof LivingEntity target)
                || attacker == null
                || !this.has(attacker.getUniqueId(), HINDER) || !Bukkit.isOwnedByCurrentRegion(target)) {
            return;
        }
        // Source Pre runs before absorption; fully absorbed hits must still apply the debuff.
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dodge(ProjectileHitEvent event) {
        if (!(event.getHitEntity() instanceof LivingEntity actor) || !Bukkit.isOwnedByCurrentRegion(actor)
                || !actor.isValid() || !this.has(actor, DODGE)) {
            return;
        }
        event.setCancelled(true);
        if (this.remainingTicks(actor, DODGE) <= 200) {
            this.remove(actor, DODGE);
        } else {
            this.spend(actor, DODGE, 200);
        }
        this.dodge.start(actor);
    }

    @Override
    public void close() {
        this.coldClient.close();
        this.coldTracked.close();
        this.vitality.close();
        this.smelting.close();
        this.satiated.close();
        this.sulfur.close();
        this.dodge.close();
        this.mustard.close();
        super.close();
    }
}
