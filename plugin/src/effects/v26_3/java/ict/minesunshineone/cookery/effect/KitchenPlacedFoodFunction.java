package ict.minesunshineone.cookery.effect;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.function.BiConsumer;

/** Reads the original furniture item so existing placed dishes retain their saved quality. */
public final class KitchenPlacedFoodFunction implements Function<Context> {
    @Override @SuppressWarnings("unchecked") public void run(Context context) {
        var plugin=KaleidoscopeCookeryPlugin.instance();
        if(plugin==null||!plugin.isEnabled())return;
        var player=context.getOptionalParameter(DirectContextParameters.PLAYER).orElse(null);
        var furniture=context.getOptionalParameter(DirectContextParameters.FURNITURE).orElse(null);
        if(player==null||furniture==null||!(player.platformPlayer() instanceof Player actor)
                ||!Bukkit.isOwnedByCurrentRegion(actor)||!actor.isValid()||actor.isDead())return;
        var entity=(Entity)furniture.metaDataEntity().platformEntity();
        if(!Bukkit.isOwnedByCurrentRegion(entity)||!entity.isValid())return;
        var food=furniture.sourceItem();if(food==null)food=furniture.buildNewFurnitureItem();
        if(food==null||food.isEmpty())return;
        var callback=plugin.ictPlacedFoodHandler();
        if(callback instanceof BiConsumer<?,?> handler)((BiConsumer<org.bukkit.entity.LivingEntity,ItemStack>)handler).accept(actor,ItemStackUtils.getBukkitStack(food));
    }
}
