package net.kaleidoscope.lib.recipe;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable workstation recipe supporting bipartite ingredient-group matching.
 */
public record StationRecipe(
        String id,
        String station,
        List<Set<String>> ingredients,
        String result,
        int count,
        int ticks,
        String carrier,
        String remainder
) {
    public StationRecipe {
        ingredients = ingredients.stream().map(Set::copyOf).toList();
        if (ingredients.isEmpty() || ingredients.size() > 16
                || ingredients.stream().anyMatch(Set::isEmpty)
                || count < 1 || count > 64 || ticks < 1 || result.isBlank()) {
            throw new IllegalArgumentException("Invalid workstation recipe: " + id);
        }
    }

    /** Build at reload time. Smaller alternatives win; equally specific recipes keep source order. */
    public static Map<String, StationRecipe> singleInputIndex(List<StationRecipe> recipes) {
        Map<String, StationRecipe> winners = new HashMap<>();
        for (StationRecipe recipe : recipes) {
            if (recipe.ingredients.size() != 1) continue;
            Set<String> choices = recipe.ingredients.getFirst();
            for (String id : choices) {
                StationRecipe previous = winners.get(id);
                if (previous == null || choices.size() < previous.ingredients.getFirst().size()) winners.put(id, recipe);
            }
        }
        return Map.copyOf(winners);
    }

    public boolean matches(List<String> input) {
        return matches(this.ingredients, input);
    }

    public static boolean matches(List<Set<String>> ingredients, List<String> input) {
        if (input.size() != ingredients.size()) {
            return false;
        }
        if (input.size() == 1) return ingredients.getFirst().contains(input.getFirst());
        // Small machines have at most four occupied slots. Backtrack without per-candidate arrays;
        // keep the polynomial augmenting-path algorithm for larger workstations.
        if (input.size() <= 4) return matchSmall(ingredients, input, 0, 0);
        boolean[] visited = new boolean[input.size()];
        int[] owners = new int[input.size()];
        Arrays.fill(owners, -1);
        for (int group = 0; group < ingredients.size(); group++) {
            Arrays.fill(visited, false);
            if (!assign(ingredients, input, owners, visited, group)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchSmall(List<Set<String>> groups, List<String> input, int group, int used) {
        if (group == groups.size()) return true;
        Set<String> options = groups.get(group);
        for (int slot = 0; slot < input.size(); slot++) {
            int bit = 1 << slot;
            if ((used & bit) == 0 && options.contains(input.get(slot))
                    && matchSmall(groups, input, group + 1, used | bit)) return true;
        }
        return false;
    }

    private static boolean assign(List<Set<String>> ingredients, List<String> input,
                                  int[] owners, boolean[] visited, int group) {
        for (int slot = 0; slot < input.size(); slot++) {
            if (!visited[slot] && ingredients.get(group).contains(input.get(slot))) {
                visited[slot] = true;
                if (owners[slot] == -1 || assign(ingredients, input, owners, visited, owners[slot])) {
                    owners[slot] = group;
                    return true;
                }
            }
        }
        return false;
    }

    public boolean accepts(String item) {
        return this.ingredients.stream().anyMatch(group -> group.contains(item));
    }
}
