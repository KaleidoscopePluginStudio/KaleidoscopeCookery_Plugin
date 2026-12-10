package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.cookery.recipe.DishQuality;
import net.kaleidoscope.cookery.recipe.FlexMatcher;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;

public final class SourceDishQuality {
    public static final String DATA = "kaleidoscopecookery:dish_quality";
    private SourceDishQuality() { }
    public static void stamp(Item item, DishQuality quality) {
        CompoundTag data = new CompoundTag(); data.putInt("quality", quality.ordinal()); item.setSparrowTag(data, DATA);
    }
    public static int read(Item item) {
        var tag = item.getSparrowTag(DATA);
        int quality = tag instanceof CompoundTag data ? data.getInt("quality", 4) : 4;
        return quality >= 0 && quality <= 4 ? quality : 4;
    }
    public static void registerLoot() {
        Key id = Key.of("kaleidoscopecookery:source_dish_quality");
        if (BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(id) != null) return;
        LootFunctions.register(id, section -> (item, context) -> {
            var state = context.getParameterOrThrow(DirectContextParameters.CUSTOM_BLOCK_STATE);
            int quality = state.get(state.<Integer>getProperty("quality"));
            if (quality == 4) return item;
            return FlexMatcher.buildDish(item.id(), DishQuality.values()[quality]).copyWithCount(item.count());
        });
    }
}
