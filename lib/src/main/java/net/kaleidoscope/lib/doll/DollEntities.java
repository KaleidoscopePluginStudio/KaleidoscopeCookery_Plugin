package net.kaleidoscope.lib.doll;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Level;
import net.kaleidoscope.lib.block.ItemDisplaySlots;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Interactive entity-doll manager backed by a single native Interaction entity and packet ItemDisplays.
 */
public final class DollEntities implements Listener, AutoCloseable {
    private static final int MAX_ITEM_BYTES = 1_048_576;
    private static final Set<String> ALL_REGISTERED_FORMS = ConcurrentHashMap.newKeySet();

    private static final class NativeHolder {
        static final MethodHandle RAW;
        static final MethodHandle PREPARE;
        static final MethodHandle BASE;
        static final MethodHandle MOVE;
        static final MethodHandle VELOCITY;
        static final MethodHandle FRICTION;
        static final MethodHandle FLUID;
        static final MethodHandle IMPULSE;
        static final MethodHandle FREE;
        static final MethodHandle PICKABLE;
        static final MethodHandle INVULNERABLE;
        static final MethodHandle DAMAGE;
        static final MethodHandle MAY_PLACE;
        static final MethodHandle CHANGED_DIMENSION;
        static final MethodHandle STATIONARY_AT;
        static final MethodHandle TRACK_ACTOR;
        static final MethodHandle UNTRACK_ACTOR;

        static {
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> compat = Class.forName("net.kaleidoscope.lib.doll.compat.DollNative");
                RAW = lookup.unreflect(compat.getMethod("raw", Entity.class));
                PREPARE = lookup.unreflect(compat.getMethod("prepare", Object.class));
                BASE = lookup.unreflect(compat.getMethod("base", Object.class));
                MOVE = lookup.unreflect(compat.getMethod("move", Object.class));
                VELOCITY = lookup.unreflect(compat.getMethod("velocity", Object.class, Vector.class));
                FRICTION = lookup.unreflect(compat.getMethod("friction", Entity.class, Object.class));
                FLUID = lookup.unreflect(compat.getMethod("fluid", Object.class));
                IMPULSE = lookup.unreflect(compat.getMethod("impulse", Object.class));
                FREE = lookup.unreflect(compat.getMethod("free", Entity.class, Object.class));
                PICKABLE = lookup.unreflect(compat.getMethod("pickable", Entity.class));
                INVULNERABLE = lookup.unreflect(compat.getMethod("invulnerable", Object.class, Object.class));
                DAMAGE = lookup.unreflect(compat.getMethod("damage", Object.class, Object.class, double.class));
                MAY_PLACE = lookup.unreflect(compat.getMethod("mayPlace", Player.class, Block.class, BlockFace.class, ItemStack.class));
                CHANGED_DIMENSION = lookup.unreflect(compat.getMethod("isChangedDimension", Object.class));
                STATIONARY_AT = lookup.unreflect(compat.getMethod(
                        "isStationaryAt", Object.class, double.class, double.class, double.class, float.class, float.class));
                Class<?> hooks = Class.forName("net.kaleidoscope.lib.doll.compat.DollEntityHooks");
                TRACK_ACTOR = lookup.unreflect(hooks.getMethod("trackActor", Object.class));
                UNTRACK_ACTOR = lookup.unreflect(hooks.getMethod("untrackActor", Object.class));
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
    }

    private final JavaPlugin plugin;
    private final String namespace;
    private final NamespacedKey modelKey;
    private final NamespacedKey heldKey;
    private final Map<String, String> forms;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final Map<UUID, Use> uses = new ConcurrentHashMap<>();
    private volatile Map<String, Item> bodies = Map.of();
    private volatile boolean closed;
    private final AutoCloseable hooks;

    private static final class Use {
        final Player actor;
        final EquipmentSlot slot;
        final ItemStack before;

        Use(Player actor, EquipmentSlot slot, ItemStack before) {
            this.actor = actor;
            this.slot = slot;
            this.before = before;
        }
    }

    private record Pose(double x, double y, double z, float yaw, float pitch, float squash, Item body, Item held) { }

    private final class State {
        final Interaction entity;
        final World world;
        final Object raw;
        final String model;
        final ItemDisplaySlots display;
        BlockPos anchor;
        volatile Pose pose;
        Pose rendered;
        final Map<UUID, Player> observers = new ConcurrentHashMap<>();
        ItemStack held;
        Item heldDisplay;
        long bounceUntil;
        long takeUntil;
        int knocks;
        int lastKnock;
        int removedAge;
        int restTicks;
        int sleepTicks;
        boolean throwing;
        boolean breaking;
        volatile boolean removed;
        volatile boolean migrating;
        boolean broken;

        void wake() {
            this.sleepTicks = 0;
            this.restTicks = 0;
        }

