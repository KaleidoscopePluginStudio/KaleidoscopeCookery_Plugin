package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Location;

/** Geometry only; callers choose local block reads or published cross-region views. */
public final class StructureNeighbors {
    public static final List<Direction> HORIZONTAL = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);

    private StructureNeighbors() { }

    public static Direction facing(ImmutableBlockState state) {
        return state.get(state.<Direction>getProperty("facing"));
    }

    public static ImmutableBlockState facing(ImmutableBlockState state, Direction facing) {
        return state.with(state.<Direction>getProperty("facing"), facing);
    }

    public static Location offset(Location at, Direction direction, int count) {
        return at.clone().add(direction.stepX() * count, direction.stepY() * count, direction.stepZ() * count);
    }

    /** Clockwise first, matching the viewer's left when looking at the front of a block. */
    public static List<Direction> sides(Direction facing) {
        return List.of(facing.clockWise(), facing.counterClockWise());
    }

    public static void adjacentChunks(BlockPos origin, Consumer<BlockPos> subscribe) {
        for (Direction side : HORIZONTAL) {
            BlockPos target = origin.relative(side);
            if ((target.x() >> 4) != (origin.x() >> 4) || (target.z() >> 4) != (origin.z() >> 4)) {
                subscribe.accept(target);
            }
        }
    }

    /** Null list = unavailable; a null entry is a known, empty cell. Never publish a partial read. */
    public static <P, T> List<T> snapshot(List<P> positions, Predicate<P> ready, Function<P, T> read) {
        for (P pos : positions) if (!ready.test(pos)) return null;
        List<T> result = new ArrayList<>(positions.size());
        for (P pos : positions) {
            if (!result.isEmpty() && !ready.test(pos)) return null;
            result.add(read.apply(pos));
        }
        for (P pos : positions) if (!ready.test(pos)) return null;
        return result;
    }

    public static int position(boolean negative, boolean positive) {
        return negative ? positive ? 2 : 1 : positive ? 3 : 0;
    }
}
