package net.kaleidoscope.cookery.recipe;

import net.momirealms.craftengine.core.util.Key;
import java.util.*;

/** Exact slots or source distinct-item matching; only distinct-input batches grade yield. */
public record ExactFoodRecipe(Key id, Key result, ApplianceType cook, List<Set<Key>> ingredients,
                              List<Key> liquids, Key carrier, int resultCount, int cookingTime, int stirFryCount,
                              boolean distinctInputs, Key carrierTag, boolean syrup) {
    public ExactFoodRecipe(Key id, Key result, ApplianceType cook, List<Set<Key>> ingredients,
                           List<Key> liquids, Key carrier, int resultCount, int cookingTime, int stirFryCount,
                           boolean distinctInputs, Key carrierTag) {
        this(id, result, cook, ingredients, liquids, carrier, resultCount, cookingTime, stirFryCount, distinctInputs, carrierTag, false);
    }
    public ExactFoodRecipe(Key id, Key result, ApplianceType cook, List<Set<Key>> ingredients,
                           List<Key> liquids, Key carrier, int resultCount, int cookingTime, int stirFryCount, boolean distinctInputs) {
        this(id, result, cook, ingredients, liquids, carrier, resultCount, cookingTime, stirFryCount, distinctInputs, null, false);
    }
    public ExactFoodRecipe(Key id, Key result, ApplianceType cook, List<Set<Key>> ingredients,
                           List<Key> liquids, Key carrier, int resultCount, int cookingTime, int stirFryCount) {
        this(id, result, cook, ingredients, liquids, carrier, resultCount, cookingTime, stirFryCount, false, null, false);
    }
    public ExactFoodRecipe {
        Objects.requireNonNull(id); Objects.requireNonNull(result);
        ingredients = ingredients.stream().map(Set::copyOf).toList(); liquids = List.copyOf(liquids);
        if (cook != ApplianceType.POT && cook != ApplianceType.STOCKPOT || ingredients.isEmpty() || ingredients.size() > 9
                || ingredients.stream().anyMatch(Set::isEmpty) || resultCount < 1 || resultCount > 64
                || cook == ApplianceType.STOCKPOT && resultCount > 9 || cookingTime < 0 || stirFryCount < 0
                || carrierTag != null && (cook != ApplianceType.POT || carrier == null)
                || syrup && cook != ApplianceType.STOCKPOT)
            throw new IllegalArgumentException("Invalid exact cooking recipe");
    }
    public boolean matches(ApplianceType appliance, List<Key> inputs, Key liquid) {
        if (inputs.size() > 9) return false;
        return matchesSlots(appliance, distinctInputs ? distinct(inputs) : inputs, liquid);
    }

    // At most nine inputs. Don't allocate a set (or any collection for already unique slots).
    static List<Key> distinct(List<Key> inputs) {
        ArrayList<Key> unique = null;
        for (int i = 1; i < inputs.size(); i++) {
            Key current = inputs.get(i);
            if (unique != null) {
                if (!unique.contains(current)) unique.add(current);
            } else if (inputs.indexOf(current) < i) {
                unique = new ArrayList<>(inputs.subList(0, i));
            }
        }
        return unique == null ? inputs : unique;
    }

    boolean matchesSlots(ApplianceType appliance, List<Key> inputs, Key liquid) {
        if (cook != appliance || inputs.size() != ingredients.size()
                || cook == ApplianceType.STOCKPOT && !liquids.isEmpty() && (liquid == null || !liquids.contains(liquid))) return false;
        int[] assigned = new int[ingredients.size()]; Arrays.fill(assigned, -1);
        for (int input = 0; input < inputs.size(); input++) if (!assign(input, inputs, assigned, new boolean[assigned.length])) return false;
        return true;
    }
    // Overlapping alternatives require reassignment; greedy matching can reject a valid recipe.
    private boolean assign(int input, List<Key> inputs, int[] assigned, boolean[] visited) {
        for (int group = 0; group < ingredients.size(); group++) {
            if (visited[group] || !ingredients.get(group).contains(inputs.get(input))) continue;
            visited[group] = true;
            if (assigned[group] < 0 || assign(assigned[group], inputs, assigned, visited)) { assigned[group] = input; return true; }
        }
        return false;
    }
    public CookingPlan plan(int defaultWork) {
        return plan(defaultWork, null, 0);
    }

    public CookingPlan plan(int defaultWork, List<Key> inputs, long worldSeed) {
        if (!DeviceCrafting.allowed(this)) return CookingPlan.invalid();
        // The exact pot controller snapshots time and zero-stir recipes separately from the legacy work field.
        int work = cook == ApplianceType.POT ? stirFryCount : cookingTime;
        CookingPlan.Output output = distinctInputs && inputs != null && !syrup
                ? CookingPlan.graded(cook, result, resultCount,
                    ict.minesunshineone.cookery.recipe.SourceCookingQuality.evaluate(inputs, ingredients, id, worldSeed))
                : new CookingPlan.Output(result, resultCount, List.of(), null);
        return new CookingPlan(true, true, id, work > 0 ? work : Math.max(1, defaultWork), ingredients.size(), carrier,
                List.of(output), List.of(), null, carrierTag, syrup);
    }
}
