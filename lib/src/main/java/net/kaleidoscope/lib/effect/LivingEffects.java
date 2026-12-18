package net.kaleidoscope.lib.effect;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kaleidoscope.lib.compat.RegistryCompat;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Unified base class for plugin-owned custom living status effects with Folia-safe tick scheduling,
 * versioned checkpoint persistence, Adventure BossBar HUD, native status particles, and automatic
 * {@link EffectService} registration.
 */
public abstract class LivingEffects implements Listener {
    public static final int CHECKPOINT_TICKS = 128;

    protected final JavaPlugin plugin;
    private final String namespace;
    private final NamespacedKey dataKey;
    private final NamespacedKey elapsedKey;
    private final EffectHud hud;
    private final Map<String, NamespacedKey> attributeKeys = new ConcurrentHashMap<>();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Set<UUID> restoring = ConcurrentHashMap.newKeySet();
    private final Set<UUID> invalidReported = ConcurrentHashMap.newKeySet();
    private final Set<String> unsupported = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;
    private ParticleHandle particles;

    private static final class Session {
        final LivingEntity entity;
        final EffectClock clock;
        final EffectFrame frame = new EffectFrame();
        volatile Map<String, Integer> active;
        ScheduledTask task;
        int ticks;
        int elapsed;
        boolean reported;

        Session(LivingEntity entity, EffectClock clock) {
            this.entity = entity;
            this.clock = clock;
            this.active = clock.active();
        }
    }

    private record ParticleHandle(AutoCloseable instance, MethodHandle update, MethodHandle remove) {
        static ParticleHandle create(Plugin plugin) {
            try {
                Class<?> type = Class.forName("net.kaleidoscope.lib.effect.compat.NativeEffectParticles");
                Constructor<?> ctor = type.getConstructor(Plugin.class);
                AutoCloseable instance = (AutoCloseable) ctor.newInstance(plugin);
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                MethodHandle update = lookup.unreflect(type.getMethod("update", LivingEntity.class, List.class));
                MethodHandle remove = lookup.unreflect(type.getMethod("remove", LivingEntity.class));
                return new ParticleHandle(instance, update, remove);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot initialize NativeEffectParticles", error);
            }
        }

        void update(LivingEntity entity, List<Integer> rgb) {
            try {
                this.update.invoke(this.instance, entity, rgb);
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot update native effect particles", error);
            }
        }

        void remove(LivingEntity entity) {
            try {
                this.remove.invoke(this.instance, entity);
            } catch (Throwable error) {
                if (error instanceof Error err) {
                    throw err;
                }
                throw new IllegalStateException("Cannot remove native effect particles", error);
            }
        }

        void close() {
            try {
                this.instance.close();
            } catch (Exception error) {
                throw new IllegalStateException("Cannot close native effect particles", error);
            }
        }
    }

    protected LivingEffects(JavaPlugin plugin, String namespace) {
        this(plugin, new NamespacedKey(namespace, "active_effects"));
    }

    protected LivingEffects(JavaPlugin plugin, NamespacedKey dataKey) {
        this.plugin = plugin;
        this.namespace = dataKey.getNamespace();
        this.dataKey = dataKey;
        this.elapsedKey = new NamespacedKey(dataKey.getNamespace(), dataKey.getKey() + "_elapsed");
        this.hud = new EffectHud(plugin, this.namespace);
    }

    public JavaPlugin plugin() {
        return this.plugin;
    }

    public String ownerName() {
        return this.plugin.getName();
    }

    protected abstract Set<String> supported();

    public Set<String> supportedIds() {
        return supported();
    }

    public Set<String> fullySupportedIds() {
        return supported();
    }

    public EffectCategory effectCategory(String id) {
        return EffectCategory.NEUTRAL;
    }

    /** Live gameplay policy, independent of effect registration and support diagnostics. */
    public boolean effectEnabled(String id) {
        return true;
    }

    protected boolean supports(LivingEntity entity, String id) {
        return supported().contains(id);
    }

    protected String unsupportedReason(LivingEntity entity, String id) {
        return "Effect has no server implementation: " + id;
    }

    protected abstract void changed(LivingEntity entity);

    protected abstract void tick(LivingEntity entity, int tick);

    protected void ended(LivingEntity entity, String id, boolean expired) { }

    protected boolean instant(String id) {
        return false;
    }

    protected void performInstant(LivingEntity entity, String id, int amplifier) { }