        State(Interaction entity, String model) {
            this.entity = entity;
            this.world = entity.getWorld();
            this.raw = callRaw(entity);
            this.model = model;
            PersistentDataContainer data = entity.getPersistentDataContainer();
            if (data.has(DollEntities.this.heldKey)
                    && !data.has(DollEntities.this.heldKey, PersistentDataType.BYTE_ARRAY)) {
                throw new IllegalArgumentException("Invalid saved held item type");
            }
            this.held = decodeHeld(data.get(DollEntities.this.heldKey, PersistentDataType.BYTE_ARRAY));
            this.heldDisplay = this.held == null ? null : ItemStackUtils.wrap(this.held);
            Location at = entity.getLocation();
            this.anchor = new BlockPos(at.getBlockX(), at.getBlockY(), at.getBlockZ());
            this.display = new ItemDisplaySlots(DollEntities.this.plugin, this.anchor, 2, 2.0f);
            callPrepare(this.raw);
            if (!entity.isValid()) {
                dimensions();
            }
            snapshot();
        }

        void dimensions() {
            this.entity.setInteractionWidth(0.75f);
            this.entity.setInteractionHeight(0.75f);
            this.entity.setResponsive(true);
        }

        void save() {
            PersistentDataContainer data = this.entity.getPersistentDataContainer();
            data.set(DollEntities.this.modelKey, PersistentDataType.STRING, this.model);
            if (this.held == null) {
                data.remove(DollEntities.this.heldKey);
            } else {
                data.set(DollEntities.this.heldKey, PersistentDataType.BYTE_ARRAY, this.held.serializeAsBytes());
            }
        }

        void snapshot() {
            Location at = this.entity.getLocation();
            float yaw = at.getYaw();
            float pitch = at.getPitch();
            Entity vehicle = this.entity.getVehicle();
            if (vehicle != null && Bukkit.isOwnedByCurrentRegion(vehicle)) {
                yaw = vehicle.getLocation().getYaw();
                if (vehicle instanceof Phantom) {
                    pitch = -vehicle.getLocation().getPitch();
                }
            }
            long remaining = this.bounceUntil - System.nanoTime();
            float squash = 0.0f;
            if (remaining > 0L) {
                double progress = 1.0 - Math.min(remaining / 500_000_000.0, 1.0);
                squash = (float) (Math.max(0.0, -Math.sin(progress * 6.0 * Math.PI)) * 0.6 * Math.exp(-0.6 * progress * 8.0));
            }
            Pose next = new Pose(
                    at.getX(), at.getY(), at.getZ(), yaw, pitch, squash,
                    DollEntities.this.bodies.get(this.model), this.heldDisplay);
            if (!next.equals(this.pose)) {
                this.pose = next;
            }
            if (this.display.hasViewers()) {
                render();
            }
        }

        synchronized void render() {
            Pose frame = this.pose;
            if (this.removed || frame == null || frame.equals(this.rendered)) {
                return;
            }
            if (Math.abs(frame.x() - this.anchor.x()) > 32
                    || Math.abs(frame.y() - this.anchor.y()) > 32
                    || Math.abs(frame.z() - this.anchor.z()) > 32) {
                this.anchor = new BlockPos((int) Math.floor(frame.x()), (int) Math.floor(frame.y()), (int) Math.floor(frame.z()));
                this.display.relocate(this.anchor);
            }
            Quaternionf rootRotation = new Quaternionf()
                    .rotateY((float) Math.toRadians(-frame.yaw()))
                    .rotateX((float) Math.toRadians(frame.pitch()));
            Vector3f scale = new Vector3f(1.0f + frame.squash(), 1.0f - frame.squash(), 1.0f + frame.squash());
            Vector3f position = new Vector3f(
                    (float) (frame.x() - this.anchor.x() - 0.5),
                    (float) (frame.y() - this.anchor.y() - 0.5),
                    (float) (frame.z() - this.anchor.z() - 0.5));
            List<ItemDisplaySlots.Draw> draws = new ArrayList<>(2);
            if (frame.body() != null) {
                Vector3f offset = rootRotation.transform(new Vector3f(0.0f, scale.y * 0.5f, 0.0f)).add(position);
                // NONE already renders the model's north face towards +Z at yaw 0. The actor faces the placer.
                draws.add(new ItemDisplaySlots.Draw(
                        new ItemDisplaySlots.Appearance(frame.body(), scale, rootRotation, (byte) 0, -1), offset));
            } else {
                draws.add(null);
            }
            if (frame.held() != null) {
                // The hand anchor and its item pose are authored in the model's -Z-forward coordinates.
                Quaternionf hand = new Quaternionf(rootRotation).rotateY((float) Math.PI);
                Vector3f offset = hand.transform(new Vector3f(-0.5f * scale.x, 0.0f, -0.5f * scale.z)).add(position);
                draws.add(new ItemDisplaySlots.Draw(
                        new ItemDisplaySlots.Appearance(frame.held(), scale, hand, (byte) 7, -1),
                        offset));
            }
            this.display.publish(draws);
            this.rendered = frame;
        }

        void detach() {
            this.removed = true;
            callUntrackActor(this.raw);
            this.observers.clear();
            this.display.deactivate();
        }
    }

