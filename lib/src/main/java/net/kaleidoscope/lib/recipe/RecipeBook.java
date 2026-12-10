package net.kaleidoscope.lib.recipe;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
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
    private volatile List<StationRecipe> recipes = List.of();
    private volatile List<StationRecipe> sources = List.of();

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
    public void postProcess() {
        if (!this.failed) {
            List<StationRecipe> source = List.copyOf(this.pending.values());
            List<StationRecipe> resolved = resolve(source);
            this.sources = source;
            this.recipes = resolved;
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
    public void nativeReload(ServerResourcesReloadedEvent event) {
        if (CraftEngine.instance().isReloading()) {
            return;
        }
        try {
            this.recipes = resolve(this.sources);
        } catch (RuntimeException error) {
            this.plugin.getLogger().log(Level.WARNING, "Workstation tags failed to reload; previous recipes retained", error);
        }
    }

    public List<StationRecipe> all() {
        return this.recipes;
    }

    public StationRecipe match(String station, List<String> items) {
        return this.recipes.stream()
                .filter(recipe -> recipe.station().equals(station) && recipe.matches(items))
                .sorted(Comparator.comparingInt(recipe -> recipe.ingredients().stream().mapToInt(Set::size).sum()))
                .findFirst()
                .orElse(null);
    }

    public boolean accepts(String station, String item) {
        return this.recipes.stream().anyMatch(recipe -> recipe.station().equals(station) && recipe.accepts(item));
    }
}