    protected boolean curable(String id) {
        return true;
    }

    protected boolean hudVisible(String id) {
        return true;
    }

    /** Per-effect lifetime ceiling, including hidden layers, hot-food bonuses and saved clocks. */
    protected int maximumDuration(String id) {
        return EffectClock.MAX_TICKS;
    }

    private void limitDurations(EffectClock clock) {
        for (String id : clock.active().keySet()) clock.limitDuration(id, maximumDuration(id));
    }

    protected Set<String> boostExcludedIds() {
        return Set.of();
    }

    protected void departed(LivingEntity entity) { }

    protected void restored(LivingEntity entity) { }

    protected void loaded(LivingEntity entity) { }

    protected boolean needsEntityLoadedCallback() {
        return false;
    }

    protected boolean needsEntityLoadedCallback(LivingEntity entity) {
        return needsEntityLoadedCallback();
    }

    protected void beforeRestore(LivingEntity entity) { }

    protected boolean hasSavedEffects(LivingEntity entity) {
        return entity.getPersistentDataContainer().has(this.dataKey);
    }

    protected void added(LivingEntity entity, String id, boolean first) { }

    protected int effectColor(String id) {
        return -1;
    }

    protected boolean handleMilkConsume() {
        return true;
    }

    public final boolean handlesMilkConsume() {
        return handleMilkConsume();
    }

    private boolean inactive() {
        return this.closed || !this.plugin.isEnabled();
    }

    private static boolean currentEntity(LivingEntity entity) {
        if (!entity.isValid()) {
            return false;
        }
        if (entity instanceof Player player) {
            Player current = Bukkit.getPlayer(player.getUniqueId());
            if (current != null && current != player) {
                return false;
            }
        }
        return true;
    }

    private Session session(LivingEntity entity) {
        Session session = this.sessions.get(entity.getUniqueId());
        if (session == null
                && !inactive()
                && Bukkit.isOwnedByCurrentRegion(entity)
                && currentEntity(entity)
                && !this.restoring.contains(entity.getUniqueId())
                && hasSavedEffects(entity)) {
            restore(entity);
            session = this.sessions.get(entity.getUniqueId());
        }
        return session != null && session.entity == entity ? session : null;
    }

    /** Refresh live, region-owned effects after a policy reload, including non-player carriers. */
    protected final void refreshActiveEffects() {
        for (Session session : this.sessions.values()) {
            SafeScheduler.runEntity(this.plugin, session.entity, () -> {
                if (inactive() || this.sessions.get(session.entity.getUniqueId()) != session
                        || !currentEntity(session.entity) || session.clock.isEmpty()) return;
                limitDurations(session.clock);
                save(session);
                changed(session.entity);
                if (session.entity instanceof Player player) refreshHud(player);
            });
        }
    }

    public void refreshHud(Player player) {
        if (!inactive() && Bukkit.isOwnedByCurrentRegion(player)) {
            this.hud.update(player, this);
        }
    }

    public void clearHud(Player player) {
        if (player != null) {
            this.hud.remove(player);
        }
    }

    private void project(LivingEntity entity) {
        if (entity instanceof Player player) {
            refreshHud(player);
        }
        if (this.particles == null) {
            return;
        }
        Session session = this.sessions.get(entity.getUniqueId());
        List<Integer> colors = null;
        if (!inactive() && session != null && session.entity == entity) {
            for (String id : session.active.keySet()) {
                int color = effectColor(id);
                if (color >= 0) {
                    if (colors == null) {
                        colors = new ArrayList<>(4);
                    }
                    colors.add(color);
                }
            }
        }
        this.particles.update(entity, colors == null ? List.of() : colors);
    }

    /** Re-publish a changed classification without restarting the clock or listeners. */
    protected final void registerDefinition(String id) {
        EffectService.instance().register(this.plugin, new EffectDefinition(Key.of(id), effectCategory(id),
                effectColor(id), curable(id), hudVisible(id), instant(id)), this);
    }

    public void start() {
        if (inactive()) {
            throw new IllegalStateException("Cannot restart an inactive effect service");
        }
        for (String id : supported()) {
            if (effectColor(id) >= 0) {
                this.particles = ParticleHandle.create(this.plugin);
                break;
            }
        }
        for (String id : supported()) registerDefinition(id);
        this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
        // Do not defer online player restoration by an extra global tick for batching.
        for (Player player : Bukkit.getOnlinePlayers()) {
            SafeScheduler.runEntity(this.plugin, player, () -> restore(player));
        }
        EffectStartup.enqueue(this);
    }

