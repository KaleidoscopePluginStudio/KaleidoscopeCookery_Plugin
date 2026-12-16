package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.kaleidoscope.lib.lang.LibLang;
import net.momirealms.craftengine.core.item.recipe.CustomCookingRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomShapedRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomShapelessRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomSmithingTransformRecipe;
import net.momirealms.craftengine.core.item.recipe.Ingredient;
import net.momirealms.craftengine.core.item.recipe.Recipe;
import net.momirealms.craftengine.core.item.recipe.RecipeManager;
import net.momirealms.craftengine.core.item.recipe.RecipeType;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.UniqueKey;

/**
 * Shared CraftEngine recipe-to-{@link RecipeEntry} conversion helpers for addon recipe guides.
 */
public final class CraftEngineRecipeEntries {
    private CraftEngineRecipeEntries() { }

    public static List<String> describeStations(List<RecipeHub.Station> stations, String stationFilter) {
        List<String> lines = new ArrayList<>();
        for (RecipeHub.Station entry : stations) {
            if (!"all".equalsIgnoreCase(stationFilter) && !entry.id().equalsIgnoreCase(stationFilter)) {
                continue;
            }
            for (RecipeEntry recipe : entry.snapshot()) {
                String inputs = recipe.inputs().stream()
                        .map(slot -> String.join("/", slot.choices()) + (slot.count() > 1 ? " ×" + slot.count() : ""))
                        .collect(Collectors.joining(" + "));
                lines.add(entry.title() + ": " + inputs + " → " + recipe.result().itemId() + " ×" + recipe.result().count());
            }
        }
        return lines;
    }

    public static List<String> ingredientIds(Ingredient ingredient) {
        if (ingredient == null) {
            return List.of();
        }
        var distinct = new HashSet<String>();
        for (UniqueKey uniqueKey : ingredient.items()) distinct.add(uniqueKey.key().asString());
        return distinct.stream().sorted().toList();
    }

    public static int clampCount(int count) {
        return Math.max(1, Math.min(64, count));
    }

