package net.kaleidoscope.lib.block;

import net.kaleidoscope.lib.compat.PacketTransport;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.logging.Level;
import net.momirealms.craftengine.bukkit.entity.data.DisplayData;
import net.momirealms.craftengine.bukkit.util.EntityUtils;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.culling.ViewRangeCullable;
import net.momirealms.craftengine.core.entity.furniture.element.FurnitureElement;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundAddEntityPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundSetEntityDataPacketProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityTypesProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;
import org.bukkit.plugin.Plugin;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Packet-based ItemDisplay slot renderer supporting dynamic growth, anchor relocation,
 * client frustum culling bounds (Width/Height), and CraftEngine ViewRangeCullable.
 */
public final class ItemDisplaySlots implements BlockEntityElement, FurnitureElement, ViewRangeCullable {
    public static final float DEFAULT_WIDTH = 1.2f;
    public static final float DEFAULT_HEIGHT = 1.2f;
    public static final float CONTAINER_VIEW_RANGE = 0.5f;

    public static final class Builder {
        private final Plugin owner;
        private final BlockPos pos;
        private final int size;
        private int interpolationTicks = 3;
        private float viewRange = 1.0f;
        private float width = DEFAULT_WIDTH;
        private float height = DEFAULT_HEIGHT;

        private Builder(Plugin owner, BlockPos pos, int size) {
            this.owner = owner;
            this.pos = pos;
            this.size = size;
        }

        public Builder interpolationTicks(int ticks) {
            this.interpolationTicks = ticks;
            return this;
        }

        public Builder viewRange(float range) {
            this.viewRange = range;
            return this;
        }

        public Builder cullingBounds(float width, float height) {
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder containerDefaults() {
            this.viewRange = CONTAINER_VIEW_RANGE;
            this.width = DEFAULT_WIDTH;
            this.height = DEFAULT_HEIGHT;
            return this;
        }

        public ItemDisplaySlots build() {
            return new ItemDisplaySlots(
                    this.owner, this.pos, this.size, this.interpolationTicks, this.viewRange, this.width, this.height);
        }
    }

    public static Builder builder(Plugin owner, BlockPos pos, int size) {
        return new Builder(owner, pos, size);
    }

