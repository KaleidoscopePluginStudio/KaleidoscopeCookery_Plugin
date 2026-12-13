package ict.minesunshineone.cookery.teacup;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.EquipmentSlot;
import java.util.List;

public final class TeaTrayItemBehavior extends BlockItemBehavior {
    private final ThreadLocal<BlockPlaceContext> active = new ThreadLocal<>();
    private static final class PlacementRejected extends RuntimeException { }
    private final boolean empty;
    private final Key item;
    public TeaTrayItemBehavior(Key block, Key item, boolean empty) { super(block); this.item = item; this.empty = empty; }
    @Override public InteractionResult useOnBlock(UseOnContext context) {
        if (context.getPlayer() != null && !Bukkit.isOwnedByCurrentRegion((Player) context.getPlayer().platformPlayer())) return InteractionResult.FAIL;
        World world = (World) context.getLevel().platformWorld();
        for (var pos : new net.momirealms.craftengine.core.world.BlockPos[]{context.getClickedPos(), context.getClickedPos().relative(context.getClickedFace())})
            if (!Bukkit.isOwnedByCurrentRegion(new Location(world, pos.x(), pos.y(), pos.z()))) return InteractionResult.FAIL;
        return super.useOnBlock(context);
    }
    @Override public InteractionResult place(BlockPlaceContext context) {
        var pos = context.getClickedPos(); Location location = new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(location)) return InteractionResult.FAIL;
        if (context.getPlayer() == null) return InteractionResult.PASS;
        Player player = (Player) context.getPlayer().platformPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(player) || player.getGameMode() == GameMode.SPECTATOR) return InteractionResult.FAIL;
        if (!empty && !player.isSneaking()) return InteractionResult.PASS;
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.PLACE, location)) return InteractionResult.FAIL;
        var previous = active.get(); active.set(context);
        try { return super.place(context); }
        catch (PlacementRejected rejected) { return InteractionResult.FAIL; }
        finally { if (previous == null) active.remove(); else active.set(previous); }
    }
    @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item item) {
        // One placed item cannot fabricate extra cups or tea through item block_state data.
        return empty
                ? state.with(state.<Integer>getProperty("cup_count"), 1)
                : state.with(state.<String>getProperty("cups"), "1_1");
    }
    @Override protected boolean placeBlock(Location location, ImmutableBlockState state, List<BlockState> revert) {
        var context = active.get(); if (context == null) throw new IllegalStateException("Tea tray placement context is missing");
        Player player = (Player) context.getPlayer().platformPlayer();
        var hand = context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        if (!Bukkit.isOwnedByCurrentRegion(location) || !Bukkit.isOwnedByCurrentRegion(player)
                || !context.getLevel().getBlock(context.getClickedPos()).canBeReplaced(context)
                || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.PLACE, location)
                || context.getItem().isEmpty() || !context.getItem().id().asString().equals(item.asString())
                || !player.getInventory().getItem(hand).equals(ItemStackUtils.getBukkitStack(context.getItem()))) throw new PlacementRejected();
        // CE's parent ignores a false placeBlock return; abort before its success events or item deduction.
        try {
            if (!super.placeBlock(location, state, revert)) throw new PlacementRejected();
            return true;
        } catch (RuntimeException failure) {
            if (CraftEngineBlocks.getCustomBlockState(location.getBlock()) == state) for (BlockState old : revert) old.update(true, false);
            throw failure;
        }
    }
}
