package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.recipe.result.PostProcessors;
import net.momirealms.craftengine.core.item.recipe.result.PostProcessor;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.nbt.StringTag;

/** The two fixed source results have the ordinary steamer identity plus one four-slot payload. */
public final class SourcePrefilledSteamer {
    private static final String TAG = "kaleidoscopecookery:prefilled_steamer";
    private static final Key STEAMER = Key.of("kaleidoscopecookery:steamer");
    public static final int LAYER_SIZE = 4;
    public static final int TICKS = 1200;

    private SourcePrefilledSteamer() {}

    public static void registerRecipeProcessor() {
        Key id = Key.of(TAG);
        if (BuiltInRegistries.RECIPE_POST_PROCESSOR_TYPE.getValue(id) == null) {
            PostProcessors.register(id, section -> processor(section.getString("filling")));
        }
    }

    public static PostProcessor processor(String filling) {
        if (ingredient(filling) == null) throw new IllegalArgumentException("Unknown original steamer filling: " + filling);
        return (item, context) -> item.setSparrowTag(new StringTag(filling), TAG);
    }

    public static boolean isMarked(Item item) {
        return STEAMER.equals(item.id()) && item.getSparrowTag(TAG) != null;
    }

    public static Prepared prepare(Item stack) {
        if (!STEAMER.equals(stack.id()) || !(stack.getSparrowTag(TAG) instanceof StringTag tag)) return null;
        Key raw = ingredient(tag.getAsString());
        if (raw == null) return null;
        var recipes = FoodRecipeRegistry.instance();
        return recipes.readSnapshot(() -> {
            Item food = InventoryUtils.createOrEmpty(raw);
            if (food.isEmpty() || !food.id().equals(raw)) return null;
            CookingPlan plan = recipes.planAccurate(ApplianceType.STEAMER,raw,TICKS).withWorkRequired(TICKS);
            return plan.valid() ? new Prepared(food,plan) : null;
        });
    }

    private static Key ingredient(String marker) {
        if (marker == null) return null;
        return switch (marker) {
            case "raw_dough_v1" -> Key.of("kaleidoscopecookery:raw_dough");
            case "stuffed_dough_food_v1" -> Key.of("kaleidoscopecookery:stuffed_dough_food");
            default -> null;
        };
    }

    public record Prepared(Item ingredient, CookingPlan plan) {}
}
