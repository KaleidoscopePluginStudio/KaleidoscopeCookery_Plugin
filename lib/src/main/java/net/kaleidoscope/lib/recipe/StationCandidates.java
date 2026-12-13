package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Candidates are already sorted by specificity, then source order. Never intersect by recipe ID. */
final class StationCandidates {
    private final List<StationRecipe> all;
    private final Map<String, List<StationRecipe>> byItem;

    StationCandidates(List<StationRecipe> sorted) {
        all = List.copyOf(sorted);
        // Don't build a second large tag expansion or penalise tiny stations.
        if (all.size() < 8 || all.stream().flatMap(r -> r.ingredients().stream())
                .mapToLong(java.util.Set::size).sum() > 65_536) {
            byItem = Map.of();
            return;
        }
        var index = new HashMap<String, List<StationRecipe>>();
        var seen = new HashSet<String>();
        for (StationRecipe recipe : all) {
            seen.clear();
            for (var group : recipe.ingredients()) {
                for (String item : group) {
                    if (seen.add(item)) index.computeIfAbsent(item, ignored -> new ArrayList<>()).add(recipe);
                }
            }
        }
        index.replaceAll((item, values) -> List.copyOf(values));
        byItem = Map.copyOf(index);
    }

    List<StationRecipe> candidates(List<String> input) {
        List<StationRecipe> best = all;
        if (!byItem.isEmpty()) {
            for (int i = 0; i < input.size(); i++) {
                var bucket = byItem.get(input.get(i));
                if (bucket == null) return List.of();
                if (bucket.size() < best.size()) best = bucket;
            }
        }
        return best;
    }

    StationRecipe match(List<String> input) {
        var candidates = candidates(input);
        for (int i = 0; i < candidates.size(); i++) {
            StationRecipe recipe = candidates.get(i);
            if (recipe.matches(input)) return recipe;
        }
        return null;
    }
}
