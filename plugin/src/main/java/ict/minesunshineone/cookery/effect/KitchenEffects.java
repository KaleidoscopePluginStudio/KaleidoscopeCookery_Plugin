package ict.minesunshineone.cookery.effect;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.lib.combat.RangedActors;
import net.kaleidoscope.lib.compat.InputCompat;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.plugin.ConfigValues;
import net.kaleidoscope.lib.effect.LivingEffects;
import net.kaleidoscope.lib.effect.TrackedLivingEffect;
import net.kaleidoscope.lib.plugin.LegacyMigrationRegistry;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExhaustionEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Unified kitchen custom status effects backed by kaleidoscope-lib LivingEffects and EffectService. */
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

    private static final Set<String> SUPPORTED = Set.of(
            TUNDRA, HINDER, WARMTH, VIGOR, PRESERVATION, DODGE,
            MUSTARD, SULFUR, FLATULENCE, SATIATED, SMELTING, VITALITY);

    private final KitchenCompatBridge compat;
    private final AutoCloseable smelting;
    private final VitalityRebirth vitality;
    private final AutoCloseable satiated;
    private final Set<UUID> satiatedUsers = ConcurrentHashMap.newKeySet();
    private boolean satiatedHookActive;
    private final SulfurRepulsion sulfur;
    private final Set<UUID> sulfurUsers = ConcurrentHashMap.newKeySet();
    private boolean sulfurHookActive;
    private final MustardRepulsion mustard;
    private final ProjectileDodge dodge;
    private final AutoCloseable coldClient;
    private final TrackedLivingEffect coldTracked;
    private final TrackedLivingEffect flatulenceTracked;
    private final Set<UUID> coldUsers = ConcurrentHashMap.newKeySet();
    private boolean tundraHookActive;
    private AutoCloseable sneakListener;
    private boolean stackReductions;

    public KitchenEffects(JavaPlugin plugin, KitchenCompatBridge compat) {
        super(plugin, "kaleidoscopecookery");
        if (!KitchenEffectColors.RGB.keySet().equals(SUPPORTED)) {
            throw new IllegalStateException("Kitchen effect colors differ from supported effects");
        }
        this.compat = compat;
        this.vitality = new VitalityRebirth(id -> this.has(id, VITALITY), compat);
        this.smelting = compat.startInstantSmelting(plugin, actor -> this.amplifier(actor, SMELTING));
        this.satiated = compat.createSatiatedShield(plugin.getConfig());
        reloadStacking();
        this.dodge = new ProjectileDodge(plugin, compat);
        this.mustard = new MustardRepulsion(plugin, compat);
        this.sulfur = new SulfurRepulsion(compat);
        this.coldClient = compat.startTundraSnow(plugin);
        this.coldTracked = new TrackedLivingEffect(plugin, ict.minesunshineone.kaleido.tundra.TundraPredictionWire.TRACKED_CHANNEL);
        this.flatulenceTracked = new TrackedLivingEffect(plugin, "flatulence_self/v1");
    }

    @Override
    protected void beforeRestore(LivingEntity actor) {
        LegacyMigrationRegistry.instance().migrateAll(actor);
    }

    @Override
    protected boolean hasSavedEffects(LivingEntity actor) {
        return super.hasSavedEffects(actor) || LegacyMigrationRegistry.instance().hasLegacy(actor);
    }

    @Override
    protected Set<String> supported() {
        return SUPPORTED;
    }

    @Override
    public EffectCategory effectCategory(String id) {
        return SUPPORTED.contains(id) ? EffectCategory.BENEFICIAL : EffectCategory.NEUTRAL;
    }

    @Override
    protected int effectColor(String id) {
        Integer rgb = KitchenEffectColors.RGB.get(id);
        return rgb == null ? -1 : rgb;
    }

    @Override
    protected void changed(LivingEntity actor) {
        this.compat.smeltingChanged(this.smelting, actor, this.has(actor, SMELTING));
        boolean cold = this.has(actor, TUNDRA);
        if (cold) {
            this.coldUsers.add(actor.getUniqueId());
        } else {
            this.coldUsers.remove(actor.getUniqueId());
        }
        syncTundraActive();
        this.coldTracked.update(actor, cold);
        this.flatulenceTracked.update(actor, this.has(actor, FLATULENCE));
        if (actor instanceof Player player) {
            this.compat.tundraSnowUpdate(this.coldClient, player, cold);
        }
        this.mustard.carrier(actor, this.has(actor, MUSTARD));
        if (this.has(actor, SULFUR)) {
            if (this.sulfurUsers.add(actor.getUniqueId())) {
                this.sulfur.syncNearbyPhantoms(actor);
            }
        } else {
            this.sulfurUsers.remove(actor.getUniqueId());
        }
        syncSulfurActive();
        if (actor instanceof Player && this.has(actor, SATIATED)) {
            this.satiatedUsers.add(actor.getUniqueId());
        } else {
            this.satiatedUsers.remove(actor.getUniqueId());
        }
        syncSatiatedActive();
    }

    @Override
    protected void departed(LivingEntity actor) {
        if (actor instanceof Player player) {
            this.compat.tundraSnowStop(this.coldClient, player);
        }
        this.compat.smeltingForget(this.smelting, actor);
        this.coldUsers.remove(actor.getUniqueId());
        syncTundraActive();
        this.coldTracked.departed(actor);
        this.flatulenceTracked.departed(actor);
        this.satiatedUsers.remove(actor.getUniqueId());
        syncSatiatedActive();
        this.sulfurUsers.remove(actor.getUniqueId());
        syncSulfurActive();
        this.mustard.departed(actor);
        this.sulfur.departed(actor);
    }

    @Override
    protected void ended(LivingEntity actor, String id, boolean expired) {
        if (id.equals(SMELTING)) {
            this.compat.smeltingForget(this.smelting, actor);
        }
    }

    @Override
    public void start() {
        super.start();
        this.coldTracked.start();
        this.flatulenceTracked.start();
        Bukkit.getPluginManager().registerEvents(this.vitality, this.plugin);
        this.sneakListener = InputCompat.onSneakPress(this.plugin, player -> {
            if (this.has(player.getUniqueId(), FLATULENCE)
                    && Bukkit.isOwnedByCurrentRegion(player)
                    && player.isValid()
                    && !player.isDead()) {
                FlatulenceBoost.boost(player);
            }
        });
    }

    private void reloadStacking() {
        stackReductions = ConfigValues.flag(plugin.getConfig(), plugin.getLogger(),
                "effect-stacking.multiply-reductions", false, stackReductions);
        EffectService.instance().stackReductions(stackReductions);
    }

    public void reloadSettings() {
        reloadStacking();
        this.compat.reloadSatiatedShield(this.satiated, this.plugin.getConfig());
        syncSatiatedActive();
    }

    public boolean satiatedNeeded() {
        return this.compat.isSatiatedShieldEnabled(this.satiated) && !this.satiatedUsers.isEmpty();
    }

    public void satiatedDamage(Object actor, EntityDamageEvent event) {
        if (this.satiatedNeeded() && this.has(event.getEntity().getUniqueId(), SATIATED)) {
            this.compat.applySatiatedShieldDamage(this.satiated, actor, event);
        }
    }

    @Override
    protected boolean needsEntityLoadedCallback() {
        return true;
    }

    @Override
    protected boolean needsEntityLoadedCallback(LivingEntity actor) {
        return actor instanceof Creeper || actor instanceof Phantom;
    }

    @Override
    protected void loaded(LivingEntity actor) {
        this.mustard.install(actor);
        this.sulfur.loaded(actor);
    }

    private void syncTundraActive() {
        synchronized (this.coldUsers) {
            boolean needed = !this.coldUsers.isEmpty();
            if (this.tundraHookActive != needed) {
                this.tundraHookActive = needed;
                this.compat.setTundraActive(needed);
            }
        }
    }

    private void syncSatiatedActive() {
        synchronized (this.satiatedUsers) {
            boolean needed = this.satiatedNeeded();
            if (this.satiatedHookActive != needed) {
                this.satiatedHookActive = needed;
                this.compat.setSatiatedActive(needed);
            }
        }
    }

    private void syncSulfurActive() {
        synchronized (this.sulfurUsers) {
            boolean needed = !this.sulfurUsers.isEmpty();
            if (this.sulfurHookActive != needed) {
                this.sulfurHookActive = needed;
                this.compat.setSulfurActive(needed);
            }
        }
    }

    public void sulfurTarget(Object actor, Object target) {
        this.sulfur.nativeTarget(actor, target);
    }

    @EventHandler
    public void worldChanged(PlayerChangedWorldEvent event) {
        Player actor = event.getPlayer();
        SafeScheduler.runEntityOrNow(this.plugin, actor, () -> {
            this.mustard.carrier(actor, this.has(actor, MUSTARD));
            this.compat.tundraSnowUpdate(this.coldClient, actor, this.has(actor, TUNDRA));
        });
    }

    @Override
    protected void tick(LivingEntity actor, int tick) {
        int sulfurTicks = this.remaining(actor, SULFUR);
        if (sulfurTicks > 0 && sulfurTicks % 5 == 0) {
            this.sulfur.pulse(actor);
        }
        int remaining = this.remaining(actor, WARMTH);
        if (remaining > 0 && remaining % 20 == 0) {
            this.compat.warmthTick(actor);
        }
    }

    // Never reset the shared exhaustion balance: it also pays for shield absorption and regeneration.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void vigor(EntityExhaustionEvent event) {
        var reason = event.getExhaustionReason();
        if ((reason == EntityExhaustionEvent.ExhaustionReason.SPRINT
                || reason == EntityExhaustionEvent.ExhaustionReason.JUMP_SPRINT)
                && event.getEntity() instanceof Player player && has(player.getUniqueId(), VIGOR)) {
            event.setCancelled(true);
        }
    }

    public boolean tundraNeeded() {
        return !this.coldUsers.isEmpty();
    }

    public static float tundraSpeed(float friction) {
        return ict.minesunshineone.kaleido.tundra.TundraPredictionWire.speed(friction);
    }

    public Object tundraOverride(Object rawActor, String method) {
        if (!this.tundraNeeded()) {
            return null;
        }
        return this.compat.tundraOverride(rawActor, method, this.coldUsers::contains);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hinder(EntityDamageEvent event) {
        LivingEntity attacker = RangedActors.attacker(event.getDamageSource());
        if (!(event.getEntity() instanceof LivingEntity target)
                || attacker == null
                || !this.has(attacker.getUniqueId(), HINDER)
                || !Bukkit.isOwnedByCurrentRegion(target)) {
            return;
        }
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dodge(ProjectileHitEvent event) {
        if (!(event.getHitEntity() instanceof LivingEntity actor) || !Bukkit.isOwnedByCurrentRegion(actor)
                || !actor.isValid() || !this.has(actor, DODGE)) {
            return;
        }
        event.setCancelled(true);
        if (this.remaining(actor, DODGE) <= 200) {
            this.remove(actor, DODGE);
        } else {
            this.spend(actor, DODGE, 200);
        }
        this.dodge.start(actor);
    }

    @Override
    public void close() {
        this.coldUsers.clear();
        syncTundraActive();
        this.satiatedUsers.clear();
        syncSatiatedActive();
        this.sulfurUsers.clear();
        syncSulfurActive();
        AutoCloseable[] resources = {
                this.sneakListener,
                this.coldClient,
                this.coldTracked,
                this.flatulenceTracked,
                this.vitality::close,
                this.smelting,
                this.satiated,
                this.sulfur::close,
                this.dodge::close,
                this.mustard::close,
                super::close
        };
        Throwable failure = null;
        for (AutoCloseable resource : resources) {
            if (resource == null) {
                continue;
            }
            try {
                resource.close();
            } catch (Throwable error) {
                if (failure == null) {
                    failure = error;
                } else {
                    failure.addSuppressed(error);
                }
            }
        }
        if (failure instanceof Error err) {
            throw err;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure != null) {
            throw new IllegalStateException("Cannot close kitchen effect resource", failure);
        }
    }
}
