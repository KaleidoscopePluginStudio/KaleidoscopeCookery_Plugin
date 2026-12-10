package ict.minesunshineone.cookery.oaktable;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.Location;

/** Kitchen's four real CE parts share one tabletop, with the original selection and collision. */
public final class OakTableBehavior extends BukkitBlockBehavior implements EntityBlock, BlockShape {
    private final Object selection = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, 0, 0, 1, 1, 1));
    private final Object collision = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, .75, 0, 1, 1, 1));

    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return selection; }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return collision; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return collision; }
    private final KaleidoscopeCookeryPlugin plugin;
    public OakTableBehavior(BlockDefinition block, KaleidoscopeCookeryPlugin plugin) { super(block); this.plugin = plugin; }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new OakTableController(entity, plugin); }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return state.with(state.<Direction>getProperty("facing"), context.getHorizontalDirection()).with(state.<String>getProperty("part"), "right_bottom");
    }
    @Override public Object updateShape(Object block, Object[] args) {
        if (DirectionUtils.fromNMSDirection(args[updateShape$direction]).axis() == Direction.Axis.Y) return args[0];
        var pos = LocationUtils.fromBlockPos(args[updateShape$blockPos]);
        var world = LevelProxy.INSTANCE.getWorld(args[updateShape$level]);
        if (!OakTableStructure.known(new Location(world, pos.x(), pos.y(), pos.z()))) return args[0];
        var entity = BukkitAdaptor.adapt(world).storageWorld().getBlockEntityAtIfLoaded(pos);
        if (entity != null) { var controller = entity.controller.get(OakTableController.class, 0); if (controller != null) controller.requestValidation(); }
        return args[0];
    }
}
