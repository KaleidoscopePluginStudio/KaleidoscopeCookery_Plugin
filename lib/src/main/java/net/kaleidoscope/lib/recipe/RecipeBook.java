package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;

/**
 * CraftEngine configuration section parser for workstation recipes with tag-resolution reload support.
 */
public final class RecipeBook extends ItemRecipeCatalog<StationRecipe, RecipeBook.Snapshot> implements GameplayCatalog.Recipes {
    public record Status(int active, Map<String, Set<String>> inactive, Set<String> missing) { }

    record Snapshot(List<StationRecipe> all, Map<String, Set<String>> inactive,
                    Map<String, Map<Integer, StationCandidates>> byStation,
                    Map<String, Map<String, StationRecipe>> single,
                    Map<String, Set<String>> accepted,
                    Map<String, List<StationRecipe>> inSourceOrder, Map<String, StationCandidates> denied) {
        static Snapshot build(List<StationRecipe> recipes, Map<String, Set<String>> inactive) {
            Map<String, List<StationRecipe>> disabled = new HashMap<>();
            if (CraftingPolicy.restricted()) {
                var admitted = new ArrayList<StationRecipe>();
                for (var recipe : recipes) {
                    if (CraftingPolicy.allowed(recipe.id(), recipe.result())) admitted.add(recipe);
                    else disabled.computeIfAbsent(recipe.station(), ignored -> new ArrayList<>()).add(recipe);
                }
                recipes = List.copyOf(admitted);
            }
            Map<String, StationCandidates> denied = new HashMap<>();
            disabled.forEach((station, entries) -> denied.put(station, new StationCandidates(entries)));
            Map<String, Map<Integer, List<StationRecipe>>> buckets = new HashMap<>();
            Map<String, Set<String>> accepted = new HashMap<>();
            Map<String, List<StationRecipe>> ordered = new HashMap<>();
            for (StationRecipe recipe : recipes) {
                ordered.computeIfAbsent(recipe.station(), ignored -> new ArrayList<>()).add(recipe);
                buckets.computeIfAbsent(recipe.station(), ignored -> new HashMap<>())
                        .computeIfAbsent(recipe.ingredients().size(), ignored -> new ArrayList<>()).add(recipe);
                Set<String> items = accepted.computeIfAbsent(recipe.station(), ignored -> new HashSet<>());
                recipe.ingredients().forEach(items::addAll);
            }
            // Single-input recipes use direct lookup. Only the remaining buckets need a stable sort.
            Map<String, Map<String, StationRecipe>> single = new HashMap<>();
            Map<String, Map<Integer, StationCandidates>> indexed = new HashMap<>();
            buckets.forEach((station, sizes) -> {
                var one = sizes.remove(1);
                if (one != null) single.put(station, StationRecipe.singleInputIndex(one));
                Map<Integer, StationCandidates> counts = new HashMap<>();
                sizes.forEach((size, candidates) -> {
                    candidates.sort(Comparator.comparingInt(r -> r.ingredients().stream().mapToInt(Set::size).sum()));
                    counts.put(size, new StationCandidates(candidates));
                });
                indexed.put(station, Map.copyOf(counts));
            });
            accepted.replaceAll((station, items) -> Set.copyOf(items));
            ordered.replaceAll((station, entries) -> List.copyOf(entries));
            return new Snapshot(recipes, Map.copyOf(inactive), Map.copyOf(indexed), Map.copyOf(single), Map.copyOf(accepted), Map.copyOf(ordered), Map.copyOf(denied));
        }
    }

    public RecipeBook(AddonPlugin plugin) {
        super(plugin, plugin.namespace() + ":recipes", plugin.namespace() + " workstation recipes", Snapshot.build(List.of(), Map.of()));
    }

    @Override
    protected StationRecipe read(Key id, ConfigSection section) {
        List<Set<String>> ingredients = new ArrayList<>();
        for (String group : section.getStringList("ingredients")) {
            ingredients.add(IngredientSelectors.parse(group));
        }
        return new StationRecipe(
                id.asString(),
                section.getString("station", ""),
                ingredients,
                section.getString("result", ""),
                section.getInt("count", 1),
                section.getInt("ticks", 100),
                section.getString("carrier", ""),
                section.getString("remainder", "")
        );
    }

    @Override
    protected Snapshot compile(Map<Key, StationRecipe> source, IngredientSelectors selectors) {
        List<StationRecipe> result = new ArrayList<>();
        Map<String, Set<String>> inactive = new HashMap<>();
        for (StationRecipe recipe : source.values()) {
            List<Set<String>> groups = selectors.resolve(recipe.ingredients());
            Set<String> empty = new HashSet<>();
            for (String item : List.of(recipe.result(), recipe.carrier(), recipe.remainder())) {
                if (!item.isEmpty() && !selectors.available(item)) empty.add(item);
            }
            if (!empty.isEmpty() || groups.stream().anyMatch(Set::isEmpty)) {
                for (int slot = 0; slot < groups.size(); slot++) {
                    if (groups.get(slot).isEmpty()) empty.addAll(recipe.ingredients().get(slot));
                }
                inactive.put(recipe.id(), Set.copyOf(empty));
                continue;
            }
            result.add(new StationRecipe(
                    recipe.id(), recipe.station(), groups, recipe.result(),
                    recipe.count(), recipe.ticks(), recipe.carrier(), recipe.remainder()));
        }
        return Snapshot.build(List.copyOf(result), inactive);
    }

    /** Status probes must not construct dynamic outputs or run their item processors. */
    public Status status() {
        Snapshot current = index();
        var items = CraftEngine.instance().itemManager();
        Map<String, Boolean> checked = new HashMap<>();
        Predicate<String> present = id -> checked.computeIfAbsent(id,
                key -> !"minecraft:air".equals(key) && items.getBuildableItem(Key.of(key)).isPresent());
        Set<String> missing = new TreeSet<>();
        for (StationRecipe recipe : current.all()) {
            if (!present.test(recipe.result())) missing.add(recipe.result());
            for (Set<String> group : recipe.ingredients()) {
                if (group.stream().noneMatch(present)) missing.add(String.join("|", group));
            }
        }
        return new Status(current.all().size(), current.inactive(), Collections.unmodifiableSet(missing));
    }

    public StationRecipe matchSingle(String station, String item) {
        return station == null || item == null ? null : index().single().getOrDefault(station, Map.of()).get(item);
    }

    public List<StationRecipe> all() {
        return index().all();
    }

    public Set<String> stations() {
        return index().byStation().keySet();
    }

    public List<StationRecipe> forStation(String station) {
        return index().inSourceOrder().getOrDefault(station, List.of());
    }

    public StationRecipe match(String station, List<String> items) {
        if (station == null || items == null) return null;
        if (items.size() == 1) return matchSingle(station, items.getFirst());
        var sizes = index().byStation().get(station);
        if (sizes == null) return null;
        StationCandidates candidates = sizes.get(items.size());
        return candidates == null ? null : candidates.match(items);
    }

    /** Distinguish an explicit opt-out from unknown input before a station tries a fallback. */
    public boolean blocked(String station, List<String> items) {
        if (station == null || items == null) return false;
        var denied = index().denied().get(station);
        return denied != null && denied.match(items) != null && match(station, items) == null;
    }

    public boolean accepts(String station, String item) {
        return station != null && item != null && index().accepted().getOrDefault(station, Set.of()).contains(item);
    }
}
