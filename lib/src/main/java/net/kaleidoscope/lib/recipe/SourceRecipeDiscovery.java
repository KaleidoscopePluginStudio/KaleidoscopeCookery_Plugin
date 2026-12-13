package net.kaleidoscope.lib.recipe;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kaleidoscope.lib.item.Items;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.core.item.ItemManager;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRecipeDiscoverEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Unified CraftEngine recipe-discovery bridge restoring inventory and recipe-book unlock gates
 * with per-player completed {@link BitSet} caching (cleared on quit) and zero hardcoded recipe counts.
 * Supports both static {@code inputs} lists and dynamic {@code item}/{@code tag}+{@code fallback_items} rules.
 */
public final class SourceRecipeDiscovery implements Listener, AutoCloseable {
    @FunctionalInterface
    public interface TagResolver {
        /**
         * Populates {@code out} with matching item IDs for {@code tag}.
         * Returns {@code true} if the tag was resolved authoritatively (skipping generator fallback).
         */
        boolean collect(Key tag, Iterable<Key> allItemIds, Set<String> out);
    }

    private record Rule(
            int index,
            NamespacedKey advancement,
            String criterion,
            NamespacedKey recipe,
            List<String> staticInputs,
            Key tag,
            List<String> fallback) { }

    private final JavaPlugin plugin;
    private final TagResolver tagResolver;
    private final List<Rule> rules;
    private final Map<NamespacedKey, Rule> byRecipe;
    private final boolean hasTagRules;
    private volatile Map<Key, List<Rule>> byItem;
    private final Map<UUID, BitSet> completedByPlayer = new ConcurrentHashMap<>();

    public SourceRecipeDiscovery(JavaPlugin plugin, String namespace) {
        this(plugin, namespace, "source-recipe-unlocks.json", null);
    }

    public SourceRecipeDiscovery(JavaPlugin plugin, String namespace, TagResolver tagResolver) {
        this(plugin, namespace, "source-recipe-unlocks.json", tagResolver);
    }

