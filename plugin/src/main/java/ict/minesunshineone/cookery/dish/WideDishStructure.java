package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.block.StructureEdits;
import net.kaleidoscope.lib.block.StructureNeighbors;
import net.kaleidoscope.lib.block.StructurePlacement;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Direction;
import org.bukkit.Location;

/** Both halves are edited on one owning region; the right half owns the loot. */
public final class WideDishStructure {
    private static final StructureEdits EDITING = new StructureEdits();
    interface Scope extends AutoCloseable { @Override void close(); }
    private WideDishStructure() { }
    public static boolean wide(ImmutableBlockState state) { return state != null && SourceDishBehavior.from(state) instanceof WideSourceDishBehavior; }
    public static int part(ImmutableBlockState state) { return state.get(state.<Integer>getProperty("position")); }
    public static Direction otherDirection(ImmutableBlockState state) {
        Direction facing = StructureNeighbors.facing(state);
        return part(state) == 1 ? facing.clockWise() : facing.counterClockWise();
    }
    public static Location other(Location at, ImmutableBlockState state) {
        return StructureNeighbors.offset(at, otherDirection(state), 1);
    }
    public static ImmutableBlockState otherState(ImmutableBlockState state) { return state.with(state.<Integer>getProperty("position"), 1 - part(state)); }
    public static Location anchor(Location at, ImmutableBlockState state) { return part(state) == 1 ? at : other(at, state); }
    public static boolean matches(ImmutableBlockState state, ImmutableBlockState other) {
        return wide(other) && state.owner() == other.owner() && part(state) != part(other)
                && StructureNeighbors.facing(state) == StructureNeighbors.facing(other);
    }
    public static boolean known(Location at) {
        return BlockControllers.stored(at);
    }
    public static boolean complete(Location at, ImmutableBlockState state) {
        Location other = other(at, state);
        return known(at) && known(other) && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == state
                && CraftEngineBlocks.getCustomBlockState(other.getBlock()) == otherState(state);
    }
    static Scope edit(Location anchor) {
        return EDITING.enter(anchor)::close;
    }
    static boolean editing(Location at, ImmutableBlockState state) {
        return EDITING.contains(anchor(at, state));
    }
    private static boolean is(Location at, ImmutableBlockState expected) {
        return known(at) && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == expected && (expected != null || at.getBlock().getType().isAir());
    }
    private static boolean write(Location at, ImmutableBlockState next) { return next == null ? CraftEngineBlocks.remove(at.getBlock()) : CraftEngineBlocks.place(at, next, false); }
    public static boolean change(Location at, ImmutableBlockState old, ImmutableBlockState next) {
        if (part(old) != 1 || !complete(at, old)) return false;
        // Change the non-loot half first. Removing the dish uses the same conditional rollback as placement.
        Location[] targets = {other(at, old), at};
        ImmutableBlockState[] before = {otherState(old), old};
        ImmutableBlockState[] after = {next == null ? null : otherState(next), next};
        try (Scope ignored = edit(at)) {
            StructurePlacement.ordered(2, i -> is(targets[i], before[i]), i -> write(targets[i], after[i]),
                    i -> is(targets[i], after[i]), i -> CraftEngineBlocks.place(targets[i], before[i], false));
            return true;
        } catch (StructurePlacement.Rejected rejected) {
            return false;
        }
    }
}
