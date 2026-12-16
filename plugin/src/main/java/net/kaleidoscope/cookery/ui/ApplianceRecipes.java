package net.kaleidoscope.cookery.ui;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.cookery.recipe.AccurateFoodRecipe;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.kaleidoscope.cookery.recipe.ExactFoodRecipe;
import net.kaleidoscope.lib.recipe.CraftingPolicy;
import net.kaleidoscope.cookery.recipe.FlexFoodRecipe;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.TeapotRecipe;

/** Shared recipe data only. Viewer-specific icons, actions and permission checks stay in the menu. */
record ApplianceRecipes(long generation, Object policy, List<AccurateFoodRecipe> accurate, List<ExactFoodRecipe> exact,
                        List<FlexFoodRecipe> flex, List<ChoppingBoardRecipe> chopping, List<TeapotRecipe> teapot) {
    private record Key(ApplianceType cook, boolean editable) { }
    private static final Map<Key, ApplianceRecipes> CACHE = new ConcurrentHashMap<>();

    static ApplianceRecipes get(ApplianceType cook, boolean editable) {
        FoodRecipeRegistry registry = FoodRecipeRegistry.instance();
        long generation = registry.generation();
        Key key = new Key(cook, editable);
        // Recipe and policy snapshots advance independently. Do not rescan every dish on a menu click.
        Object policy = CraftingPolicy.revision();
        ApplianceRecipes cached = CACHE.get(key);
        if (cached != null && cached.generation == generation && cached.policy == policy) return cached;
        ApplianceRecipes recipes = registry.readSnapshot(() -> new ApplianceRecipes(generation, policy,
                List.copyOf(editable ? registry.menuAccurateRecipes(cook) : registry.accurateRecipes(cook)),
                List.copyOf(registry.menuExactRecipes(cook)),
                List.copyOf(editable ? registry.menuFlexRecipes(cook) : registry.flexRecipes(cook)),
                cook != ApplianceType.CHOPPING_BOARD ? List.of()
                        : editable ? registry.menuChoppingRecipes() : registry.choppingRecipes(),
                cook != ApplianceType.TEAPOT ? List.of()
                        : editable ? registry.menuTeapotRecipes() : registry.teapotRecipes()));
        if (recipes.current() && !registry.isConfigurationWriter()) {
            CACHE.put(key, recipes);
        }
        return recipes;
    }

    boolean current() {
        return FoodRecipeRegistry.instance().generation() == generation && CraftingPolicy.revision() == policy;
    }

    int size() {
        return accurate.size() + exact.size() + flex.size() + chopping.size() + teapot.size();
    }
}
