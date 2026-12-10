package ict.minesunshineone.cookery.worldgen;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.util.Key;

/** Immutable CE state bindings for the dormant, source-derived village kitchen templates. */
public final class VillageKitchenStates {
    private static final String NAMESPACE = "kaleidoscopecookery";
    private static final String DIRECTORY = NAMESPACE + ":village/houses/";
    private static final Set<String> TEMPLATES = Set.of(DIRECTORY + "plains_kitchen", DIRECTORY + "snowy_kitchen",
            DIRECTORY + "savanna_kitchen", DIRECTORY + "desert_kitchen", DIRECTORY + "taiga_kitchen");
    private static final String[] FACINGS = {"north", "east", "south", "west"};
    private final Map<Integer, ImmutableBlockState> states;

    public enum Turn { NONE, CLOCKWISE_90, CLOCKWISE_180, COUNTERCLOCKWISE_90 }

    private VillageKitchenStates(Map<Integer, ImmutableBlockState> states) {
        this.states = Map.copyOf(states);
    }

    /** Bind in one pass after CE has loaded. A missing definition/variant rejects the entire snapshot. */
    public static VillageKitchenStates bind(Function<Key, BlockDefinition> lookup) {
        var stove = required(lookup, "stove");
        var fixed = Map.of(
                3, apply(required(lookup, "tomato_crop"), Map.of("age", "7")),
                4, apply(required(lookup, "chili_crop"), Map.of("age", "7")),
                5, apply(required(lookup, "lettuce_crop"), Map.of("age", "7")));
        var ristras = required(lookup, "chili_ristra");
        var bound = new HashMap<Integer, ImmutableBlockState>();
        for (var turn : Turn.values()) {
            int degrees = turn.ordinal();
            bound.put(index(turn, 1), apply(stove, Map.of("facing", FACINGS[degrees], "lit", "false")));
            bound.put(index(turn, 2), apply(stove, Map.of("facing", FACINGS[(degrees + 1) % 4], "lit", "false")));
            fixed.forEach((level, state) -> bound.put(index(turn, level), state));
        }
        for (int level = 6; level <= 8; level++) {
            var state = apply(ristras, Map.of("is_head", Boolean.toString(level != 7), "sheared", Boolean.toString(level != 6)));
            for (var turn : Turn.values()) bound.put(index(turn, level), state);
        }
        return new VillageKitchenStates(bound);
    }

    /** For a final native write, after template processors and transforms. Not a world-block lookup. */
    public ImmutableBlockState resolve(String templateId, Turn turn, int dryLightLevel) {
        if (templateId == null || !TEMPLATES.contains(templateId) || turn == null || dryLightLevel < 1 || dryLightLevel > 8) return null;
        return states.get(index(turn, dryLightLevel));
    }

    private static int index(Turn turn, int level) {
        return turn.ordinal() * 9 + level;
    }

    private static BlockDefinition required(Function<Key, BlockDefinition> lookup, String path) {
        var key = Key.of(NAMESPACE, path);
        var definition = lookup.apply(key);
        if (definition == null || !key.equals(definition.id())) throw new IllegalStateException("Missing CE kitchen block " + key);
        return definition;
    }

    private static ImmutableBlockState apply(BlockDefinition definition, Map<String, String> properties) {
        var state = definition.defaultState();
        for (var entry : properties.entrySet()) {
            var property = definition.getProperty(entry.getKey());
            if (property == null) throw new IllegalStateException("Missing CE property " + definition.id() + "/" + entry.getKey());
            state = assign(state, property, entry.getValue());
        }
        if (state.isEmpty() || state.customBlockState() == null || state.customBlockState().minecraftState() == null)
            throw new IllegalStateException("Missing native CE state " + definition.id() + properties);
        return state;
    }

    private static <T extends Comparable<T>> ImmutableBlockState assign(ImmutableBlockState state, Property<T> property, String name) {
        var value = property.valueByName(name);
        if (value == null || !name.equals(property.valueName(value)) || !property.possibleValues().contains(value))
            throw new IllegalStateException("Missing CE property value " + property.name() + "=" + name);
        var result = state.with(property, value);
        if (!value.equals(result.get(property))) throw new IllegalStateException("CE rejected property " + property.name() + "=" + name);
        return result;
    }
}
