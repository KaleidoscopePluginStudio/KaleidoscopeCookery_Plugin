package ict.minesunshineone.cookery.ricebowl;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.kaleidoscope.lib.compat.RecipeCompat;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.item.recipe.BukkitRecipeManager;
import net.momirealms.craftengine.core.item.recipe.Recipe;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Register the source's special recipe across MC 1.21.1-26.3 via RecipeCompat.createSpecialShapeless. */
public final class RiceBowlNativeRecipes implements Listener, AutoCloseable {
    private final JavaPlugin plugin;
    private final Set<NamespacedKey> specialKeys = ConcurrentHashMap.newKeySet();
    private final Function<Recipe, Object> converter = this::convert;

    public RiceBowlNativeRecipes(JavaPlugin plugin) {
        this.plugin = plugin;
        if (BukkitRecipeManager.RECIPE_GENERATOR.putIfAbsent(RiceBowlRecipe.ID, this.converter) != null) {
            throw new IllegalStateException("A native converter is already installed for " + RiceBowlRecipe.ID);
        }
    }

    private Object convert(Recipe recipe) {
        RiceBowlRecipe riceBowl = (RiceBowlRecipe) recipe;
        NamespacedKey key = NamespacedKey.fromString(riceBowl.id().asString());
        if (key != null) {
            this.specialKeys.add(key);
        }
        return RecipeCompat.createSpecialShapeless(riceBowl);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) {
        this.forgetLegacyEntries(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reloaded(CraftEngineReloadEvent event) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(this.plugin, ignored -> this.forgetLegacyEntries(player), null);
        }
    }

    private void forgetLegacyEntries(Player player) {
        if (this.specialKeys.isEmpty()) {
            return;
        }
        for (NamespacedKey known : List.copyOf(player.getDiscoveredRecipes())) {
            if (this.specialKeys.contains(known)) {
                player.undiscoverRecipe(known);
            }
        }
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        BukkitRecipeManager.RECIPE_GENERATOR.remove(RiceBowlRecipe.ID, this.converter);
        this.specialKeys.clear();
    }
}
