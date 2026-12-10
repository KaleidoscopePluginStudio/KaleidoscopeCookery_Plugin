package ict.minesunshineone.addons.item;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.BiConsumer;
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
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Same CE consume context as its player listener, with ENTITY fallback for non-player consumers. */
public final class ConsumptionFunctions {
    private static final ClassValue<Optional<Method>> NESTED_HANDLER = new ClassValue<>() {
        @Override
        protected Optional<Method> computeValue(Class<?> type) {
            try {
                return Optional.of(type.getMethod("ictNestedFoodHandler"));
            } catch (NoSuchMethodException unrelated) {
                return Optional.empty();
            }
        }
    };

    private ConsumptionFunctions() { }

    public static boolean run(LivingEntity target, ItemStack food) {
        Item item = ItemStackUtils.wrap(food.clone());
        ItemDefinition definition = item.getDefinitionOrNull();
        if (definition == null) {
            return true;
        }
        boolean[] cancelled = {false};
        ContextHolder.Builder builder = ContextHolder.builder(DirectContextParameters.ITEM_IN_HAND, item,
                DirectContextParameters.EVENT, Cancellable.of(() -> cancelled[0], value -> cancelled[0] = value),
                DirectContextParameters.HAND, target.getActiveItemHand() == EquipmentSlot.OFF_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        net.momirealms.craftengine.core.entity.player.Player player = target instanceof Player actor ? BukkitAdaptor.adapt(actor) : null;
        Context context;
        if (player != null) {
            context = PlayerOptionalContext.of(player, builder.withParameter(DirectContextParameters.PLAYER, player).build());
        } else {
            context = SimpleContext.of(builder.withParameter(DirectContextParameters.ENTITY, BukkitAdaptor.adapt(target)).build());
        }
        Function.execute(context, definition.eventFunctions(EventTrigger.CONSUME));
        return !cancelled[0];
    }

    @SuppressWarnings("unchecked")
    public static void nestedProfiles(LivingEntity target, ItemStack food) {
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (!plugin.isEnabled() || !plugin.getName().startsWith("Kaleidoscope")) {
                continue;
            }
            Method method = NESTED_HANDLER.get(plugin.getClass()).orElse(null);
            if (method == null) {
                continue;
            }
            try {
                Object handler = method.invoke(plugin);
                if (handler instanceof BiConsumer<?, ?>) {
                    ((BiConsumer<LivingEntity, ItemStack>) handler).accept(target, food);
                }
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot dispatch nested food to " + plugin.getName(), error);
            }
        }
    }
}
