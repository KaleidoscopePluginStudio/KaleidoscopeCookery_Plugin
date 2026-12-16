package net.kaleidoscope.lib.recipe;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.plugin.ManagedConfigParser;
import net.kaleidoscope.lib.recipe.ModuleGameplayFiles.Kind;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.IdConfigParser;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;

/** Uses CE's expanded source index, not another YAML/template interpreter or a per-item build. */
public final class GameplayCatalog {
    /** Opt in when a custom CE parser's keys are the IDs checked by CraftingPolicy. */
    public interface Recipes { }
    /** Keys of this parser correspond to the food IDs passed to GameplaySettings.tune. */
    public interface Effects { }
    private static final Map<String, Set<String>> EFFECT_NAMES = new ConcurrentHashMap<>();
    private static volatile boolean collecting;
    private GameplayCatalog() { }

    static void begin() { EFFECT_NAMES.clear(); collecting = true; }
    static void finish() { collecting = false; EFFECT_NAMES.clear(); }
    static void noteEffect(String item, String effect) {
        if (!collecting) return;
        EFFECT_NAMES.computeIfAbsent(item, ignored -> new ConcurrentSkipListSet<>()).add(effect);
    }

    private final EnumMap<Kind, Map<String, String>> sections = new EnumMap<>(Kind.class);
    private Map<String, String> rows(Kind kind) {
        return sections.computeIfAbsent(kind, ignored -> new TreeMap<>());
    }

    static void complete(Map<String, ModuleGameplayFiles> modules) {
        Map<Path, GameplayCatalog> folders = new HashMap<>();
        Map<String, GameplayCatalog> byPack = new HashMap<>();
        for (var pack : CraftEngine.instance().packManager().loadedPacks()) {
            if (!pack.enabled() || !modules.containsKey(pack.namespace())) continue;
            var catalog = byPack.computeIfAbsent(pack.namespace(), ignored -> new GameplayCatalog());
            for (var folder : pack.configurationFolders()) folders.put(folder.toAbsolutePath().normalize(), catalog);
        }
        // A provider may supply recipes for another module's machines, or items using legacy
        // namespaces. Ownership follows the actual pack path, never the parser or item prefix.
        Map<Path, GameplayCatalog> sources = new HashMap<>();
        for (var entry : BuiltInRegistries.CONFIG_PARSER.entrySet()) {
            if (!(entry.getValue() instanceof IdConfigParser parser)) continue;
            Kind kind = kind(parser);
            if (kind == null) continue;
            for (Key key : parser.registeredKeys()) {
                if (kind == Kind.ITEMS && (key.namespace().equals("show") || key.namespace().equals("cb")
                        || key.namespace().equals("minecraft"))) continue;
                Path path = parser.pathById(key);
                if (path == null || (kind == Kind.ITEMS && key.value().contains("_display_")
                        && path.getFileName().toString().equals("dish_models.yml"))) continue;
                var catalog = sources.computeIfAbsent(path, source -> {
                    for (Path p = source.toAbsolutePath().normalize().getParent(); p != null; p = p.getParent()) {
                        var owner = folders.get(p);
                        if (owner != null) return owner;
                    }
                    return null;
                });
                if (catalog == null) continue;
                String id = key.asString();
                String note = switch (kind) {
                    case ITEMS -> "";
                    case RECIPES -> LibLang.text("gameplay.note.recipe_source", path.getFileName());
                    case EFFECTS -> EFFECT_NAMES.containsKey(id)
                            ? LibLang.text("gameplay.note.effects", String.join(LibLang.text("gameplay.note.effects_sep"), EFFECT_NAMES.get(id)))
                            : LibLang.text("gameplay.note.special_effects");
                };
                catalog.rows(kind).put(id, note);
            }
        }
        for (var module : modules.entrySet()) {
            var catalog = byPack.computeIfAbsent(module.getKey(), ignored -> new GameplayCatalog());
            for (Kind kind : Kind.values()) module.getValue().append(kind, catalog.rows(kind), GameplayCatalog::label);
        }
    }

    private static Kind kind(IdConfigParser parser) {
        if (parser.type().equals(Key.ce("item"))) return Kind.ITEMS;
        if (parser instanceof CraftingRecipeGate || parser.type().equals(Key.ce("recipe"))
                || supports(parser, Recipes.class)) return Kind.RECIPES;
        if (supports(parser, Effects.class)) return Kind.EFFECTS;
        return null;
    }

    private static boolean supports(IdConfigParser parser, Class<?> contract) {
        return parser instanceof ManagedConfigParser managed ? managed.implementsContract(contract) : contract.isInstance(parser);
    }

    private static String label(String id) {
        int colon = id.indexOf(':');
        String name = id.substring(colon + 1);
        String key = id.substring(0, colon) + "." + name.substring(name.lastIndexOf('/') + 1);
        for (String prefix : new String[]{"item.", "block."}) {
            String title = GuiIcons.chineseTranslation(prefix + key);
            if (title != null && !title.isBlank()) return title;
        }
        return LibLang.text("gameplay.label_fallback", name);
    }
}
