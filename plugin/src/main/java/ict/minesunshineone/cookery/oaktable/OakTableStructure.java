package ict.minesunshineone.cookery.oaktable;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.block.GridMultiBlockStructure;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class OakTableStructure {
    public static final String ID = "kaleidoscopecookery:eight_immortals_table";
    private static final GridMultiBlockStructure DELEGATE = GridMultiBlockStructure.table2x2(
            OakTableBehavior.class, OakTableController.class, OakTableController::validate);

    private OakTableStructure() { }

    public static GridMultiBlockStructure delegate() {
        return DELEGATE;
    }

    public static boolean table(ImmutableBlockState state) {
        return DELEGATE.isMember(state);
    }

    public static String facing(ImmutableBlockState state) {
        return GridMultiBlockStructure.facing(state);
    }

    public static Location part(Location anchor, ImmutableBlockState state, String part) {
        return DELEGATE.part(anchor, state, part);
    }

    public static Location anchor(Location location, ImmutableBlockState state) {
        return DELEGATE.anchor(location, state);
    }

    public static AutoCloseable placement(Location anchor) {
        return DELEGATE.placement(anchor);
    }

    public static boolean placing(Location location, ImmutableBlockState state) {
        return DELEGATE.placing(location, state);
    }

    public static boolean known(Location location) {
        return GridMultiBlockStructure.known(location);
    }

    public static boolean matches(ImmutableBlockState base, ImmutableBlockState candidate, String part) {
        return DELEGATE.matches(base, candidate, part);
    }

    public static boolean canBreak(Player actor, Location removed, ImmutableBlockState state) {
        return DELEGATE.canBreak(actor, removed, state);
    }

    public static void removeOthers(Location removed, ImmutableBlockState state, KaleidoscopeCookeryPlugin plugin) {
        DELEGATE.removeOthers(removed, state, plugin);
    }
}
