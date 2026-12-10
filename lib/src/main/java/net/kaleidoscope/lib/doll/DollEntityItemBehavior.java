package net.kaleidoscope.lib.doll;

import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionHandProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.LivingEntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

/**
 * CraftEngine item behavior for throwable and placeable entity dolls.
 */
public final class DollEntityItemBehavior extends ItemBehavior {
    private final DollEntities entities;

    public DollEntityItemBehavior(DollEntities entities) {
        this.entities = entities;
    }

    @Override
    public InteractionResult use(World world, net.momirealms.craftengine.core.entity.player.Player player, InteractionHand hand) {
        if (player == null) {
            return InteractionResult.PASS;
        }
        Player actor = (Player) player.platformPlayer();
        if (!actor.isSneaking()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        if (!this.entities.begin(actor, slot, actor.getInventory().getItem(slot))) {
            return InteractionResult.FAIL;
        }
        LivingEntityProxy.INSTANCE.startUsingItem(
                player.minecraftPlayer(),
                hand == InteractionHand.MAIN_HAND ? InteractionHandProxy.MAIN_HAND : InteractionHandProxy.OFF_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context) {
        if (context.getPlayer() == null) {
            return InteractionResult.PASS;
        }
        Player actor = (Player) context.getPlayer().platformPlayer();
        if (actor.isSneaking()) {
            return InteractionResult.PASS;
        }
        BlockPos clicked = context.getClickedPos();
        BlockPos spawn = clicked.relative(context.getClickedFace());
        org.bukkit.World world = (org.bukkit.World) context.getLevel().platformWorld();
        Location at = new Location(world, spawn.x() + 0.5, spawn.y(), spawn.z() + 0.5);
        if (!world.isChunkLoaded(clicked.x() >> 4, clicked.z() >> 4)
                || !Bukkit.isOwnedByCurrentRegion(world, clicked.x() >> 4, clicked.z() >> 4)) {
            return InteractionResult.FAIL;
        }
        EquipmentSlot slot = context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        boolean placed = this.entities.place(
                actor, slot, actor.getInventory().getItem(slot).clone(), at,
                world.getBlockAt(clicked.x(), clicked.y(), clicked.z()),
                BlockFace.valueOf(context.getClickedFace().name()));
        return placed ? InteractionResult.SUCCESS_AND_CANCEL : InteractionResult.FAIL;
    }
}
