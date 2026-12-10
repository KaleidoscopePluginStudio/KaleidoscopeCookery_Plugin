package net.kaleidoscope.lib.block;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;
import net.momirealms.craftengine.bukkit.entity.data.DisplayData;
import net.momirealms.craftengine.bukkit.util.EntityUtils;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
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
 * Packet-based ItemDisplay slot renderer supporting dynamic growth and anchor relocation.
 */
public final class ItemDisplaySlots implements BlockEntityElement, FurnitureElement {
    public record Appearance(Item item, Vector3f scale, Quaternionf rotation, byte context, int brightness) {
        public Appearance {
            scale = new Vector3f(scale);
            rotation = new Quaternionf(rotation);
        }

        boolean sameModel(Appearance other) {
            return Objects.equals(this.item, other.item)
                    && this.scale.equals(other.scale)
                    && this.context == other.context
                    && this.brightness == other.brightness;
        }
    }

    public record Draw(Appearance appearance, Vector3f translation) {
        public Draw {
            translation = new Vector3f(translation);
        }
    }

    record Slot(Draw draw, Object spawn, Object full, Object motion, long version, long appearanceVersion, long fullVersion) { }

    record Viewer(Player player, long[] frames, long[] appearances) {
        Viewer expanded(int size) {
            return size <= this.frames.length
                    ? this
                    : new Viewer(this.player, Arrays.copyOf(this.frames, size), Arrays.copyOf(this.appearances, size));
        }
    }

    private record PendingSend(Player player, Object removePacket, List<Object> packets) { }

    private static final Map<UUID, Set<ItemDisplaySlots>> BY_PLAYER = new ConcurrentHashMap<>();
    private static final Map<Plugin, Set<ItemDisplaySlots>> BY_OWNER = new ConcurrentHashMap<>();

