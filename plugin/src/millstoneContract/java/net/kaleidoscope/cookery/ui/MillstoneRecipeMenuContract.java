package net.kaleidoscope.cookery.ui;

import java.util.List;
import net.kaleidoscope.cookery.recipe.AccurateFoodRecipe;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.WeightedResult;
import net.momirealms.craftengine.core.util.Key;

/** Uses the real registry without a server. Run on the millstoneContract runtime classpath. */
public final class MillstoneRecipeMenuContract {
    public static void main(String[] args) {
        var registry = FoodRecipeRegistry.instance();
        var cook = ApplianceType.MILLSTONE;
        var published = recipe("demo:published");
        var authored = recipe("demo:authored");
        registry.atomicUpdate(() -> {
            registry.registerAccurate(published);
            registry.registerMenuAccurate(authored);
        });
        var browse = ApplianceRecipes.get(cook, false);
        var edit = ApplianceRecipes.get(cook, true);
        check(browse.accurate().equals(List.of(published)), "browse data");
        check(edit.accurate().equals(List.of(authored)), "edit data");
        check(ApplianceRecipes.get(cook, false) == browse, "warm cache");
        check(ApplianceRecipes.get(ApplianceType.POT, false).size() == 0, "separate appliances");
        var changed = recipe("demo:replacement");
        registry.atomicUpdate(() -> {
            registry.removeAccurate(published.id());
            registry.registerAccurate(changed);
        });
        check(!browse.current() && !edit.current(), "old callbacks invalidated");
        check(ApplianceRecipes.get(cook, false).accurate().equals(List.of(changed)), "same-size live edit");
        check(ApplianceRecipes.get(cook, true).accurate().equals(List.of(authored)), "edit still separate");
        System.out.println("MillstoneRecipeMenuContract passed.");
    }

    private static AccurateFoodRecipe recipe(String result) {
        return new AccurateFoodRecipe(Key.of("demo:mill"), Key.of("minecraft:wheat"),
                List.of(new WeightedResult(Key.of(result), 1)), ApplianceType.MILLSTONE, 0, 1, List.of());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
