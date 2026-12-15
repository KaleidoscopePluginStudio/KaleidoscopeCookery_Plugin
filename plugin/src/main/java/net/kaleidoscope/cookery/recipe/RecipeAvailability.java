package net.kaleidoscope.cookery.recipe;

import net.kaleidoscope.cookery.api.ItemTags;
import net.kaleidoscope.lib.recipe.AvailableIngredients;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.ConfigValue;
import net.momirealms.craftengine.core.util.Key;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** Checks one recipe before it reaches the matcher, menu, carrier index or input whitelist. */
final class RecipeAvailability {
    private static final Key AIR = Key.of("minecraft:air");
    private final AvailableIngredients ingredients;
    private final Set<String> missing = new LinkedHashSet<>();

    private RecipeAvailability(AvailableIngredients ingredients, ConfigSection section) {
        this.ingredients = ingredients;
        for (Key item : section.getList("required-items", ConfigValue::getAsIdentifier)) require("required", item);
        for (Key tag : section.getList("required-tags", ConfigValue::getAsIdentifier)) {
            if (ingredients.tag(tag).isEmpty()) missing.add("#" + tag.asString());
        }
    }

    private void require(String role, Key item) {
        if (!ingredients.available(item)) missing.add(role + ":" + item.asString());
    }

    private boolean ready(Key id, ApplianceType cook, boolean sourceFuzzy) {
        if (missing.isEmpty()) return true;
        FoodRecipeRegistry.instance().recordMissing(new FoodRecipeRegistry.MissingIngredients(
                id, cook, sourceFuzzy, List.copyOf(missing)));
        return false;
    }

    /** Preserve opt-in checks for single-input devices; never silently reweight a result list. */
    static boolean device(ConfigSection section, Key id, ApplianceType cook, Key input, Stream<Key> outputs) {
        if (!section.getBoolean("require_available_items", false)
                && section.get("required-items") == null && section.get("required-tags") == null) return true;
        var check = new RecipeAvailability(ItemTags.instance().availableIngredients(), section);
        check.require("input", input);
        outputs.forEach(output -> check.require("result", output));
        return check.ready(id, cook, false);
    }

    static boolean registerCooking(AvailableIngredients ingredients, ConfigSection section, Key id,
                                   ApplianceType cook, boolean sourceFuzzy) {
        var check = new RecipeAvailability(ingredients, section);
        List<String> slots = section.getStringList("ingredients");
        if (slots.isEmpty() || slots.size() > 9) throw new IllegalArgumentException(section.path() + " requires 1-9 ingredients");
        List<String> tags = section.getStringList("ingredient_tags");
        if (section.get("ingredient_tags") != null && tags.size() != slots.size()) {
            throw new IllegalArgumentException(section.path() + ".ingredient_tags must parallel the ingredient slots");
        }
        List<Set<Key>> groups = new ArrayList<>(slots.size());
        for (int i = 0; i < slots.size(); i++) {
            String selector = slots.get(i);
            // Older packs supply parallel unprefixed tags as alternatives to the literal slot.
            if (!tags.isEmpty() && !tags.get(i).isBlank()) {
                StringBuilder combined = new StringBuilder(selector);
                for (String tag : tags.get(i).split("\\|", -1)) combined.append("|#").append(tag.trim());
                selector = combined.toString();
            }
            // Templates use a lone air slot to switch a recipe off, not as a missing provider.
            if (AIR.asString().equals(selector.trim())) return false;
            Set<Key> choices = ingredients.resolve(selector);
            if (choices.isEmpty()) check.missing.add(selector);
            groups.add(choices);
        }
        Key result = section.getNonNullIdentifier("result");
        Key carrier = section.getIdentifier("carrier", AIR);
        check.require("result", result);
        if (!AIR.equals(carrier)) check.require("carrier", carrier);
        List<Key> liquidIds = cook == ApplianceType.STOCKPOT
                ? section.getList("liquid", ConfigValue::getAsIdentifier) : List.of();
        List<Key> liquids = liquidIds.stream().filter(ingredients::available).toList();
        // Dropping the last required bucket would turn the recipe into a wildcard.
        if (!liquidIds.isEmpty() && liquids.isEmpty()) {
            check.missing.add("liquid:" + String.join("|", liquidIds.stream().map(Key::asString).toList()));
        }
        int time = RecipeProcessingFields.optionalPositive(section, "cooking_time", "cooking-time");
        int stirs = RecipeProcessingFields.optionalPositive(section, "stir_fry_count", "stir-fry-count");
        Key carrierTag = parseCarrierTag(section);
        if (!check.ready(id, cook, sourceFuzzy)) return false;
        FoodRecipeRegistry.instance().registerExact(new ExactFoodRecipe(id, result, cook, groups, liquids,
                AIR.equals(carrier) ? null : carrier, section.getInt("count", 1), time, stirs, sourceFuzzy,
                carrierTag, cook == ApplianceType.STOCKPOT && section.getBoolean("syrup", false)));
        return true;
    }

    private static Key parseCarrierTag(ConfigSection section) {
        if (section.get("carrier_tag") == null) return null;
        String tag = section.getString("carrier_tag", "").trim();
        if (!tag.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException(section.path() + ".carrier_tag requires a namespaced item tag without #");
        }
        return Key.of(tag);
    }
}
