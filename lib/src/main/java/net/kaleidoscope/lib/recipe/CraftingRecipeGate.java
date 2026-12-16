package net.kaleidoscope.lib.recipe;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.kaleidoscope.lib.plugin.RetainingSectionParser;
import net.momirealms.craftengine.core.pack.CachedConfigSection;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.pack.PendingConfigSection;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.IdSectionConfigParser;
import net.momirealms.craftengine.core.plugin.config.ResourceException;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;

/** Keep CE's serializers, unlock indexes and native registration. Filter before they see a result. */
public final class CraftingRecipeGate extends IdSectionConfigParser {
    private static final Key TYPE = Key.of("kaleidoscopecookery:recipe_admission");
    private final IdSectionConfigParser delegate;

    private CraftingRecipeGate(IdSectionConfigParser delegate) { this.delegate = delegate; }

    public static void install() {
        var known = BuiltInRegistries.CONFIG_PARSER.getValue(TYPE);
        if (known instanceof CraftingRecipeGate) return;
        var ce = CraftEngine.instance();
        if (known != null || !(ce.recipeManager().parser() instanceof IdSectionConfigParser recipes)) {
            throw new IllegalStateException("Cannot attach CE recipe admission to the current recipe parser");
        }
        // Like the template tracker, replace section aliases only. The registry retains both types;
        // CE runs the last task for the recipe stage, including during its separate cold-start pass.
        var manager = ce.packManager();
        var gate = new CraftingRecipeGate(recipes);
        manager.unregisterConfigSectionParser(recipes);
        if (!manager.registerConfigSectionParser(gate)) throw new IllegalStateException("CE recipe aliases are occupied");
    }

    @Override public Key type() { return TYPE; }
    @Override public String[] sectionId() { return delegate.sectionId(); }
    @Override public LoadingStage loadingStage() { return delegate.loadingStage(); }
    @Override public List<LoadingStage> dependencies() { return delegate.dependencies(); }
    @Override public boolean async() { return false; }
    @Override public int count() { return delegate.count(); }
    @Override public void setErrorHandler(Consumer<ResourceException> handler) {
        super.setErrorHandler(handler);
        delegate.setErrorHandler(handler);
    }
    @Override public void addConfig(CachedConfigSection section) {
        // CE 26.11 returns from the whole batch for a literal enable:false entry.
        super.addConfig(CraftingPolicy.owns(section.pack.namespace())
                ? RetainingSectionParser.enabledEntries(section) : section);
    }
    @Override public void preProcess() {
        delegate.clearIdToPath();
        delegate.preProcess();
    }
    @Override public void loadAll() {
        if (!CraftingPolicy.restricted()) {
            for (var cached : configStorage) delegate.addConfig(cached);
        } else {
            // Expand factory arguments and templates exactly once using CE itself. The delegate
            // receives only admitted, already-expanded entries, not a copied or patched YAML file.
            super.loadAll();
        }
        delegate.loadAll();
    }
    @Override protected void parseSection(Pack pack, Path path, Key id, ConfigSection section) {
        if (CraftingPolicy.owns(pack.namespace())) {
            String resultId = null;
            var result = section.getValue("result");
            if (result != null) {
                if (result.is(Map.class) && result.getAsSection().containsKey("id")) {
                    resultId = result.getAsSection().getNonNullIdentifier("id").asString();
                } else if (result.is(String.class)) {
                    resultId = result.getAsIdentifier().asString();
                }
            }
            if (!CraftingPolicy.allowed(id.asString(), resultId)) {
                // Keep the source searchable so a disabled recipe can still be listed in recipes.yml.
                return;
            }
        }
        delegate.addPendingConfigSection(new PendingConfigSection(pack, path, id, section));
    }
    @Override public void postProcess() { delegate.postProcess(); }
    @Override public void clearConfigs() {
        super.clearConfigs();
        delegate.clearConfigs();
    }
}
