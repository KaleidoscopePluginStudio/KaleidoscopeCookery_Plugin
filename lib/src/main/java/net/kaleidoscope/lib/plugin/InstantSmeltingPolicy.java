package net.kaleidoscope.lib.plugin;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiPredicate;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Shared registry allowing addons to veto or opt-out items from instant-smelting triggers cleanly.
 */
public final class InstantSmeltingPolicy {
    private record Entry(Plugin owner, BiPredicate<Player, ItemStack> allowPredicate) { }

    private static final InstantSmeltingPolicy INSTANCE = new InstantSmeltingPolicy();
    private final CopyOnWriteArrayList<Entry> policies = new CopyOnWriteArrayList<>();

    private InstantSmeltingPolicy() { }

    public static InstantSmeltingPolicy instance() {
        return INSTANCE;
    }

    public void register(Plugin owner, BiPredicate<Player, ItemStack> allowPredicate) {
        Objects.requireNonNull(allowPredicate, "allowPredicate");
        this.policies.add(new Entry(owner, allowPredicate));
    }

    public void unregisterAll(Plugin owner) {
        if (owner != null) {
            this.policies.removeIf(e -> e.owner() == owner);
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
}
