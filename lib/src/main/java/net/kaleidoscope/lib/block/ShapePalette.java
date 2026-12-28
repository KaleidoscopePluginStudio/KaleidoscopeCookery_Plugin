package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.BlockStateWrapper;
import net.momirealms.craftengine.core.block.DelegatingBlock;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.EmptyBlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.CollisionContextProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.VoxelShapeProxy;

/** Build the finite dictionary once, after all CE reload listeners have run. */
record ShapePalette(Map<BlockStateWrapper, Binding> ids, List<Selector> selectors, byte[] wire) implements Predicate<ImmutableBlockState> {
    static final ShapePalette EMPTY = new ShapePalette(Map.of(), List.of(), ShapeWire.dictionary(List.of()));

    // CE re-creates ImmutableBlockState on reload; loaded section palettes may keep old instances.
    // BlockRegistryMirror retains its internal wrappers for the process lifetime. Never key by the
    // projected vanilla state (many unrelated blocks share one) or expose internal IDs on the wire.
    record Binding(Key owner, int id) { }
    private record Selector(Key owner, ClientShapes.Variants variants, Map<Object, Integer> ids) { }

    int resolve(int id, BlockEntity entity) {
        var selector = selectors.get(-id - 1);
        if (entity == null || !entity.blockState.owner().matchesKey(selector.owner)) return 0;
        return selector.ids.getOrDefault(selector.variants.current(entity), 0);
    }

    int id(ImmutableBlockState state) {
        if (state == null || state.isEmpty() || state.customBlockState() == null) return 0;
        Binding value = ids.get(state.customBlockState());
        return value != null && state.owner().matchesKey(value.owner) ? value.id : 0;
    }

    @Override public boolean test(ImmutableBlockState state) { return id(state) != 0; }

    static ShapePalette build(List<Class<?>> types) {
        var definitions = new LinkedHashMap<ShapeWire.Definition, Integer>();
        var states = new IdentityHashMap<BlockStateWrapper, Binding>();
        var selectors = new ArrayList<Selector>();
        for (var block : CraftEngineBlocks.loadedBlocks().values()) {
            if (types.stream().noneMatch(t -> block.defaultState().behavior().getFirst(t) != null)) continue;
            for (var state : block.variantProvider().states()) {
                var raw = state.customBlockState().minecraftState();
                var owner = (DelegatingBlock) BlockStateUtils.getBlockOwner(raw);
                var delegate = owner.shapeDelegate().value();
                String carrier = state.visualBlockState().ownerId().asString();
                int id;
                var variants = delegate instanceof ClientShapes.Variants provider ? provider : null;
                var alternatives = variants == null ? List.of() : variants.shapes(state);
                if (!alternatives.isEmpty()) {
                    var choices = new IdentityHashMap<Object, Integer>();
                    for (var shape : alternatives) {
                        var geometry = boxes(shape);
                        var definition = new ShapeWire.Definition(carrier, geometry, geometry);
                        choices.put(shape, definitions.computeIfAbsent(definition, k -> definitions.size() + 1));
                    }
                    selectors.add(new Selector(block.id(), variants, choices));
                    id = -selectors.size();
                } else {
                    var world = EmptyBlockGetterProxy.GETTER_INSTANCE;
                    var pos = BlockPosProxy.ZERO;
                    var context = CollisionContextProxy.INSTANCE.empty();
                    var definition = new ShapeWire.Definition(carrier,
                            boxes(delegate.getShape(owner, raw, world, pos, context)),
                            boxes(delegate.getCollisionShape(owner, raw, world, pos, context)));
                    id = definitions.computeIfAbsent(definition, k -> definitions.size() + 1);
                }
                if (states.put(state.customBlockState(), new Binding(block.id(), id)) != null) {
                    throw new IllegalStateException("Duplicate internal state for " + state);
                }
            }
        }
        return new ShapePalette(states, List.copyOf(selectors), ShapeWire.dictionary(List.copyOf(definitions.keySet())));
    }

    private static List<ShapeWire.Box> boxes(Object shape) {
        var boxes = new ArrayList<ShapeWire.Box>();
        var a = AABBProxy.INSTANCE;
        for (Object b : VoxelShapeProxy.INSTANCE.toAabbs(shape)) {
            boxes.add(new ShapeWire.Box(unit(a.getMinX(b)), unit(a.getMinY(b)), unit(a.getMinZ(b)),
                    unit(a.getMaxX(b)), unit(a.getMaxY(b)), unit(a.getMaxZ(b))));
        }
        return boxes;
    }

    private static int unit(double n) {
        if (!Double.isFinite(n) || n < -1 || n > 2) throw new IllegalArgumentException("Unsupported shape coordinate: " + n);
        return (int)Math.round(n * 256);
    }
}
