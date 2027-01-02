package net.kaleidoscope.lib.recipe;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;
import net.kaleidoscope.lib.hud.BlockHudSnapshot;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.item.BukkitItemDefinition;
import net.momirealms.craftengine.core.item.recipe.CustomCookingRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomShapedRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomShapelessRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomSmithingTransformRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomStoneCuttingRecipe;
import net.momirealms.craftengine.core.item.recipe.FixedResultRecipe;
import net.momirealms.craftengine.core.item.recipe.Ingredient;
import net.momirealms.craftengine.core.item.recipe.Recipe;
import net.momirealms.craftengine.core.item.recipe.RecipeType;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.gui.category.Category;

/** Capture CE and station suppliers on the global server scheduler. No player data or world access. */
final class GuideExport {
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private final Map<String, List<GuideWire.Icon>> items = new TreeMap<>();
    private final Map<String, Map<String, GuideWire.Group>> groups = new TreeMap<>();
    private final HashSet<String> nativeRecipes = new HashSet<>();
    private final Logger logger;
    private final List<RecipeIndex.View> versions = new ArrayList<>();
    private int failures;

    GuideExport(Logger logger) {
        this.logger = logger;
        // CE registers technical model carriers as items too. Publish public category members and
        // real recipe dependencies instead of every loaded renderer, menu sprite or vanilla override.
        var visible = new HashSet<String>();
        var browser = CraftEngine.instance().itemBrowserManager();
        if (browser != null) {
            for (var root : browser.categories()) {
                if (root.hidden() || !publicCategory(root)) continue;
                pending.add(() -> {
                    for (var member : CraftCatalog.collectCategoryItems(
                            key -> browser.byId(key).filter(GuideExport::publicCategory), root, null)) {
                        visible.add(member.asString());
                    }
                });
            }
        }
        var manager = CraftEngine.instance().recipeManager();
        for (RecipeType type : RecipeType.values()) {
            for (Recipe recipe : manager.recipesByType(type)) {
                if (recipe instanceof FixedResultRecipe result && (!recipe.id().namespace().equals("minecraft")
                        || !result.result().item().id().namespace().equals("minecraft")
                        || recipe.ingredientsInUse().stream().anyMatch(i -> i != null && i.hasCustomItem()))) {
                    pending.add(() -> nativeRecipe(recipe, result));
                }
            }
        }
        for (var addon : RecipeHub.activeAddons()) {
            for (var station : addon.stations()) pending.add(() -> station(addon.id(), station));
        }
        pending.add(() -> {
            for (var stations : groups.values()) for (var group : stations.values()) {
                visible.add(group.icon());
                for (var recipe : group.recipes()) for (var slot : recipe.slots()) visible.addAll(slot.choices());
            }
            CraftEngineItems.loadedItems().forEach((key, item) -> {
                if (item instanceof BukkitItemDefinition def && !key.namespace().equals("minecraft")
                        && visible.contains(key.asString()) && !key.value().startsWith("entity_renderer/")) {
                    pending.add(() -> item(key.namespace(), key.asString(), def));
                }
            });
        });
    }

    private static boolean publicCategory(Category category) {
        // CE represents an empty condition list with an always-true predicate, not necessarily null.
        // Never evaluate a shared catalog as an operator (in particular CE's admin-only all-items view).
        try {
            return category.condition() == null || category.condition().test(PlayerOptionalContext.of(null));
        } catch (RuntimeException | LinkageError needsPlayer) {
            return false;
        }
    }

    boolean step() {
        long start = System.nanoTime();
        for (int count = 0; count < 256 && !pending.isEmpty(); count++) {
            try {
                pending.removeFirst().run();
            } catch (RuntimeException | LinkageError failure) {
                if (++failures <= 3) logger.warning("Guide entry unavailable: " + failure);
            }
            if (System.nanoTime() - start >= 2_000_000L) break;
        }
        return pending.isEmpty();
    }

    List<RecipeIndex.View> versions() { return List.copyOf(versions); }

    List<GuideWire.Section> finish() {
        if (failures > 0) logger.warning("Guide skipped " + failures + " entries; see first failures above");
        List<GuideWire.Section> result = new ArrayList<>();
        items.forEach((namespace, icons) -> {
            icons.sort(Comparator.comparing(GuideWire.Icon::id));
            result.add(new GuideWire.Section("items/" + namespace, namespace, RecipeHub.displayName(namespace), List.copyOf(icons), List.of()));
        });
        groups.forEach((namespace, stations) -> {
            List<GuideWire.Group> frozen = new ArrayList<>();
            for (var group : stations.values()) {
                if (group.recipes().isEmpty()) continue;
                var recipes = group.recipes().stream().sorted(Comparator.comparing(GuideWire.Recipe::id)).toList();
                frozen.add(new GuideWire.Group(group.id(), group.name(), group.icon(), recipes));
            }
            if (!frozen.isEmpty()) result.add(new GuideWire.Section("recipes/" + namespace, namespace,
                    RecipeHub.displayName(namespace), List.of(), List.copyOf(frozen)));
        });
        return List.copyOf(result);
    }