    private final Plugin owner;
    private BlockPos pos;
    private DisplayCapacity.State capacity;
    private volatile boolean active;
    private final Map<UUID, Viewer> viewers = new ConcurrentHashMap<>();
    private volatile Slot[] frame;
    private final int interpolationTicks;
    private final float viewRange;

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size) {
        this(owner, pos, size, 3, 1.0f);
    }

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size, int interpolationTicks) {
        this(owner, pos, size, interpolationTicks, 1.0f);
    }

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size, float viewRange) {
        this(owner, pos, size, 3, viewRange);
    }

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size, int interpolationTicks, float viewRange) {
        if (interpolationTicks < 0 || interpolationTicks > 60) {
            throw new IllegalArgumentException("Invalid display interpolation duration");
        }
        if (!Float.isFinite(viewRange) || viewRange <= 0.0f || viewRange > 16.0f) {
            throw new IllegalArgumentException("Invalid display view range");
        }
        this.viewRange = viewRange;
        this.interpolationTicks = interpolationTicks;
        this.owner = owner;
        this.pos = pos;
        this.capacity = DisplayCapacity.grow(null, size, EntityUtils.ENTITY_COUNTER::incrementAndGet, ItemDisplaySlots::removal);
        this.frame = new Slot[size];
        activate();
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
        DisplayCapacity.State expanded = DisplayCapacity.grow(
                this.capacity, size, EntityUtils.ENTITY_COUNTER::incrementAndGet, ItemDisplaySlots::removal);
        if (expanded == this.capacity) {
            return;
        }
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
        List<PendingSend> pending = null;
        synchronized (this) {
            BlockPos before = this.pos;
            if (before.equals(target)) {
                return;
            }
            Slot[] previous = this.frame;
            Slot[] next = new Slot[this.capacity.ids().length];
            this.pos = target;
            for (int i = 0; i < next.length; i++) {
                if (previous[i] != null) {
                    Slot old = previous[i];
                    Vector3f translation = new Vector3f(old.draw().translation())
                            .add(before.x() - target.x(), before.y() - target.y(), before.z() - target.z());
                    Draw draw = new Draw(old.draw().appearance(), translation);
                    long version = ++this.capacity.generations()[i];
                    long appearance = ++this.capacity.appearances()[i];
                    next[i] = new Slot(draw, spawn(i), metadata(i, draw, true), metadata(i, draw, false), version, appearance, version);
                }
            }
            this.frame = next;
            Object removeAll = this.capacity.removeAll();
            List<PendingSend> collected = new ArrayList<>();
            for (UUID id : this.viewers.keySet()) {
                this.viewers.computeIfPresent(id, (key, viewer) -> {
                    collected.add(new PendingSend(viewer.player(), removeAll, collectPackets(viewer, true)));
                    return viewer;
                });
            }
            pending = collected;
        }
        flush(pending);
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
        List<Object> data = new ArrayList<>();
        if (full) {
            Appearance appearance = draw.appearance();
            if (this.viewRange != 1.0f) {
                DisplayData.ItemDisplayData.ViewRange.addEntityData(this.viewRange, data);
            }
            DisplayData.ItemDisplayData.ItemStack.addEntityData(appearance.item().minecraftItem(), data);
            DisplayData.ItemDisplayData.Scale.addEntityData(appearance.scale(), data);
            DisplayData.ItemDisplayData.ItemTransform.addEntityData(appearance.context(), data);
            DisplayData.ItemDisplayData.BrightnessOverride.addEntityData(appearance.brightness(), data);
        }
        DisplayData.ItemDisplayData.LeftRotation.addEntityData(draw.appearance().rotation(), data);
        DisplayData.ItemDisplayData.Translation.addEntityData(draw.translation(), data);
        DisplayData.ItemDisplayData.TransformationInterpolationDuration.addEntityData(this.interpolationTicks, data);
        DisplayData.ItemDisplayData.TransformationInterpolationDelay.addEntityData(0, data);
        return ClientboundSetEntityDataPacketProxy.INSTANCE.newInstance(this.capacity.ids()[index], data);
    }

    public void publish(List<Draw> draws) {
        List<PendingSend> pending;
        synchronized (this) {
            ensureCapacity(draws.size());
            Slot[] previous = this.frame;
            Slot[] next = new Slot[this.capacity.ids().length];
            for (int i = 0; i < next.length; i++) {
                Draw draw = i < draws.size() ? draws.get(i) : null;
                Slot old = previous[i];
                if (draw == null) {
                    if (old != null) {
                        this.capacity.generations()[i]++;
                    }
                    continue;
                }
                if (old != null && old.draw().equals(draw)) {
                    next[i] = old;
                    continue;
                }
                long version = ++this.capacity.generations()[i];
                boolean modelChanged = old == null || !old.draw().appearance().sameModel(draw.appearance());
                long appearance = modelChanged ? ++this.capacity.appearances()[i] : this.capacity.appearances()[i];
                next[i] = new Slot(
                        draw,
                        old == null ? spawn(i) : old.spawn(),
                        modelChanged ? metadata(i, draw, true) : old.full(),
                        metadata(i, draw, false),
                        version,
                        appearance,
                        modelChanged ? version : old.fullVersion()
                );
            }
            this.frame = next;
            if (this.viewers.isEmpty()) {
                return;
            }
            pending = new ArrayList<>();
            for (UUID id : this.viewers.keySet()) {
                this.viewers.computeIfPresent(id, (key, viewer) -> {
                    List<Object> packets = collectPackets(viewer, false);
                    if (packets != null) {
                        pending.add(new PendingSend(viewer.player(), null, packets));
                    }
                    return viewer;
                });
            }
        }
        flush(pending);
    }

    private List<Object> collectPackets(Viewer viewer, boolean force) {
        Slot[] current = this.frame;
        List<Object> packets = null;
        for (int i = 0; i < current.length; i++) {
            Slot slot = current[i];
            if (slot == null) {
                if (viewer.frames()[i] != 0L) {
                    if (packets == null) {
                        packets = new ArrayList<>();
                    }
                    packets.add(this.capacity.remove()[i]);
                }
                viewer.frames()[i] = 0L;
                viewer.appearances()[i] = 0L;
            } else if (force || viewer.frames()[i] != slot.version()) {
                if (packets == null) {
                    packets = new ArrayList<>();
                }
                boolean spawned = force || viewer.frames()[i] == 0L;
                if (spawned) {
                    packets.add(slot.spawn());
                }
                appendFrame(packets, slot, spawned || viewer.appearances()[i] != slot.appearanceVersion());
                viewer.frames()[i] = slot.version();
                viewer.appearances()[i] = slot.appearanceVersion();
            }
        }
        return packets;
    }

    private static void flush(List<PendingSend> pending) {
        if (pending == null || pending.isEmpty()) {
            return;
        }
        for (PendingSend entry : pending) {
            if (entry.removePacket() != null) {
                entry.player().sendPacket(entry.removePacket(), false);
            }
            if (entry.packets() != null && !entry.packets().isEmpty()) {
                entry.player().sendPackets(entry.packets(), false);
            }
        }
    }

    static void appendFrame(List<Object> packets, Slot slot, boolean full) {
        if (full) {
            packets.add(slot.full());
        }
        if (!full || slot.fullVersion() != slot.version()) {
            packets.add(slot.motion());
        }
    }

    private List<Object> addViewerLocked(Player player) {
        if (!this.active || !this.owner.isEnabled()) {
            return null;
        }
        List<Object>[] collected = new List[1];
        this.viewers.compute(player.uuid(), (id, ignored) -> {
            Viewer viewer = new Viewer(player, new long[this.capacity.ids().length], new long[this.capacity.ids().length]);
            collected[0] = collectPackets(viewer, true);
            BY_PLAYER.computeIfAbsent(id, key -> ConcurrentHashMap.newKeySet()).add(this);
            return viewer;
        });
        return collected[0];
    }

    @Override
    public void show(Player player) {
        List<Object> packets;
        synchronized (this) {
            packets = addViewerLocked(player);
        }
        if (packets != null && !packets.isEmpty()) {
            player.sendPackets(packets, false);
        }
    }

    public void showIfAbsent(Player player) {
        List<Object> packets;
        synchronized (this) {
            Viewer viewer = this.viewers.get(player.uuid());
            if (viewer != null && viewer.player() == player) {
                return;
            }
            packets = addViewerLocked(player);
        }
        if (packets != null && !packets.isEmpty()) {
            player.sendPackets(packets, false);
        }
    }

    @Override
    public void update(Player player) {
        List<Object> packets;
        synchronized (this) {
            List<Object>[] collected = new List[1];
            this.viewers.computeIfPresent(player.uuid(), (id, viewer) -> {
                if (viewer.player() == player) {
                    collected[0] = collectPackets(viewer, false);
                }
                return viewer;
            });
            packets = collected[0];
        }
        if (packets != null && !packets.isEmpty()) {
            player.sendPackets(packets, false);
        }
    }

    private void forgetReverse(UUID id) {
        BY_PLAYER.computeIfPresent(id, (key, sets) -> {
            sets.remove(this);
            return sets.isEmpty() ? null : sets;
        });
    }

    @Override
    public void hide(Player player) {
        Object removeAll = null;
        synchronized (this) {
            Object[] removed = new Object[1];
            this.viewers.computeIfPresent(player.uuid(), (id, viewer) -> {
                if (viewer.player() != player) {
                    return viewer;
                }
                removed[0] = this.capacity.removeAll();
                forgetReverse(id);
                return null;
            });
            removeAll = removed[0];
        }
        if (removeAll != null) {
            player.sendPacket(removeAll, false);
        }
    }

    @Override
    public synchronized void activate() {
        if (!this.owner.isEnabled()) {
            return;
        }
        this.active = true;
        BY_OWNER.computeIfAbsent(this.owner, key -> ConcurrentHashMap.newKeySet()).add(this);
    }

    @Override
    public void deactivate() {
        List<PendingSend> pending = null;
        synchronized (this) {
            this.active = false;
            if (!this.viewers.isEmpty()) {
                Object removeAll = this.capacity.removeAll();
                List<PendingSend> collected = new ArrayList<>();
                for (UUID id : this.viewers.keySet()) {
                    this.viewers.computeIfPresent(id, (key, viewer) -> {
                        collected.add(new PendingSend(viewer.player(), removeAll, null));
                        forgetReverse(id);
                        return null;
                    });
                }
                pending = collected;
            }
            BY_OWNER.computeIfPresent(this.owner, (key, sets) -> {
                sets.remove(this);
                return sets.isEmpty() ? null : sets;
            });
        }
        flush(pending);
    }

    public static void forget(UUID id, org.bukkit.entity.Player session) {
        Set<ItemDisplaySlots> slots = BY_PLAYER.get(id);
        if (slots != null) {
            for (ItemDisplaySlots value : new ArrayList<>(slots)) {
                value.viewers.computeIfPresent(id, (key, viewer) -> {
                    if (viewer.player().platformPlayer() != session) {
                        return viewer;
                    }
                    value.forgetReverse(id);
                    return null;
                });
            }
        }
    }

    public static void close(Plugin owner) {
        Set<ItemDisplaySlots> slots = BY_OWNER.remove(owner);
        if (slots != null) {
            for (ItemDisplaySlots value : new ArrayList<>(slots)) {
                value.deactivate();
            }
        }
    }
}
