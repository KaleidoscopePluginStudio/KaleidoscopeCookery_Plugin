package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.cookery.util.InteractGuard;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.proxy.minecraft.world.level.CollisionGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.CollisionContextProxy;
import org.bukkit.*;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.block.BlockCanBuildEvent;
import java.util.List;

public final class SourceDishItemBehavior extends BlockItemBehavior {
    private final ThreadLocal<BlockPlaceContext> active = new ThreadLocal<>();
    private final Key item;
    private static final class Rejected extends RuntimeException { }
    public SourceDishItemBehavior(Key block, Key item) { super(block); this.item = item; }
    @Override public InteractionResult useOnBlock(UseOnContext context) {
        if (context.getPlayer() == null || !Bukkit.isOwnedByCurrentRegion((Player) context.getPlayer().platformPlayer())) return InteractionResult.FAIL;
        World world = (World) context.getLevel().platformWorld();
        for (var pos : new net.momirealms.craftengine.core.world.BlockPos[]{context.getClickedPos(), context.getClickedPos().relative(context.getClickedFace())})
            if (!Bukkit.isOwnedByCurrentRegion(new Location(world, pos.x(), pos.y(), pos.z()))) return InteractionResult.FAIL;
        return super.useOnBlock(context);
    }
    @Override public InteractionResult place(BlockPlaceContext context) {
        var pos = context.getClickedPos(); Location at = new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(at) || context.getPlayer() == null) return InteractionResult.FAIL;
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
        state = state.with(state.<Integer>getProperty("bites"), 0);
        return WideDishStructure.wide(state) ? state.with(state.<Integer>getProperty("position"), 1) : state;
    }
    @Override protected boolean canPlace(BlockPlaceContext context, ImmutableBlockState state) {
        return fitsOther(context, state, true) && super.canPlace(context, state);
    }
    private boolean fitsOther(BlockPlaceContext context, ImmutableBlockState state, boolean event) {
        if (!WideDishStructure.wide(state)) return true;
        var pos = context.getClickedPos(); Location at = new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
        Location other = WideDishStructure.other(at, state); Player actor = (Player) context.getPlayer().platformPlayer();
        if (!WideDishStructure.known(at) || !WideDishStructure.known(other) || !Bukkit.isOwnedByCurrentRegion(actor)
                || actor.getWorld() != at.getWorld() || !at.getWorld().getWorldBorder().isInside(at) || !at.getWorld().getWorldBorder().isInside(other)
                || !InteractGuard.canPlace(actor, other) || !Bukkit.isOwnedByCurrentRegion(actor) || !WideDishStructure.known(other)) return false;
        var otherPos = new BlockPos(other.getBlockX(), other.getBlockY(), other.getBlockZ());
        if (!context.getLevel().getBlock(otherPos).canBeReplaced(context)) return false;
        Object raw = WideDishStructure.otherState(state).customBlockState().minecraftState();
        boolean fits = CollisionGetterProxy.INSTANCE.isUnobstructed(context.getLevel().minecraftWorld(), raw,
                LocationUtils.toBlockPos(otherPos), CollisionContextProxy.INSTANCE.empty());
        if (event) {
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
        if (!Bukkit.isOwnedByCurrentRegion(at) || !Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()
                || !context.getLevel().getBlock(context.getClickedPos()).canBeReplaced(context) || !InteractGuard.canPlace(player, at) || !fitsOther(context, state, false)
                || context.getItem().isEmpty() || !context.getItem().id().equals(item)
                || !player.getInventory().getItem(hand).equals(ItemStackUtils.getBukkitStack(context.getItem()))) throw new Rejected();
        int quality = SourceDishQuality.read(context.getItem());
        Location other = WideDishStructure.wide(state) ? WideDishStructure.other(at, state) : null;
        if (other != null) revert.add(other.getBlock().getState());
        try {
            if (!super.placeBlock(at, state, revert)) throw new Rejected();
            SourceDishController.writeQuality(at, quality);
            if (other != null) {
                if (!CraftEngineBlocks.place(other, WideDishStructure.otherState(state), false)) throw new Rejected();
                SourceDishController.writeQuality(other, quality);
            }
            return true;
        } catch (RuntimeException failure) {
            for (BlockState old : revert) {
                ImmutableBlockState expected = old.getLocation().equals(at) ? state : WideDishStructure.otherState(state);
                if (CraftEngineBlocks.getCustomBlockState(old.getBlock()) == expected) old.update(true, false);
            }
            throw failure;
        }
    }
}