    private void item(String namespace, String id, BukkitItemDefinition definition) {
        if (!CraftingPolicy.allowedResult(id)) return;
        var stack = definition.buildBukkitItem();
        if (stack == null || stack.isEmpty()) return;
        var view = BlockHudSnapshot.ItemEntry.fromItemStack(null, stack);
        byte[] bytes = stack.serializeAsBytes();
        if (bytes.length > 65535) bytes = new byte[0];
        items.computeIfAbsent(namespace, n -> new ArrayList<>()).add(new GuideWire.Icon(id, view, bytes));
    }

    private void station(String namespace, RecipeHub.Station station) {
        var entries = new ArrayList<GuideWire.Recipe>();
        List<RecipeEntry> recipes;
        if (station.recipes() instanceof RecipeIndex index) {
            var view = index.view();
            versions.add(view);
            recipes = view.entries;
        } else recipes = List.copyOf(station.snapshot());
        if (recipes.isEmpty()) return;
        groups.computeIfAbsent(namespace, n -> new TreeMap<>()).put(station.id(),
                new GuideWire.Group(station.id(), station.title(), station.iconKey(), entries));
        // Large stations can have hundreds of entries. Yield at the same budget as native recipes;
        // use the front of the queue so the final dependency pass sees every completed group.
        for (int i = recipes.size() - 1; i >= 0; i--) {
            RecipeEntry entry = recipes.get(i);
            pending.addFirst(() -> {
                if (nativeRecipes.contains(entry.id()) || !CraftingPolicy.allowed(entry.id(), entry.result().itemId())) return;
                entries.add(GuideWire.stationRecipe(entry));
            });
        }
    }

    private void nativeRecipe(Recipe recipe, FixedResultRecipe fixed) {
        String id = recipe.id().asString();
        String result = fixed.result().item().id().asString();
        if (!CraftingPolicy.allowed(id, result)) return;
        String kind;
        var slots = new ArrayList<GuideWire.Slot>();
        List<String> notes = List.of();
        if (recipe instanceof CustomShapedRecipe shaped) {
            var pattern = shaped.parsedPattern();
            var ingredients = pattern.ingredients();
            for (int i = 0; i < ingredients.length; i++) {
                if (ingredients[i].isPresent()) ingredient(slots, i / pattern.width() * 3 + i % pattern.width(), ingredients[i].get());
            }
            kind = "shaped";
        } else if (recipe instanceof CustomShapelessRecipe) {
            for (Ingredient input : recipe.ingredientsInUse()) ingredient(slots, slots.size(), input);
            kind = "shapeless";
        } else if (recipe instanceof CustomCookingRecipe cooking) {
            ingredient(slots, 0, cooking.ingredient());
            kind = recipe.type().name().toLowerCase(java.util.Locale.ROOT);
            notes = List.of(CraftEngineRecipeEntries.formatSeconds(cooking.cookingTime()) + " · " + cooking.experience() + " XP");
        } else if (recipe instanceof CustomStoneCuttingRecipe stone) {
            ingredient(slots, 0, stone.ingredient());
            kind = "stonecutting";
        } else if (recipe instanceof CustomSmithingTransformRecipe smith) {
            ingredient(slots, 0, smith.template());
            ingredient(slots, 1, smith.base());
            ingredient(slots, 2, smith.addition());
            kind = "smithing";
        } else return;
        if (slots.isEmpty()) return;
        slots.add(new GuideWire.Slot(GuideWire.OUTPUT, 0, List.of(result), fixed.result().count(), 1, ""));
        String station = switch (kind) {
            case "shaped", "shapeless" -> "crafting_table";
            case "smelting" -> "furnace";
            case "blasting" -> "blast_furnace";
            case "smoking" -> "smoker";
            case "campfire_cooking" -> "campfire";
            case "stonecutting" -> "stonecutter";
            case "smithing" -> "smithing_table";
            default -> kind;
        };
        groups.computeIfAbsent(recipe.id().namespace(), n -> new TreeMap<>())
                .computeIfAbsent("ce/" + kind, n -> new GuideWire.Group(n, "@tr:block.minecraft." + station,
                        "minecraft:" + station, new ArrayList<>())).recipes()
                .add(new GuideWire.Recipe(id, kind.equals("shaped"), List.copyOf(slots), notes));
        nativeRecipes.add(id);
    }

    private static void ingredient(List<GuideWire.Slot> slots, int pos, Ingredient ingredient) {
        if (ingredient == null) return;
        var choices = CraftEngineRecipeEntries.ingredientIds(ingredient);
        if (choices.isEmpty()) throw new IllegalArgumentException("Empty ingredient");
        slots.add(new GuideWire.Slot(GuideWire.INPUT, pos, choices, Math.max(1, ingredient.count()), 1, ""));
    }
}
