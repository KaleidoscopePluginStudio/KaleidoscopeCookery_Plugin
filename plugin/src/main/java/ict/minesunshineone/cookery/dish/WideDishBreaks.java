package ict.minesunshineone.cookery.dish;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.antigrieflib.Flag;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;

public final class WideDishBreaks implements Listener {
    private record Policy(BlockBreakEvent event, ImmutableBlockState state) { }

    private static final Map<Location, Policy> POLICIES = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protect(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!WideDishController.hasLoadedInChunk(block.getWorld().getUID(), block.getX() >> 4, block.getZ() >> 4)) {
            return;
        }
        Location at = block.getLocation();
        if (!Bukkit.isOwnedByCurrentRegion(at) || !Bukkit.isOwnedByCurrentRegion(event.getPlayer())) {
            return;
        }
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(block);
        if (!WideDishStructure.wide(state)) {
            return;
        }
        Location other = WideDishStructure.other(at, state);
        if (!WideDishStructure.known(other)) {
            event.setCancelled(true);
            WideDishController.request(at);
            return;
        }
        ImmutableBlockState neighbor = CraftEngineBlocks.getCustomBlockState(other.getBlock());
        if (!WideDishStructure.matches(state, neighbor)) {
            return;
        }
        if (!KaleidoscopeCookeryPlugin.antiGrief().test(event.getPlayer(), Flag.BREAK, other)
                || CraftEngineBlocks.getCustomBlockState(block) != state
                || CraftEngineBlocks.getCustomBlockState(other.getBlock()) != neighbor) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void capture(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!WideDishController.hasLoadedInChunk(block.getWorld().getUID(), block.getX() >> 4, block.getZ() >> 4)) {
            return;
        }
        Location at = block.getLocation();
        if (!Bukkit.isOwnedByCurrentRegion(at)) {
            return;
        }
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(block);
        if (!WideDishStructure.wide(state) || WideDishStructure.part(state) != 0) {
            return;
        }
        Policy policy = new Policy(event, state);
        POLICIES.put(at, policy);
        Bukkit.getRegionScheduler().run(KaleidoscopeCookeryPlugin.instance(), at, task -> POLICIES.remove(at, policy));
    }

    static boolean suppress(Player player, Location at, ImmutableBlockState state) {
        Policy policy = POLICIES.remove(at);
        return player.getGameMode() == GameMode.CREATIVE || (policy != null && policy.state == state
                && policy.event.getPlayer() == player && !policy.event.isDropItems());
    }

    public static void close() {
        POLICIES.clear();
        WideDishController.clearLoadedIndex();
    }
}
