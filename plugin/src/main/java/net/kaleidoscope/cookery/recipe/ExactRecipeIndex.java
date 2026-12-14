package net.kaleidoscope.cookery.recipe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.momirealms.craftengine.core.util.Key;

/** Immutable per-generation candidates. Every matching recipe must accept the first input somewhere. */
final class ExactRecipeIndex {
    private record Bucket(ApplianceType cook, boolean distinct, int size, Key input) { }
    private final Map<Bucket, List<ExactFoodRecipe>> candidates;

    ExactRecipeIndex(List<ExactFoodRecipe> ordered) {
        var buckets = new HashMap<Bucket, List<ExactFoodRecipe>>();
        for (var recipe : ordered) {
            var keys = new HashSet<Key>();
            recipe.ingredients().forEach(keys::addAll);
            for (Key key : keys) {
                var bucket = new Bucket(recipe.cook(), recipe.distinctInputs(), recipe.ingredients().size(), key);
                buckets.computeIfAbsent(bucket, ignored -> new ArrayList<>()).add(recipe);
            }
        }
        buckets.replaceAll((key, values) -> List.copyOf(values));
        candidates = Map.copyOf(buckets);
    }

    ExactFoodRecipe find(ApplianceType type, List<Key> inputs, Key liquid) {
        if (inputs.isEmpty() || inputs.size() > 9) return null;
        var exact = lookup(type, inputs, liquid, false);
        if (exact != null) return exact;
        // Source recipes ignore duplicates for matching, but quality still uses the full input list.
        return lookup(type, ExactFoodRecipe.distinct(inputs), liquid, true);
    }

    private ExactFoodRecipe lookup(ApplianceType type, List<Key> inputs, Key liquid, boolean distinct) {
        var bucket = new Bucket(type, distinct, inputs.size(), inputs.getFirst());
        for (var recipe : candidates.getOrDefault(bucket, List.of())) {
            if (recipe.matchesSlots(type, inputs, liquid)) return recipe;
        }
        return null;
    }
}
