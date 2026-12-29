package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.BlockShape;
import net.momirealms.craftengine.core.block.DelegatingBlock;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

/**
 * Per-state VoxelShape delegate computed on CraftEngine reload and served from an identity map.
 */
public final class StateBlockShape implements BlockShape, Listener, AutoCloseable {
    private record Binding(BlockShape original, List<Object> states) { }

    private final Map<DelegatingBlock, Binding> bindings = new IdentityHashMap<>();
    private volatile Map<Object, Object> shapes = Map.of();
    private final Key id;
    private final Function<ImmutableBlockState, double[][]> boxes;
    private final boolean collision;
    private final boolean keepCarrier;
    private volatile Map<Object, BlockShape> carriers = Map.of();
    private final Object empty = shape(new double[] {0, 0, 0, 0, 0, 0});

    public StateBlockShape(String id, Function<ImmutableBlockState, double[][]> boxes, boolean collision) {
        this(id, boxes, collision, false);
    }

    /** Replace the selection outline, leaving stock clients and the server on CE's physical shape. */
    public static StateBlockShape outlineOnly(String id, double[][] outline) {
        return outlineOnly(id, state -> outline);
    }

    public static StateBlockShape outlineOnly(String id, Function<ImmutableBlockState, double[][]> outline) {
        return new StateBlockShape(id, outline, false, true);
    }

    private StateBlockShape(String id, Function<ImmutableBlockState, double[][]> boxes, boolean collision, boolean keepCarrier) {
        this.keepCarrier = keepCarrier;
        this.id = Key.of(id);
        this.boxes = boxes;
        this.collision = collision;
    }

    private static Object shape(double[] b) {
        return ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(
                b[0] / 16.0, b[1] / 16.0, b[2] / 16.0,
                b[3] / 16.0, b[4] / 16.0, b[5] / 16.0));
    }

    @EventHandler
    public void reload(CraftEngineReloadEvent event) {
        bind();
    }

    public void bind() {
        close();
        BlockDefinition definition = CraftEngineBlocks.byId(this.id);
        if (definition == null) {
            return;
        }
        Map<Object, Object> next = new IdentityHashMap<>();
        for (ImmutableBlockState state : definition.getPossibleStates(new CompoundTag())) {
            Object raw = state.customBlockState().minecraftState();
            DelegatingBlock owner = (DelegatingBlock) BlockStateUtils.getBlockOwner(raw);
            this.bindings.computeIfAbsent(owner, ignored -> new Binding(owner.shapeDelegate().value(), new ArrayList<>()))
                    .states().add(raw);
            Object built = Arrays.stream(this.boxes.apply(state))
                    .map(StateBlockShape::shape)
                    .reduce(ShapesProxy.INSTANCE::or)
                    .orElse(this.empty);
            next.put(raw, built);
        }
        if (this.keepCarrier) {
            var originals = new IdentityHashMap<Object, BlockShape>();
            this.bindings.forEach((owner, binding) -> originals.put(owner, binding.original()));
            this.carriers = Collections.unmodifiableMap(originals);
        }
        this.shapes = Collections.unmodifiableMap(next);
        this.bindings.forEach((block, binding) -> {
            block.shapeDelegate().bindValue(this);
            binding.states().forEach(ShapeStateCache::rebuildGeometry);
        });
    }

    @Override
    public Object getShape(Object block, Object state, Object world, Object pos, Object context) {
        return this.shapes.getOrDefault(state, this.empty);
    }

    @Override
    public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) {
        if (this.keepCarrier) {
            BlockShape original = carriers.get(block);
            return original == null ? this.empty : original.getCollisionShape(block, state, world, pos, context);
        }
        return this.collision ? getShape(block, state, world, pos, context) : this.empty;
    }

    @Override
    public Object getSupportShape(Object block, Object state, Object world, Object pos) {
        if (this.keepCarrier) {
            BlockShape original = carriers.get(block);
            return original == null ? this.empty : original.getSupportShape(block, state, world, pos);
        }
        return getCollisionShape(block, state, world, pos, null);
    }

    @Override
    public void close() {
        this.bindings.forEach((block, binding) -> {
            if (block.shapeDelegate().value() != this) {
                return;
            }
            block.shapeDelegate().bindValue(binding.original());
            binding.states().forEach(ShapeStateCache::rebuildGeometry);
        });
        this.bindings.clear();
        this.shapes = Map.of();
        this.carriers = Map.of();
    }
}
