package ict.minesunshineone.cookery.worldgen;

import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Turns a selected, resolved village loot record into the same learnable CE board used by normal cooking.
 * The caller owns the loot stack and current registry access. This adapter does not draw, register loot,
 * select recipes, access a world, or guess replacements for any missing ingredients.
 */
public final class VillageCookbookItem {
    public static final NamespacedKey SOURCE_RECIPE = new NamespacedKey("kaleidoscopecookery", "village_source_recipe");
    public static final NamespacedKey RESULT_COUNT = new NamespacedKey("kaleidoscopecookery", "village_recipe_result_count");
    public static final NamespacedKey FUZZY = new NamespacedKey("kaleidoscopecookery", "village_recipe_fuzzy");
    private VillageCookbookItem() {}

    /** Returns the original stack on an absent record or unavailable definition; never edits it in place. */
    public static ItemStack materialize(ItemStack blank, Optional<VillageCookbookSelector.Book> selected) {
        if (selected.isEmpty() || blank.isEmpty()) return blank;
        var manager = BukkitItemManager.instance();
        if (!manager.wrap(blank).id().equals(ItemKeys.RECIPE_ITEM_NO_RECIPE) || RecipeUtils.hasRecipe(blank)) return blank;
        var book = selected.get();
        var data = book.recipe();
        var key = parse(data.id());
        var result = parse(data.result());
        if (key == null || result == null || data.ingredients().isEmpty() || !available(result)) return blank;
        var ingredients = new ArrayList<Key>(data.ingredients().size());
        for (String id : data.ingredients()) {
            Key parsed = parse(id);
            if (parsed == null || !available(parsed)) return blank;
            ingredients.add(parsed);
        }

        var filled = InventoryUtils.createOrEmpty(ItemKeys.RECIPE_ITEM_HAS_RECIPE);
        if (filled.isEmpty() || !filled.id().equals(ItemKeys.RECIPE_ITEM_HAS_RECIPE)
                || !(filled.platformItem() instanceof ItemStack model) || blank.getType() != model.getType()) return blank;
        var icon = filled.getComponentAsJson("minecraft:item_model");
        var name = filled.getComponentAsJson("minecraft:item_name");
        if (icon == null || icon.isJsonNull() || name == null || name.isJsonNull()) return blank;
        // The two board definitions share the carrier. Use the filled native name/model but retain foreign components and PDC.
        var draft = manager.wrap(blank.clone()).customId(ItemKeys.RECIPE_ITEM_HAS_RECIPE);
        draft.setJsonComponent("minecraft:item_model", icon);
        draft.setJsonComponent("minecraft:item_name", name);
        var customModel = filled.getComponentAsJson("minecraft:custom_model_data");
        if (customModel == null || customModel.isJsonNull()) draft.removeComponent("minecraft:custom_model_data");
        else draft.setJsonComponent("minecraft:custom_model_data", customModel);
        var station = book.station() == VillageCookbookSelector.Station.POT ? ApplianceType.POT : ApplianceType.STOCKPOT;
        var plan = new CookingPlan(true, true, key, 1, ingredients.size(), null,
                List.of(new CookingPlan.Output(result, data.resultCount(), List.of(), null)), List.of());
        return RecipeUtils.recordCookingPlan(draft, station, plan, result, ingredients, null)
                .map(recorded -> (ItemStack) recorded.platformItem())
                .filter(recorded -> recorded.getAmount() == blank.getAmount() && manager.wrap(recorded).id().equals(ItemKeys.RECIPE_ITEM_HAS_RECIPE))
                .map(recorded -> recorded.editMeta(meta -> {
                    var pdc = meta.getPersistentDataContainer();
                    pdc.set(SOURCE_RECIPE, PersistentDataType.STRING, key.asString());
                    pdc.set(RESULT_COUNT, PersistentDataType.INTEGER, data.resultCount());
                    pdc.set(FUZZY, PersistentDataType.BYTE, (byte) (book.fuzzy() ? 1 : 0));
                }) ? recorded : blank).orElse(blank);
    }

    private static Key parse(String id) {
        // Refuse selectors, omitted namespaces and values that could inject another comma-delimited ingredient.
        return NamespacedKey.fromString(id) != null && id.indexOf(':') > 0 ? Key.of(id) : null;
    }

    private static boolean available(Key id) {
        var item = InventoryUtils.createOrEmpty(id);
        return !item.isEmpty() && item.id().equals(id);
    }
}
