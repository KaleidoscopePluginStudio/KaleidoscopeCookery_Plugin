package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.logging.Logger;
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
record ShapePalette(Map<BlockStateWrapper, Binding> ids, List<Selector> selectors, List<ShapeWire.Definition> definitions) implements Predicate<ImmutableBlockState> {
    static final ShapePalette EMPTY = new ShapePalette(Map.of(), List.of(), List.of());

    // CE re-creates ImmutableBlockState on reload; loaded section palettes may keep old instances.
    // BlockRegistryMirror retains its internal wrappers for the process lifetime. Never key by the
    // projected vanilla state (many unrelated blocks share one) or expose internal IDs on the wire.
    record Binding(Key owner, int id) { }
    private record Selector(Key owner, ClientShapes.Variants variants, Map<Object, Integer> ids,
                            AtomicBoolean warned) { }

    int resolve(int id, BlockEntity entity) {
        var selector = selectors.get(-id - 1);
        if (entity == null || !entity.blockState.owner().matchesKey(selector.owner)) return 0;
        try {
            return selector.ids.getOrDefault(selector.variants.current(entity), 0);
        } catch (RuntimeException | LinkageError failure) {
            // A single unavailable controller must not stop this player's entire stream.
            if (selector.warned.compareAndSet(false, true)) {
                org.bukkit.Bukkit.getLogger().warning("Cannot predict " + selector.owner + ": " + failure);
            }
            return 0;
        }
    }

    int id(ImmutableBlockState state) {
        if (state == null || state.isEmpty() || state.customBlockState() == null) return 0;
        Binding value = ids.get(state.customBlockState());
        return value != null && state.owner().matchesKey(value.owner) ? value.id : 0;
    }

    @Override public boolean test(ImmutableBlockState state) { return id(state) != 0; }

    static ShapePalette build(Predicate<ImmutableBlockState> include, Logger logger) {
        var definitions = new LinkedHashMap<ShapeWire.Definition, Integer>();
        var states = new IdentityHashMap<BlockStateWrapper, Binding>();
        var selectors = new ArrayList<Selector>();
        for (var block : CraftEngineBlocks.loadedBlocks().values()) {
            if (!include.test(block.defaultState())) continue;
            int skipped = 0;
            for (var state : block.variantProvider().states()) {
                try {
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
                            choices.put(shape, index(definitions, carrier, shape, variants.collision(state, shape)));
                        }
                        selectors.add(new Selector(block.id(), variants, choices, new AtomicBoolean()));
                        id = -selectors.size();
                    } else {
                        var world = EmptyBlockGetterProxy.GETTER_INSTANCE;
                        var pos = BlockPosProxy.ZERO;
                        var context = CollisionContextProxy.INSTANCE.empty();
                        Object outline = delegate.getShape(owner, raw, world, pos, context);
                        Object collision = delegate.getCollisionShape(owner, raw, world, pos, context);
                        id = index(definitions, carrier, outline, collision);
                    }
                    if (states.putIfAbsent(state.customBlockState(), new Binding(block.id(), id)) != null) {
                        throw new IllegalStateException("Duplicate internal state for " + state);
                    }
                } catch (RuntimeException | LinkageError failure) {
                    // Optional prediction must not disable every other block on a malformed model.
                    if (skipped++ == 0) logger.warning("Skipping client shape for " + block.id() + ": " + failure);
                }
            }
        }
        return new ShapePalette(states, List.copyOf(selectors), List.copyOf(definitions.keySet()));
    }

    private static int index(Map<ShapeWire.Definition, Integer> definitions, String carrier, Object outline, Object collision) {
        var geometry = boxes(outline);
        var definition = new ShapeWire.Definition(carrier, geometry, collision == outline ? geometry : boxes(collision));
        return definitions.computeIfAbsent(definition, key -> {
            if (definitions.size() == 0xffff) throw new IllegalArgumentException("Exhausted internal shape IDs");
            return definitions.size() + 1;
        });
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