    public DollEntities(JavaPlugin plugin, String namespace, List<String> models) {
        this.plugin = plugin;
        this.namespace = namespace;
        this.modelKey = new NamespacedKey(namespace, "entity_doll_model");
        this.heldKey = new NamespacedKey(namespace, "entity_doll_held");
        Map<String, String> map = new LinkedHashMap<>();
        for (String model : models) {
            String formId = namespace + ":entity_" + model.split(":")[1];
            map.put(formId, model);
        }
        this.forms = Map.copyOf(map);
        ALL_REGISTERED_FORMS.addAll(this.forms.keySet());
        this.hooks = createHooks("kaleidoscope:doll:" + namespace);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        reloadBodies();
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int x = chunk.getX();
                int z = chunk.getZ();
                SafeScheduler.runRegion(plugin, world, x, z, () -> {
                    if (!world.isChunkLoaded(x, z)) {
                        return;
                    }
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (entity instanceof Interaction interaction && Bukkit.isOwnedByCurrentRegion(entity)) {
                            attach(interaction);
                        }
                    }
                });
            }
        }
    }

    private AutoCloseable createHooks(String prefix) {
        Consumer<Object> tickCb = this::tick;
        Predicate<Object> ownsCb = this::owns;
        Consumer<Object> poseCb = raw -> {
            State state = state(raw);
            if (state != null && ready(state)) {
                state.snapshot();
            }
        };
        Function<Object, Object> attachmentCb = raw -> {
            State state = state(raw);
            if (state == null || !ready(state)) {
                return null;
            }
            return Vec3Proxy.INSTANCE.newInstance(0.0, state.entity.getVehicle() instanceof Phantom ? 0.625 : 0.8125, 0.0);
        };
        BiFunction<Object, Object[], Boolean> hurtCb = this::hurt;
        Function<Object, Object> pickCb = this::pick;
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.doll.compat.DollEntityHooks");
            Constructor<?> ctor = compat.getConstructor(
                    String.class, Consumer.class, Predicate.class, Consumer.class,
                    Function.class, BiFunction.class, Function.class);
            return (AutoCloseable) ctor.newInstance(prefix, tickCb, ownsCb, poseCb, attachmentCb, hurtCb, pickCb);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install DollEntityHooks", error);
        }
    }

    private State state(Object raw) {
        UUID id = EntityProxy.INSTANCE.getUUID(raw);
        State state = id == null ? null : this.states.get(id);
        return state != null && state.raw == raw && !state.removed ? state : null;
    }

    private boolean owns(Object raw) {
        return !this.closed && state(raw) != null;
    }

    private Boolean hurt(Object raw, Object[] source) {
        State state = state(raw);
        if (state == null || !ready(state)) {
            return null;
        }
        state.wake();
        if (callInvulnerable(raw, source[0])) {
            return Boolean.FALSE;
        }
        EntityDamageEvent event = callDamage(raw, source[0], ((Number) source[1]).doubleValue());
        if (event.isCancelled()) {
            return Boolean.FALSE;
        }
        return state.broken;
    }

    private Object pick(Object raw) {
        State state = state(raw);
        if (state == null || !ready(state)) {
            return null;
        }
        ItemStack item = form(state, true);
        return item == null ? null : ItemStackUtils.wrap(item).minecraftItem();
    }

    @EventHandler
    public void reload(CraftEngineReloadEvent event) {
        reloadBodies();
    }

    private void reloadBodies() {
        Map<String, Item> next = new HashMap<>();
        for (String model : this.forms.values()) {
            Item item = Item.byId(Key.of("show:" + this.namespace + "/doll/" + model.split(":")[1]));
            if (item != null && !item.isEmpty()) {
                next.put(model, item.copyWithCount(1));
            }
        }
        this.bodies = Map.copyOf(next);
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof Interaction entity && Bukkit.isOwnedByCurrentRegion(entity)) {
            attach(entity);
        }
    }

    @EventHandler
    public void loaded(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Interaction interaction && Bukkit.isOwnedByCurrentRegion(entity)) {
                attach(interaction);
            }
        }
    }

    private State attach(Interaction entity) {
        if (this.closed) {
            return null;
        }
        State old = this.states.get(entity.getUniqueId());
        if (old != null && !old.removed && old.raw == callRaw(entity)) {
            return old;
        }
        String model = entity.getPersistentDataContainer().get(this.modelKey, PersistentDataType.STRING);
        if (model == null || !this.forms.containsValue(model)) {
            if (old != null && old.migrating) {
                this.states.remove(entity.getUniqueId(), old);
            }
            return null;
        }
        try {
            State state = new State(entity, model);
            if (old != null && old.migrating && old.world == state.world) {
                state.bounceUntil = old.bounceUntil;
                state.takeUntil = old.takeUntil;
                state.knocks = old.knocks;
                state.lastKnock = entity.getTicksLived() - (old.removedAge - old.lastKnock);
                state.throwing = old.throwing;
                state.snapshot();
            }
            State previous = this.states.put(entity.getUniqueId(), state);
            if (previous != null) {
                previous.detach();
            }
            callTrackActor(state.raw);
            if (entity.isValid()) {
                SafeScheduler.runEntity(this.plugin, entity, () -> {
                    if (this.closed || !ready(state)) {
                        return;
                    }
                    state.dimensions();
                    Location at = entity.getLocation();
                    EntityProxy.INSTANCE.setPos(state.raw, at.getX(), at.getY() + 16.0, at.getZ());
                    EntityProxy.INSTANCE.setPos(state.raw, at.getX(), at.getY(), at.getZ());
                    state.snapshot();
                    for (Player player : entity.getTrackedBy()) {
                        state.observers.put(player.getUniqueId(), player);
                        show(state, player, true);
                    }
                });
            }
            return state;
        } catch (RuntimeException error) {
            if (old != null && old.migrating) {
                this.states.remove(entity.getUniqueId(), old);
            }
            this.plugin.getLogger().log(Level.SEVERE, "Cannot restore entity doll " + entity.getUniqueId() + "; stored data retained", error);
            return null;
        }
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        if (!(event.getEntity() instanceof Interaction entity)) {
            return;
        }
        State state = this.states.get(entity.getUniqueId());
        if (state == null || state.raw != callRaw(entity)) {
            return;
        }
        if (callChangedDimension(state.raw)) {
            state.removedAge = entity.getTicksLived();
            state.migrating = true;
        } else {
            this.states.remove(entity.getUniqueId(), state);
        }
        state.detach();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void track(PlayerTrackEntityEvent event) {
        State state = this.states.get(event.getEntity().getUniqueId());
        if (state == null || state.entity != event.getEntity() || state.removed) {
            return;
        }
        Player online = Bukkit.getPlayer(event.getPlayer().getUniqueId());
        if (online != null && online != event.getPlayer()) {
            return;
        }
        net.momirealms.craftengine.core.entity.player.Player adapted = BukkitAdaptor.adapt(event.getPlayer());
        if (adapted != null && adapted.platformPlayer() != event.getPlayer()) {
            return;
        }
        state.observers.put(event.getPlayer().getUniqueId(), event.getPlayer());
        show(state, event.getPlayer(), true);
    }

    private void show(State state, Player viewer, boolean retry) {
        if (this.closed || state.removed || state.observers.get(viewer.getUniqueId()) != viewer) {
            return;
        }
        net.momirealms.craftengine.core.entity.player.Player player = BukkitAdaptor.adapt(viewer);
        if (player != null) {
            if (player.platformPlayer() != viewer) {
                removeObserver(state, viewer);
                return;
            }
            state.render();
            state.display.show(player);
        } else if (retry) {
            SafeScheduler.runEntityDelayed(this.plugin, viewer, () -> show(state, viewer, false), 1L);
        }
    }

    private boolean removeObserver(State state, Player viewer) {
        boolean[] removed = new boolean[] {false};
        state.observers.computeIfPresent(viewer.getUniqueId(), (id, current) -> {
            if (current != viewer) {
                return current;
            }
            removed[0] = true;
            return null;
        });
        return removed[0];
    }

    @EventHandler
    public void untrack(PlayerUntrackEntityEvent event) {
        State state = this.states.get(event.getEntity().getUniqueId());
        if (state != null && state.entity == event.getEntity() && removeObserver(state, event.getPlayer())) {
            net.momirealms.craftengine.core.entity.player.Player player = BukkitAdaptor.adapt(event.getPlayer());
            if (player != null && player.platformPlayer() == event.getPlayer()) {
                state.display.hide(player);
            }
        }
    }

    private static ItemStack decodeHeld(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        if (bytes.length == 0 || bytes.length > MAX_ITEM_BYTES) {
            throw new IllegalArgumentException("Invalid held item payload size");
        }
        ItemStack stack = ItemStack.deserializeBytes(bytes);
        if (stack.isEmpty() || stack.getAmount() < 1 || stack.getAmount() > stack.getMaxStackSize()) {
            throw new IllegalArgumentException("Invalid held item stack");
        }
        return stack;
    }

    private ItemStack payload(ItemStack item) {
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        if (data.has(this.heldKey) && !data.has(this.heldKey, PersistentDataType.BYTE_ARRAY)) {
            throw new IllegalArgumentException("Invalid held item payload type");
        }
        return decodeHeld(data.get(this.heldKey, PersistentDataType.BYTE_ARRAY));
    }

    private ItemStack form(State state, boolean withHeld) {
        String id = this.namespace + ":entity_" + state.model.split(":")[1];
        ItemStack result = Items.create(id, 1);
        if (result == null) {
            return null;
        }
        if (withHeld && state.held != null) {
            ItemMeta meta = result.getItemMeta();
            byte[] bytes = state.held.serializeAsBytes();
            if (bytes.length > MAX_ITEM_BYTES) {
                throw new IllegalArgumentException("Held item payload too large");
            }
            meta.getPersistentDataContainer().set(this.heldKey, PersistentDataType.BYTE_ARRAY, bytes);
            result.setItemMeta(meta);
        }
        return result;
    }

    private static boolean known(Location at) {
        return at.getWorld() != null
                && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                && Bukkit.isOwnedByCurrentRegion(at);
    }

    private static boolean knownBox(Location at) {
        if (at.getWorld() == null) {
            return false;
        }
        for (int x = (int) Math.floor((at.getX() - 0.575) / 16.0); x <= Math.floor((at.getX() + 0.575) / 16.0); x++) {
            for (int z = (int) Math.floor((at.getZ() - 0.575) / 16.0); z <= Math.floor((at.getZ() + 0.575) / 16.0); z++) {
                if (!at.getWorld().isChunkLoaded(x, z) || !Bukkit.isOwnedByCurrentRegion(at.getWorld(), x, z)) {
                    return false;
                }
            }
        }
        return known(at);
    }

    private static boolean ready(State state) {
        return !state.removed
                && Bukkit.isOwnedByCurrentRegion(state.entity)
                && state.entity.isValid()
                && !state.entity.isDead();
    }

    private static boolean actor(Player player, EquipmentSlot slot, ItemStack held, Location at) {
        return Bukkit.isOwnedByCurrentRegion(player)
                && !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR
                && player.getWorld() == at.getWorld()
                && player.getLocation().distanceSquared(at) < 64.0
                && held.equals(player.getInventory().getItem(slot));
    }

    public boolean begin(Player player, EquipmentSlot slot, ItemStack before) {
        if (this.closed || !this.forms.containsKey(Items.id(before))
                || !Bukkit.isOwnedByCurrentRegion(player) || player.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        try {
            payload(before);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        this.uses.put(player.getUniqueId(), new Use(player, slot, before.clone()));
        return true;
    }

    private Use takeUse(Player player) {
        Use use = this.uses.get(player.getUniqueId());
        return use != null && use.actor == player && this.uses.remove(player.getUniqueId(), use) ? use : null;
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        takeUse(event.getPlayer());
        for (State state : this.states.values()) {
            removeObserver(state, event.getPlayer());
        }
    }

    @EventHandler
    public void stop(PlayerStopUsingItemEvent event) {
        Use use = takeUse(event.getPlayer());
        if (use == null || this.closed || event.getTicksHeldFor() < 5 || !use.before.equals(event.getItem())) {
            return;
        }
        Player player = event.getPlayer();
        Location at = player.getEyeLocation().subtract(0.0, 0.1, 0.0);
        if (!actor(player, use.slot, use.before, at) || !knownBox(at)) {
            return;
        }
        Interaction spawned = spawn(player, use.slot, use.before, at, null, null, null, false);
        if (spawned != null) {
            State state = this.states.get(spawned.getUniqueId());
            state.throwing = true;
            callVelocity(state.raw, player.getLocation().getDirection().multiply(throwPower(event.getTicksHeldFor())));
            if (player.getGameMode() != GameMode.CREATIVE) {
                spend(player, use.slot, use.before);
            }
            player.getWorld().playSound(
                    player.getLocation(), Sound.ENTITY_SNOWBALL_THROW, SoundCategory.PLAYERS,
                    0.5f, 0.4f / (ThreadLocalRandom.current().nextFloat() * 0.4f + 0.8f));
        }
    }

    public static double throwPower(int ticks) {
        return Math.max(0.1, Math.min((ticks - 5) * 0.1, 3.0));
    }

    private static void spend(Player player, EquipmentSlot slot, ItemStack before) {
        ItemStack next = before.clone();
        next.setAmount(next.getAmount() - 1);
        player.getInventory().setItem(slot, next);
    }

    public boolean place(Player player, EquipmentSlot slot, ItemStack before, Location at, Block clicked, BlockFace face) {
        if (this.closed || !actor(player, slot, before, at) || !knownBox(at)
                || clicked.getWorld() != at.getWorld() || !known(clicked.getLocation())
                || clicked.getY() < at.getWorld().getMinHeight() || clicked.getY() >= at.getWorld().getMaxHeight()
                || !callMayPlace(player, clicked, face, before)) {
            return false;
        }
        Interaction entity = spawn(player, slot, before, at, clicked, face, null, true);
        if (entity == null) {
            return false;
        }
        spend(player, slot, before);
        at.getWorld().playSound(at, Sound.BLOCK_WOOL_PLACE, SoundCategory.BLOCKS, 1.0f, 1.0f);
        return true;
    }

    private Interaction spawn(Player player, EquipmentSlot slot, ItemStack before, Location at,
                              Block clicked, BlockFace face, Entity mount, boolean collision) {
        String model = this.forms.get(Items.id(before));
        if (model == null || !actor(player, slot, before, at) || !knownBox(at)) {
            return null;
        }
        ItemStack held;
        try {
            held = payload(before);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.PLACE, at)
                || !actor(player, slot, before, at)) {
            return null;
        }
        Interaction entity = at.getWorld().spawn(at, Interaction.class, CreatureSpawnEvent.SpawnReason.CUSTOM, candidate -> {
            candidate.setPersistent(true);
            candidate.setRotation(player.getLocation().getYaw() - 180.0f, 0.0f);
            candidate.setGravity(true);
            PersistentDataContainer data = candidate.getPersistentDataContainer();
            data.set(this.modelKey, PersistentDataType.STRING, model);
            if (held != null) {
                data.set(this.heldKey, PersistentDataType.BYTE_ARRAY, held.serializeAsBytes());
            }
            State state = attach(candidate);
            if (state == null) {
                candidate.remove();
                return;
            }
            if (clicked != null) {
                EntityPlaceEvent event = new EntityPlaceEvent(candidate, player, clicked, face, slot);
                event.callEvent();
                if (event.isCancelled()) {
                    candidate.remove();
                    return;
                }
            }
            if (!actor(player, slot, before, at) || !knownBox(at)
                    || (collision && !callFree(candidate, state.raw))
                    || (mount != null && (!Bukkit.isOwnedByCurrentRegion(mount) || !mount.isValid() || !mount.addPassenger(candidate)))) {
                candidate.remove();
            }
        });
        if (!entity.isValid() || !actor(player, slot, before, at) || !knownBox(at)) {
            State state = this.states.remove(entity.getUniqueId());
            if (state != null) {
                state.detach();
            }
            if (entity.isInsideVehicle()) {
                entity.leaveVehicle();
            }
            if (entity.isValid()) {
                entity.remove();
            }
            return null;
        }
        return entity;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void at(PlayerInteractAtEntityEvent event) {
        interact(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(PlayerInteractEntityEvent event) {
        if (this.closed) {
            return;
        }
        Player player = event.getPlayer();
        Entity target = event.getRightClicked();
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(target)) {
            return;
        }
        ItemStack main = player.getInventory().getItemInMainHand();
        String id = Items.id(main);
        if (this.forms.containsKey(id)) {
            int layers = 1;
            Entity current = target;
            while (current.getVehicle() != null && layers < 5) {
                current = current.getVehicle();
                if (!Bukkit.isOwnedByCurrentRegion(current)) {
                    return;
                }
                layers++;
            }
            if (layers >= 5) {
                return;
            }
            Location at = target.getLocation().add(0.0, 1.5, 0.0);
            if (!actor(player, EquipmentSlot.HAND, main, at)
                    || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, target.getLocation())) {
                return;
            }
            if (spawn(player, EquipmentSlot.HAND, main, at, null, null, target, false) != null) {
                if (player.getGameMode() != GameMode.CREATIVE) {
                    spend(player, EquipmentSlot.HAND, main);
                }
                target.getWorld().playSound(target.getLocation(), Sound.BLOCK_WOOL_PLACE, SoundCategory.BLOCKS, 1.0f, 1.0f);
                event.setCancelled(true);
            }
            return;
        }
        // Defer to whichever DollEntities instance owns another addon's entity-doll form.
        if (ALL_REGISTERED_FORMS.contains(id)) {
            return;
        }
        State state = this.states.get(target.getUniqueId());
        if (state == null || state.entity != target || !ready(state)) {
            return;
        }
        state.wake();
        EquipmentSlot slot = event.getHand();
        ItemStack before = player.getInventory().getItem(slot).clone();
        Location at = target.getLocation();
        if (!actor(player, slot, before, at)
                || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, at)
                || !ready(state)) {
            return;
        }
        long now = System.nanoTime();
        if (player.isSneaking() && state.held == null && !before.isEmpty()) {
            if (now < state.takeUntil) {
                return;
            }
            ItemStack copy = before.clone();
            copy.setAmount(1);
            if (copy.serializeAsBytes().length > MAX_ITEM_BYTES) {
                return;
            }
            state.held = copy;
            state.heldDisplay = ItemStackUtils.wrap(copy);
            state.save();
            spend(player, slot, before);
            state.takeUntil = now + 500_000_000L;
            state.snapshot();
            event.setCancelled(true);
            return;
        }
        if (player.isSneaking() && state.held != null && before.isEmpty()) {
            if (now < state.takeUntil) {
                return;
            }
            player.getInventory().setItem(slot, state.held.clone());
            state.held = null;
            state.heldDisplay = null;
            state.save();
            state.takeUntil = now + 500_000_000L;
            state.snapshot();
            event.setCancelled(true);
            return;
        }
        if (noise(state)) {
            event.setCancelled(true);
        }
    }

    private boolean noise(State state) {
        state.wake();
        long now = System.nanoTime();
        if (now < state.bounceUntil) {
            return false;
        }
        state.bounceUntil = now + 500_000_000L;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Location at = state.entity.getLocation();
        at.getWorld().playSound(at, this.namespace + ":block.doll_squeak", SoundCategory.BLOCKS, 1.0f, 0.75f + random.nextFloat() * 0.5f);
        at.getWorld().spawnParticle(
                Particle.NOTE,
                at.clone().add(random.nextFloat() * 0.5 - 0.25, 1.0 + random.nextFloat() * 0.2, random.nextFloat() * 0.5 - 0.25),
                0, random.nextInt(4) / 24.0, 0.0, 0.0, 1.0);
        state.snapshot();
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        State state = this.states.get(event.getEntity().getUniqueId());
        if (state == null || state.entity != event.getEntity() || !ready(state) || state.breaking) {
            return;
        }
        state.wake();
        if (event instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player player) {
            if (!Bukkit.isOwnedByCurrentRegion(player)
                    || player.getGameMode() == GameMode.SPECTATOR
                    || (state.entity.isInvulnerable() && player.getGameMode() != GameMode.CREATIVE)
                    || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.BREAK, state.entity.getLocation())
                    || !ready(state)) {
                return;
            }
            breakDoll(state, player);
        } else {
            noise(state);
        }
    }

    private void breakDoll(State state, Player player) {
        state.breaking = true;
        List<org.bukkit.entity.Item> spawned = new ArrayList<>();
        try {
            Location at = state.entity.getLocation();
            boolean drops = GameRuleCompat.entityDrops(at.getWorld());
            List<ItemStack> outputs = new ArrayList<>();
            if (state.held != null) {
                outputs.add(state.held.clone());
            }
            if (drops && player.getGameMode() != GameMode.CREATIVE) {
                ItemStack item = form(state, false);
                if (item == null) {
                    return;
                }
                outputs.add(item);
            }
            for (ItemStack output : outputs) {
                org.bukkit.entity.Item drop = at.getWorld().dropItem(at, output);
                if (!drop.isValid() || !ready(state)) {
                    if (drop.isValid()) {
                        drop.remove();
                    }
                    for (org.bukkit.entity.Item prior : spawned) {
                        prior.remove();
                    }
                    return;
                }
                spawned.add(drop);
            }
            state.held = null;
            state.save();
            state.broken = true;
            if (drops) {
                at.getWorld().playSound(at, Sound.BLOCK_WOOL_BREAK, SoundCategory.BLOCKS, 1.0f, 1.0f);
            }
            state.entity.remove();
        } catch (RuntimeException error) {
            for (org.bukkit.entity.Item drop : spawned) {
                if (drop.isValid()) {
                    drop.remove();
                }
            }
            throw error;
        } finally {
            state.breaking = false;
        }
    }

    private void tick(Object raw) {
        State state = state(raw);
        if (state == null || !ready(state)) {
            return;
        }
        Interaction entity = state.entity;
        if (state.sleepTicks > 0) {
            Pose last = state.pose;
            if (last != null
                    && !state.throwing
                    && !entity.isInsideVehicle()
                    && entity.isOnGround()
                    && System.nanoTime() >= state.bounceUntil
                    && callStationaryAt(raw, last.x(), last.y(), last.z(), last.yaw(), last.pitch())) {
                state.sleepTicks--;
                return;
            }
            state.wake();
        }
        if (!knownBox(entity.getLocation())) {
            return;
        }
        callBase(raw);
        if (!ready(state)) {
            return;
        }
        Vector before = entity.getVelocity();
        if (entity.isInsideVehicle()) {
            state.wake();
            state.snapshot();
            return;
        }
        if (entity.isOnGround() || entity.isInWater() || entity.isInLava()) {
            state.throwing = false;
        } else if (entity.getPassengers().isEmpty() && before.lengthSquared() > 0.25) {
            Location at = entity.getLocation();
            float spin = ThreadLocalRandom.current().nextFloat() * 2.0f + 3.0f;
            UUID uuid = entity.getUniqueId();
            entity.setRotation(
                    (at.getYaw() + (uuid.getLeastSignificantBits() % 2 == 0 ? spin : -spin)) % 360.0f,
                    (at.getPitch() + (uuid.getMostSignificantBits() % 2 == 0 ? spin : -spin)) % 360.0f);
        }
        if (state.throwing) {
            Location at = entity.getLocation();
            at.getWorld().spawnParticle(Particle.GLOW, at.clone().add(0.0, 0.25, 0.0), 3, 0.1, 0.1, 0.1, 0.2);
        }
        if (entity.getTicksLived() > 2 && before.lengthSquared() >= 0.0625) {
            knock(state, before);
        }
        Vector movement = entity.getVelocity();
        if (entity.isInWater() || entity.isInLava()) {
            double drag = entity.isInLava() ? 0.9 : 0.95;
            movement.setX(movement.getX() * drag);
            movement.setZ(movement.getZ() * drag);
            if (movement.getY() < 0.06) {
                movement.setY(movement.getY() + 0.0005);
            }
        } else if (entity.hasGravity()) {
            movement.setY(movement.getY() - 0.04);
        }
        callVelocity(raw, movement);
        boolean recheckSupport = state.restTicks >= 8;
        if (recheckSupport
                || !entity.isOnGround()
                || movement.getX() * movement.getX() + movement.getZ() * movement.getZ() > 0.00001
                || (entity.getTicksLived() + entity.getEntityId()) % 4 == 0) {
            Location next = entity.getLocation().add(movement);
            if (!knownBox(next)) {
                callVelocity(raw, before);
                state.snapshot();
                return;
            }
            callMove(raw);
            Vector after = entity.getVelocity();
            double friction = entity.isOnGround() ? callFriction(entity, raw) * 0.98 : 0.98;
            after.multiply(new Vector(friction, 0.98, friction));
            if (entity.isOnGround() && after.getY() < 0.0) {
                after.setY(after.getY() * -0.5);
            }
            callVelocity(raw, after);
        }
        callFluid(raw);
        Vector current = entity.getVelocity();
        double dx = current.getX() - before.getX();
        double dy = current.getY() - before.getY();
        double dz = current.getZ() - before.getZ();
        if (dx * dx + dy * dy + dz * dz > 0.01) {
            callImpulse(raw);
        }
        state.snapshot();
        boolean stationary = !state.throwing
                && entity.isOnGround()
                && !entity.isInWater()
                && !entity.isInLava()
                && System.nanoTime() >= state.bounceUntil
                && Math.abs(current.getX()) < 1e-4
                && Math.abs(current.getZ()) < 1e-4
                && current.getY() >= -0.05
                && current.getY() <= 1e-4;
        if (stationary) {
            if (++state.restTicks >= 8) {
                state.sleepTicks = 20;
            }
        } else {
            state.restTicks = 0;
        }
    }

    private void knock(State state, Vector velocity) {
        Interaction entity = state.entity;
        int tick = entity.getTicksLived();
        if (state.knocks >= 5) {
            if (tick - state.lastKnock > 20) {
                state.knocks = 0;
            }
            state.lastKnock = tick;
            return;
        }
        double size = 0.75 / Math.max(entity.getWidth(), entity.getHeight());
        double limit = Math.min(size * size, 1.0);
        double strength = Math.min(velocity.length() * 0.4, 1.0) * limit;
        Vector direction = velocity.clone().normalize();
        Vector impulse = new Vector(direction.getX() * strength, Math.max(0.2, direction.getY() * strength * 0.5), direction.getZ() * strength);
        for (Entity target : entity.getWorld().getNearbyEntities(entity.getBoundingBox().expand(0.2))) {
            if (target == entity || !Bukkit.isOwnedByCurrentRegion(target) || !target.isValid() || target.isDead()
                    || !callPickable(target)) {
                continue;
            }
            Vector next = target.getVelocity().add(impulse);
            if (next.lengthSquared() > limit * limit) {
                next.normalize().multiply(limit);
            }
            target.setVelocity(next);
            state.knocks++;
            Location at = target.getLocation().add(0.0, target.getHeight() * 0.5, 0.0);
            at.getWorld().spawnParticle(Particle.CRIT, at, 5, 0.2, 0.2, 0.2, 0.1);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        ALL_REGISTERED_FORMS.removeAll(this.forms.keySet());
        this.uses.clear();
        for (State state : this.states.values()) {
            state.detach();
        }
        this.states.clear();
        try {
            this.hooks.close();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot close DollEntityHooks", error);
        }
    }

    private static RuntimeException propagate(String message, Throwable error) {
        if (error instanceof Error err) {
            throw err;
        }
        return new IllegalStateException(message, error);
    }

    private static void callTrackActor(Object raw) {
        try {
            NativeHolder.TRACK_ACTOR.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollEntityHooks.trackActor failed", error);
        }
    }

    private static void callUntrackActor(Object raw) {
        try {
            NativeHolder.UNTRACK_ACTOR.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollEntityHooks.untrackActor failed", error);
        }
    }

    private static boolean callStationaryAt(Object raw, double x, double y, double z, float yaw, float pitch) {
        try {
            return (boolean) NativeHolder.STATIONARY_AT.invokeExact(raw, x, y, z, yaw, pitch);
        } catch (Throwable error) {
            throw propagate("DollNative.isStationaryAt failed", error);
        }
    }

    private static Object callRaw(Entity entity) {
        try {
            return NativeHolder.RAW.invokeExact(entity);
        } catch (Throwable error) {
            throw propagate("DollNative.raw failed", error);
        }
    }

    private static void callPrepare(Object raw) {
        try {
            NativeHolder.PREPARE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.prepare failed", error);
        }
    }

    private static void callBase(Object raw) {
        try {
            NativeHolder.BASE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.base failed", error);
        }
    }

    private static void callMove(Object raw) {
        try {
            NativeHolder.MOVE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.move failed", error);
        }
    }

    private static void callVelocity(Object raw, Vector velocity) {
        try {
            NativeHolder.VELOCITY.invokeExact(raw, velocity);
        } catch (Throwable error) {
            throw propagate("DollNative.velocity failed", error);
        }
    }

    private static float callFriction(Entity entity, Object raw) {
        try {
            return (float) NativeHolder.FRICTION.invokeExact(entity, raw);
        } catch (Throwable error) {
            throw propagate("DollNative.friction failed", error);
        }
    }

    private static void callFluid(Object raw) {
        try {
            NativeHolder.FLUID.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.fluid failed", error);
        }
    }

    private static void callImpulse(Object raw) {
        try {
            NativeHolder.IMPULSE.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.impulse failed", error);
        }
    }

    private static boolean callFree(Entity entity, Object raw) {
        try {
            return (boolean) NativeHolder.FREE.invokeExact(entity, raw);
        } catch (Throwable error) {
            throw propagate("DollNative.free failed", error);
        }
    }

    private static boolean callPickable(Entity entity) {
        try {
            return (boolean) NativeHolder.PICKABLE.invokeExact(entity);
        } catch (Throwable error) {
            throw propagate("DollNative.pickable failed", error);
        }
    }

    private static boolean callInvulnerable(Object raw, Object source) {
        try {
            return (boolean) NativeHolder.INVULNERABLE.invokeExact(raw, source);
        } catch (Throwable error) {
            throw propagate("DollNative.invulnerable failed", error);
        }
    }

    private static EntityDamageEvent callDamage(Object raw, Object source, double amount) {
        try {
            return (EntityDamageEvent) NativeHolder.DAMAGE.invokeExact(raw, source, amount);
        } catch (Throwable error) {
            throw propagate("DollNative.damage failed", error);
        }
    }

    private static boolean callMayPlace(Player player, Block block, BlockFace face, ItemStack stack) {
        try {
            return (boolean) NativeHolder.MAY_PLACE.invokeExact(player, block, face, stack);
        } catch (Throwable error) {
            throw propagate("DollNative.mayPlace failed", error);
        }
    }

    private static boolean callChangedDimension(Object raw) {
        try {
            return (boolean) NativeHolder.CHANGED_DIMENSION.invokeExact(raw);
        } catch (Throwable error) {
            throw propagate("DollNative.isChangedDimension failed", error);
        }
    }
}
