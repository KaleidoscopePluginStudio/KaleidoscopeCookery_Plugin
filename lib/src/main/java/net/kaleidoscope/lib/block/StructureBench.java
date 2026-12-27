package net.kaleidoscope.lib.block;

import java.util.List;
import java.util.function.BiPredicate;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.entity.SeatBlockEntityController;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** The stored position is ordered by world axis, independent of the direction of the seat. */
public final class StructureBench {
    private StructureBench() { }

    public static ImmutableBlockState connected(Location at, ImmutableBlockState state, boolean alongX,
                                                BiPredicate<Location, ImmutableBlockState> compatible) {
        Direction positive = alongX ? Direction.EAST : Direction.SOUTH;
        var sides = List.of(StructureNeighbors.offset(at, positive, -1), StructureNeighbors.offset(at, positive, 1));
        var joins = StructureNeighbors.snapshot(sides, BlockControllers::owned, target -> {
            var other = CraftEngineBlocks.getCustomBlockState(target.getBlock());
            return other != null && other.owner() == state.owner() && compatible.test(target, other);
        });
        return joins == null ? null : state.with(state.<Integer>getProperty("position"),
                StructureNeighbors.position(joins.getFirst(), joins.getLast()));
    }

    /** Do not defer mounting: the protection hook can teleport the player or replace the seat. */
    public static InteractionResult sit(UseOnContext context, BlockDefinition definition, InteractionResult unavailable) {
        var player = context.getPlayer();
        var actor = (Player) player.platformPlayer();
        var at = StructurePlacement.clicked(context);
        if (!local(actor, at)) return InteractionResult.FAIL;
        var before = actor.getLocation();
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, at.clone())
                || !local(actor, at) || actor.getLocation().distanceSquared(before) != 0) return InteractionResult.FAIL;
        var live = CraftEngineBlocks.getCustomBlockState(at.getBlock());
        if (live == null || live.owner().value() != definition) return InteractionResult.FAIL;
        var seat = BlockControllers.interactive(at, SeatBlockEntityController.class);
        if (seat == null || !seat.spawnSeat(player)) return unavailable;
        var mount = actor.getVehicle();
        if (mount != null && Bukkit.isOwnedByCurrentRegion(mount)) {
            mount.getPersistentDataContainer().set(BenchExitListener.ORIGIN, org.bukkit.persistence.PersistentDataType.INTEGER_ARRAY,
                    new int[]{at.getBlockX(), at.getBlockY(), at.getBlockZ()});
        }
        player.swingHand(context.getHand());
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private static boolean local(Player actor, Location at) {
        return Bukkit.isOwnedByCurrentRegion(actor) && BlockControllers.owned(at) && actor.getWorld() == at.getWorld()
                && actor.isValid() && !actor.isDead() && actor.getGameMode() != GameMode.SPECTATOR;
    }
}
