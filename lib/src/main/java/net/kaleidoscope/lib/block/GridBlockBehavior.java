package net.kaleidoscope.lib.block;

import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;

public abstract class GridBlockBehavior extends BukkitBlockBehavior implements EntityBlock {
    private final GridMultiBlockStructure grid;
    private final Class<? extends GridBlockController> controller;

    protected GridBlockBehavior(BlockDefinition block, GridMultiBlockStructure grid, Class<? extends GridBlockController> controller) {
        super(block);
        this.grid = grid;
        this.controller = controller;
    }

    @Override public void initControllerId(int id) { }

    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return grid.base(StructureNeighbors.facing(state, context.getHorizontalDirection()));
    }

    @Override public Object updateShape(Object block, Object[] args) {
        if (DirectionUtils.fromNMSDirection(args[updateShape$direction]).axis().isVertical()
                || !LevelProxy.CLASS.isInstance(args[updateShape$level])) return args[0];
        var pos = LocationUtils.fromBlockPos(args[updateShape$blockPos]);
        var world = LevelProxy.INSTANCE.getWorld(args[updateShape$level]);
        var existing = BlockControllers.existing(world, pos, controller);
        if (existing != null) existing.requestValidation();
        return args[0];
    }
}