    public static ItemDisplaySlots forContainer(Plugin owner, BlockPos pos, int size) {
        return new ItemDisplaySlots(owner, pos, size, 3, CONTAINER_VIEW_RANGE, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public static ItemDisplaySlots forContainer(Plugin owner, BlockPos pos, int size, int interpolationTicks) {
        return new ItemDisplaySlots(owner, pos, size, interpolationTicks, CONTAINER_VIEW_RANGE, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public record Appearance(Item item, Vector3f scale, Quaternionf rotation, byte context, int brightness) {
        public Appearance {
            scale = new Vector3f(scale);
            rotation = new Quaternionf(rotation);
        }

        boolean sameModel(Appearance other) {
            return scale.equals(other.scale) && sameMaterial(other);
        }

        boolean sameMaterial(Appearance other) {
            return context == other.context && brightness == other.brightness && Objects.equals(item, other.item);
        }
    }

    public record Draw(Appearance appearance, Vector3f translation) {
        public Draw {
            translation = new Vector3f(translation);
        }
    }

    record Slot(Draw draw, Object spawn, Object full, Object motion, long version, long appearanceVersion, long fullVersion) { }

    record Viewer(Player player, long[] frames, long[] appearances, boolean culled) {
        Viewer expanded(int size) {
            return size <= this.frames.length
                    ? this
                    : new Viewer(this.player, Arrays.copyOf(this.frames, size), Arrays.copyOf(this.appearances, size), this.culled);
        }
    }

    private record PendingSend(Player player, Object removePacket, List<Object> packets) { }

    private static final Slot[] EMPTY_FRAME = new Slot[0];
    private static final long[] EMPTY_VERSIONS = new long[0];
    private static final DisplayCapacity.State EMPTY_CAPACITY = new DisplayCapacity.State(
            new int[0], new UUID[0], new Object[0], null, EMPTY_VERSIONS, EMPTY_VERSIONS);
    private static final Map<UUID, Set<ItemDisplaySlots>> BY_PLAYER = new ConcurrentHashMap<>();
    private static final Map<Plugin, Set<ItemDisplaySlots>> BY_OWNER = new ConcurrentHashMap<>();

    private final Plugin owner;
    private final int capacityHint;
    private BlockPos pos;
    private DisplayCapacity.State capacity;
    private boolean active;
    private final Map<UUID, Viewer> viewers = new ConcurrentHashMap<>();
    private Slot[] frame;
    private ArrayDeque<PendingSend> outbox;
    private boolean draining;
    private boolean scaledFrame;
    private boolean sendFailureReported;
    private final int interpolationTicks;
    private final float viewRange;
    private final float width;
    private final float height;

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size) {
        this(owner, pos, size, 3, 1.0f, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size, int interpolationTicks) {
        this(owner, pos, size, interpolationTicks, 1.0f, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size, float viewRange) {
        this(owner, pos, size, 3, viewRange, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size, int interpolationTicks, float viewRange) {
        this(owner, pos, size, interpolationTicks, viewRange, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size, int interpolationTicks,
                            float viewRange, float width, float height) {
        this(owner, pos, size, interpolationTicks, viewRange, width, height, ItemDisplaySlots::initialCapacity);
    }

    private static DisplayCapacity.State initialCapacity(int size) {
        if (size < 0) throw new IllegalArgumentException("Negative display capacity");
        // Slots are a high-water mark, not a reservation. Empty racks and barrels need no IDs,
        // UUIDs, per-viewer version arrays or despawn packets until something is actually shown.
        return EMPTY_CAPACITY;
    }

    ItemDisplaySlots(Plugin owner, BlockPos pos, int size, int interpolationTicks, float viewRange,
                     float width, float height, IntFunction<DisplayCapacity.State> allocate) {
        if (interpolationTicks < 0 || interpolationTicks > 60) {
            throw new IllegalArgumentException("Invalid display interpolation duration");
        }
        if (!Float.isFinite(viewRange) || viewRange <= 0.0f || viewRange > 16.0f) {
            throw new IllegalArgumentException("Invalid display view range");
        }
        if (!Float.isFinite(width) || width < 0.0f || width > 64.0f
                || !Float.isFinite(height) || height < 0.0f || height > 64.0f) {
            throw new IllegalArgumentException("Invalid display culling bounds");
        }
        this.viewRange = viewRange;
        this.width = width;
        this.height = height;
        this.interpolationTicks = interpolationTicks;
        this.owner = owner;
        this.pos = pos;
        this.capacityHint = size;
        this.capacity = allocate.apply(size);
        this.frame = capacity.ids().length == 0 ? EMPTY_FRAME : new Slot[capacity.ids().length];
        activate();
    }

    public float viewRange() {
        return this.viewRange;
    }

    public float width() {
        return this.width;
    }

    public float height() {
        return this.height;
    }

    @Override
    public void setCulled(Player player, boolean culled) {
        if (player == null) {
            return;
        }
        synchronized (this) {
            UUID id = player.uuid();
            Viewer viewer = this.viewers.get(id);
            if (viewer == null || viewer.player() != player || viewer.culled() == culled) return;
            this.viewers.put(id, new Viewer(player, viewer.frames(), viewer.appearances(), culled));
            float range = culled ? 0.0f : effectiveViewRange(player);
            List<Object> packets = null;
            for (int i = 0; i < this.frame.length; i++) {
                if (viewer.frames()[i] != 0L) {
                    if (packets == null) packets = new ArrayList<>();
                    packets.add(viewRangePacket(this.capacity.ids()[i], range));
                }
            }
            enqueue(player, null, packets);
        }
        flush();
    }

    private float effectiveViewRange(Player player) {
        double multiplier = player.displayEntityViewDistance();
        if (!Double.isFinite(multiplier) || multiplier <= 0.0) {
            return this.viewRange;
        }
        return (float) (this.viewRange * multiplier);
    }

    private static Object viewRangePacket(int entityId, float range) {
        List<Object> data = new ArrayList<>(1);
        DisplayData.ViewRange.addEntityData(range, data, true);
        return ClientboundSetEntityDataPacketProxy.INSTANCE.newInstance(entityId, data);
    }

    @Override
    public void gatherInteractableEntityId(IntConsumer collector) { }

    private static Object removal(int[] ids) {
        return ClientboundRemoveEntitiesPacketProxy.INSTANCE.newInstance(new IntArrayList(ids));
    }

    private void ensureCapacity(int size) {
        if (size <= this.capacity.ids().length) {
            return;
        }
        // Avoid repeatedly copying a rack filled one item at a time, without reserving empty racks.
        int target = Math.max(size, Math.min(capacityHint, this.frame.length * 2));
        DisplayCapacity.State expanded = DisplayCapacity.grow(
                this.capacity, target, EntityUtils.ENTITY_COUNTER::incrementAndGet, ItemDisplaySlots::removal);
        Slot[] next = Arrays.copyOf(this.frame, expanded.ids().length);
        this.capacity = expanded;
        this.frame = next;
        this.viewers.replaceAll((id, viewer) -> viewer.expanded(expanded.ids().length));
    }

    public boolean hasViewers() {
        return !this.viewers.isEmpty();
    }

    /** Rebases display anchor for moving owners so translations stay precise far from spawn. */
    public void relocate(BlockPos target) {
        synchronized (this) {
            BlockPos before = this.pos;
            if (before.equals(target)) {
                return;
            }
            Slot[] previous = this.frame;
            this.pos = target;
            if (previous.length == 0) return;
            Slot[] next = new Slot[this.capacity.ids().length];
            for (int i = 0; i < next.length; i++) {
                if (previous[i] != null) {
                    Slot old = previous[i];
                    Vector3f translation = new Vector3f(old.draw().translation())
                            .add(before.x() - target.x(), before.y() - target.y(), before.z() - target.z());
                    Draw draw = new Draw(old.draw().appearance(), translation);
                    long version = ++this.capacity.generations()[i];
                    long appearance = ++this.capacity.appearances()[i];
                    next[i] = new Slot(draw, spawn(i), metadata(i, draw, true), null, version, appearance, version);
                }
            }
            this.frame = next;
            Object removeAll = this.capacity.removeAll();
            for (Viewer viewer : this.viewers.values()) {
                enqueue(viewer.player(), removeAll, collectPackets(viewer, true));
            }
        }
        flush();
    }

    private Object spawn(int index) {
        return ClientboundAddEntityPacketProxy.INSTANCE.newInstance(
                this.capacity.ids()[index],
                this.capacity.uuids()[index],
                this.pos.x() + 0.5, this.pos.y() + 0.5, this.pos.z() + 0.5,
                0.0f, 0.0f,
                EntityTypesProxy.ITEM_DISPLAY,
                0,
                Vec3Proxy.ZERO,
                0.0
        );
    }

    private Object metadata(int index, Draw draw, boolean full) {
        return metadata(index, draw, full, false);
    }

    private Object metadata(int index, Draw draw, boolean full, boolean scaled) {
        List<Object> data = new ArrayList<>(full ? 11 : scaled ? 7 : 4);
        Appearance appearance = draw.appearance();
        if (full || scaled) {
            if (full && this.viewRange != 1.0f) {
                DisplayData.ItemDisplayData.ViewRange.addEntityData(this.viewRange, data);
            }
            if (this.width > 0.0f && this.height > 0.0f) {
                Vector3f t = draw.translation();
                Vector3f s = appearance.scale();
                float horizExtent = (Math.max(Math.abs(t.x), Math.abs(t.z)) + Math.max(Math.abs(s.x), Math.abs(s.z)) * 0.5f) * 2.0f + 0.2f;
                float vertExtent = Math.abs(t.y) + Math.abs(s.y) + 0.5f;
                DisplayData.ItemDisplayData.Width.addEntityData(Math.min(64.0f, Math.max(this.width, horizExtent)), data);
                DisplayData.ItemDisplayData.Height.addEntityData(Math.min(64.0f, Math.max(this.height, vertExtent)), data);
            }
            DisplayData.ItemDisplayData.Scale.addEntityData(appearance.scale(), data);
        }
        if (full) {
            DisplayData.ItemDisplayData.ItemStack.addEntityData(appearance.item().minecraftItem(), data);
            DisplayData.ItemDisplayData.ItemTransform.addEntityData(appearance.context(), data);
            DisplayData.ItemDisplayData.BrightnessOverride.addEntityData(appearance.brightness(), data);
        }
        DisplayData.ItemDisplayData.LeftRotation.addEntityData(draw.appearance().rotation(), data);
        DisplayData.ItemDisplayData.Translation.addEntityData(draw.translation(), data);
        DisplayData.ItemDisplayData.TransformationInterpolationDuration.addEntityData(this.interpolationTicks, data);
        DisplayData.ItemDisplayData.TransformationInterpolationDelay.addEntityData(0, data);
        return ClientboundSetEntityDataPacketProxy.INSTANCE.newInstance(this.capacity.ids()[index], data);
    }

    public void publish(List<Draw> draws) { publish(draws, false); }

    /** A single variable-scale model. Every delta carries the complete current transform for late viewers. */
    public void publishScaled(Draw draw) { publish(List.of(draw), true); }

    private void publish(List<Draw> draws, boolean scaled) {
        synchronized (this) {
            int size = draws.size();
            while (size > 0 && draws.get(size - 1) == null) size--;
            if (size == 0 && this.frame.length == 0) return;
            ensureCapacity(size);
            Slot[] previous = this.frame;
            boolean switchMode = scaled != scaledFrame;
            Slot[] next = null;
            for (int i = 0; i < previous.length; i++) {
                Draw draw = i < size ? draws.get(i) : null;
                Slot old = previous[i];
                if ((!switchMode || old == null) && Objects.equals(old == null ? null : old.draw(), draw)) continue;
                if (next == null) next = previous.clone();
                if (draw == null) {
                    this.capacity.generations()[i]++;
                    next[i] = null;
                    continue;
                }
                long version = ++this.capacity.generations()[i];
                boolean modelChanged = old == null || switchMode || !(scaled
                        ? old.draw().appearance().sameMaterial(draw.appearance())
                        : old.draw().appearance().sameModel(draw.appearance()));
                long appearance = modelChanged ? ++this.capacity.appearances()[i] : this.capacity.appearances()[i];
                next[i] = new Slot(
                        draw,
                        old == null ? spawn(i) : old.spawn(),
                        modelChanged ? metadata(i, draw, true) : old.full(),
                        modelChanged ? null : metadata(i, draw, false, scaled),
                        version,
                        appearance,
                        modelChanged ? version : old.fullVersion()
                );
            }
            if (next == null) return;
            scaledFrame = scaled;
            this.frame = next;
            if (this.viewers.isEmpty()) return;
            for (Viewer viewer : this.viewers.values()) {
                enqueue(viewer.player(), null, collectPackets(viewer, false));
            }
        }
        flush();
    }

    private List<Object> collectPackets(Viewer viewer, boolean force) {
        Slot[] current = this.frame;
        List<Object> packets = null;
        float range = Float.NaN;
        for (int i = 0; i < current.length; i++) {
            Slot slot = current[i];
            if (slot == null) {
                if (viewer.frames()[i] != 0L) {
                    if (packets == null) {
                        packets = new ArrayList<>();
                    }
                    packets.add(this.capacity.remove()[i]);
                    viewer.frames()[i] = 0L;
                    viewer.appearances()[i] = 0L;
                }
            } else if (force || viewer.frames()[i] != slot.version()) {
                if (packets == null) {
                    packets = new ArrayList<>();
                }
                boolean spawned = force || viewer.frames()[i] == 0L;
                if (spawned) {
                    packets.add(slot.spawn());
                }
                boolean sentFull = spawned || viewer.appearances()[i] != slot.appearanceVersion();
                appendFrame(packets, slot, sentFull);
                if (sentFull) {
                    if (Float.isNaN(range)) range = viewer.culled() ? 0.0f : effectiveViewRange(viewer.player());
                    if (range != this.viewRange) packets.add(viewRangePacket(this.capacity.ids()[i], range));
                }
                viewer.frames()[i] = slot.version();
                viewer.appearances()[i] = slot.appearanceVersion();
            }
        }
        return packets;
    }

    // All mutations enqueue under the slot lock. One drainer preserves that order even if CE
    // re-enters show/hide during a send. Never call the transport while holding the lock.
    private void enqueue(Player player, Object removal, List<Object> packets) {
        if (removal == null && packets == null) return;
        if (this.outbox == null) this.outbox = new ArrayDeque<>(2);
        this.outbox.addLast(new PendingSend(player, removal, packets));
    }

    private void flush() {
        synchronized (this) {
            if (this.draining || this.outbox == null) return;
            this.draining = true;
        }
        while (true) {
            PendingSend entry;
            synchronized (this) {
                entry = this.outbox.pollFirst();
                if (entry == null) {
                    this.draining = false;
                    return;
                }
            }
            try {
                if (entry.removePacket() != null) PacketTransport.send(entry.player(), entry.removePacket());
                if (entry.packets() != null) PacketTransport.sendAll(entry.player(), entry.packets());
            } catch (RuntimeException | LinkageError error) {
                if (!this.sendFailureReported) {
                    this.sendFailureReported = true;
                    this.owner.getLogger().log(Level.WARNING, "Display packet delivery failed (reported once)", error);
                }
            }
        }
    }

    static void appendFrame(List<Object> packets, Slot slot, boolean full) {
        // A fresh full packet already includes the transform. Only movement-only frames need
        // an additional metadata packet (also for late viewers replaying the cached base).
        if (full || slot.motion() == null) packets.add(slot.full());
        if (slot.motion() != null && (!full || slot.fullVersion() != slot.version())) packets.add(slot.motion());
    }

    private void addViewer(Player player, boolean onlyIfAbsent) {
        synchronized (this) {
            if (!this.active || !this.owner.isEnabled()) return;
            UUID id = player.uuid();
            Viewer viewer = this.viewers.get(id);
            if (viewer == null || viewer.player() != player) {
                int size = this.frame.length;
                viewer = size == 0 ? new Viewer(player, EMPTY_VERSIONS, EMPTY_VERSIONS, false)
                        : new Viewer(player, new long[size], new long[size], false);
                this.viewers.put(id, viewer);
                index(BY_PLAYER, id);
            } else if (onlyIfAbsent) {
                return;
            }
            enqueue(player, null, collectPackets(viewer, true));
        }
        flush();
    }

    @Override
    public void show(Player player) {
        addViewer(player, false);
    }

    public void showIfAbsent(Player player) {
        addViewer(player, true);
    }

    @Override
    public void update(Player player) {
        synchronized (this) {
            Viewer viewer = this.viewers.get(player.uuid());
            if (viewer == null || viewer.player() != player) return;
            List<Object> packets = collectPackets(viewer, false);
            if (packets == null) return;
            enqueue(player, null, packets);
        }
        flush();
    }

    // Adding to a set after computeIfAbsent returns can race removal of its last member.
    private <K> void index(Map<K, Set<ItemDisplaySlots>> index, K key) {
        index.compute(key, (ignored, slots) -> {
            if (slots == null) slots = ConcurrentHashMap.newKeySet();
            slots.add(this);
            return slots;
        });
    }

    private <K> void unindex(Map<K, Set<ItemDisplaySlots>> index, K key) {
        index.computeIfPresent(key, (ignored, slots) -> {
            slots.remove(this);
            return slots.isEmpty() ? null : slots;
        });
    }

    @Override
    public void hide(Player player) {
        synchronized (this) {
            UUID id = player.uuid();
            Viewer viewer = this.viewers.get(id);
            if (viewer == null || viewer.player() != player) return;
            this.viewers.remove(id);
            unindex(BY_PLAYER, id);
            enqueue(player, this.capacity.removeAll(), null);
        }
        flush();
    }

    @Override
    public synchronized void activate() {
        if (this.active || !this.owner.isEnabled()) return;
        index(BY_OWNER, this.owner);
        // Disable can finish its owner sweep between the initial check and registration.
        this.active = this.owner.isEnabled();
        if (!this.active) unindex(BY_OWNER, this.owner);
    }

    @Override
    public void deactivate() {
        synchronized (this) {
            this.active = false;
            for (var entry : this.viewers.entrySet()) {
                enqueue(entry.getValue().player(), this.capacity.removeAll(), null);
                unindex(BY_PLAYER, entry.getKey());
            }
            this.viewers.clear();
            unindex(BY_OWNER, this.owner);
        }
        flush();
    }

    public static void forget(UUID id, org.bukkit.entity.Player session) {
        Set<ItemDisplaySlots> slots = BY_PLAYER.get(id);
        if (slots == null) return;
        for (ItemDisplaySlots value : slots) {
            synchronized (value) {
                Viewer viewer = value.viewers.get(id);
                if (viewer != null && viewer.player().platformPlayer() == session) {
                    value.viewers.remove(id);
                    value.unindex(BY_PLAYER, id);
                }
            }
        }
    }

    public static void close(Plugin owner) {
        Set<ItemDisplaySlots> slots = BY_OWNER.remove(owner);
        if (slots != null) {
            for (ItemDisplaySlots value : slots) {
                value.deactivate();
            }
        }
    }
}
