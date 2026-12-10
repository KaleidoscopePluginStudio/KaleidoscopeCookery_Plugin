package ict.minesunshineone.cookery.recipe;

import net.kaleidoscope.cookery.recipe.DishQuality;
import net.momirealms.craftengine.core.util.Key;
import java.util.*;

/** Original seed/recipe-specific quality, evaluated once when a source fuzzy batch starts. */
public final class SourceCookingQuality {
    private SourceCookingQuality() {}

    public static DishQuality evaluate(List<Key> inputs, List<Set<Key>> groups, Key id, long worldSeed) {
        if (inputs.isEmpty() || groups.isEmpty()) return DishQuality.POOR;
        int hash = 31 * id.namespace().hashCode() + id.value().hashCode();
        Random random = new Random(worldSeed * 31 + hash);
        if (groups.size() == 1) {
            if (inputs.size() <= 1) return DishQuality.POOR;
            if (inputs.size() <= 1 + random.nextInt(2)) return DishQuality.STANDARD;
            if (inputs.size() <= 2 + random.nextInt(2)) return DishQuality.EXCELLENT;
            return DishQuality.SUPERB;
        }
        List<Integer> weights = new ArrayList<>(groups.size());
        if (groups.size() == 2) {
            weights.add(2 + random.nextInt(3)); weights.add(1 + random.nextInt(2));
        } else if (groups.size() == 3) {
            weights.add(2 + random.nextInt(3)); weights.add(1 + random.nextInt(3)); weights.add(1 + random.nextInt(2));
        } else {
            for (int i = 0; i < groups.size(); i++) weights.add(1 + random.nextInt(2));
        }
        Collections.shuffle(weights, random);
        double dot = 0, inputNorm = 0, recipeNorm = 0;
        for (int i = 0; i < groups.size(); i++) {
            int amount = 0;
            for (Key input : inputs) if (groups.get(i).contains(input)) amount++;
            int weight = weights.get(i);
            dot += (double) amount * weight; inputNorm += (double) amount * amount; recipeNorm += (double) weight * weight;
        }
        if (inputNorm == 0) return DishQuality.POOR;
        double cosine = dot / (Math.sqrt(inputNorm) * Math.sqrt(recipeNorm));
        double score = Math.pow(cosine, 4) * (0.8 + 0.2 * inputs.size() / 9d);
        return DishQuality.of(Math.max(0, Math.min(1, score)));
    }
}
