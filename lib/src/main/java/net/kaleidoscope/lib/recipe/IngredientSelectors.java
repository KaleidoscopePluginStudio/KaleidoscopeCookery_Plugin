package net.kaleidoscope.lib.recipe;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;

/**
 * Resolves pipe-separated item and #tag ingredient selectors into logical item IDs.
 */
public final class IngredientSelectors {
    private final Function<String, List<String>> lookup;
    private final Map<String, Set<String>> tags = new HashMap<>();

    public IngredientSelectors(Function<String, List<String>> lookup) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
    }

    public static IngredientSelectors ce() {
        return new IngredientSelectors(tag -> CraftEngine.instance().itemManager()
                .itemIdsByTag(Key.of(tag)).stream()
                .map(id -> id.key().asString())
                .toList());
    }

    public static Set<String> parse(String group) {
        Set<String> values = new LinkedHashSet<>(Arrays.asList(group.split("\\|")));
        if (values.isEmpty()) {
            throw new IllegalArgumentException("Empty ingredient selector");
        }
        for (String value : values) {
            identifier(value.startsWith("#") ? value.substring(1) : value);
        }
        return Set.copyOf(values);
    }

    public static void identifier(String value) {
        if (NamespacedKey.fromString(value) == null) {
            throw new IllegalArgumentException("Invalid recipe item/tag identifier: " + value);
        }
    }

    public Set<String> resolve(Set<String> choices) {
        Set<String> result = new HashSet<>();
        for (String value : choices) {
            if (value.startsWith("#")) {
                result.addAll(this.tags.computeIfAbsent(value.substring(1), tag -> Set.copyOf(this.lookup.apply(tag))));
            } else {
                result.add(value);
            }
        }
        return Set.copyOf(result);
    }

    public List<Set<String>> resolve(List<Set<String>> groups) {
        return groups.stream().map(this::resolve).toList();
    }
}
