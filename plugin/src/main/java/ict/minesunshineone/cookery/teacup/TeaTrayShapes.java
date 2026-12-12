package ict.minesunshineone.cookery.teacup;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import org.bukkit.event.*;
import java.util.*;

/** Source food collision/selection is fixed; no block ticker is needed. */
public final class TeaTrayShapes implements BlockShape, Listener, AutoCloseable {
    private record Binding(BlockShape original, BlockShape installed, List<Object> states) { }
    private final Map<DelegatingBlock, Binding> bindings = new IdentityHashMap<>();
    private final Object shape = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(1d/16, 0, 1d/16, 15d/16, 2d/16, 15d/16));
    @EventHandler public void reload(CraftEngineReloadEvent event) {
        bind();
    }

    public void bind() {
        close();
        for (var block : CraftEngineBlocks.loadedBlocks().values()) {
            BlockShape installed = ict.minesunshineone.cookery.dish.SourceDishBehavior.from(block.defaultState());
            if (installed == null && TeaTrayBehavior.from(block.defaultState()) != null) installed = this;
            if (installed == null) installed = block.defaultState().behavior().getFirst(ict.minesunshineone.cookery.crop.TeaTreeBehavior.class);
            if (installed == null) installed = block.defaultState().behavior().getFirst(ict.minesunshineone.cookery.dish.SourceMilkTeaBehavior.class);
            if (installed == null) installed = block.defaultState().behavior().getFirst(ict.minesunshineone.cookery.bench.LongBenchBehavior.class);
            if (installed == null) installed = block.defaultState().behavior().getFirst(ict.minesunshineone.cookery.oaktable.OakTableBehavior.class);
            if (installed == null) installed = block.defaultState().behavior().getFirst(ict.minesunshineone.cookery.teabanner.TeaBannerBehavior.class);
            if (installed == null) installed = block.defaultState().behavior().getFirst(ict.minesunshineone.cookery.bambootray.BambooTrayBehavior.class);
            if (installed == null) continue;
            BlockShape selected = installed;
            for (var state : block.getPossibleStates(new CompoundTag())) {
                Object raw = state.customBlockState().minecraftState(); Object owner = BlockStateUtils.getBlockOwner(raw);
                if (!(owner instanceof DelegatingBlock delegate)) throw new IllegalStateException("Source block cannot delegate its shape");
                bindings.computeIfAbsent(delegate, ignored -> new Binding(delegate.shapeDelegate().value(), selected, new ArrayList<>())).states.add(raw);
                delegate.shapeDelegate().bindValue(selected); BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.initCache(raw);
            }
        }
    }
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return shape; }
    @Override public void close() {
        bindings.forEach((block, binding) -> {
            if (block.shapeDelegate().value() != binding.installed) return;
            block.shapeDelegate().bindValue(binding.original); binding.states.forEach(state -> BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.initCache(state));
        }); bindings.clear();
    }
}
