package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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
 * Server-side VoxelShape delegate for fixed-shape custom blocks.
 */
public class FixedBlockShape implements BlockShape, Listener, AutoCloseable {
    private record Binding(BlockShape original, List<Object> states) { }

    private final Map<DelegatingBlock, Binding> bindings = new IdentityHashMap<>();
    private final Key id;
    private final Object shape;

    protected FixedBlockShape(String id, double[][] boxes) {
        this.id = Key.of(id);
        this.shape = Arrays.stream(boxes)
                .map(box -> ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(
                        box[0] / 16.0, box[1] / 16.0, box[2] / 16.0,
                        box[3] / 16.0, box[4] / 16.0, box[5] / 16.0)))
                .reduce((first, second) -> ShapesProxy.INSTANCE.or(first, second))
                .orElseThrow();
    }

    @EventHandler
    public void reload(CraftEngineReloadEvent event) {
        bind();
    }

    public void bind() {
        close();
        BlockDefinition block = CraftEngineBlocks.byId(this.id);
        if (block == null) {
            return;
        }
        for (ImmutableBlockState state : block.getPossibleStates(new CompoundTag())) {
            Object raw = state.customBlockState().minecraftState();
            Object owner = BlockStateUtils.getBlockOwner(raw);
            if (!(owner instanceof DelegatingBlock delegate)) {
                throw new IllegalStateException("CE block cannot delegate its shape: " + this.id);
            }
            this.bindings.computeIfAbsent(delegate, ignored -> new Binding(delegate.shapeDelegate().value(), new ArrayList<>()))
                    .states().add(raw);
            delegate.shapeDelegate().bindValue(this);
            ShapeStateCache.rebuildGeometry(raw);
        }
    }

    @Override
    public Object getShape(Object block, Object state, Object world, Object pos, Object context) {
        return this.shape;
    }

    @Override
    public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) {
        return this.shape;
    }

    @Override
    public Object getSupportShape(Object block, Object state, Object world, Object pos) {
        return this.shape;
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
    }
}