    final void startupEntity(LivingEntity living) {
        if (inactive() || !Bukkit.isOwnedByCurrentRegion(living) || !living.isValid()) {
            return;
        }
        if (needsEntityLoadedCallback(living)) {
            loaded(living);
            if (inactive() || !Bukkit.isOwnedByCurrentRegion(living) || !living.isValid()) {
                return;
            }
        }
        if (hasSavedEffects(living)) {
            restore(living);
        }
    }

    public boolean apply(LivingEntity entity, String id, int ticks, int amplifier) {
        if (inactive()) {
            return false;
        }
        if (!EffectService.instance().allowApply(entity, Key.of(id), ticks, amplifier)) {
            return false;
        }
        return applyInternal(entity, id, ticks, amplifier);
    }

    boolean applyInternal(LivingEntity entity, String id, int ticks, int amplifier) {
        if (inactive() || !effectEnabled(id)) {
            return false;
        }
        if (!supports(entity, id)) {
            if (this.unsupported.add(id)) {
                this.plugin.getLogger().warning(unsupportedReason(entity, id));
            }
            return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            SafeScheduler.runEntity(this.plugin, entity, () -> applyInternal(entity, id, ticks, amplifier));
            return true;
        }
        if (!currentEntity(entity)) {
            return false;
        }
        if (instant(id)) {
            performInstant(entity, id, amplifier);
            return true;
        }
        EffectClock.validate(id, ticks, amplifier);
        if (!restore(entity)) {
            return false;
        }
        Session session;
        synchronized (this.sessions) {
            if (inactive()) {
                return false;
            }
            session = this.sessions.computeIfAbsent(entity.getUniqueId(), uuid -> new Session(entity, new EffectClock()));
        }
        if (session.frame.active()) {
            session.frame.defer(() -> applyInternal(entity, id, ticks, amplifier));
            return true;
        }
        int boundedTicks = Math.min(ticks, maximumDuration(id));
        boolean first = !session.active.containsKey(id);
        boolean refreshed = session.active.getOrDefault(id, -1) == amplifier && boundedTicks > session.clock.remaining(id);
        session.clock.add(id, boundedTicks, amplifier);
        if (!publish(session) && refreshed) {
            changed(entity);
        }
        added(entity, id, first);
        save(session);
        schedule(session);
        if (entity instanceof Player player) {
            refreshHud(player);
        }
        return true;
    }

    public boolean has(UUID uuid, String id) {
        Session session = this.sessions.get(uuid);
        return !inactive() && session != null && session.active.containsKey(id);
    }

    public boolean has(LivingEntity entity, String id) {
        Session session = session(entity);
        return !inactive() && session != null && session.active.containsKey(id);
    }

