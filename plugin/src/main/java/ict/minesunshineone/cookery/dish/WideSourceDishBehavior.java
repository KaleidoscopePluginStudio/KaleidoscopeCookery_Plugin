package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.cookery.util.InteractGuard;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.*;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class WideSourceDishBehavior extends SourceDishBehavior implements EntityBlock {
    WideSourceDishBehavior(BlockDefinition block, ConfigSection section) { super(block, section); }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new WideDishController(entity); }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return super.updateStateForPlacement(context, state).with(state.<Integer>getProperty("position"), 1);
    }
    @Override protected boolean structureReady(Location at, ImmutableBlockState state) { return WideDishStructure.complete(at, state); }
    @Override protected boolean canInteract(UseOnContext context, Location at, ImmutableBlockState state) {
        return super.canInteract(context, at, state) && InteractGuard.canInteract((Player) context.getPlayer().platformPlayer(), WideDishStructure.other(at, state));
    }
    @Override protected boolean canBreak(UseOnContext context, Location at, ImmutableBlockState state) {
        Location other = WideDishStructure.other(at, state);
        return super.canBreak(context, at, state) && InteractGuard.canBreak(context.getPlayer(), context.getLevel(), other.getBlockX(), other.getBlockY(), other.getBlockZ());
    }
    @Override protected boolean change(Location at, ImmutableBlockState old, ImmutableBlockState next) {
        int quality = SourceDishController.qualityAt(at);
        if (!WideDishStructure.change(at, old, next)) {
            return false;
        }
        SourceDishController.writeQuality(at, quality);
        SourceDishController.writeQuality(WideDishStructure.other(at, next), quality);
        return true;
    }
    @Override protected boolean remove(Location at, ImmutableBlockState old) { return WideDishStructure.change(at, old, null); }
    @Override public InteractionResult useWithoutItem(UseOnContext context, ImmutableBlockState state) {
        var pos = context.getClickedPos(); Location at = new Location((org.bukkit.World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
        if (!WideDishStructure.complete(at, state)) return InteractionResult.FAIL;
        if (WideDishStructure.part(state) == 0) {
            Location anchor = WideDishStructure.other(at, state); var target = new BlockPos(anchor.getBlockX(), anchor.getBlockY(), anchor.getBlockZ());
            context = new UseOnContext(context.getPlayer(), context.getHand(), new BlockHitResult(new Vec3d(anchor.getX()+.5, anchor.getY()+.1, anchor.getZ()+.5), context.getClickedFace(), target, false));
            state = WideDishStructure.otherState(state);
        }
        return super.useWithoutItem(context, state);
    }
    @Override public Object updateShape(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (!WideDishStructure.wide(state)) return args[0];
        Direction side = DirectionUtils.fromNMSDirection(args[updateShape$direction]);
        if (side != Direction.DOWN && side != WideDishStructure.otherDirection(state)) return args[0];
        var pos = LocationUtils.fromBlockPos(args[updateShape$blockPos]); Location at = new Location(LevelProxy.INSTANCE.getWorld(args[updateShape$level]), pos.x(), pos.y(), pos.z());
        if (WideDishStructure.editing(at, state)) return args[0];
        if (side == Direction.DOWN) { WideDishController.request(at); return args[0]; }
        if (!WideDishStructure.known(at) || !WideDishStructure.known(WideDishStructure.other(at, state))) { WideDishController.request(at); return args[0]; }
        var other = BlockStateUtils.getOptionalCustomBlockState(args[updateShape$neighborState]).orElse(null);
        if (!WideDishStructure.matches(state, other)) return BlockStateUtils.blockDataToBlockState(org.bukkit.Material.AIR.createBlockData());
        return state.with(state.<Integer>getProperty("bites"), other.get(other.<Integer>getProperty("bites"))).customBlockState().minecraftState();
    }
    @Override public Object playerWillDestroy(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[2]).orElse(null);
        if (WideDishStructure.wide(state) && WideDishStructure.part(state) == 0) {
            var pos = LocationUtils.fromBlockPos(args[1]); Location at = new Location(LevelProxy.INSTANCE.getWorld(args[0]), pos.x(), pos.y(), pos.z());
            if (WideDishBreaks.suppress((Player) EntityProxy.INSTANCE.getBukkitEntity(args[3]), at, state) && WideDishStructure.complete(at, state)) try (var ignored = WideDishStructure.edit(WideDishStructure.other(at, state))) {
                CraftEngineBlocks.remove(WideDishStructure.other(at, state).getBlock());
            }
        }
        return super.playerWillDestroy(block, args);
    }
}
