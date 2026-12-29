package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.block.StructurePlacement;
import net.kaleidoscope.lib.block.StructurePlacement.Cell;
import net.kaleidoscope.lib.block.StructurePlacement.Rejected;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.*;
import org.bukkit.*;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.block.BlockCanBuildEvent;
import java.util.List;

public final class SourceDishItemBehavior extends BlockItemBehavior {
    private final ThreadLocal<BlockPlaceContext> active = new ThreadLocal<>();
    private final Key item;
    public SourceDishItemBehavior(Key block, Key item) { super(block); this.item = item; }
    @Override public InteractionResult useOnBlock(UseOnContext context) {
        if (context.getPlayer() == null || !Bukkit.isOwnedByCurrentRegion((Player) context.getPlayer().platformPlayer())) return InteractionResult.FAIL;
        return StructurePlacement.local(context) ? super.useOnBlock(context) : InteractionResult.FAIL;
    }
    @Override public InteractionResult place(BlockPlaceContext context) {
        Location at = StructurePlacement.clicked(context);
        if (!BlockControllers.owned(at) || !BlockControllers.owned(at.getWorld(), context.getAgainstPos()) || context.getPlayer() == null) return InteractionResult.FAIL;
        Player player = (Player) context.getPlayer().platformPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || !InteractGuard.canPlace(player, at)) return InteractionResult.FAIL;
        var previous = active.get(); active.set(context);
        var definition = CraftEngineBlocks.byId(block());
        boolean wide = definition != null && WideDishStructure.wide(definition.defaultState());
        try (var ignored = wide ? WideDishStructure.edit(at) : null) { return super.place(context); }
        catch (Rejected rejected) { return InteractionResult.FAIL; }
        finally { if (previous == null) active.remove(); else active.set(previous); }
    }
    @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item item) {
        // Keep the block's placement state (fresh bites and correct half for dishes; facing only for milk tea).
        return state;
    }
    @Override protected boolean canPlace(BlockPlaceContext context, ImmutableBlockState state) {
        return fitsOther(context, state, true) && super.canPlace(context, state);
    }
    private boolean fitsOther(BlockPlaceContext context, ImmutableBlockState state, boolean event) {
        if (!WideDishStructure.wide(state)) return true;
        Location at = StructurePlacement.clicked(context);
        Location other = WideDishStructure.other(at, state); Player actor = (Player) context.getPlayer().platformPlayer();
        if (!WideDishStructure.known(at) || !WideDishStructure.known(other) || !Bukkit.isOwnedByCurrentRegion(actor)
                || actor.getWorld() != at.getWorld() || !at.getWorld().getWorldBorder().isInside(at)
                || !InteractGuard.canPlace(actor, other) || !Bukkit.isOwnedByCurrentRegion(actor) || !WideDishStructure.known(other)) return false;
        if (!StructurePlacement.replaceable(context, other)) return false;
        var otherState = WideDishStructure.otherState(state);
        if (!net.kaleidoscope.lib.block.TabletopBehavior.supported(otherState.customBlockState().minecraftState(),
                context.getLevel().minecraftWorld(), net.momirealms.craftengine.bukkit.util.LocationUtils.toBlockPos(BlockControllers.pos(other)))) return false;
        boolean fits = StructurePlacement.unobstructed(context, other, otherState);
        if (event) {
            Object raw = otherState.customBlockState().minecraftState();
            var build = new BlockCanBuildEvent(other.getBlock(), actor, BlockStateUtils.fromBlockData(raw), fits,
                    context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND);
            Bukkit.getPluginManager().callEvent(build); fits = build.isBuildable();
        }
        return fits;
    }
    @Override protected boolean placeBlock(Location at, ImmutableBlockState state, List<BlockState> revert) {
        var context = active.get(); if (context == null) throw new IllegalStateException("Dish placement context missing");
        Player player = (Player) context.getPlayer().platformPlayer();
        var hand = context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        if (!BlockControllers.owned(at) || !Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()
                || !context.getLevel().getBlock(context.getClickedPos()).canBeReplaced(context) || !InteractGuard.canPlace(player, at) || !fitsOther(context, state, false)
                || !Bukkit.isOwnedByCurrentRegion(player) || player.getWorld() != at.getWorld()
                || context.getItem().isEmpty() || !context.getItem().id().equals(item)
                || !player.getInventory().getItem(hand).equals(ItemStackUtils.getBukkitStack(context.getItem()))) throw new Rejected();
        boolean dish = SourceDishBehavior.from(state) != null;
        int quality = dish ? SourceDishQuality.read(context.getItem()) : SourceDishController.DEFAULT_QUALITY;
        Location other = WideDishStructure.wide(state) ? WideDishStructure.other(at, state) : null;
        var anchor = new Cell(at, state);
        var cells = other == null ? List.of(anchor) : List.of(anchor, new Cell(other, WideDishStructure.otherState(state)));
        return StructurePlacement.commit(cells, revert, () -> super.placeBlock(at, state, revert),
                target -> { if (dish) SourceDishController.writeQuality(target, quality); });
    }
}
