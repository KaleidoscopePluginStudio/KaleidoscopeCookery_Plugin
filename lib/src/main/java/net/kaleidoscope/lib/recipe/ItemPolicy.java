package net.kaleidoscope.lib.recipe;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kaleidoscope.lib.item.Items;
import org.bukkit.inventory.ItemStack;

/** Immutable per-action vetoes. Never use these to suppress cleanup, returns, or inventory moves. */
public final class ItemPolicy {
    static final List<String> FIELDS = List.of("enabled", "craftable", "usable", "consumable", "placeable", "food-effects", "special-effects");
    static final Set<String> KEYS = Set.copyOf(FIELDS);
    private ItemPolicy() { }

    enum Action { USE, CONSUME, PLACE, SPECIAL }
    static void add(Map<Action, Set<String>> disabled, Action action, String id) {
        disabled.computeIfAbsent(action, ignored -> new java.util.HashSet<>()).add(id);
    }
    static Map<Action, Set<String>> freeze(Map<Action, Set<String>> disabled) {
        disabled.replaceAll((action, ids) -> Set.copyOf(ids));
        return Map.copyOf(disabled);
    }
    private static boolean allowed(Action action, String id) {
        var denied = GameplaySettings.current().disabled().get(action);
        return denied == null || id == null || !denied.contains(id);
    }
    private static boolean allowed(Action action, ItemStack stack) {
        var denied = GameplaySettings.current().disabled().get(action);
        return denied == null || stack == null || stack.isEmpty() || !denied.contains(Items.id(stack));
    }
    public static boolean usable(String id) { return allowed(Action.USE, id); }
    public static boolean usable(ItemStack stack) { return allowed(Action.USE, stack); }
    public static boolean consumable(String id) { return allowed(Action.CONSUME, id); }
    public static boolean consumable(ItemStack stack) { return allowed(Action.CONSUME, stack); }
    public static boolean placeable(String id) { return allowed(Action.PLACE, id); }
    public static boolean placeable(ItemStack stack) { return allowed(Action.PLACE, stack); }
    public static boolean special(String id) { return allowed(Action.SPECIAL, id); }
    public static boolean special(ItemStack stack) { return allowed(Action.SPECIAL, stack); }
    static boolean checks(Action action) { return GameplaySettings.current().disabled().containsKey(action); }
}
