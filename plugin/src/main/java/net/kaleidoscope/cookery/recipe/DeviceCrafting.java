package net.kaleidoscope.cookery.recipe;

import net.kaleidoscope.lib.recipe.CraftingPolicy;
import net.momirealms.craftengine.core.util.Key;

/** Admission for new batches only. Never gate recovery of a saved plan or a finished item. */
public final class DeviceCrafting {
    private DeviceCrafting() { }

    private static String id(Key key) {
        return key == null ? null : key.asString();
    }

    public static boolean allowedResult(Key result) {
        return !CraftingPolicy.restricted() || CraftingPolicy.allowedResult(id(result));
    }

    /** A weighted roll is indivisible: filtering individual outcomes would change the odds. */
    public static boolean allowed(Object recipe) {
        if (!CraftingPolicy.restricted()) return true;
        return switch (recipe) {
            case ExactFoodRecipe r -> CraftingPolicy.allowed(id(r.id()), id(r.result()));
            case FlexFoodRecipe r -> CraftingPolicy.allowed(id(r.id()), id(r.result()));
            case TeapotRecipe r -> CraftingPolicy.allowed(id(r.id()), id(r.result()));
            case AccurateFoodRecipe r -> {
                String key = id(r.id());
                for (var result : r.results()) if (!CraftingPolicy.allowed(key, id(result.key()))) yield false;
                yield !r.results().isEmpty();
            }
            case ChoppingBoardRecipe r -> {
                String key = id(r.id());
                for (var result : r.results()) if (!CraftingPolicy.allowed(key, id(result.key()))) yield false;
                if (r.mode() == ChoppingMode.SINGLE_EXTRA) {
                    for (var extra : r.extras()) if (!CraftingPolicy.allowed(key, id(extra.key()))) yield false;
                }
                yield !r.results().isEmpty();
            }
            default -> throw new IllegalArgumentException("Unknown appliance recipe: " + recipe);
        };
    }

    static <T> T admitted(T recipe) {
        return recipe == null || allowed(recipe) ? recipe : null;
    }
}
