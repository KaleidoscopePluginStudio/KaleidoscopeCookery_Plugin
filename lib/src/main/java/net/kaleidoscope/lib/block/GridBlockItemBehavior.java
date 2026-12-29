package net.kaleidoscope.lib.block;

import java.util.List;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Shared grid placement with version-specific native item-use checks supplied by the caller. */
public abstract class GridBlockItemBehavior extends BlockItemBehavior {
    private record Placement(BlockPlaceContext context, ItemStack held, Location before) {
        boolean valid(Location anchor) {
            var player = context.getPlayer();
            if (player == null) return true;
            Player actor = (Player) player.platformPlayer();
            return Bukkit.isOwnedByCurrentRegion(actor) && actor.getWorld() == anchor.getWorld()
                    && before.getWorld() == actor.getWorld() && actor.getLocation().distanceSquared(before) == 0
                    && player.getItemInHand(context.getHand()).minecraftItem() == context.getItem().minecraftItem()
                    && ItemStackUtils.getBukkitStack(context.getItem().minecraftItem()).equals(held);
        }
    }

    private final GridMultiBlockStructure grid;
    private final ThreadLocal<Placement> active = new ThreadLocal<>();

    protected GridBlockItemBehavior(Key block, GridMultiBlockStructure grid) {
        super(block);
        this.grid = grid;
    }

    protected abstract boolean nativeCheck(BlockPlaceContext context, Object rawPos);

    @Override public InteractionResult useOnBlock(UseOnContext context) {
        return StructurePlacement.local(context) ? super.useOnBlock(context) : InteractionResult.FAIL;
    }

    @Override public InteractionResult place(BlockPlaceContext context) {
        Location anchor = StructurePlacement.clicked(context);
        if (!GridMultiBlockStructure.known(anchor) || !BlockControllers.owned(anchor.getWorld(), context.getAgainstPos())) {
            return InteractionResult.FAIL;
        }
        Player actor = context.getPlayer() == null ? null : (Player) context.getPlayer().platformPlayer();
        if (actor != null && !Bukkit.isOwnedByCurrentRegion(actor)) return InteractionResult.FAIL;
        Placement previous = active.get();
        active.set(new Placement(context, ItemStackUtils.getBukkitStack(context.getItem().minecraftItem()).clone(),
                actor == null ? null : actor.getLocation()));
        try (var ignored = grid.placement(anchor)) {
            return super.place(context);
        } catch (StructurePlacement.Rejected rejected) {
            return InteractionResult.FAIL;
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("Cannot close grid placement", error);
        } finally {
            if (previous == null) active.remove(); else active.set(previous);
        }
    }

    @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item item) {
        return grid.base(super.updateBlockStateProperties(state, item));
    }

    @Override protected boolean canPlace(BlockPlaceContext context, ImmutableBlockState state) {
        return fits(grid.cells(StructurePlacement.clicked(context), state)) && super.canPlace(context, state);
    }

    private boolean fits(List<StructurePlacement.Cell> cells) {
        Placement placement = active.get();
        BlockPlaceContext context = placement.context();
        Location anchor = cells.getFirst().at();
        // Protection hooks can change the hand. Validate once on each side of the callback batch.
        if (!placement.valid(anchor)) return false;
        for (var cell : cells) {
            if (!StructurePlacement.permitted(context, cell.at())) return false;
        }
        if (!placement.valid(anchor)) return false;
        for (var cell : cells) {
            Location at = cell.at();
            if (!GridMultiBlockStructure.known(at) || !StructurePlacement.replaceable(context, at)
                    || !StructurePlacement.unobstructed(context, at, cell.state())
                    || !nativeCheck(context, LocationUtils.toBlockPos(BlockControllers.pos(at)))) return false;
        }
        return true;
    }

    @Override protected boolean placeBlock(Location anchor, ImmutableBlockState state, List<BlockState> revert) {
        var cells = grid.cells(anchor, state);
        if (!fits(cells)) throw new StructurePlacement.Rejected();
        return StructurePlacement.commit(cells, revert, () -> super.placeBlock(anchor, state, revert), at -> { });
    }
}
