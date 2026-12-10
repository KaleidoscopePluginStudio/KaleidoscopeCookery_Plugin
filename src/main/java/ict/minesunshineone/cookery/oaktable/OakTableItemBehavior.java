package ict.minesunshineone.cookery.oaktable;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.level.CollisionGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.CollisionContextProxy;
import org.bukkit.*;
import org.bukkit.block.BlockState;
import java.lang.reflect.Method;
import java.util.*;

public final class OakTableItemBehavior extends BlockItemBehavior {
    private record Placement(BlockPlaceContext context, org.bukkit.inventory.ItemStack held, Location playerLocation) { }
    private static final ThreadLocal<Placement> ACTIVE = new ThreadLocal<>();
    private static final class Rejected extends RuntimeException { }
    private final Method border, within, mayUse;
    private final Object up;
    public OakTableItemBehavior() {
        super(Key.of(OakTableStructure.ID));
        try {
            Class<?> pos = Class.forName("net.minecraft.core.BlockPos"), direction = Class.forName("net.minecraft.core.Direction");
            border = Class.forName("net.minecraft.world.level.Level").getMethod("getWorldBorder");
            within = Class.forName("net.minecraft.world.level.border.WorldBorder").getMethod("isWithinBounds", pos);
            mayUse = Class.forName("net.minecraft.world.entity.player.Player").getMethod("mayUseItemAt", pos, direction, Class.forName("net.minecraft.world.item.ItemStack"));
            up = direction.getField("UP").get(null);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Table placement API changed", error); }
    }
    @Override public InteractionResult place(BlockPlaceContext context) {
        var pos = context.getClickedPos(); var anchor = new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
        if (!OakTableStructure.known(anchor)) return InteractionResult.FAIL;
        var player = context.getPlayer();
        if (player != null && !Bukkit.isOwnedByCurrentRegion((org.bukkit.entity.Player) player.platformPlayer())) return InteractionResult.FAIL;
        var previous = ACTIVE.get(); ACTIVE.set(new Placement(context, ItemStackUtils.getBukkitStack(context.getItem().minecraftItem()).clone(),
                player == null ? null : ((org.bukkit.entity.Player) player.platformPlayer()).getLocation()));
        try (var scope = OakTableStructure.placement(anchor)) { return super.place(context); }
        catch (Rejected denied) { return InteractionResult.FAIL; }
        catch (RuntimeException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("Cannot close table placement scope", error); }
        finally { if (previous == null) ACTIVE.remove(); else ACTIVE.set(previous); }
    }
    @Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item item) {
        var next = super.updateBlockStateProperties(state, item);
        return next.with(next.<String>getProperty("part"), "right_bottom");
    }
    @Override protected boolean canPlace(BlockPlaceContext context, ImmutableBlockState state) {
        return fits(context, state) && super.canPlace(context, state);
    }
    private boolean isValidActor(BlockPlaceContext context, Location anchor) {
        net.momirealms.craftengine.core.entity.player.Player player = context.getPlayer();
        if (player == null) {
            return true;
        }
        org.bukkit.entity.Player actor = (org.bukkit.entity.Player) player.platformPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(actor) || actor.getWorld() != anchor.getWorld()) {
            return false;
        }
        Placement active = ACTIVE.get();
        if (active == null) {
            return true;
        }
        return actor.getLocation().distanceSquared(active.playerLocation()) == 0
                && player.getItemInHand(context.getHand()).minecraftItem() == context.getItem().minecraftItem()
                && ItemStackUtils.getBukkitStack(context.getItem().minecraftItem()).equals(active.held());
    }

    private boolean fits(BlockPlaceContext context, ImmutableBlockState state) {
        BlockPos p = context.getClickedPos();
        Location anchor = new Location((World) context.getLevel().platformWorld(), p.x(), p.y(), p.z());
        if (!this.isValidActor(context, anchor)) {
            return false;
        }
        net.momirealms.craftengine.core.entity.player.Player player = context.getPlayer();
        if (player != null) {
            org.bukkit.entity.Player actor = (org.bukkit.entity.Player) player.platformPlayer();
            for (String part : OakTableRules.PARTS) {
                if (!this.isValidActor(context, anchor)) {
                    return false;
                }
                Location target = OakTableStructure.part(anchor, state, part);
                if (!OakTableStructure.known(target)
                        || !BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.PLACE, target)) {
                    return false;
                }
            }
            if (!this.isValidActor(context, anchor)) {
                return false;
            }
        }
        try {
            Object level = context.getLevel().minecraftWorld();
            Object bounds = this.border.invoke(level);
            for (String part : OakTableRules.PARTS) {
                Location target = OakTableStructure.part(anchor, state, part);
                if (!OakTableStructure.known(target)) {
                    return false;
                }
                BlockPos pos = new BlockPos(target.getBlockX(), target.getBlockY(), target.getBlockZ());
                Object rawPos = LocationUtils.toBlockPos(pos);
                if (!(boolean) this.within.invoke(bounds, rawPos)
                        || !context.getLevel().getBlock(pos).canBeReplaced(context)
                        || !CollisionGetterProxy.INSTANCE.isUnobstructed(level, state.with(state.<String>getProperty("part"), part).customBlockState().minecraftState(), rawPos, CollisionContextProxy.INSTANCE.empty())) {
                    return false;
                }
                if (player != null && !(boolean) this.mayUse.invoke(player.minecraftPlayer(), rawPos, this.up, context.getItem().minecraftItem())) {
                    return false;
                }
            }
            return true;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot check table placement", error);
        }
    }
    @Override protected boolean placeBlock(Location anchor, ImmutableBlockState state, List<BlockState> revert) {
        var active = ACTIVE.get(); if (active == null) throw new IllegalStateException("Table placement context is missing");
        var context = active.context();
        if (!fits(context, state)) throw new Rejected();
        for (String part : OakTableRules.PARTS) if (!part.equals("right_bottom")) revert.add(OakTableStructure.part(anchor, state, part).getBlock().getState());
        try {
            if (!super.placeBlock(anchor, state, revert)) throw new Rejected();
            for (String part : OakTableRules.PARTS) if (!part.equals("right_bottom"))
                if (!CraftEngineBlocks.place(OakTableStructure.part(anchor, state, part), state.with(state.<String>getProperty("part"), part), false)) throw new Rejected();
            return true;
        } catch (RuntimeException failure) {
            for (BlockState previous : revert) previous.update(true, false);
            throw failure;
        }
    }
}
