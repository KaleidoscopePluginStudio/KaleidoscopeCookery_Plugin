package ict.minesunshineone.cookery.recipe;

import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.kaleidoscope.cookery.api.ItemTags;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Source inventory gates for the explicitly migrated, otherwise normal native recipes. */
public final class StoveRecipeDiscovery implements Listener, AutoCloseable {
    private static final String NS = "kaleidoscopecookery";
    private static final Map<Material, List<NamespacedKey>> BY_INPUT = originalGates();

    private static Map<Material, List<NamespacedKey>> originalGates() {
        var gates = new HashMap<>(Map.of(
            Material.CAMPFIRE, keys("craft_stove_campfire"),
            Material.SOUL_CAMPFIRE, keys("craft_stove_soul_campfire"),
            Material.IRON_INGOT, keys("craft_iron_kitchen_knife", "craft_gold_kitchen_knife", "craft_diamond_kitchen_knife", "craft_pot",
                    "craft_trash_can", "craft_kitchen_shovel", "craft_straw_hat", "craft_straw_hat_flower",
                    "craft_oil_block", "craftless_oil_from_oil_block", "craft_kitchenware_racks", "craft_stockpot", "craft_stockpot_lid"),
            Material.FLINT, keys("craft_sickle"),
            Material.AMETHYST_SHARD, keys("craft_transmutation_lunch_bag"),
            Material.BAMBOO, keys("craft_steamer"),
            Material.BUCKET, keys("craft_oil_pot_empty")));
        for (String wood : List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "crimson", "warped")) {
            var fence = Material.valueOf(wood.toUpperCase(Locale.ROOT) + "_FENCE");
            gates.put(fence, wood.equals("oak")
                    ? keys("craft_chair_oak", "craft_table_oak", "craft_eight_immortals_table")
                    : keys("craft_chair_" + wood, "craft_table_" + wood));
        }
        gates.put(Material.BAMBOO_BLOCK, keys("craft_chair_bamboo", "craft_table_bamboo"));
        gates.put(Material.OAK_PLANKS, keys("craft_chopping_board", "craft_long_bench"));
        gates.put(Material.BAMBOO_TRAPDOOR, keys("craft_bamboo_tray"));
        return Map.copyOf(gates);
    }

    private record InventoryGates(Map<Key, List<NamespacedKey>> items, Map<Key, List<NamespacedKey>> tags) { }
    private final JavaPlugin owner;
    private final InventoryGates remaining;

    private static InventoryGates readInventoryGates(JavaPlugin owner) {
        var source = Objects.requireNonNull(owner.getResource("source-kitchen-remaining-discovery.json"), "Kitchen discovery table");
        var document = YamlConfiguration.loadConfiguration(new InputStreamReader(source, StandardCharsets.UTF_8));
        if (!document.getKeys(false).equals(java.util.Set.of("items", "tags"))) {
            throw new IllegalArgumentException("Unexpected source discovery document sections");
        }
        var items = readSection(document, "items");
        var tags = readSection(document, "tags");
        var ids = new HashSet<NamespacedKey>();
        items.values().forEach(ids::addAll);
        tags.values().forEach(ids::addAll);
        if (ids.size() != 51 || tags.size() != 2) throw new IllegalArgumentException("Incomplete source discovery table");
        return new InventoryGates(items, tags);
    }

    private static Map<Key, List<NamespacedKey>> readSection(YamlConfiguration document, String name) {
        var section = Objects.requireNonNull(document.getConfigurationSection(name), "Kitchen discovery " + name);
        var rows = new HashMap<Key, List<NamespacedKey>>();
        for (String trigger : section.getKeys(false)) {
            if (NamespacedKey.fromString(trigger) == null || !trigger.contains(":")) {
                throw new IllegalArgumentException("Invalid discovery input " + trigger);
            }
            var raw = section.getList(trigger);
            if (raw == null || raw.isEmpty()) throw new IllegalArgumentException("Empty discovery input " + trigger);
            var values = raw.stream().map(v -> {
                if (v instanceof String id && id.startsWith(NS + ":")) {
                    return Objects.requireNonNull(NamespacedKey.fromString(id), "Invalid discovery recipe " + id);
                }
                throw new IllegalArgumentException("Invalid discovery namespace " + v);
            }).distinct().toList();
            if (values.size() != raw.size()) throw new IllegalArgumentException("Duplicate discovery rule " + trigger);
            rows.put(Key.of(trigger), values);
        }
        return Map.copyOf(rows);
    }

    public StoveRecipeDiscovery(JavaPlugin owner) {
        this.owner = owner;
        this.remaining = readInventoryGates(owner);
        Bukkit.getPluginManager().registerEvents(this, owner);
    }

    private static List<NamespacedKey> keys(String... paths) {
        return java.util.Arrays.stream(paths).map(path -> new NamespacedKey(NS, path)).toList();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void changed(PlayerInventorySlotChangeEvent event) {
        var player = event.getPlayer();
        var stack = event.getNewItemStack();
        if (!owner.isEnabled() || stack.isEmpty() || !player.isValid() || !Bukkit.isOwnedByCurrentRegion(player)) return;
        var material = stack.getType();
        var item = ItemStackUtils.wrap(stack);
        var id = item.id();
        var vanillaRoutes = BY_INPUT.get(material);
        // Custom items can share the vanilla carrier but must never match its inventory trigger.
        if (vanillaRoutes != null && id.asString().equals(material.key().toString())) discover(player, vanillaRoutes);
        var direct = remaining.items().get(id);
        if (direct != null) discover(player, direct);
        // Same tag semantics as the source advancements, including optional addon membership.
        // These are Kitchen item_tags, shared with addon recipe serializers, not CE's vanilla tag index.
        // Match the logical ID so a custom item's vanilla carrier cannot satisfy the tag by itself.
        var tags = ItemTags.instance();
        for (var rule : remaining.tags().entrySet()) {
            if (tags.matchesId(rule.getKey(), id)) {
                discover(player, rule.getValue());
            }
        }
    }

    private static void discover(org.bukkit.entity.Player player, List<NamespacedKey> recipes) {
        for (var recipe : recipes) {
            if (!player.hasDiscoveredRecipe(recipe) && Bukkit.getRecipe(recipe) != null) player.discoverRecipe(recipe);
        }
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
    }
}
