package ict.minesunshineone.addons.effect;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import ict.minesunshineone.kaleidoscope.effect.NativeEffectParticles;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public abstract class LivingEffects implements Listener {
    // Keep the offset inside Integer's guaranteed cache while retaining an exact per-tick persisted value.
    static final int CHECKPOINT_TICKS = 128;
    protected final JavaPlugin plugin;
    private final NamespacedKey dataKey;
    private final NamespacedKey elapsedKey;
    private final EffectHud hud;
    private NativeEffectParticles particles;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Set<String> unsupported = ConcurrentHashMap.newKeySet();

    private static final class Session {
        final LivingEntity player;
        final EffectClock clock;
        volatile Map<String, Integer> active;
        ScheduledTask task;
        int ticks;
        int elapsed;

        Session(LivingEntity player, EffectClock clock) {
            this.player = player;
            this.clock = clock;
            this.active = clock.active();
        }
    }

    protected LivingEffects(JavaPlugin plugin, String namespace) {
        this(plugin, new NamespacedKey(namespace, "active_effects"));
    }

    protected LivingEffects(JavaPlugin plugin, NamespacedKey key) {
        this.plugin = plugin;
        this.dataKey = key;
        this.elapsedKey = new NamespacedKey(key.getNamespace(), key.getKey() + "_elapsed");
        this.hud = new EffectHud(plugin, key.getNamespace());
    }

    protected abstract Set<String> supported();

    public Set<String> supportedIds() {
        return this.supported();
    }

    public String category(String id) {
        return "unknown";
    }

    protected abstract void changed(LivingEntity player);

    protected abstract void tick(LivingEntity player, int tick);

    protected void ended(LivingEntity player, String id, boolean expired) { }

    protected boolean instant(String id) {
        return false;
    }

    protected void performInstant(LivingEntity player, String id, int amplifier) { }

    protected boolean curable(String id) {
        return true;
    }

    protected void departed(LivingEntity player) { }

    protected void restored(LivingEntity player) { }

    protected void loaded(LivingEntity entity) { }

    protected void beforeRestore(LivingEntity entity) { }

    protected boolean hasSavedEffects(LivingEntity entity) {
        return entity.getPersistentDataContainer().has(this.dataKey);
    }

    protected void added(LivingEntity player, String id, boolean first) { }

    protected int effectColor(String id) {
        return -1;
    }

    public String ownerName() {
        return this.plugin.getName();
    }

    private void refreshHud(LivingEntity actor) {
        if (actor instanceof Player player) {
            this.hud.update(player, this);
        }
    }

    private void project(LivingEntity actor) {
        this.refreshHud(actor);
        if (this.particles == null) {
            return;
        }
        Session session = this.sessions.get(actor.getUniqueId());
        List<Integer> colors = new ArrayList<>();
        if (this.plugin.isEnabled() && session != null && session.player == actor) {
            for (String id : session.active.keySet()) {
                int color = this.effectColor(id);
                if (color >= 0) {
                    colors.add(color);
                }
            }
        }
        this.particles.update(actor, colors);
    }

    public void start() {
        if (this.supported().stream().anyMatch(id -> this.effectColor(id) >= 0)) {
            this.particles = new NativeEffectParticles(this.plugin);
        }
        CEEffectFunctions.register(this);
        this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(this.plugin, task -> this.restore(player), null);
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int x = chunk.getX();
                int z = chunk.getZ();
                Bukkit.getRegionScheduler().execute(this.plugin, world, x, z, () -> {
                    if (!world.isChunkLoaded(x, z)) {
                        return;
                    }
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (entity instanceof LivingEntity living && !(living instanceof Player) && Bukkit.isOwnedByCurrentRegion(living)) {
                            this.loaded(living);
                            if (this.hasSavedEffects(living)) {
                                this.restore(living);
                            }
                        }
                    }
                });
            }
        }
    }

    public boolean apply(LivingEntity player, String id, int ticks, int amplifier) {
        if (!this.plugin.isEnabled()) {
            return false;
        }
        if (!this.supported().contains(id)) {
            if (this.unsupported.add(id)) {
                this.plugin.getLogger().warning("Effect has no server implementation: " + id);
            }
            return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            player.getScheduler().run(this.plugin, task -> this.apply(player, id, ticks, amplifier), null);
            return true;
        }
        if (this.instant(id)) {
            this.performInstant(player, id, amplifier);
            return true;
        }
        if (!this.sessions.containsKey(player.getUniqueId())) {
            this.beforeRestore(player);
        }
        if (!this.sessions.containsKey(player.getUniqueId()) && player.getPersistentDataContainer().has(this.dataKey)) {
            String stored = player.getPersistentDataContainer().get(this.dataKey, PersistentDataType.STRING);
            if (stored == null || stored.length() > 32768) {
                throw new IllegalArgumentException("Invalid saved custom effects; new application refused");
            }
            decodeSaved(stored, this.storedElapsed(player));
            this.restore(player);
        }
        Session session = this.sessions.computeIfAbsent(player.getUniqueId(), uuid -> new Session(player, new EffectClock()));
        boolean first = !session.active.containsKey(id);
        session.clock.add(id, ticks, amplifier);
        this.publish(session);
        this.added(player, id, first);
        this.save(session);
        this.schedule(session);
        this.refreshHud(player);
        return true;
    }

    public boolean has(UUID uuid, String id) {
        Session session = this.sessions.get(uuid);
        return session != null && session.active.containsKey(id);
    }

    public Map<String, Integer> durations(LivingEntity actor) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            throw new IllegalStateException("Effect durations require the entity region");
        }
        Session session = this.sessions.get(actor.getUniqueId());
        return session == null ? Map.of() : session.clock.durations();
    }

    protected int remainingTicks(LivingEntity actor, String id) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            throw new IllegalStateException("Effect durations require the entity region");
        }
        Session session = this.sessions.get(actor.getUniqueId());
        return session == null ? 0 : session.clock.remaining(id);
    }

    public void boostNew(LivingEntity actor, Map<String, Integer> before) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            throw new IllegalStateException("Effect changes require the entity region");
        }
        Session session = this.sessions.get(actor.getUniqueId());
        if (session == null) {
            return;
        }
        session.clock.boostNew(before);
        this.save(session);
        this.refreshHud(actor);
    }

    protected boolean has(LivingEntity player, String id) {
        return this.has(player.getUniqueId(), id);
    }

    protected int amplifier(LivingEntity player, String id) {
        Session session = this.sessions.get(player.getUniqueId());
        return session == null ? -1 : session.active.getOrDefault(id, -1);
    }

    public void remove(LivingEntity player, String id) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            player.getScheduler().run(this.plugin, task -> this.remove(player, id), null);
            return;
        }
        Session session = this.sessions.get(player.getUniqueId());
        if (session == null || !session.active.containsKey(id)) {
            return;
        }
        session.clock.remove(id);
        this.ended(player, id, false);
        this.publish(session);
        this.save(session);
    }

    protected void spend(LivingEntity player, String id, int ticks) {
        Session session = this.sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        session.clock.spend(id, ticks);
        this.publish(session);
        this.save(session);
    }

    protected void heal(LivingEntity player, double amount) {
        if (player.isDead() || amount <= 0) {
            return;
        }
        EntityRegainHealthEvent event = new EntityRegainHealthEvent(player, amount, EntityRegainHealthEvent.RegainReason.MAGIC);
        if (event.callEvent() && Bukkit.isOwnedByCurrentRegion(player) && player.isValid() && !player.isDead()
                && Double.isFinite(event.getAmount()) && event.getAmount() > 0) {
            player.setHealth(Math.min(player.getAttribute(Attribute.MAX_HEALTH).getValue(), player.getHealth() + event.getAmount()));
        }
    }

    private void schedule(Session session) {
        if (session.task != null) {
            return;
        }
        session.task = session.player.getScheduler().runAtFixedRate(this.plugin, task -> {
            if (session.clock.isEmpty()) {
                task.cancel();
                this.sessions.remove(session.player.getUniqueId(), session);
                return;
            }
            this.tick(session.player, ++session.ticks);
            if (this.sessions.get(session.player.getUniqueId()) != session) {
                return;
            }
            Set<String> expired = session.clock.tick();
            session.elapsed++;
            this.publish(session);
            if (session.ticks % 20 == 0) {
                this.refreshHud(session.player);
            }
            for (String id : expired) {
                this.ended(session.player, id, true);
            }
            if (this.sessions.get(session.player.getUniqueId()) != session) {
                return;
            }
            if (session.clock.isEmpty() || session.elapsed >= CHECKPOINT_TICKS) {
                this.save(session);
            } else {
                session.player.getPersistentDataContainer().set(this.elapsedKey, PersistentDataType.INTEGER, session.elapsed);
            }
        }, () -> {
            if (this.sessions.remove(session.player.getUniqueId(), session) && session.player instanceof Player player) {
                this.hud.remove(player);
            }
        }, 1, 1);
    }

    private void publish(Session session) {
        Map<String, Integer> active = session.clock.active();
        if (session.active == active) {
            return;
        }
        boolean changed = !session.active.equals(active);
        session.active = active;
        if (changed) {
            this.changed(session.player);
            this.project(session.player);
        }
    }

    private void save(Session session) {
        if (session.clock.isEmpty()) {
            session.player.getPersistentDataContainer().remove(this.dataKey);
        } else {
            session.player.getPersistentDataContainer().set(this.dataKey, PersistentDataType.STRING, "v2|" + session.clock.encode());
        }
        session.elapsed = 0;
        session.player.getPersistentDataContainer().remove(this.elapsedKey);
    }

    private int storedElapsed(LivingEntity actor) {
        PersistentDataContainer pdc = actor.getPersistentDataContainer();
        Integer elapsed = pdc.get(this.elapsedKey, PersistentDataType.INTEGER);
        if (elapsed == null && pdc.has(this.elapsedKey) || elapsed != null && elapsed < 0) {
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

    private void restore(LivingEntity player) {
        Session existing = this.sessions.get(player.getUniqueId());
        if (existing != null && existing.player == player) {
            return;
        }
        if (existing != null) {
            this.sessions.remove(player.getUniqueId(), existing);
            if (existing.task != null) {
                existing.task.cancel();
            }
        }
        try {
            this.beforeRestore(player);
            String stored = player.getPersistentDataContainer().getOrDefault(this.dataKey, PersistentDataType.STRING, "");
            if (stored.length() > 32768) {
                throw new IllegalArgumentException("Oversized saved custom effects");
            }
            EffectClock clock = decodeSaved(stored, this.storedElapsed(player));
            for (String id : clock.active().keySet()) {
                if (!this.supported().contains(id)) {
                    clock.remove(id);
                }
            }
            if (!clock.isEmpty()) {
                Session session = new Session(player, clock);
                Session previous = this.sessions.put(player.getUniqueId(), session);
                if (previous != null && previous.task != null) {
                    previous.task.cancel();
                }
                this.save(session);
                this.schedule(session);
            }
            this.changed(player);
            this.restored(player);
            this.project(player);
        } catch (IllegalArgumentException error) {
            this.plugin.getLogger().warning("Cannot restore custom effects for " + player.getUniqueId() + ": " + error.getMessage());
            this.changed(player);
        }
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            if (Bukkit.isOwnedByCurrentRegion(living) && this.hasSavedEffects(living)) {
                this.restore(living);
            }
            living.getScheduler().run(this.plugin, task -> {
                this.loaded(living);
                if (this.hasSavedEffects(living)) {
                    this.restore(living);
                }
            }, null);
        }
    }

    @EventHandler
    public void unloading(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof LivingEntity living && !(living instanceof Player)) {
                this.detach(living);
            }
        }
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            this.detach(living);
        }
    }

    private void detach(LivingEntity entity) {
        if (this.particles != null) {
            this.particles.remove(entity);
        }
        Session session = this.sessions.get(entity.getUniqueId());
        if (session != null && session.player == entity && this.sessions.remove(entity.getUniqueId(), session)) {
            if (Bukkit.isOwnedByCurrentRegion(entity)) {
                this.save(session);
            }
            if (session.task != null) {
                session.task.cancel();
            }
        }
        if (!this.sessions.containsKey(entity.getUniqueId())) {
            this.departed(entity);
        }
        if (entity instanceof Player player) {
            this.hud.remove(player);
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        event.getPlayer().getScheduler().run(this.plugin, task -> this.restore(event.getPlayer()), null);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        this.detach(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(EntityDeathEvent event) {
        Session session = this.sessions.remove(event.getEntity().getUniqueId());
        if (session == null) {
            return;
        }
        if (session.task != null) {
            session.task.cancel();
        }
        session.active = Map.of();
        event.getEntity().getPersistentDataContainer().remove(this.dataKey);
        event.getEntity().getPersistentDataContainer().remove(this.elapsedKey);
        this.changed(event.getEntity());
        this.project(event.getEntity());
        if (event.getEntity() instanceof Player player) {
            this.hud.remove(player);
        }
    }

    public void cure(LivingEntity entity) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            entity.getScheduler().run(this.plugin, task -> this.cure(entity), null);
            return;
        }
        Session session = this.sessions.get(entity.getUniqueId());
        if (session != null) {
            for (String id : session.active.keySet()) {
                if (this.curable(id)) {
                    this.remove(entity, id);
                }
            }
        }
    }

    protected void attribute(LivingEntity player, Attribute attribute, String name, double value) {
        this.attribute(player, attribute, name, value, AttributeModifier.Operation.ADD_NUMBER);
    }

    protected void attribute(LivingEntity player, Attribute attribute, String name, double value, AttributeModifier.Operation operation) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        NamespacedKey key = new NamespacedKey(this.dataKey.getNamespace(), name);
        AttributeModifier old = instance.getModifier(key);
        if (old != null && old.getAmount() == value && old.getOperation() == operation) {
            return;
        }
        if (old != null) {
            instance.removeModifier(old);
        }
        if (value != 0) {
            instance.addTransientModifier(new AttributeModifier(key, value, operation));
        }
    }

    /** Visit loaded chunks on their own regions, then operate only on entities owned by that callback. */
    protected void nearby(Location origin, double radius, Consumer<Entity> action) {
        World world = origin.getWorld();
        for (int cx = (int) Math.floor((origin.getX() - radius) / 16); cx <= Math.floor((origin.getX() + radius) / 16); cx++) {
            for (int cz = (int) Math.floor((origin.getZ() - radius) / 16); cz <= Math.floor((origin.getZ() + radius) / 16); cz++) {
                int x = cx;
                int z = cz;
                if (!world.isChunkLoaded(x, z)) {
                    continue;
                }
                Bukkit.getRegionScheduler().execute(this.plugin, world, x, z, () -> {
                    if (!world.isChunkLoaded(x, z)) {
                        return;
                    }
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid()) {
                            continue;
                        }
                        Location position = entity.getLocation();
                        if (Math.abs(position.getX() - origin.getX()) <= radius && Math.abs(position.getY() - origin.getY()) <= radius
                                && Math.abs(position.getZ() - origin.getZ()) <= radius) {
                            action.accept(entity);
                        }
                    }
                });
            }
        }
    }

    public void close() {
        this.hud.close();
        if (this.particles != null) {
            this.particles.close();
        }
        Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
        for (Session session : this.sessions.values()) {
            if (session.task != null) {
                session.task.cancel();
            }
            Runnable finish = () -> {
                this.save(session);
                this.sessions.remove(session.player.getUniqueId(), session);
                this.changed(session.player);
            };
            if (Bukkit.isOwnedByCurrentRegion(session.player)) {
                finish.run();
            } else if (owner != null && owner.isEnabled()) {
                session.player.getScheduler().run(owner, task -> finish.run(), null);
            }
        }
    }
}
