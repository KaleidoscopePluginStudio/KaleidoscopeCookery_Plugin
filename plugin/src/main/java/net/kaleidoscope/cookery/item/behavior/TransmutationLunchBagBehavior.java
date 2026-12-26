package net.kaleidoscope.cookery.item.behavior;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.item.LunchBagContents;
import net.kaleidoscope.cookery.item.LunchBagEating;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviorFactory;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import org.bukkit.Sound;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

// 右键进入进食态；潜行装入背包中完整的食品和药水堆叠。
public class TransmutationLunchBagBehavior extends ItemBehavior {
    public static final ItemBehaviorFactory<TransmutationLunchBagBehavior> FACTORY = new Factory();

    private static final float INSERT_VOLUME = 1.0f;
    private static final float INSERT_PITCH = 1.0f;

    @Override
    public InteractionResult use(World world, @Nullable Player player, InteractionHand hand) {
        if (player == null) {
            return InteractionResult.PASS;
        }
        if(!org.bukkit.Bukkit.isOwnedByCurrentRegion((org.bukkit.entity.Player)player.platformPlayer()))return InteractionResult.FAIL;
        Item bag = player.getItemInHand(hand);
        if (!LunchBagContents.isLunchBag(bag)) {
            return InteractionResult.PASS;
        }
        if (bag.count() != 1) {
            return InteractionResult.FAIL;
        }
        if (!ItemPolicy.usable(bag.id().asString())) return InteractionResult.FAIL;
        if (player.isSecondaryUseActive()) {
            return fill(player, hand, bag);
        }
        if (!ItemPolicy.consumable(bag.id().asString())) return InteractionResult.FAIL;
        if (!LunchBagContents.canUse(bag, player.foodLevel())) {
            return InteractionResult.PASS;
        }
        LunchBagEating.begin(player, hand, bag);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 指向方块时 CE 不会调 use 只调 useOnBlock 行为一致
    // 方块本身可交互(如箱子)且玩家没潜行时 CE 在这之前就 return 了 不会误吃
    @Override
    public InteractionResult useOnBlock(UseOnContext context) {
        return use(context.getLevel(), context.getPlayer(), context.getHand());
    }

    private InteractionResult fill(Player player, InteractionHand hand, Item bag) {
        if (bag.count() != 1) {
            return InteractionResult.FAIL;
        }
        org.bukkit.entity.Player owner=(org.bukkit.entity.Player)player.platformPlayer();
        if(!org.bukkit.Bukkit.isOwnedByCurrentRegion(owner))return InteractionResult.FAIL;
        int added=0;
        for(int slot=0;slot<36;slot++) {
            var stack=owner.getInventory().getItem(slot);if(stack==null||stack.isEmpty())continue;
            Item food=net.momirealms.craftengine.bukkit.util.ItemStackUtils.wrap(stack);
            int moved=LunchBagContents.add(bag,food);if(moved==0)continue;
            food.shrink(moved);owner.getInventory().setItem(slot,net.momirealms.craftengine.bukkit.util.ItemStackUtils.getBukkitStack(food));added+=moved;
        }
        if(added==0)return InteractionResult.PASS;
        // Item 是包装对象 改完必须写回手上槽位 与 TeapotItemBehavior 的约定一致
        player.setItemInHand(hand, bag);
        org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();
        bukkitPlayer.playSound(bukkitPlayer.getLocation(), Sound.ITEM_BUNDLE_INSERT, INSERT_VOLUME, INSERT_PITCH);
        player.swingHand(hand);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private static class Factory implements ItemBehaviorFactory<TransmutationLunchBagBehavior> {
        @Override
        public TransmutationLunchBagBehavior create(Pack pack, Path path, Key key, ConfigSection section) {
            return new TransmutationLunchBagBehavior();
        }
    }
}
