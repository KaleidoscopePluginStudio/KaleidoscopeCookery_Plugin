package net.kaleidoscope.lib.block;

import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Shared CraftEngine EntityBlock behavior delegating interaction to a {@link WorkstationController}.
 */
public final class WorkstationBehavior extends BukkitBlockBehavior implements EntityBlock {
    private final AddonPlugin plugin;
    private final String station;
    private int controllerId;

    public WorkstationBehavior(BlockDefinition definition, AddonPlugin plugin, String station) {
        super(definition);
        this.plugin = plugin;
        this.station = station;
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        if (!this.plugin.isEnabled() || context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        Player player = (Player) context.getPlayer().platformPlayer();
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return InteractionResult.FAIL;
        }
        World world = (World) context.getLevel().platformWorld();
        BlockPos pos = context.getClickedPos();
        Location location = new Location(world, pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(location)) {
            return InteractionResult.FAIL;
        }
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, location)) {
            return InteractionResult.FAIL;
        }
        BlockEntity entity = context.getLevel().storageWorld().getBlockEntityAtIfLoaded(context.getClickedPos());
        if (entity == null) {
            return InteractionResult.PASS;
        }
        WorkstationController controller = entity.controller.get(WorkstationController.class, this.controllerId);
        if (controller == null) {
            return InteractionResult.PASS;
        }
        return controller.use(player);
    }

    @Override
    public BlockEntityController createBlockEntityController(BlockEntity entity) {
        return this.plugin.createController(entity, this.station);
    }

    @Override
    public void initControllerId(int id) {
        this.controllerId = id;
    }

    @Override
    public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context, ImmutableBlockState state) {
        return context.getPlayer() != null && context.getPlayer().getItemInHand(InteractionHand.MAIN_HAND).isEmpty();
    }
}
