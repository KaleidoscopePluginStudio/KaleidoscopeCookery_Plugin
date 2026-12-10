package ict.minesunshineone.cookery.dish;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Direction;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import java.util.*;

/** Both halves are edited on one owning region; the right half owns the loot. */
public final class WideDishStructure {
    private record Anchor(UUID world, int x, int y, int z) { }
    private static final ThreadLocal<Set<Anchor>> EDITING = new ThreadLocal<>();
    interface Scope extends AutoCloseable { @Override void close(); }
    private WideDishStructure() { }
    public static boolean wide(ImmutableBlockState state) { return state != null && SourceDishBehavior.from(state) instanceof WideSourceDishBehavior; }
    public static int part(ImmutableBlockState state) { return state.get(state.<Integer>getProperty("position")); }
    public static Direction otherDirection(ImmutableBlockState state) {
        Direction facing = state.get(state.<Direction>getProperty("facing"));
        return part(state) == 1 ? facing.clockWise() : facing.counterClockWise();
    }
    public static Location other(Location at, ImmutableBlockState state) {
        Direction direction = otherDirection(state); return at.clone().add(direction.stepX(), 0, direction.stepZ());
    }
    public static ImmutableBlockState otherState(ImmutableBlockState state) { return state.with(state.<Integer>getProperty("position"), 1 - part(state)); }
    public static Location anchor(Location at, ImmutableBlockState state) { return part(state) == 1 ? at : other(at, state); }
    public static boolean matches(ImmutableBlockState state, ImmutableBlockState other) {
        return wide(other) && state.owner() == other.owner() && part(state) != part(other)
                && state.get(state.<Direction>getProperty("facing")) == other.get(other.<Direction>getProperty("facing"));
    }
    public static boolean known(Location at) {
        return at.getBlockY() >= at.getWorld().getMinHeight() && at.getBlockY() < at.getWorld().getMaxHeight()
                && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4) && Bukkit.isOwnedByCurrentRegion(at)
                && BukkitAdaptor.adapt(at.getWorld()).storageWorld().getChunkAtIfLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4) != null;
    }
    public static boolean complete(Location at, ImmutableBlockState state) {
        Location other = other(at, state);
        return known(at) && known(other) && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == state
                && CraftEngineBlocks.getCustomBlockState(other.getBlock()) == otherState(state);
    }
    private static Anchor key(Location at) { return new Anchor(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ()); }
    static Scope edit(Location anchor) {
        Set<Anchor> edits = EDITING.get(); if (edits == null) { edits = new HashSet<>(); EDITING.set(edits); }
        Anchor key = key(anchor); if (!edits.add(key)) throw new IllegalStateException("Nested wide-dish transaction");
        return () -> { Set<Anchor> current = EDITING.get(); current.remove(key); if (current.isEmpty()) EDITING.remove(); };
    }
    static boolean editing(Location at, ImmutableBlockState state) {
        Set<Anchor> current = EDITING.get(); return current != null && current.contains(key(anchor(at, state)));
    }
    private static boolean is(Location at, ImmutableBlockState expected) {
        return CraftEngineBlocks.getCustomBlockState(at.getBlock()) == expected && (expected != null || at.getBlock().getType().isAir());
    }
    private static boolean write(Location at, ImmutableBlockState next) { return next == null ? CraftEngineBlocks.remove(at.getBlock()) : CraftEngineBlocks.place(at, next, false); }
    public static boolean change(Location at, ImmutableBlockState old, ImmutableBlockState next) {
        if (part(old) != 1 || !complete(at, old)) return false;
        Location other = other(at, old); ImmutableBlockState oldOther = otherState(old), nextOther = next == null ? null : otherState(next);
        try (Scope ignored = edit(at)) {
            boolean success = false;
            try {
                success = write(other, nextOther) && is(at, old) && write(at, next) && is(at, next) && is(other, nextOther);
                return success;
            } finally {
                if (!success) {
                    if (is(at, next) && !CraftEngineBlocks.place(at, old, false)) throw new IllegalStateException("Cannot restore right dish half");
                    if (is(other, nextOther) && !CraftEngineBlocks.place(other, oldOther, false)) throw new IllegalStateException("Cannot restore left dish half");
                }
            }
        }
    }
}
