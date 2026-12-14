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
import net.kaleidoscope.lib.item.Items;
import net.momirealms.craftengine.bukkit.util.KeyUtils;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;

/**
 * Resolves pipe-separated item and #tag ingredient selectors into logical item IDs.
 */
public final class IngredientSelectors {
    private final Function<String, List<String>> lookup;
    private final AvailableIngredients available;
    private final Map<String, Set<String>> tags = new HashMap<>();

    public IngredientSelectors(Function<String, List<String>> lookup) {
        this(lookup, null);
    }

    private IngredientSelectors(Function<String, List<String>> lookup, AvailableIngredients available) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.available = available;
    }

    public static IngredientSelectors ce() {
        var available = AvailableIngredients.ce(tag -> List.of());
        return new IngredientSelectors(tag -> available.tag(Key.of(tag)).stream().map(Key::asString).toList(), available);
    }

    /** Per-generation availability; standalone callers with an explicit tag resolver keep literal IDs. */
    public boolean available(String id) {
        return available == null || available.available(Key.of(id));
    }

    /** A present but empty datapack tag suppresses missing-tag fallbacks. */
    public record TagMembers(boolean present, List<Key> ids) { }

    public static TagMembers members(Key tag) {
        // CE owns custom IDs. Its vanilla tag table is a snapshot, so query the live datapack registry.
        Tag<Material> vanilla = Bukkit.getTag(Tag.REGISTRY_ITEMS, KeyUtils.toNamespacedKey(tag), Material.class);
        var custom = CraftEngine.instance().itemManager().customItemIdsByTag(tag);
        Set<Key> result = new LinkedHashSet<>();
        if (vanilla != null) {
            for (Material material : vanilla.getValues()) result.add(Items.vanillaKey(material));
        }
        for (var item : custom) result.add(item.key());
        return new TagMembers(vanilla != null || !custom.isEmpty(), List.copyOf(result));
    }

    public Set<String> tag(String id) {
        return this.tags.computeIfAbsent(id, key -> Set.copyOf(this.lookup.apply(key)));
    }

    public static Set<String> alternatives(List<String> lines) {
        Set<String> result = new LinkedHashSet<>();
        for (String line : lines) result.addAll(parse(line));
        return Set.copyOf(result);
    }

    public static Set<String> parse(String group) {
        Set<String> values = new LinkedHashSet<>(Arrays.asList(group.split("\\|", -1)));
        if (values.isEmpty()) {
            throw new IllegalArgumentException("Empty ingredient selector");
        }
        for (String value : values) {
            identifier(value.startsWith("#") ? value.substring(1) : value);
        }
        return Set.copyOf(values);
    }

    public static void identifier(String value) {
        if (value.isEmpty() || NamespacedKey.fromString(value) == null) {
            throw new IllegalArgumentException("Invalid recipe item/tag identifier: " + value);
        }
    }

    public Set<String> resolve(Set<String> choices) {
        Set<String> result = new HashSet<>();
        for (String value : choices) {
            if (value.startsWith("#")) {
                result.addAll(tag(value.substring(1)));
            } else if (available(value)) {
                result.add(value);
            }
        }
        return Set.copyOf(result);
    }

    public List<Set<String>> resolve(List<Set<String>> groups) {
        return groups.stream().map(this::resolve).toList();
    }
}
