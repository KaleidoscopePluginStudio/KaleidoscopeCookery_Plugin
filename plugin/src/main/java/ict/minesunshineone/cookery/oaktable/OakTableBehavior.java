package ict.minesunshineone.cookery.oaktable;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.block.GridBlockBehavior;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;

/** Kitchen's four real CE parts share one tabletop, with the original selection and collision. */
public final class OakTableBehavior extends GridBlockBehavior implements BlockShape {
    private final Object selection = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, 0, 0, 1, 1, 1));
    private final Object collision = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, .75, 0, 1, 1, 1));

    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return selection; }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return collision; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return collision; }
    private final KaleidoscopeCookeryPlugin plugin;
    public OakTableBehavior(BlockDefinition block, KaleidoscopeCookeryPlugin plugin) { super(block, OakTableStructure.delegate(), OakTableController.class); this.plugin = plugin; }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new OakTableController(entity, plugin); }
}
