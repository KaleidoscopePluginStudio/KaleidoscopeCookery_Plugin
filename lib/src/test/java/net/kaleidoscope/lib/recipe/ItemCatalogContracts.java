package net.kaleidoscope.lib.recipe;

import java.util.Random;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public final class ItemCatalogContracts {
    private record Recipe(String fluid, int size, int order) { }

    public static void main(String[] args) {
        matching();
        List<Recipe> source = new ArrayList<>();
        for (int i = 0; i < 100; i++) source.add(new Recipe("liquid" + (i % 3), i % 5, i));
        var index = new FluidRecipeIndex<>(source, Recipe::fluid, Recipe::size);
        for (int fluid = 0; fluid < 4; fluid++) {
            for (int size = 0; size < 6; size++) {
                String id = "liquid" + fluid;
                int count = size;
                var expected = source.stream().filter(r -> r.fluid().equals(id) && r.size() == count).toList();
                check(expected.equals(index.candidates(id, count)), "candidate order or membership");
            }
        }
        source.clear();
        var before = index.candidates("liquid0", 0);
        check(before.getFirst().order() == 0 && before.size() == 7, "published lists must be independent");
        try {
            before.clear();
            throw new AssertionError("mutable candidates");
        } catch (UnsupportedOperationException expected) { }

        var calls = new AtomicInteger();
        var selectors = new IngredientSelectors(tag -> {
            calls.incrementAndGet();
            return tag.equals("test:fruit") ? List.of("test:apple", "test:apple") : List.of();
        });
        var group = IngredientSelectors.alternatives(List.of("#test:fruit|test:pear", "test:pear", "#test:missing"));
        check(selectors.resolve(group).equals(Set.of("test:apple", "test:pear")), "union");
        check(selectors.tag("test:missing").isEmpty() && selectors.tag("test:fruit").size() == 1
                && calls.get() == 2, "one positive/negative lookup per generation");
        var reloaded = new IngredientSelectors(tag -> List.of("test:orange"));
        check(reloaded.tag("test:fruit").equals(Set.of("test:orange")), "fresh tag snapshot");
        System.out.println("ItemCatalogContracts: ALL PASSED");
    }

    private static void matching() {
        // Exhaustive slot permutations as an independent reference for both matching paths.
        Random random = new Random(41);
        for (int size = 0; size <= 6; size++) {
            for (int trial = 0; trial < 500; trial++) {
                List<Set<String>> groups = new ArrayList<>();
                List<String> slots = new ArrayList<>();
                for (int i = 0; i < size; i++) {
                    Set<String> alternatives = new HashSet<>();
                    for (int j = 0; j < 4; j++) if (random.nextBoolean()) alternatives.add("test:" + j);
                    groups.add(alternatives);
                    slots.add("test:" + random.nextInt(4));
                }
                check(StationRecipe.matches(groups, slots) == reference(groups, slots), "matching parity " + size);
                slots.add("test:extra");
                check(!StationRecipe.matches(groups, slots), "extra slots must not match");
            }
        }
        for (String malformed : List.of("", "#", "a|", "|b", "a||b")) {
            try {
                IngredientSelectors.parse(malformed);
                throw new AssertionError("accepted malformed selector " + malformed);
            } catch (IllegalArgumentException expected) { }
        }
    }

    private static boolean reference(List<Set<String>> groups, List<String> slots) {
        if (slots.isEmpty()) return true;
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).contains(slots.getFirst())) {
                var remaining = new ArrayList<>(groups);
                remaining.remove(i);
                if (reference(remaining, slots.subList(1, slots.size()))) return true;
            }
        }
        return false;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
