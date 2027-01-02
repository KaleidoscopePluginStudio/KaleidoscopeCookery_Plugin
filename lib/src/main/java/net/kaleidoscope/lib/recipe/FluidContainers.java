package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.plugin.Plugin;

/** Immutable, ordered lookups. One filled item has one meaning; a fluid may have several containers. */
public final class FluidContainers<C extends FluidContainers.Container> {
    public interface Container {
        String fluid();
        String filled();
        String empty();
        int amount(); // mB

        default boolean available(AvailableIngredients items) {
            return items.available(Key.of(filled())) && items.available(Key.of(empty()));
        }
    }

    /** Only value data crosses plugin boundaries, never live item stacks or addon classes. */
    public record Mapping(String fluid, String filled, String empty, int amount, String label, int rgb) implements Container {
        /** Source and binary compatibility for existing providers. */
        public Mapping(String fluid, String filled, String empty, int amount, String label) {
            this(fluid, filled, empty, amount, label, 0x80B8D4);
        }

        private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

        public Mapping {
            if (amount <= 0 || rgb < 0 || rgb > 0xFFFFFF || fluid.length() > 256 || !ID.matcher(fluid).matches() || !ID.matcher(filled).matches()
                    || !ID.matcher(empty).matches() || filled.equals(empty)) {
                throw new IllegalArgumentException("Invalid fluid container: " + filled);
            }
            if (label == null || label.isBlank()) label = fluid;
        }
    }

    private final List<C> all;
    private final Map<String, C> filled = new HashMap<>();
    private final Map<String, List<C>> fluids = new HashMap<>();
    private final Set<String> empty = new HashSet<>();

    public FluidContainers(Collection<C> source) {
        all = List.copyOf(source);
        for (C value : all) {
            if (filled.putIfAbsent(value.filled(), value) != null) {
                throw new IllegalArgumentException("Duplicate fluid container: " + value.filled());
            }
            fluids.computeIfAbsent(value.fluid(), ignored -> new ArrayList<>()).add(value);
            empty.add(value.empty());
        }
    }

    public List<C> all() { return all; }
    public C filled(String item) { return filled.get(item); }
    public boolean container(String item) { return filled.containsKey(item) || empty.contains(item); }
    public C byFluid(String fluid) {
        List<C> choices = fluids.get(fluid);
        return choices == null ? null : choices.getFirst();
    }
    public C empty(String item, String fluid, int available) {
        for (C value : fluids.getOrDefault(fluid, List.of())) {
            if (value.empty().equals(item) && value.amount() <= available) return value;
        }
        return null;
    }

    private static final Map<Provider, List<Mapping>> PROVIDERS = new LinkedHashMap<>();
    private static volatile List<Mapping> shared = List.of();
    private static volatile FluidContainers<Mapping> storage = new FluidContainers<>(List.of());

    /** Includes storage-only containers. Never implicitly turn a drink or a dish into a brewing ingredient. */
    public static FluidContainers<Mapping> storage() { return storage; }

    public static Provider registerStorage(Plugin owner) { return register(owner, true); }

    /** List identity changes only when the shared mappings change, independently of storage-only reloads. */
    public static List<Mapping> shared() { return shared; }

    /** Manage the returned registration for the owner's lifetime. Earlier providers win filled-ID conflicts. */
    public static Provider register(Plugin owner) {
        return register(owner, false);
    }

    private static Provider register(Plugin owner, boolean storageOnly) {
        Provider provider = new Provider(Objects.requireNonNull(owner), storageOnly);
        synchronized (PROVIDERS) {
            PROVIDERS.put(provider, List.of());
        }
        return provider;
    }

    public static final class Provider implements AutoCloseable {
        private final Plugin owner;
        private final boolean storageOnly;
        private Provider(Plugin owner, boolean storageOnly) {
            this.owner = owner;
            this.storageOnly = storageOnly;
        }

        /** Replace one owner's entire generation, including an intentionally empty reload. */
        public void replace(Collection<Mapping> mappings) {
            var next = new FluidContainers<>(mappings).all();
            synchronized (PROVIDERS) {
                if (!PROVIDERS.containsKey(this)) return; // A late reload must not resurrect a closed provider.
                PROVIDERS.put(this, next);
                rebuild();
            }
        }

        @Override public void close() {
            synchronized (PROVIDERS) {
                if (PROVIDERS.remove(this) != null) rebuild();
            }
        }
    }

    private static void rebuild() {
        Map<String, Mapping> merged = new LinkedHashMap<>();
        PROVIDERS.forEach((provider, values) -> {
            if (!provider.storageOnly && provider.owner.isEnabled()) {
                for (Mapping value : values) merged.putIfAbsent(value.filled(), value);
            }
        });
        var brewing = List.copyOf(merged.values());
        boolean brewingChanged = !shared.equals(brewing);
        if (brewingChanged) shared = brewing;
        PROVIDERS.forEach((provider, values) -> {
            if (provider.storageOnly && provider.owner.isEnabled()) {
                for (Mapping value : values) merged.putIfAbsent(value.filled(), value);
            }
        });
        // Storage stations key their indexes by the new identity; only brewing changes affect other views.
        var previous = storage;
        storage = new FluidContainers<>(merged.values());
        if (brewingChanged || !previous.all().equals(storage.all())) RecipeHub.invalidateRecipes();
    }
}
