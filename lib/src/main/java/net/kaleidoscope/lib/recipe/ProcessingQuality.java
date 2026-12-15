package net.kaleidoscope.lib.recipe;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.kaleidoscope.lib.item.Items;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * An exact allowlist entry for one quality field and one input/output pair. Recipes select a
 * registered route, never arbitrary NBT paths. Retain the route, not the provider, across reloads.
 */
public record ProcessingQuality(String field, String input, String output) {
    public ProcessingQuality {
        for (String id : new String[]{field, input, output}) {
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("Expected a namespaced quality or item ID: " + id);
            }
        }
    }

    /** Implementations must be safe to call on independent region threads. */
    public interface Provider {
        /** Read a positive grade, zero for ungraded items, or a negative value to reject the input. */
        int read(ItemStack input);

        /** Apply only the grade to a freshly built output. Return false if it cannot be represented. */
        boolean write(ItemStack output, int grade);
    }

    private record Entry(Plugin owner, Provider provider) { }
    private static final ConcurrentHashMap<ProcessingQuality, Entry> PROVIDERS = new ConcurrentHashMap<>();
    private static final AtomicLong REVISION = new AtomicLong();

    /** Manage the returned handle for the lifetime of the owning plugin. */
    public AutoCloseable register(Plugin owner, Provider provider) {
        Entry entry = new Entry(Objects.requireNonNull(owner), Objects.requireNonNull(provider));
        if (PROVIDERS.putIfAbsent(this, entry) != null) {
            throw new IllegalStateException("Processing quality already registered: " + this);
        }
        REVISION.incrementAndGet();
        return () -> PROVIDERS.computeIfPresent(this, (route, current) -> {
            if (current != entry) return current;
            REVISION.incrementAndGet();
            return null;
        });
    }

    public static long revision() {
        return REVISION.get();
    }

    public boolean available() {
        Entry entry = PROVIDERS.get(this);
        return entry != null && entry.owner.isEnabled();
    }

    /** Never consume the source on failure; discard the tentative output instead. */
    public boolean transfer(ItemStack source, ItemStack result) {
        Entry entry = PROVIDERS.get(this);
        if (entry == null || !entry.owner.isEnabled() || source == null || result == null || source == result) return false;
        try {
            if (!input.equals(Items.id(source)) || !output.equals(Items.id(result))) return false;
            // A stored stack can still carry its custom ID while CE is unloading its definition.
            if (Items.create(input, 1) == null) return false;
            int count = result.getAmount();
            int grade = entry.provider.read(source.clone());
            if (grade < 0 || (grade > 0 && !entry.provider.write(result, grade))) return false;
            return result.getAmount() == count && output.equals(Items.id(result))
                    && entry.owner.isEnabled() && PROVIDERS.get(this) == entry;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
