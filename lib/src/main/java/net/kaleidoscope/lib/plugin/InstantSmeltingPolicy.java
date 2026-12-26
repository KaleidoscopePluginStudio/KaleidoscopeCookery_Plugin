package net.kaleidoscope.lib.plugin;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Shared registry allowing addons to veto/opt-out items from instant-smelting triggers
 * or opt into the expanded block-budget smelting mode cleanly.
 */
public final class InstantSmeltingPolicy {
    private record Entry(Plugin owner, BiPredicate<Player, ItemStack> allowPredicate) { }

    private record BudgetOverrideEntry(Plugin owner, BooleanSupplier active) { }

    private static final InstantSmeltingPolicy INSTANCE = new InstantSmeltingPolicy();
    private final CopyOnWriteArrayList<BudgetOverrideEntry> oreRestrictions = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Entry> policies = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<BudgetOverrideEntry> budgetOverrides = new CopyOnWriteArrayList<>();

    private InstantSmeltingPolicy() { }

    public static InstantSmeltingPolicy instance() {
        return INSTANCE;
    }

    public void register(Plugin owner, BiPredicate<Player, ItemStack> allowPredicate) {
        Objects.requireNonNull(allowPredicate, "allowPredicate");
        this.policies.add(new Entry(owner, allowPredicate));
    }

    public void registerBlockBudgetOverride(Plugin owner, BooleanSupplier active) {
        Objects.requireNonNull(active, "active");
        this.budgetOverrides.add(new BudgetOverrideEntry(owner, active));
    }

    public void restrictToOres(Plugin owner, BooleanSupplier active) {
        oreRestrictions.add(new BudgetOverrideEntry(Objects.requireNonNull(owner), Objects.requireNonNull(active)));
    }

    public boolean oresOnly() {
        for (var entry : oreRestrictions) if (entry.owner().isEnabled() && entry.active().getAsBoolean()) return true;
        return false;
    }

    public void unregisterAll(Plugin owner) {
        if (owner != null) {
            oreRestrictions.removeIf(e -> e.owner() == owner);
            this.policies.removeIf(e -> e.owner() == owner);
            this.budgetOverrides.removeIf(e -> e.owner() == owner);
        }
    }

    public boolean allows(Player player, ItemStack stack) {
        for (Entry entry : this.policies) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            if (!entry.allowPredicate().test(player, stack)) {
                return false;
            }
        }
        return true;
    }

    public boolean isBlockBudgetOverride() {
        for (BudgetOverrideEntry entry : this.budgetOverrides) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            if (entry.active().getAsBoolean()) {
                return true;
            }
        }
        return false;
    }
}
