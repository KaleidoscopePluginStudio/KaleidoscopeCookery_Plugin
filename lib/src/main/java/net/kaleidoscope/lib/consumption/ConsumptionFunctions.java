package net.kaleidoscope.lib.consumption;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.EventTrigger;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.context.SimpleContext;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.Cancellable;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Executes CraftEngine CONSUME event functions with PlayerOptionalContext for players and
 * SimpleContext (ENTITY) fallback for non-player consumers.
 */
public final class ConsumptionFunctions {
    private ConsumptionFunctions() { }

    public static boolean run(LivingEntity target, ItemStack food) {
        if (!ItemPolicy.consumable(food)) return false;
        Item item = ItemStackUtils.wrap(food.clone());
        ItemDefinition definition = item.getDefinitionOrNull();
        if (definition == null) {
            return true;
        }
        boolean[] cancelled = new boolean[] {false};
        ContextHolder.Builder builder = ContextHolder.builder(
                DirectContextParameters.ITEM_IN_HAND, item,
                DirectContextParameters.EVENT, Cancellable.of(() -> cancelled[0], value -> cancelled[0] = value),
                DirectContextParameters.HAND, target.getActiveItemHand() == EquipmentSlot.OFF_HAND
                        ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND
        );
        Context context;
        if (target instanceof Player actor) {
            net.momirealms.craftengine.core.entity.player.Player cePlayer = BukkitAdaptor.adapt(actor);
            context = PlayerOptionalContext.of(cePlayer, builder.withParameter(DirectContextParameters.PLAYER, cePlayer).build());
        } else {
            context = SimpleContext.of(builder.withParameter(DirectContextParameters.ENTITY, BukkitAdaptor.adapt(target)).build());
        }
        Function.execute(context, definition.eventFunctions(EventTrigger.CONSUME));
        return !cancelled[0];
    }
}
