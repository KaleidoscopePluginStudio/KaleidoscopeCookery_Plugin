package net.kaleidoscope.lib.block;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import java.util.List;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Anti-grief and Folia-region-guarded BlockItemBehavior with atomic revert on placement failure.
 */
public class GuardedBlockItemBehavior extends BlockItemBehavior {
    private record Placement(BlockPlaceContext context, ItemStack held) { }

    private static final class Rejected extends RuntimeException { }

    private final ThreadLocal<Placement> active = new ThreadLocal<>();
    private final String itemId;

    public GuardedBlockItemBehavior(Key item, Key block) {
        super(block);
        this.itemId = item.asString();
    }

    private static boolean known(Location at) {
        return at.getWorld() != null
                && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                && Bukkit.isOwnedByCurrentRegion(at);
    }

    private boolean known(UseOnContext context, BlockPos pos) {
        return known(new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z()));
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context) {
        if (!known(context, context.getClickedPos())
                || !known(context, context.getClickedPos().relative(context.getClickedFace()))) {
            return InteractionResult.FAIL;
        }
        return super.useOnBlock(context);
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        if (!ItemPolicy.placeable(itemId) || !known(context, context.getClickedPos())
                || !known(context, context.getAgainstPos())
                || context.getPlayer() == null) {
            return InteractionResult.FAIL;
        }
        Player actor = (Player) context.getPlayer().platformPlayer();
        BlockPos pos = context.getClickedPos();
        Location at = new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(actor)
                || actor.getWorld() != at.getWorld()
                || !actor.isValid()
                || actor.isDead()
                || actor.getGameMode() == GameMode.SPECTATOR
                || !context.getItem().id().asString().equals(this.itemId)
                || !BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.PLACE, at)) {
            return InteractionResult.FAIL;
        }
        Placement previous = this.active.get();
        this.active.set(new Placement(context, ItemStackUtils.getBukkitStack(context.getItem()).clone()));
        try {
            return super.place(context);
        } catch (Rejected rejected) {
            return InteractionResult.FAIL;
        } finally {
            if (previous == null) {
                this.active.remove();
            } else {
                this.active.set(previous);
            }
        }
    }

    @Override
    protected boolean placeBlock(Location at, ImmutableBlockState state, List<BlockState> revert) {
        Placement placement = this.active.get();
        if (placement == null) {
            throw new IllegalStateException("Placement context missing");
        }
        BlockPlaceContext context = placement.context();
        Player actor = (Player) context.getPlayer().platformPlayer();
        EquipmentSlot slot = context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        if (!Bukkit.isOwnedByCurrentRegion(actor)
                || !known(at)
                || actor.getWorld() != at.getWorld()
                || !actor.isValid()
                || actor.isDead()
                || actor.getGameMode() == GameMode.SPECTATOR
                || !context.getLevel().getBlock(context.getClickedPos()).canBeReplaced(context)
                || !BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.PLACE, at)
                || !Bukkit.isOwnedByCurrentRegion(actor)
                || !known(at)
                || !actor.getInventory().getItem(slot).equals(placement.held())) {
            throw new Rejected();
        }
        try {
            if (!super.placeBlock(at, state, revert)) {
                throw new Rejected();
            }
            return true;
        } catch (RuntimeException failure) {
            if (known(at) && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == state) {
                for (BlockState old : revert) {
                    old.update(true, false);
                }
            }
            throw failure;
        }
    }
}
