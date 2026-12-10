package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class WideDishBreaks implements Listener {
    private record Policy(BlockBreakEvent event, ImmutableBlockState state) { }
    private static final Map<Location, Policy> POLICIES = new ConcurrentHashMap<>();
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true) public void protect(BlockBreakEvent event) {
        var at = event.getBlock().getLocation();
        if (!Bukkit.isOwnedByCurrentRegion(at) || !Bukkit.isOwnedByCurrentRegion(event.getPlayer())) return;
        var state = CraftEngineBlocks.getCustomBlockState(event.getBlock());
        if (!WideDishStructure.wide(state)) return;
        var other = WideDishStructure.other(at, state);
        if (!WideDishStructure.known(other)) { event.setCancelled(true); WideDishController.request(at); return; }
        var neighbor = CraftEngineBlocks.getCustomBlockState(other.getBlock());
        if (!WideDishStructure.matches(state, neighbor)) return;
        if (!KaleidoscopeCookeryPlugin.antiGrief().test(event.getPlayer(), Flag.BREAK, other)
                || CraftEngineBlocks.getCustomBlockState(at.getBlock()) != state || CraftEngineBlocks.getCustomBlockState(other.getBlock()) != neighbor) event.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void capture(BlockBreakEvent event) {
        var at = event.getBlock().getLocation(); if (!Bukkit.isOwnedByCurrentRegion(at)) return;
        var state = CraftEngineBlocks.getCustomBlockState(event.getBlock());
        if (!WideDishStructure.wide(state) || WideDishStructure.part(state) != 0) return;
        Policy policy = new Policy(event, state); POLICIES.put(at, policy);
        Bukkit.getRegionScheduler().run(KaleidoscopeCookeryPlugin.instance(), at, task -> POLICIES.remove(at, policy));
    }
    static boolean suppress(Player player, Location at, ImmutableBlockState state) {
        Policy policy = POLICIES.remove(at);
        return player.getGameMode() == GameMode.CREATIVE || policy != null && policy.state == state
                && policy.event.getPlayer() == player && !policy.event.isDropItems();
    }
    public static void close() { POLICIES.clear(); }
}
