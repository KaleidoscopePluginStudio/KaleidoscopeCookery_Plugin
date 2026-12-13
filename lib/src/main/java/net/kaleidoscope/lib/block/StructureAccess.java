package net.kaleidoscope.lib.block;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Snapshot the entire footprint before invoking any external protection callback. */
public final class StructureAccess {
    private StructureAccess() { }

    public static boolean canBreak(Player actor, List<Location> targets, Predicate<Location> known,
                                   BiPredicate<Integer, ImmutableBlockState> check) {
        if (actor == null || !Bukkit.isOwnedByCurrentRegion(actor)) return false;
        Location before = actor.getLocation();
        var states = StructureNeighbors.snapshot(targets, at -> known.test(at) && before.getWorld() == at.getWorld(),
                at -> CraftEngineBlocks.getCustomBlockState(at.getBlock()));
        if (states == null) return false;
        for (int i = 0; i < targets.size(); i++) {
            Location at = targets.get(i);
            if (!Bukkit.isOwnedByCurrentRegion(actor) || !before.equals(actor.getLocation()) || !known.test(at)) return false;
            if (check.test(i, states.get(i)) && !BukkitCraftEngine.instance().antiGriefProvider()
                    .test(actor, Flag.BREAK, at.clone())) return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !before.equals(actor.getLocation())) return false;
        for (int i = 0; i < targets.size(); i++) {
            Location at = targets.get(i);
            if (!known.test(at) || CraftEngineBlocks.getCustomBlockState(at.getBlock()) != states.get(i)) return false;
        }
        return true;
    }
}
