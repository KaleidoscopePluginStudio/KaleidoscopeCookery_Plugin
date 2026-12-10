package ict.minesunshineone.cookery.effect;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.furniture.Furniture;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** Reads the original furniture item so existing placed dishes retain their saved quality. */
public final class KitchenPlacedFoodFunction implements Function<Context> {
    @Override
    public void run(Context context) {
        KaleidoscopeCookeryPlugin plugin = KaleidoscopeCookeryPlugin.instance();
        if (plugin == null || !plugin.isEnabled()) {
            return;
        }
        net.momirealms.craftengine.core.entity.player.Player player =
                context.getOptionalParameter(DirectContextParameters.PLAYER).orElse(null);
        Furniture furniture = context.getOptionalParameter(DirectContextParameters.FURNITURE).orElse(null);
        if (player == null || furniture == null || !(player.platformPlayer() instanceof Player actor)
                || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid() || actor.isDead()) {
            return;
        }
        Entity entity = (Entity) furniture.metaDataEntity().platformEntity();
        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid()) {
            return;
        }
        Item food = furniture.sourceItem();
        if (food == null) {
            food = furniture.buildNewFurnitureItem();
        }
        if (food == null || food.isEmpty()) {
            return;
        }
        KitchenEffectRuntime runtime = plugin.effectRuntime();
        if (runtime != null) {
            runtime.placedFood(actor, ItemStackUtils.getBukkitStack(food));
        }
    }
}
