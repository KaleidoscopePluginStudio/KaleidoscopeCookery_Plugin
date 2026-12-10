package ict.minesunshineone.cookery.recipe;

import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;

/** Display-only replacements; the appliance keeps the original ingredient and its complete data. */
public enum IngredientModels {
    POT, STOCKPOT_COOKING, STOCKPOT_FINISHED, MILLSTONE, STEAMER;

    public Item display(Item original) {
        // shortcut: cached device frames pick remapped keys on their next render rebuild, not immediately during CE reload.
        if (ItemUtils.isEmpty(original)) return original;
        Key model = FoodRecipeRegistry.instance().ingredientModel(this, original.id());
        if (model == null) return original;
        Item display = InventoryUtils.createOrEmpty(model);
        return ItemUtils.isEmpty(display) ? original : display.count(original.count());
    }
}