    public SourceRecipeDiscovery(JavaPlugin plugin, String namespace, String resourcePath, TagResolver tagResolver) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(namespace, "namespace");
        this.tagResolver = tagResolver;
        YamlConfiguration config;
        try (InputStream stream = Objects.requireNonNull(
                plugin.getResource(resourcePath), "Missing recipe discovery resource: " + resourcePath);
             InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            config = YamlConfiguration.loadConfiguration(reader);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read recipe discovery resource: " + resourcePath, error);
        }
        List<Rule> parsed = new ArrayList<>();
        Map<NamespacedKey, Rule> recipes = new HashMap<>();
        Set<NamespacedKey> advancements = new HashSet<>();
        boolean anyTag = false;
        int index = 0;
        for (Map<?, ?> row : config.getMapList("rules")) {
            NamespacedKey advancement = parseKey(row.get("advancement"));
            NamespacedKey recipe = parseKey(row.get("recipe"));
            String criterion = Objects.toString(row.get("criterion"), "");
            if (!namespace.equals(advancement.getNamespace())
                    || !advancement.getKey().startsWith("recipes/")
                    || !namespace.equals(recipe.getNamespace())
                    || criterion.isBlank()
                    || "has_the_recipe".equals(criterion)
                    || !advancements.add(advancement)) {
                throw new IllegalArgumentException("Invalid recipe discovery rule for " + recipe);
            }
            List<String> staticInputs = null;
            Key tag = null;
            List<String> fallback = List.of();
            if (row.get("inputs") instanceof List<?> members && !members.isEmpty()) {
                Set<String> unique = new HashSet<>();
                List<String> resolved = new ArrayList<>(members.size());
                for (Object member : members) {
                    String key = parseKey(member).toString();
                    if (!unique.add(key)) {
                        throw new IllegalArgumentException("Duplicate recipe discovery input: " + key);
                    }
                    resolved.add(key);
                }
                staticInputs = List.copyOf(resolved);
            } else {
                String item = row.containsKey("item") && row.get("item") != null ? row.get("item").toString() : null;
                tag = row.containsKey("tag") && row.get("tag") != null ? Key.of(row.get("tag").toString()) : null;
                if ((item == null) == (tag == null)) {
                    throw new IllegalArgumentException("Recipe discovery rule requires inputs, item, or tag: " + recipe);
                }
                if (item != null) {
                    staticInputs = List.of(item);
                } else {
                    anyTag = true;
                    if (row.get("fallback_items") instanceof List<?> values) {
                        fallback = values.stream().map(Object::toString).toList();
                    }
                }
            }
            Rule rule = new Rule(index++, advancement, criterion, recipe, staticInputs, tag, fallback);
            if (recipes.put(recipe, rule) != null) {
                throw new IllegalArgumentException("Duplicate recipe discovery rule: " + recipe);
            }
            parsed.add(rule);
        }
        this.rules = List.copyOf(parsed);
        this.byRecipe = Map.copyOf(recipes);
        this.hasTagRules = anyTag;
        this.byItem = buildStaticIndex(this.rules);
    }

    private static NamespacedKey parseKey(Object id) {
        return Objects.requireNonNull(
                NamespacedKey.fromString(Objects.toString(id, "")),
                "Invalid recipe discovery resource key: " + id);
    }

    private static Map<Key, List<Rule>> buildStaticIndex(List<Rule> rules) {
        Map<Key, List<Rule>> map = new HashMap<>();
        for (Rule rule : rules) {
            if (rule.staticInputs() != null) {
                for (String input : rule.staticInputs()) {
                    map.computeIfAbsent(Key.of(input), ignored -> new ArrayList<>()).add(rule);
                }
            } else {
                for (String input : rule.fallback()) {
                    map.computeIfAbsent(Key.of(input), ignored -> new ArrayList<>()).add(rule);
                }
            }
        }
        map.replaceAll((id, values) -> List.copyOf(values));
        return Map.copyOf(map);
    }

    public int ruleCount() {
        return this.rules.size();
    }

    public synchronized void rebuildTagIndex() {
        if (!this.hasTagRules) {
            return;
        }
        Map<Key, List<Rule>> prepared = new HashMap<>();
        ItemManager items = CraftEngine.instance().itemManager();
        var selectors = IngredientSelectors.ce();
        for (Rule rule : this.rules) {
            Set<String> inputs = new HashSet<>();
            if (rule.staticInputs() != null) {
                inputs.addAll(rule.staticInputs());
            } else if (rule.tag() != null) {
                if (this.tagResolver == null || !this.tagResolver.collect(rule.tag(), items.allItemIds(), inputs)) {
                    inputs.addAll(rule.fallback());
                }
                inputs.addAll(selectors.tag(rule.tag().asString()));
            }
            for (String input : inputs) {
                prepared.computeIfAbsent(Key.of(input), ignored -> new ArrayList<>()).add(rule);
            }
        }
        prepared.replaceAll((id, values) -> List.copyOf(values));
        this.byItem = Map.copyOf(prepared);
    }

    private BitSet completed(UUID playerId) {
        return this.completedByPlayer.computeIfAbsent(playerId, ignored -> new BitSet(this.rules.size()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reload(CraftEngineReloadEvent event) {
        this.completedByPlayer.clear();
        rebuildTagIndex();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void nativeReload(ServerResourcesReloadedEvent event) {
        if (CraftEngine.instance().isReloading()) return;
        this.completedByPlayer.clear();
        try {
            rebuildTagIndex();
        } catch (RuntimeException error) {
            this.plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not rebuild recipe discovery tags; retaining previous index", error);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        this.completedByPlayer.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void inventoryChanged(PlayerInventorySlotChangeEvent event) {
        Player player = event.getPlayer();
        ItemStack stack = event.getNewItemStack();
        if (!this.plugin.isEnabled() || stack.isEmpty() || !player.isValid() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        List<Rule> candidates = this.byItem.get(Items.key(stack));
        if (candidates == null) {
            return;
        }
        BitSet done = completed(player.getUniqueId());
        for (Rule rule : candidates) {
            if (done.get(rule.index())) {
                continue;
            }
            if (player.hasDiscoveredRecipe(rule.recipe())) {
                done.set(rule.index());
                continue;
            }
            Advancement advancement = Bukkit.getAdvancement(rule.advancement());
            if (advancement == null) {
                continue;
            }
            AdvancementProgress progress = player.getAdvancementProgress(advancement);
            if (progress.isDone()) {
                done.set(rule.index());
                continue;
            }
            if (progress.getAwardedCriteria().contains(rule.criterion())) {
                continue;
            }
            if (Bukkit.getRecipe(rule.recipe()) == null) {
                continue;
            }
            progress.awardCriteria(rule.criterion());
            if (progress.isDone()) {
                done.set(rule.index());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void recipeDiscovered(PlayerRecipeDiscoverEvent event) {
        Rule rule = this.byRecipe.get(event.getRecipe());
        Player player = event.getPlayer();
        if (rule == null || !this.plugin.isEnabled() || !player.isValid() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        BitSet done = completed(player.getUniqueId());
        if (done.get(rule.index())) {
            return;
        }
        Advancement advancement = Bukkit.getAdvancement(rule.advancement());
        if (advancement == null) {
            return;
        }
        if (player.getAdvancementProgress(advancement).isDone()) {
            done.set(rule.index());
            return;
        }
        // Discovery fires before the book mutates; observe the committed book on the owner's next tick.
        player.getScheduler().run(this.plugin, task -> {
            if (!this.plugin.isEnabled() || !player.isValid()
                    || !player.hasDiscoveredRecipe(rule.recipe())
                    || Bukkit.getRecipe(rule.recipe()) == null) {
                return;
            }
            Advancement current = Bukkit.getAdvancement(rule.advancement());
            if (current == null) {
                return;
            }
            AdvancementProgress progress = player.getAdvancementProgress(current);
            if (!progress.isDone()) {
                progress.awardCriteria("has_the_recipe");
            }
            if (progress.isDone()) {
                completed(player.getUniqueId()).set(rule.index());
            }
        }, null);
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        this.completedByPlayer.clear();
    }
}
