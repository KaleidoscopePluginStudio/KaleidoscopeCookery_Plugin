package ict.minesunshineone.cookery.bench;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.block.entity.SeatBlockEntityController;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.BlockShape;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;

/** The two original axes and connection rules, with CE owning the single transient seat. */
public final class LongBenchBehavior extends BukkitBlockBehavior implements EntityBlock, BlockShape {
    public static final Key TYPE = Key.of("kaleidoscopecookery:long_bench");
    private final Object eastWest = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, 0, 3d / 16, 1, .5, 13d / 16));
    private final Object northSouth = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(3d / 16, 0, 0, 13d / 16, .5, 1));
    private int controllerId;

    public LongBenchBehavior(BlockDefinition block) { super(block); }

    @Override public void initControllerId(int id) { controllerId = id; }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new LongBenchController(entity, this); }

    private static boolean axisX(ImmutableBlockState state) {
        return state.get(state.<Direction>getProperty("facing")).axis() == Direction.Axis.Z;
    }

    static int position(boolean negative, boolean positive) {
        return negative ? positive ? 2 : 1 : positive ? 3 : 0;
    }

    private int neighbor(Location location, boolean x) {
        if (!location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return -1;
        if (!Bukkit.isOwnedByCurrentRegion(location)) return -1;
        var match = CraftEngineBlocks.getCustomBlockState(location.getBlock());
        return match != null && match.owner().value() == blockDefinition && axisX(match) == x ? 1 : 0;
    }

    ImmutableBlockState connected(Location here, ImmutableBlockState state) {
        boolean x = axisX(state);
        int dx = x ? 1 : 0, dz = x ? 0 : 1;
        int negative = neighbor(here.clone().add(-dx, 0, -dz), x), positive = neighbor(here.clone().add(dx, 0, dz), x);
        if (negative < 0 || positive < 0) return null;
        return state.with(state.<Integer>getProperty("position"), position(negative == 1, positive == 1));
    }

    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        Direction facing = context.getHorizontalDirection().axis() == Direction.Axis.Z ? Direction.SOUTH : Direction.EAST;
        state = state.with(state.<Direction>getProperty("facing"), facing).with(state.<Integer>getProperty("position"),0);
        var p = context.getClickedPos();
        var next = connected(new Location((World) context.getLevel().platformWorld(),p.x(),p.y(),p.z()), state);
        return next == null ? state : next;
    }

    @Override public Object updateShape(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (state == null || state.owner().value() != blockDefinition) return args[0];
        var changed = DirectionUtils.fromNMSDirection(args[updateShape$direction]).axis();
        if (changed != (axisX(state) ? Direction.Axis.X : Direction.Axis.Z)) return args[0];
        var p = LocationUtils.fromBlockPos(args[updateShape$blockPos]);
        var here = new Location(LevelProxy.INSTANCE.getWorld(args[updateShape$level]),p.x(),p.y(),p.z());
        if (!Bukkit.isOwnedByCurrentRegion(here)) return args[0];
        var next = connected(here,state);
        if (next != null) return next.customBlockState().minecraftState();
        var entity = BukkitAdaptor.adapt(here.getWorld()).storageWorld().getBlockEntityAtIfLoaded(p);
        if (entity != null) {
            var controller = entity.controller.get(LongBenchController.class,controllerId);
            if (controller != null) controller.retry();
        }
        return args[0];
    }

    @Override public InteractionResult useWithoutItem(UseOnContext context, ImmutableBlockState state) {
        var player = context.getPlayer();
        if (player == null || player.isSecondaryUseActive() || context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.FAIL;
        var actor = (org.bukkit.entity.Player) player.platformPlayer();
        var p = context.getClickedPos();
        var here = new Location((World) context.getLevel().platformWorld(),p.x(),p.y(),p.z());
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(here) || actor.getGameMode() == GameMode.SPECTATOR) return InteractionResult.FAIL;
        var before = actor.getLocation();
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,here)) return InteractionResult.FAIL;
        if (!Bukkit.isOwnedByCurrentRegion(actor) || actor.getWorld()!=here.getWorld() || actor.getLocation().distanceSquared(before)!=0
                || actor.getGameMode()==GameMode.SPECTATOR) return InteractionResult.FAIL;
        var live = CraftEngineBlocks.getCustomBlockState(here.getBlock());
        if (live == null || live.owner().value()!=blockDefinition) return InteractionResult.FAIL;
        var entity = context.getLevel().storageWorld().getBlockEntityAtIfLoaded(p);
        var seat = entity == null ? null : entity.controller.get(SeatBlockEntityController.class,0);
        if (seat == null || !seat.spawnSeat(player)) return InteractionResult.FAIL;
        player.swingHand(context.getHand());
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private Object sourceShape(Object raw) {
        var state = BlockStateUtils.getOptionalCustomBlockState(raw).orElse(null);
        return state == null || axisX(state) ? eastWest : northSouth;
    }
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return sourceShape(state); }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return sourceShape(state); }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return sourceShape(state); }
}
