package net.kaleidoscope.lib.recipe;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Admission only: never use this to gate inventory recovery, item creation or administrator grants. */
public final class CraftingPolicy {
    private static final Set<String> PACKS = ConcurrentHashMap.newKeySet();
    private CraftingPolicy() { }

    public static AutoCloseable registerPack(String namespace) {
        if (!PACKS.add(namespace)) throw new IllegalStateException("Duplicate recipe pack: " + namespace);
        return () -> PACKS.remove(namespace);
    }

    /** Bind a provider's own config directory for the duration of its registration. */
    public static AutoCloseable registerPack(org.bukkit.plugin.java.JavaPlugin owner, String namespace) {
        if (!PACKS.add(namespace)) throw new IllegalStateException("Duplicate recipe pack: " + namespace);
        try {
            var files = GameplaySettings.registerModule(owner, namespace);
            return () -> {
                try { files.close(); } finally { PACKS.remove(namespace); }
            };
        } catch (RuntimeException | Error failure) {
            PACKS.remove(namespace);
            throw failure;
        }
    }

    static boolean owns(String namespace) { return PACKS.contains(namespace); }

    /** Opaque identity token for menu caches. Compare by identity, not by contents. */
    public static Object revision() { return GameplaySettings.current(); }

    public static boolean restricted() {
        var rules = GameplaySettings.current();
        return !rules.crafting() || !rules.recipes().isEmpty() || !rules.results().isEmpty();
    }

    public static boolean allowed(String recipeId, String resultId) {
        var rules = GameplaySettings.current();
        return rules.crafting() && (recipeId == null || !rules.recipes().contains(recipeId))
                && (resultId == null || !rules.results().contains(resultId));
    }

    public static boolean allowedResult(String resultId) { return allowed(null, resultId); }
}