    public static String stripNamespace(String id) {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    public static String formatSeconds(int ticks) {
        return LibLang.seconds(ticks);
    }

    public static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> Integer.toString(level);
        };
    }

    public static List<RecipeEntry> collectAllCooking(String namespace) {
        RecipeManager manager = CraftEngine.instance().recipeManager();
        List<RecipeEntry> list = new ArrayList<>();
        collectCooking(manager, namespace, RecipeType.SMELTING, RecipeText.ref("recipe.cooking.smelting"), list);
        collectCooking(manager, namespace, RecipeType.SMOKING, RecipeText.ref("recipe.cooking.smoking"), list);
        collectCooking(manager, namespace, RecipeType.CAMPFIRE_COOKING, RecipeText.ref("recipe.cooking.campfire"), list);
        collectCooking(manager, namespace, RecipeType.BLASTING, RecipeText.ref("recipe.cooking.blasting"), list);
        list.sort(Comparator.comparing(RecipeEntry::id));
        return list;
    }

    public static void collectCooking(RecipeManager manager, String namespace, RecipeType type,
                                      String label, List<RecipeEntry> out) {
        for (Recipe recipe : manager.recipesByType(type)) {
            if (!namespace.equals(recipe.id().namespace()) || !(recipe instanceof CustomCookingRecipe cooking)) {
                continue;
            }
            List<String> choices = ingredientIds(cooking.ingredient());
            if (choices.isEmpty()) {
                continue;
            }
            RecipeEntry.Builder builder = RecipeEntry.builder(
                            cooking.id().asString(),
                            cooking.result().item().id().asString(),
                            clampCount(cooking.result().count())
                    )
                    .input(choices, clampCount(cooking.ingredient().count()))
                    .note(RecipeText.ref("recipe.cooking.station", label))
                    .note(RecipeText.ref("recipe.cooking.duration", cooking.cookingTime()))
                    .searchTerm(label)
                    .searchTerm(type.id());
            if (cooking.experience() > 0f) {
                builder.note(RecipeText.ref("recipe.cooking.exp", cooking.experience()));
            }
            out.add(builder.build());
        }
    }

    public static RecipeEntry buildShapedEntry(CustomShapedRecipe shaped) {
        String[] rows = shaped.pattern().pattern();
        Map<Character, Ingredient> map = shaped.pattern().ingredients();
        Map<List<String>, Integer> aggregated = new LinkedHashMap<>();
        for (String row : rows) {
            for (int i = 0; i < row.length(); i++) {
                char symbol = row.charAt(i);
                if (symbol == ' ') {
                    continue;
                }
                Ingredient ingredient = map.get(symbol);
                if (ingredient == null) {
                    continue;
                }
                List<String> choices = ingredientIds(ingredient);
                if (choices.isEmpty()) {
                    return null;
                }
                aggregated.merge(choices, Math.max(1, ingredient.count()), Integer::sum);
            }
        }
        if (aggregated.isEmpty()) {
            return null;
        }
        RecipeEntry.Builder builder = RecipeEntry.builder(
                shaped.id().asString(),
                shaped.result().item().id().asString(),
                clampCount(shaped.result().count())
        );
        int slots = 0;
        for (Map.Entry<List<String>, Integer> entry : aggregated.entrySet()) {
            if (slots >= RecipeEntry.MAX_INPUTS) {
                break;
            }
            builder.input(entry.getKey(), clampCount(entry.getValue()));
            slots++;
        }
        builder.note(RecipeText.ref("recipe.conditional.shaped"));
        builder.note(RecipeText.ref("recipe.conditional.pattern", String.join(" / ", rows)));
        builder.searchTerm(RecipeText.ref("recipe.conditional.tag"));
        return builder.build();
    }

    public static RecipeEntry buildShapelessEntry(CustomShapelessRecipe shapeless) {
        Map<List<String>, Integer> aggregated = new LinkedHashMap<>();
        for (Ingredient ingredient : shapeless.ingredientsInUse()) {
            List<String> choices = ingredientIds(ingredient);
            if (choices.isEmpty()) {
                return null;
            }
            aggregated.merge(choices, Math.max(1, ingredient.count()), Integer::sum);
        }
        if (aggregated.isEmpty()) {
            return null;
        }
        RecipeEntry.Builder builder = RecipeEntry.builder(
                shapeless.id().asString(),
                shapeless.result().item().id().asString(),
                clampCount(shapeless.result().count())
        );
        int slots = 0;
        for (Map.Entry<List<String>, Integer> entry : aggregated.entrySet()) {
            if (slots >= RecipeEntry.MAX_INPUTS) {
                break;
            }
            builder.input(entry.getKey(), clampCount(entry.getValue()));
            slots++;
        }
        builder.note(RecipeText.ref("recipe.conditional.shapeless"));
        builder.searchTerm(RecipeText.ref("recipe.conditional.tag"));
        return builder.build();
    }

    public static RecipeEntry buildSmithingEntry(CustomSmithingTransformRecipe smithing,
                                                 String note,
                                                 String... searchTerms) {
        List<String> templateIds = ingredientIds(smithing.template());
        List<String> baseIds = ingredientIds(smithing.base());
        List<String> additionIds = ingredientIds(smithing.addition());
        if (baseIds.isEmpty()) {
            return null;
        }
        RecipeEntry.Builder builder = RecipeEntry.builder(
                        smithing.id().asString(),
                        smithing.result().item().id().asString(),
                        clampCount(smithing.result().count())
                )
                .ordered(true);
        if (note != null && !note.isEmpty()) {
            builder.note(note);
        }
        if (searchTerms != null) {
            for (String term : searchTerms) {
                builder.searchTerm(term);
            }
        }
        if (!templateIds.isEmpty()) {
            builder.input(new RecipeEntry.InputSlot(
                    templateIds,
                    clampCount(smithing.template().count()),
                    false,
                    null,
                    List.of(RecipeText.ref("recipe.smithing.template"))
            ));
        }
        builder.input(new RecipeEntry.InputSlot(
                baseIds,
                clampCount(smithing.base().count()),
                false,
                null,
                List.of(RecipeText.ref("recipe.smithing.base"))
        ));
        if (!additionIds.isEmpty()) {
            builder.input(new RecipeEntry.InputSlot(
                    additionIds,
                    clampCount(smithing.addition().count()),
                    false,
                    null,
                    List.of(RecipeText.ref("recipe.smithing.addition"))
            ));
        }
        return builder.build();
    }
}