    public Map<String, Integer> durations(LivingEntity entity) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            throw new IllegalStateException("Effect snapshots require the entity region");
        }
        Session session = session(entity);
        return inactive() || session == null ? Map.of() : session.clock.durations();
    }

    public void boostNew(LivingEntity entity, Map<String, Integer> before) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            throw new IllegalStateException("Effect boost requires the entity region");
        }
        Session session = session(entity);
        if (inactive() || session == null) {
            return;
        }
        if (session.frame.active()) {
            Map<String, Integer> snapshot = Map.copyOf(before);
            session.frame.defer(() -> boostNew(entity, snapshot));
            return;
        }
        if (session.clock.boostNew(before, boostExcludedIds())) {
            limitDurations(session.clock);
            if (!publish(session)) {
                changed(entity);
            }
            save(session);
            if (entity instanceof Player player) {
                refreshHud(player);
            }
        }
    }

    public int amplifier(LivingEntity entity, String id) {
        Session session = session(entity);
        return inactive() || session == null ? -1 : session.active.getOrDefault(id, -1);
    }

    public int remaining(LivingEntity entity, String id) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            throw new IllegalStateException("Effect duration requires the entity region");
        }
        Session session = session(entity);
        return inactive() || session == null ? 0 : session.clock.remaining(id);
    }

    public void remove(LivingEntity entity, String id) {
        if (inactive()) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            SafeScheduler.runEntity(this.plugin, entity, () -> remove(entity, id));
            return;
        }
        Session session = session(entity);
        if (session == null || !session.active.containsKey(id)) {
            return;
        }
        if (session.frame.active()) {
            session.frame.defer(() -> remove(entity, id));
            return;
        }
        session.clock.remove(id);
        ended(entity, id, false);
        publish(session);
        save(session);
    }

    protected void spend(LivingEntity entity, String id, int ticks) {
        Session session = session(entity);
        if (inactive() || session == null) {
            return;
        }
        if (session.frame.active()) {
            session.frame.defer(() -> spend(entity, id, ticks));
            return;
        }
        session.clock.spend(id, ticks);
        publish(session);
        save(session);
    }

    protected void heal(LivingEntity entity, double amount) {
        heal(entity, amount, EntityRegainHealthEvent.RegainReason.MAGIC);
    }

    protected void heal(LivingEntity entity, double amount, EntityRegainHealthEvent.RegainReason reason) {
        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid() || entity.isDead()
                || entity.getHealth() <= 0.0 || amount <= 0.0) {
            return;
        }
        EntityRegainHealthEvent event = new EntityRegainHealthEvent(entity, amount, reason);
        if (event.callEvent()
                && Bukkit.isOwnedByCurrentRegion(entity)
                && entity.isValid()
                && !entity.isDead()
                && Double.isFinite(event.getAmount())
                && event.getAmount() > 0.0) {
            Attribute maxHealthAttr = RegistryCompat.maxHealth();
            AttributeInstance maxHealth = maxHealthAttr == null ? null : entity.getAttribute(maxHealthAttr);
            double max = maxHealth != null ? maxHealth.getValue() : 20.0;
            entity.setHealth(Math.min(max, entity.getHealth() + event.getAmount()));
        }
    }

    private void schedule(Session session) {
        if (inactive() || session.task != null) {
            return;
        }
        Runnable runTick = () -> tick(session.entity, ++session.ticks);
        Runnable decay = () -> {
            if (this.sessions.get(session.entity.getUniqueId()) != session) {
                return;
            }
            Set<String> expired = session.clock.tick();
            session.elapsed++;
            try {
                publish(session);
                if (session.ticks % 20 == 0 && session.entity instanceof Player player) {
                    refreshHud(player);
                }
                for (String id : expired) {
                    ended(session.entity, id, true);
                }
            } finally {
                if (this.sessions.get(session.entity.getUniqueId()) == session) {
                    if (session.clock.isEmpty() || !expired.isEmpty() || session.elapsed >= CHECKPOINT_TICKS) {
                        save(session);
                    } else if (session.elapsed % 20 == 0) {
                        session.entity.getPersistentDataContainer().set(this.elapsedKey, PersistentDataType.INTEGER, session.elapsed);
                    }
                }
            }
        };
        BooleanSupplier valid = () -> !inactive() && this.sessions.get(session.entity.getUniqueId()) == session;
        Consumer<RuntimeException> errors = error -> {
            if (!session.reported) {
                session.reported = true;
                this.plugin.getLogger().log(Level.SEVERE, "Custom effect tick failed; durations continue to expire", error);
            }
        };
        session.task = SafeScheduler.runEntityAtFixedRate(this.plugin, session.entity, task -> {
            if (inactive() || this.sessions.get(session.entity.getUniqueId()) != session) {
                task.cancel();
                return;
            }
            if (session.clock.isEmpty()) {
                task.cancel();
                this.sessions.remove(session.entity.getUniqueId(), session);
                return;
            }
            session.frame.run(runTick, decay, valid, errors);
        }, () -> {
            if (this.sessions.remove(session.entity.getUniqueId(), session) && session.entity instanceof Player player) {
                this.hud.remove(player);
            }
        }, 1L, 1L);
    }

    private boolean publish(Session session) {
        Map<String, Integer> active = session.clock.active();
        if (session.active == active || session.active.equals(active)) {
            return false;
        }
        session.active = active;
        project(session.entity);
        changed(session.entity);
        return true;
    }

    private void save(Session session) {
        PersistentDataContainer pdc = session.entity.getPersistentDataContainer();
        if (session.clock.isEmpty()) {
            pdc.remove(this.dataKey);
        } else {
            pdc.set(this.dataKey, PersistentDataType.STRING, "v2|" + session.clock.encode());
        }
        session.elapsed = 0;
        pdc.remove(this.elapsedKey);
    }

    private int storedElapsed(LivingEntity entity) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        Integer elapsed = pdc.get(this.elapsedKey, PersistentDataType.INTEGER);
        if ((elapsed == null && pdc.has(this.elapsedKey)) || (elapsed != null && elapsed < 0)) {
            throw new IllegalArgumentException("Invalid saved effect tick offset");
        }
        return elapsed == null ? 0 : elapsed;
    }

    static EffectClock decodeSaved(String payload, int elapsed) {
        if (elapsed != 0 && !payload.startsWith("v2|")) {
            throw new IllegalArgumentException("Tick offset without a versioned effect checkpoint");
        }
        return EffectClock.decode(payload, elapsed);
    }

    private boolean restore(LivingEntity entity) {
        if (inactive() || !Bukkit.isOwnedByCurrentRegion(entity) || !currentEntity(entity)) {
            return false;
        }
        Session existing = this.sessions.get(entity.getUniqueId());
        if (existing != null && existing.entity == entity) {
            return true;
        }
        if (existing != null) {
            if (!this.sessions.remove(entity.getUniqueId(), existing)) {
                return false;
            }
            if (existing.task != null) {
                existing.task.cancel();
            }
        }
        if (!this.restoring.add(entity.getUniqueId())) {
            return false;
        }
        try {
            beforeRestore(entity);
            PersistentDataContainer pdc = entity.getPersistentDataContainer();
            if (pdc.has(this.dataKey) && !pdc.has(this.dataKey, PersistentDataType.STRING)) {
                throw new IllegalArgumentException("Saved effect data is not a string");
            }
            String stored = pdc.getOrDefault(this.dataKey, PersistentDataType.STRING, "");
            if (stored.length() > 32768) {
                throw new IllegalArgumentException("Oversized saved custom effects");
            }
            EffectClock clock = decodeSaved(stored, storedElapsed(entity));
            limitDurations(clock);
            for (String id : clock.active().keySet()) {
                if (!effectEnabled(id) || !supports(entity, id)) {
                    clock.remove(id);
                }
            }
            if (!clock.isEmpty()) {
                Session session = new Session(entity, clock);
                Session previous;
                synchronized (this.sessions) {
                    if (inactive()) {
                        return false;
                    }
                    previous = this.sessions.put(entity.getUniqueId(), session);
                }
                if (previous != null && previous.task != null) {
                    previous.task.cancel();
                }
                save(session);
                schedule(session);
            } else {
                pdc.remove(this.dataKey);
                pdc.remove(this.elapsedKey);
            }
            changed(entity);
            restored(entity);
            project(entity);
            this.invalidReported.remove(entity.getUniqueId());
            return true;
        } catch (IllegalArgumentException error) {
            if (this.invalidReported.add(entity.getUniqueId())) {
                this.plugin.getLogger().warning("Cannot restore custom effects for " + entity.getUniqueId() + ": " + error.getMessage());
            }
            changed(entity);
            project(entity);
            return false;
        } finally {
            this.restoring.remove(entity.getUniqueId());
        }
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            if (!Bukkit.isOwnedByCurrentRegion(living)) {
                // PDC and subclass checks also belong on the entity owner.
                SafeScheduler.runEntity(this.plugin, living, () -> startupEntity(living));
                return;
            }
            if (hasSavedEffects(living)) {
                restore(living);
            }
            if (needsEntityLoadedCallback(living)) {
                loaded(living);
            }
        }
    }

    @EventHandler
    public void unloading(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof LivingEntity living && !(living instanceof Player)) {
                detach(living);
            }
        }
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            detach(living);
        }
    }

    private void detach(LivingEntity entity) {
        if (this.particles != null) {
            this.particles.remove(entity);
        }
        Session session = this.sessions.get(entity.getUniqueId());
        if (session != null && session.entity == entity && this.sessions.remove(entity.getUniqueId(), session)) {
            if (Bukkit.isOwnedByCurrentRegion(entity)) {
                save(session);
            }
            if (session.task != null) {
                session.task.cancel();
            }
        }
        if (!this.sessions.containsKey(entity.getUniqueId())) {
            this.invalidReported.remove(entity.getUniqueId());
            departed(entity);
        }
        if (entity instanceof Player player) {
            this.hud.remove(player);
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        SafeScheduler.runEntity(this.plugin, player, () -> restore(player));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        detach(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(EntityDeathEvent event) {
        LivingEntity actor = event.getEntity();
        Session session = this.sessions.get(actor.getUniqueId());
        if (inactive() || (session != null && session.entity != actor)) {
            return;
        }
        if (actor instanceof Player player) {
            Player current = Bukkit.getPlayer(player.getUniqueId());
            if (current != null && current != player) {
                return;
            }
        }
        if (session == null) {
            if (!actor.getPersistentDataContainer().has(this.dataKey)) {
                return;
            }
        } else {
            if (!this.sessions.remove(actor.getUniqueId(), session)) {
                return;
            }
            if (session.task != null) {
                session.task.cancel();
            }
            session.clock.clear();
            session.active = Map.of();
        }
        this.invalidReported.remove(actor.getUniqueId());
        actor.getPersistentDataContainer().remove(this.dataKey);
        actor.getPersistentDataContainer().remove(this.elapsedKey);
        project(actor);
        changed(actor);
        if (actor instanceof Player player) {
            this.hud.remove(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void milk(PlayerItemConsumeEvent event) {
        if (!handleMilkConsume() || event.getItem().getType() != Material.MILK_BUCKET) {
            return;
        }
        cure(event.getPlayer());
    }

    public void cure(LivingEntity entity) {
        if (inactive()) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            SafeScheduler.runEntity(this.plugin, entity, () -> cure(entity));
            return;
        }
        Session session = session(entity);
        if (session != null) {
            for (String id : session.active.keySet()) {
                if (curable(id)) {
                    remove(entity, id);
                }
            }
        }
    }

    protected void attribute(LivingEntity entity, Attribute attribute, String name, double value) {
        attribute(entity, attribute, name, value, AttributeModifier.Operation.ADD_NUMBER);
    }

    protected void attribute(LivingEntity entity, Attribute attribute, String name,
                             double value, AttributeModifier.Operation operation) {
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        NamespacedKey key = this.attributeKeys.computeIfAbsent(name, entry -> new NamespacedKey(this.namespace, entry));
        AttributeModifier old = instance.getModifier(key);
        if (old != null && old.getAmount() == value && old.getOperation() == operation) {
            return;
        }
        if (old != null) {
            instance.removeModifier(old);
        }
        if (value != 0.0) {
            instance.addTransientModifier(new AttributeModifier(key, value, operation));
        }
    }

    protected void nearby(Location origin, double radius, Consumer<Entity> action) {
        World world = origin.getWorld();
        if (world == null) {
            return;
        }
        int minCx = (int) Math.floor((origin.getX() - radius) / 16.0);
        int maxCx = (int) Math.floor((origin.getX() + radius) / 16.0);
        int minCz = (int) Math.floor((origin.getZ() - radius) / 16.0);
        int maxCz = (int) Math.floor((origin.getZ() + radius) / 16.0);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                int x = cx;
                int z = cz;
                if (!world.isChunkLoaded(x, z)) {
                    continue;
                }
                SafeScheduler.runRegion(this.plugin, world, x, z, () -> {
                    if (!world.isChunkLoaded(x, z)) {
                        return;
                    }
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid()) {
                            continue;
                        }
                        Location position = entity.getLocation();
                        if (Math.abs(position.getX() - origin.getX()) <= radius
                                && Math.abs(position.getY() - origin.getY()) <= radius
                                && Math.abs(position.getZ() - origin.getZ()) <= radius) {
                            action.accept(entity);
                        }
                    }
                });
            }
        }
    }

    public void close() {
        List<Session> retiring;
        synchronized (this.sessions) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            retiring = new ArrayList<>(this.sessions.values());
            this.sessions.clear();
        }
        EffectStartup.remove(this);
        HandlerList.unregisterAll(this);
        this.invalidReported.clear();
        this.hud.close();
        if (this.particles != null) {
            this.particles.close();
            this.particles = null;
        }
        Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
        for (Session session : retiring) {
            if (session.task != null) {
                session.task.cancel();
            }
            Runnable cleanup = () -> {
                if (!Bukkit.isOwnedByCurrentRegion(session.entity) || !currentEntity(session.entity)) {
                    return;
                }
                save(session);
                session.active = Map.of();
                changed(session.entity);
            };
            if (Bukkit.isOwnedByCurrentRegion(session.entity)) {
                cleanup.run();
            } else if (owner != null && owner.isEnabled()) {
                SafeScheduler.runEntity(owner, session.entity, cleanup);
            }
        }
    }
}
