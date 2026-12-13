package net.kaleidoscope.lib.recipe;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.plugin.RetainingSectionParser;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.ResourceException;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * CraftEngine configuration section parser for workstation recipes with tag-resolution reload support.
 */
public final class RecipeBook extends RetainingSectionParser implements Listener {
    private final AddonPlugin plugin;
    private final LoadingStage stage;
    private final Map<Key, StationRecipe> pending = new LinkedHashMap<>();
    private boolean failed;
    private volatile Snapshot snapshot = new Snapshot(List.of(), List.of(), Map.of(), Map.of(), Map.of());

    private record Snapshot(List<StationRecipe> sources, List<StationRecipe> all,
                            Map<String, Map<Integer, List<StationRecipe>>> byStation,
                            Map<String, Set<String>> accepted,
                            Map<String, List<StationRecipe>> inSourceOrder) {
        static Snapshot build(List<StationRecipe> sources) {
            List<StationRecipe> recipes = resolve(sources);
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
            // List.sort is stable: equal-specificity recipes keep parser order.
            buckets.replaceAll((station, sizes) -> {
                sizes.replaceAll((size, candidates) -> {
                    candidates.sort(Comparator.comparingInt(r -> r.ingredients().stream().mapToInt(Set::size).sum()));
                    return List.copyOf(candidates);
                });
                return Map.copyOf(sizes);
            });
            accepted.replaceAll((station, items) -> Set.copyOf(items));
            ordered.replaceAll((station, entries) -> List.copyOf(entries));
            return new Snapshot(sources, recipes, Map.copyOf(buckets), Map.copyOf(accepted), Map.copyOf(ordered));
        }
    }

    public RecipeBook(AddonPlugin plugin) {
        this.plugin = plugin;
        this.stage = new LoadingStage(plugin.namespace() + " workstation recipes");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public Key type() {
        return Key.of(this.plugin.namespace() + ":recipes");
    }

    @Override
    public String[] sectionId() {
        return new String[] {this.plugin.namespace() + ":recipes"};
    }

    @Override
    public LoadingStage loadingStage() {
        return this.stage;
    }

    @Override
    public List<LoadingStage> dependencies() {
        return List.of(LoadingStages.ITEM);
    }

    @Override
    public int count() {
        return this.pending.size();
    }

    @Override
    public void preProcess() {
        this.pending.clear();
        clearIdToPath();
        this.failed = false;
    }

    @Override
    public void setErrorHandler(Consumer<ResourceException> handler) {
        super.setErrorHandler(error -> {
            this.failed = true;
            handler.accept(error);
        });
    }

    @Override
    protected void parseSection(Pack pack, Path path, Key id, ConfigSection section) {
        List<Set<String>> ingredients = new ArrayList<>();
        for (String group : section.getStringList("ingredients")) {
            ingredients.add(IngredientSelectors.parse(group));
        }
        this.pending.put(id, new StationRecipe(
                id.asString(),
                section.getString("station", ""),
                ingredients,
                section.getString("result", ""),
                section.getInt("count", 1),
                section.getInt("ticks", 100),
                section.getString("carrier", ""),
                section.getString("remainder", "")
        ));
    }

    @Override
    public synchronized void postProcess() {
        if (!this.failed) {
            this.snapshot = Snapshot.build(List.copyOf(this.pending.values()));
        } else {
            this.plugin.getLogger().warning("CE recipe reload failed; retaining previous workstation recipes.");
        }
    }

    private static List<StationRecipe> resolve(List<StationRecipe> source) {
        IngredientSelectors selectors = IngredientSelectors.ce();
        List<StationRecipe> result = new ArrayList<>();
        for (StationRecipe recipe : source) {
            List<Set<String>> groups = selectors.resolve(recipe.ingredients());
            if (groups.stream().anyMatch(Set::isEmpty)) {
                continue;
            }
            result.add(new StationRecipe(
                    recipe.id(), recipe.station(), groups, recipe.result(),
                    recipe.count(), recipe.ticks(), recipe.carrier(), recipe.remainder()));
        }
        return List.copyOf(result);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public synchronized void nativeReload(ServerResourcesReloadedEvent event) {
        if (CraftEngine.instance().isReloading()) {
            return;
        }
        try {
            this.snapshot = Snapshot.build(this.snapshot.sources());
        } catch (RuntimeException error) {
            this.plugin.getLogger().log(Level.WARNING, "Workstation tags failed to reload; previous recipes retained", error);
        }
    }

    public List<StationRecipe> all() {
        return this.snapshot.all();
    }

    public List<StationRecipe> forStation(String station) {
        return this.snapshot.inSourceOrder().getOrDefault(station, List.of());
    }

    public StationRecipe match(String station, List<String> items) {
        if (station == null || items == null) return null;
        var sizes = this.snapshot.byStation().get(station);
        if (sizes == null) return null;
        for (StationRecipe recipe : sizes.getOrDefault(items.size(), List.of())) {
            if (recipe.matches(items)) return recipe;
        }
        return null;
    }

    public boolean accepts(String station, String item) {
        return station != null && item != null && this.snapshot.accepted().getOrDefault(station, Set.of()).contains(item);
    }
}
