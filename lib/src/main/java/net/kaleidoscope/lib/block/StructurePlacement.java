package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.level.CollisionGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.CollisionContextProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;

/** Complements CE's single-block placement. CE owns the anchor, events, item consumption and cancellation. */
public final class StructurePlacement {
    private StructurePlacement() { }

    // CE ignores the boolean returned by placeBlock. Catch this only at the outer place() boundary.
    public static final class Rejected extends RuntimeException { }
    public record Cell(Location at, ImmutableBlockState state) { }

    public static Location clicked(UseOnContext context) {
        return BlockControllers.location((World) context.getLevel().platformWorld(), context.getClickedPos());
    }

    public static boolean local(UseOnContext context) {
        World world = (World) context.getLevel().platformWorld();
        BlockPos clicked = context.getClickedPos();
        BlockPos adjacent = clicked.relative(context.getClickedFace());
        // BlockPlaceContext reads the hit before choosing the actual placement position.
        return BlockControllers.owned(world, clicked)
                && BlockControllers.ownedChunk(world, adjacent.x() >> 4, adjacent.z() >> 4);
    }

    public static boolean replaceable(BlockPlaceContext context, Location at) {
        return BlockControllers.owned(at) && context.getLevel().platformWorld() == at.getWorld()
                && at.getWorld().getWorldBorder().isInside(at)
                && context.getLevel().getBlock(BlockControllers.pos(at)).canBeReplaced(context);
    }

    public static boolean unobstructed(BlockPlaceContext context, Location at, ImmutableBlockState state) {
        return CollisionGetterProxy.INSTANCE.isUnobstructed(context.getLevel().minecraftWorld(),
                state.customBlockState().minecraftState(), LocationUtils.toBlockPos(BlockControllers.pos(at)),
                CollisionContextProxy.INSTANCE.empty());
    }

    public static boolean permitted(BlockPlaceContext context, Location target) {
        if (!BlockControllers.owned(target)) return false;
        if (context.getPlayer() == null) return true;
        Player actor = (Player) context.getPlayer().platformPlayer();
        return Bukkit.isOwnedByCurrentRegion(actor) && actor.getWorld() == target.getWorld()
                && BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.PLACE, target.clone())
                && Bukkit.isOwnedByCurrentRegion(actor) && actor.getWorld() == target.getWorld();
    }

    /** Run all protection callbacks before the final read-only footprint check. */
    public static boolean fits(BlockPlaceContext context, List<Location> targets) {
        for (Location at : targets) if (!permitted(context, at)) return false;
        for (Location at : targets) if (!replaceable(context, at)) return false;
        return true;
    }

    public static boolean pair(Cell anchor, Cell other, List<BlockState> revert, BooleanSupplier placeAnchor) {
        return commit(List.of(anchor, other), revert, placeAnchor, at -> { });
    }

    /** Anchor first. Snapshot all cells before writing; leave the snapshots with CE for late cancellation. */
    public static boolean commit(List<Cell> cells, List<BlockState> revert, BooleanSupplier placeAnchor,
                                 Consumer<Location> afterWrite) {
        List<BlockState> before = new ArrayList<>(cells.size());
        before.add(revert.getFirst());
        for (int i = 1; i < cells.size(); i++) {
            Location at = cells.get(i).at();
            if (!BlockControllers.owned(at)) throw new Rejected();
            before.add(at.getBlock().getState());
        }
        write(cells, before, i -> i == 0 ? placeAnchor.getAsBoolean()
                : CraftEngineBlocks.place(cells.get(i).at(), cells.get(i).state(), false), afterWrite);
        revert.addAll(before.subList(1, before.size()));
        return true;
    }

    /** For CE post-placement hooks: the anchor has already committed and is not in this list. */
    public static void parts(List<Cell> cells, IntPredicate writer) {
        List<BlockState> before = new ArrayList<>(cells.size());
        for (Cell cell : cells) {
            if (!BlockControllers.owned(cell.at())) throw new Rejected();
            before.add(cell.at().getBlock().getState());
        }
        write(cells, before, writer, at -> { });
    }

    private static void write(List<Cell> cells, List<BlockState> before, IntPredicate writer, Consumer<Location> afterWrite) {
        ordered(cells.size(), i -> {
            Location at = cells.get(i).at();
            return BlockControllers.owned(at) && before.get(i).getBlockData().equals(at.getBlock().getBlockData());
        }, i -> {
            if (!writer.test(i) || !matches(cells.get(i))) return false;
            afterWrite.accept(cells.get(i).at());
            return true;
        }, i -> matches(cells.get(i)), i -> before.get(i).update(true, false));
    }

    /**
     * Apply writes in caller-defined order. A writer may throw or return false after touching the target.
     * Recheck identity before every compensation, including the last attempted write.
     */
    public static void ordered(int count, IntPredicate unchanged, IntPredicate write, IntPredicate matches, IntPredicate restore) {
        int attempted = 0;
        try {
            for (int i = 0; i < count; i++) {
                if (!unchanged.test(i)) throw new Rejected();
                attempted++;
                if (!write.test(i)) throw new Rejected();
            }
            for (int i = 0; i < count; i++) if (!matches.test(i)) throw new Rejected();
        } catch (RuntimeException failure) {
            // Physics or callbacks may have replaced a cell. Never restore over a third-party write.
            for (int i = attempted - 1; i >= 0; i--) {
                try {
                    if (matches.test(i) && !restore.test(i)) {
                        throw new IllegalStateException("Failed to restore structure cell " + i);
                    }
                } catch (RuntimeException rollback) {
                    failure.addSuppressed(rollback);
                }
            }
            if (failure.getSuppressed().length != 0) throw new IllegalStateException("Structure rollback failed", failure);
            throw failure;
        }
    }

    private static boolean matches(Cell cell) {
        return BlockControllers.owned(cell.at()) && CraftEngineBlocks.getCustomBlockState(cell.at().getBlock()) == cell.state();
    }
}
