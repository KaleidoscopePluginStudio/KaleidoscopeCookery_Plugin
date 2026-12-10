package ict.minesunshineone.cookery.oaktable;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.entity.Player;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.*;
import java.util.*;

public final class OakTableStructure {
    public static final String ID = "kaleidoscopecookery:eight_immortals_table";
    private record Anchor(UUID world, int x, int y, int z) { }
    private static final ThreadLocal<Set<Anchor>> PLACING = ThreadLocal.withInitial(HashSet::new), REMOVING = ThreadLocal.withInitial(HashSet::new);
    private OakTableStructure() { }
    public static boolean table(ImmutableBlockState state) { return state != null && state.behavior().getFirst(OakTableBehavior.class) != null; }
    public static String facing(ImmutableBlockState state) { return state.get(state.<Direction>getProperty("facing")).name().toLowerCase(Locale.ROOT); }
    public static Location part(Location anchor, ImmutableBlockState state, String part) {
        int[] offset = OakTableRules.offset(facing(state), part); return anchor.clone().add(offset[0], 0, offset[1]);
    }
    public static Location anchor(Location location, ImmutableBlockState state) {
        int[] offset = OakTableRules.offset(facing(state), state.get(state.<String>getProperty("part"))); return location.clone().add(-offset[0], 0, -offset[1]);
    }
    private static Anchor key(Location anchor) { return new Anchor(anchor.getWorld().getUID(), anchor.getBlockX(), anchor.getBlockY(), anchor.getBlockZ()); }
    public static AutoCloseable placement(Location anchor) {
        Anchor key = key(anchor); if (!PLACING.get().add(key)) throw new IllegalStateException("Nested table placement");
        return () -> { PLACING.get().remove(key); if (PLACING.get().isEmpty()) PLACING.remove(); };
    }
    public static boolean placing(Location location, ImmutableBlockState state) { return PLACING.get().contains(key(anchor(location, state))); }
    public static boolean known(Location location) {
        return location.getBlockY() >= location.getWorld().getMinHeight() && location.getBlockY() < location.getWorld().getMaxHeight()
                && location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4) && Bukkit.isOwnedByCurrentRegion(location)
                && BukkitAdaptor.adapt(location.getWorld()).storageWorld().getChunkAtIfLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4) != null;
    }
    public static boolean matches(ImmutableBlockState base, ImmutableBlockState candidate, String part) {
        return table(candidate) && base.owner() == candidate.owner()
                && base.get(base.<Direction>getProperty("facing")) == candidate.get(candidate.<Direction>getProperty("facing"))
                && part.equals(candidate.get(candidate.<String>getProperty("part")));
    }
    public static boolean canBreak(Player actor, Location removed, ImmutableBlockState state) {
        if (!Bukkit.isOwnedByCurrentRegion(actor) || actor.getWorld() != removed.getWorld()) return false;
        Location actorBefore = actor.getLocation(), anchor = anchor(removed, state);
        Map<Location, ImmutableBlockState> checked = new HashMap<>();
        for (String part : OakTableRules.PARTS) {
            if (!Bukkit.isOwnedByCurrentRegion(actor) || !actorBefore.equals(actor.getLocation())) return false;
            Location target = part(anchor, state, part);
            if (!known(target)) return false;
            var live = CraftEngineBlocks.getCustomBlockState(target.getBlock());
            if (matches(state, live, part) && !BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.BREAK, target)) return false;
            checked.put(target, live);
        }
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actorBefore.equals(actor.getLocation())) return false;
        return checked.entrySet().stream().allMatch(e -> known(e.getKey())
                && CraftEngineBlocks.getCustomBlockState(e.getKey().getBlock()) == e.getValue());
    }

    public static void removeOthers(Location removed, ImmutableBlockState state, KaleidoscopeCookeryPlugin plugin) {
        if (placing(removed, state)) return;
        Location anchor = anchor(removed, state); Anchor key = key(anchor);
        if (!REMOVING.get().add(key)) return;
        try {
            for (String part : OakTableRules.PARTS) {
                Location target = part(anchor, state, part); if (target.equals(removed)) continue;
                if (known(target)) {
                    if (matches(state, CraftEngineBlocks.getCustomBlockState(target.getBlock()), part)) CraftEngineBlocks.remove(target.getBlock(), null, false, false, false);
                } else if (plugin.isEnabled() && target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)) {
                    // Revalidate live structure on its owner; never blindly delete a coordinate after a delayed handoff.
                    Bukkit.getRegionScheduler().execute(plugin, target, () -> {
                        if (!known(target)) return;
                        var entity = BukkitAdaptor.adapt(target.getWorld()).storageWorld().getBlockEntityAtIfLoaded(new BlockPos(target.getBlockX(), target.getBlockY(), target.getBlockZ()));
                        if (entity != null) { var controller = entity.controller.get(OakTableController.class, 0); if (controller != null) controller.validate(); }
                    });
                }
            }
        } finally { REMOVING.get().remove(key); if (REMOVING.get().isEmpty()) REMOVING.remove(); }
    }
}
