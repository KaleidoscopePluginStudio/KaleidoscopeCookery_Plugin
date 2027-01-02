package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** One bounded, player-independent publication per opted-in station. No global station references. */
final class RecipeIndex implements Supplier<List<RecipeEntry>> {
    private static volatile Object epoch = new Object();
    private final Supplier<?> revision;
    private final Supplier<List<RecipeEntry>> source;
    private volatile View published;

    RecipeIndex(Supplier<?> revision, Supplier<List<RecipeEntry>> source) {
        this.revision = Objects.requireNonNull(revision);
        this.source = Objects.requireNonNull(source);
    }

    static Object revision() { return epoch; }

    static void invalidate() {
        epoch = new Object();
    }

    @Override public List<RecipeEntry> get() {
        return view().entries;
    }

    View view() {
        View current = published;
        if (current != null && current.isCurrent()) return current;
        // Do not hold a hub lock while calling plugin code. A racing reload must not stamp
        // old data with the new revision, or leave a partially built index visible.
        for (int attempt = 0; ; attempt++) {
            Object start = epoch;
            Object version = revision.get();
            List<RecipeEntry> entries = source.get();
            View next = new View(start, version, entries == null ? List.of() : List.copyOf(entries));
            if (next.isCurrent()) {
                published = next;
                return next;
            }
            // Do not serve stale data or spin the region thread under continuous edits.
            // This empty result is not published, so the next request retries immediately.
            if (attempt == 1) return new View(start, version, List.of());
        }
    }

    final class View {
        private final Object start;
        private final Object version;
        final List<RecipeEntry> entries;
        private final Map<String, List<RecipeEntry>> results = new HashMap<>();
        private final Map<String, List<RecipeEntry>> usages = new HashMap<>();

        private View(Object start, Object version, List<RecipeEntry> entries) {
            this.start = start;
            this.version = version;
            this.entries = entries;
            for (RecipeEntry entry : entries) {
                for (String id : entry.result().choices()) add(results, id, entry);
                for (var byproduct : entry.byproducts()) add(results, byproduct.itemId(), entry);
                for (var input : entry.inputs()) {
                    for (String id : input.choices()) add(usages, id, entry);
                }
                for (var liquid : entry.liquids()) add(usages, liquid.iconId(), entry);
                for (String id : entry.carriers()) add(usages, id, entry);
            }
            results.replaceAll((id, values) -> List.copyOf(values));
            usages.replaceAll((id, values) -> List.copyOf(values));
        }

        boolean isCurrent() {
            return start == epoch && Objects.equals(version, revision.get()) && start == epoch;
        }

        List<RecipeEntry> lookup(String normalizedId, RecipeHub.LookupMode mode) {
            return (mode == RecipeHub.LookupMode.RESULT ? results : usages).getOrDefault(normalizedId, List.of());
        }

        private static void add(Map<String, List<RecipeEntry>> index, String id, RecipeEntry entry) {
            List<RecipeEntry> bucket = index.computeIfAbsent(id.toLowerCase(Locale.ROOT), ignored -> new ArrayList<>());
            // A recipe may list the same item in several slots, or as both a result and byproduct.
            if (bucket.isEmpty() || bucket.getLast() != entry) bucket.add(entry);
        }
    }
}
