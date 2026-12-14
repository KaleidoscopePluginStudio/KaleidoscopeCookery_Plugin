package net.kaleidoscope.lib.recipe;

import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/** A resolver for one load pass. Do not retain positive or negative results across reloads. */
public final class AvailableIngredients {
    private static final Key AIR = Key.of("minecraft:air");
    private static final String CUSTOM = Key.CRAFTENGINE_NAMESPACE + ":";
    private final Predicate<Key> buildable;
    private final Function<Key, ? extends Collection<Key>> registryTags;
    private final Function<Key, ? extends Collection<String>> configuredTags;
    private final Map<Key, Boolean> items = new HashMap<>();
    private final Map<Key, Set<Key>> tags = new HashMap<>();

    public AvailableIngredients(Predicate<Key> buildable, Function<Key, ? extends Collection<Key>> registryTags,
                                Function<Key, ? extends Collection<String>> configuredTags) {
        this.buildable = buildable;
        this.registryTags = registryTags;
        this.configuredTags = configuredTags;
    }

    public static AvailableIngredients ce() {
        return ce(tag -> Set.of());
    }

    public static AvailableIngredients ce(Function<Key, ? extends Collection<String>> configuredTags) {
        return new AvailableIngredients(id -> CraftEngine.instance().itemManager().getBuildableItem(id).isPresent(),
                tag -> IngredientSelectors.members(tag).ids(), configuredTags);
    }

    public boolean available(Key id) {
        return id != null && !AIR.equals(id) && items.computeIfAbsent(id, buildable::test);
    }

    /** Resolve one slot, not a list of slots: alternatives are OR, repeated slots remain distinct. */
    public Set<Key> resolve(String selector) {
        Set<Key> result = new LinkedHashSet<>();
        for (String raw : selector.split("\\|", -1)) {
            String option = raw.trim();
            if (option.startsWith("#")) result.addAll(tag(identifier(option.substring(1))));
            else addItem(result, option);
        }
        return Set.copyOf(result);
    }

    public Set<Key> tag(Key root) {
        return tags.computeIfAbsent(root, this::expand);
    }

    private Set<Key> expand(Key root) {
        // Only cache complete roots: a nested expansion may be partial when tags form a cycle.
        Set<Key> result = new LinkedHashSet<>();
        Set<Key> seen = new HashSet<>();
        var queue = new ArrayDeque<Key>();
        queue.add(root);
        while (!queue.isEmpty()) {
            Key tag = queue.remove();
            if (!seen.add(tag)) continue;
            for (Key id : registryTags.apply(tag)) if (available(id)) result.add(id);
            for (String raw : configuredTags.apply(tag)) {
                String member = raw.trim();
                if (member.startsWith("#")) queue.add(identifier(member.substring(1).trim()));
                else addItem(result, member);
            }
        }
        return Set.copyOf(result);
    }

    private void addItem(Set<Key> result, String raw) {
        // A two-part craftengine:id is itself a valid ID; only unwrap craftengine:namespace:id.
        if (raw.startsWith(CUSTOM) && raw.indexOf(':', CUSTOM.length()) >= 0) raw = raw.substring(CUSTOM.length()).trim();
        Key id = identifier(raw);
        if (available(id)) result.add(id);
    }

    private static Key identifier(String raw) {
        IngredientSelectors.identifier(raw);
        return Key.of(raw);
    }
}
