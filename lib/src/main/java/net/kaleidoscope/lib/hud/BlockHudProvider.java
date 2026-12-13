package net.kaleidoscope.lib.hud;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

/**
 * Pluggable look-at block HUD provider queried by {@link BlockHudService} for enhanced clients.
 */
@FunctionalInterface
public interface BlockHudProvider {
    /**
     * Inspects the block a player is looking at and returns a HUD snapshot, or {@code null}
     * if this provider does not handle the block. The dispatcher authorizes the primary block on the
     * player's owning region thread. Use {@link BlockHudAccess#target} for its shared read-only lookup;
     * separately authorize every secondary inventory, furniture origin or multiblock root.
     */
    BlockHudSnapshot provide(Player player, Block block, BlockFace face, Location hitLocation);
}
