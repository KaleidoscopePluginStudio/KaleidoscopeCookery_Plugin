package ict.minesunshineone.cookery.teacup;

import ict.minesunshineone.cookery.bambootray.BambooTrayBehavior;
import ict.minesunshineone.cookery.bench.LongBenchBehavior;
import ict.minesunshineone.cookery.crop.TeaTreeBehavior;
import ict.minesunshineone.cookery.dish.SourceDishBehavior;
import ict.minesunshineone.cookery.dish.SourceMilkTeaBehavior;
import ict.minesunshineone.cookery.oaktable.OakTableBehavior;
import ict.minesunshineone.cookery.teabanner.TeaBannerBehavior;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.kaleidoscope.cookery.block.behavior.CandiedSkewerBlockBehavior;
import net.kaleidoscope.cookery.block.behavior.LanternString;
import net.kaleidoscope.cookery.block.behavior.TableBehavior;
import net.kaleidoscope.lib.block.ShapeStateCache;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.BlockShape;
import net.momirealms.craftengine.core.block.DelegatingBlock;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

/** Bind Cookery-owned shape delegates only; CE otherwise uses the vanilla carrier. */
public final class TeaTrayShapes implements BlockShape, Listener, AutoCloseable {
    // The same list opts these delegates into client prediction. Wide dishes inherit SourceDishBehavior.
    public static final List<Class<? extends BlockShape>> STATE_SHAPES = List.of(
            SourceDishBehavior.class, SourceMilkTeaBehavior.class, TeaTreeBehavior.class,
            LongBenchBehavior.class, OakTableBehavior.class, BambooTrayBehavior.class,
            CandiedSkewerBlockBehavior.class, LanternString.class, TableBehavior.class, TeaBannerBehavior.class);

    private record Binding(BlockShape original, BlockShape installed, List<Object> states) { }

    private final Map<DelegatingBlock, Binding> bindings = new IdentityHashMap<>();
    private final Object shape = ShapesProxy.INSTANCE.create(
            AABBProxy.INSTANCE.newInstance(1d / 16, 0, 1d / 16, 15d / 16, 2d / 16, 15d / 16));

    @EventHandler
    public void reload(CraftEngineReloadEvent event) {
        bind();
    }

    public void bind() {
        synchronized (this.bindings) {
            closeLocked();
            for (BlockDefinition block : CraftEngineBlocks.loadedBlocks().values()) {
                BlockShape selected = delegateFor(block.defaultState());
                if (selected == null) continue;
                for (ImmutableBlockState state : block.getPossibleStates(new CompoundTag())) {
                    Object raw = state.customBlockState().minecraftState();
                    Object owner = BlockStateUtils.getBlockOwner(raw);
                    if (!(owner instanceof DelegatingBlock delegate)) {
                        throw new IllegalStateException("Source block cannot delegate its shape");
                    }
                    Binding binding = this.bindings.computeIfAbsent(delegate,
                            ignored -> new Binding(delegate.shapeDelegate().value(), selected, new ArrayList<>()));
                    binding.states.add(raw);
                    delegate.shapeDelegate().bindValue(binding.installed);
                    ShapeStateCache.rebuildGeometry(raw);
                }
            }
        }
    }

    private BlockShape delegateFor(ImmutableBlockState state) {
        if (TeaTrayBehavior.from(state) != null) return this;
        for (var type : STATE_SHAPES) {
            BlockShape shape = state.behavior().getFirst(type);
            if (shape != null) return shape;
        }
        return null;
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
        synchronized (this.bindings) {
            closeLocked();
        }
    }

    private void closeLocked() {
        this.bindings.forEach((block, binding) -> {
            if (block.shapeDelegate().value() != binding.installed) {
                return;
            }
            block.shapeDelegate().bindValue(binding.original);
            for (Object state : binding.states) {
                ShapeStateCache.rebuildGeometry(state);
            }
        });
        this.bindings.clear();
    }
}
