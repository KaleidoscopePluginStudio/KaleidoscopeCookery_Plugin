package net.kaleidoscope.lib.block;

import net.momirealms.craftengine.bukkit.block.behavior.AbstractCanSurviveBlockBehavior;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.proxy.minecraft.core.DirectionProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.VoxelShapeProxy;

/** A serving needs contact at its base, not a particular material, block name or click direction. */
public abstract class TabletopBehavior extends AbstractCanSurviveBlockBehavior {
    protected TabletopBehavior(BlockDefinition definition) { super(definition, 1); }

    @Override public void onPlace(Object block, Object[] args) { } // Placement already checked the base.

    @Override public Object updateShape(Object block, Object[] args) {
        return args[updateShape$direction] == DirectionProxy.DOWN ? super.updateShape(block, args) : args[0];
    }

    @Override protected boolean canSurvive(Object block, Object state, Object level, Object pos) {
        return supported(state, level, pos);
    }

    public static boolean supported(Object state, Object level, Object pos) {
        Object below = LocationUtils.below(pos);
        Object base = BlockGetterProxy.INSTANCE.getBlockState(level, below);
        var states = BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE;
        var shapes = VoxelShapeProxy.INSTANCE;
        var a = AABBProxy.INSTANCE;
        Object support = states.getBlockSupportShape(base, level, below);
        if (shapes.isEmpty(support)) return false;
        var feet = shapes.toAabbs(states.getBlockSupportShape(state, level, pos));
        for (Object top : shapes.toAabbs(support)) {
            if (a.getMaxY(top) < 1 || a.getMinY(top) >= 1) continue;
            for (Object foot : feet) {
                if (a.getMinY(foot) == 0 && a.getMaxX(foot) > a.getMinX(top) && a.getMinX(foot) < a.getMaxX(top)
                        && a.getMaxZ(foot) > a.getMinZ(top) && a.getMinZ(foot) < a.getMaxZ(top)) return true;
            }
        }
        return false;
    }
}
