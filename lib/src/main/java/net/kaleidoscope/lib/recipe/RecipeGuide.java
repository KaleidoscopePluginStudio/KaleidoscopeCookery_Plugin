package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Backwards-compatible read-only recipe browser delegating to {@link RecipeHub}.
 */
public final class RecipeGuide implements AutoCloseable {

    public record Ingredient(Set<String> choices, int count) {
        public Ingredient {
            choices = Set.copyOf(choices);
            if (choices.isEmpty() || count < 1 || count > 64) {
                throw new IllegalArgumentException("Invalid guide ingredient");
            }
        }
    }

    public record Entry(String id, String station, List<Ingredient> inputs, String result, int count, List<String> notes) {
        public Entry {
            inputs = List.copyOf(inputs);
            notes = List.copyOf(notes);
            if (inputs.size() > RecipeEntry.MAX_INPUTS || count < 1 || count > 64) {
                throw new IllegalArgumentException("Invalid guide recipe");
            }
        }
    }

    private final JavaPlugin owner;
    private volatile boolean closed;

    public RecipeGuide(JavaPlugin owner) {
        this.owner = owner;
    }

    public void open(Player player, List<Entry> source) {
        if (this.closed || !this.owner.isEnabled()) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            throw new IllegalStateException("Recipe guide requires the player's region");
        }
        List<Entry> sorted = source.stream().sorted(Comparator.comparing(Entry::id)).toList();
        List<RecipeEntry> converted = new ArrayList<>(sorted.size());
        for (Entry entry : sorted) {
            converted.add(RecipeEntry.fromGuideEntry(entry));
        }
        String title = converted.isEmpty() ? "暂无可浏览的专用配方" : "加工配方";
        RecipeHub.openStandaloneList(player, title, converted);
    }

    public void closed(Player player, Inventory inventory) {
        // Lifecycle managed by CraftEngine GUI holder.
    }

    public void quit(Player player) {
        // Lifecycle managed by CraftEngine GUI holder.
    }

    @Override
    public void close() {
        this.closed = true;
    }
}
