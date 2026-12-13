package net.kaleidoscope.lib.recipe;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.entity.Player;
import static net.kaleidoscope.lib.recipe.RecipeHub.LookupMode.RESULT;
import static net.kaleidoscope.lib.recipe.RecipeHub.LookupMode.USAGE;

/** Standalone JVM contracts; run on the lib test runtime classpath. */
public final class RecipeIndexContracts {
    public static void main(String[] args) {
        RecipeHub.clearForTest();
        try {
            checkIndex();
            checkLiveSupplier();
            checkReloadDuringBuild();
            checkPermissionChangeDuringLoad();
            System.out.println("RecipeIndexContracts passed.");
        } finally {
            RecipeHub.clearForTest();
        }
    }

    private static void checkIndex() {
        var revision = new AtomicInteger();
        var builds = new AtomicInteger();
        RecipeEntry first = RecipeEntry.builder("demo:first", "demo:one")
                .resultChoices(List.of("demo:one", "demo:two")).byproduct("demo:two", 1).byproduct("demo:three", 1)
                .input(List.of("demo:a", "demo:b"), 1).tool("demo:b").liquid("demo:c").carrier("demo:d").build();
        RecipeEntry second = RecipeEntry.builder("demo:second", "demo:replacement").input("demo:new").build();
        var entries = new ArrayList<>(List.of(first));
        var index = new RecipeIndex(revision::get, () -> {
            builds.incrementAndGet();
            return entries;
        });
        register(index);
        var grants = new HashSet<>(Set.of("demo.recipe.browse"));
        Player reader = player(grants);
        Player denied = player(Set.of("other.recipe.edit"));
        Player editor = player(Set.of("demo.recipe.edit"));
        check(!RecipeHub.hasMatchingRecipes(denied, "demo:one", RESULT) && builds.get() == 0, "no denied load");
        check(RecipeHub.hasMatchingRecipes(reader, " DEMO:TWO ", RESULT), "case and whitespace");
        var before = index.view();
        for (String id : List.of("one", "two", "three", "a", "b", "c", "d", "missing")) {
            for (var mode : RecipeHub.LookupMode.values()) {
                String key = "demo:" + id;
                boolean expected = RecipeHub.matchesItem(first, key, mode);
                check(before.lookup(key, mode).size() == (expected ? 1 : 0), "slot parity and dedup: " + key);
                check(RecipeHub.hasMatchingRecipes(editor, key, mode) == expected, "editor parity");
                check(!RecipeHub.hasMatchingRecipes(denied, key, mode), "no permission sharing");
            }
        }
        for (int i = 0; i < 1000; i++) {
            check(!RecipeHub.hasMatchingRecipes(reader, "demo:missing", RESULT), "indexed miss");
            check(RecipeHub.hasMatchingRecipes(reader, "demo:b", USAGE), "indexed hit");
        }
        grants.clear();
        check(!RecipeHub.hasMatchingRecipes(reader, "demo:one", RESULT), "permission revoked");
        check(builds.get() == 1, "warm queries must not rebuild");
        entries.set(0, second);
        check(before.entries.getFirst() == first, "mutable source isolated");
        revision.incrementAndGet();
        check(!before.isCurrent(), "old menu invalidated");
        check(!RecipeHub.hasMatchingRecipes(editor, "demo:one", RESULT), "same-size update removed old result");
        check(RecipeHub.hasMatchingRecipes(editor, "demo:new", USAGE) && builds.get() == 2, "new usage");
        entries.clear();
        RecipeHub.invalidateRecipes();
        check(!RecipeHub.hasMatchingRecipes(editor, "demo:new", USAGE) && builds.get() == 3, "reload to empty");
        entries.add(first);
        register(index);
        check(RecipeHub.hasMatchingRecipes(editor, "demo:one", RESULT), "replacement with same supplier");
        RecipeHub.unregisterAddon("demo");
        check(!RecipeHub.hasMatchingRecipes(editor, "demo:one", RESULT), "unregistered");
    }

    private static void checkLiveSupplier() {
        var entries = new ArrayList<RecipeEntry>();
        Player player = player(Set.of("demo.recipe.browse"));
        register(() -> entries);
        check(!RecipeHub.hasMatchingRecipes(player, "demo:live", RESULT), "cold miss");
        entries.add(RecipeEntry.builder("demo:live", "demo:live").build());
        check(RecipeHub.hasMatchingRecipes(player, "demo:live", RESULT), "live supplier not frozen");
        entries.clear();
        check(!RecipeHub.hasMatchingRecipes(player, "demo:live", RESULT), "live supplier removal");
    }

    private static void checkReloadDuringBuild() {
        var builds = new AtomicInteger();
        var source = RecipeHub.indexed(() -> {
            int generation = builds.incrementAndGet();
            if (generation == 1) RecipeHub.invalidateRecipes();
            return List.of(RecipeEntry.builder("demo:" + generation, "demo:item").build());
        });
        check(source.get().getFirst().id().equals("demo:2"), "retry after racing reload");
        check(source.get().getFirst().id().equals("demo:2") && builds.get() == 2, "publish only current data");
        var changes = new AtomicInteger();
        var unstable = RecipeHub.indexed(() -> {
            if (changes.incrementAndGet() <= 2) RecipeHub.invalidateRecipes();
            return List.of(RecipeEntry.builder("demo:edited", "demo:item").build());
        });
        check(unstable.get().isEmpty() && changes.get() == 2, "bounded retries, no stale result");
        check(unstable.get().size() == 1 && changes.get() == 3, "unstable miss not cached");
    }

    private static void checkPermissionChangeDuringLoad() {
        var grants = new HashSet<>(Set.of("demo.recipe.browse"));
        var viewer = player(grants);
        register(RecipeHub.indexed(() -> {
            grants.clear();
            return List.of(RecipeEntry.builder("demo:private", "demo:item").build());
        }));
        check(!RecipeHub.hasMatchingRecipes(viewer, "demo:item", RESULT), "grant revoked during supplier call");
        check(RecipeHub.hasMatchingRecipes(player(Set.of("demo.recipe.edit")), "demo:item", RESULT), "other viewer allowed");
    }

    private static void register(java.util.function.Supplier<List<RecipeEntry>> recipes) {
        var station = RecipeHub.Station.of("station", "Station", "minecraft:paper", recipes);
        RecipeHub.registerAddon(RecipeHub.AddonEntry.of(null, "demo", "Demo", "minecraft:paper", List.of(station)));
    }

    private static Player player(Set<String> permissions) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("hasPermission")) return permissions.contains(args[0]);
                    throw new AssertionError(method.getName());
                });
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
