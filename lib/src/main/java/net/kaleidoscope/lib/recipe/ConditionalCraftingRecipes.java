package net.kaleidoscope.lib.recipe;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.item.recipe.BukkitRecipeManager;
import net.momirealms.craftengine.core.item.ItemManager;
import net.momirealms.craftengine.core.item.recipe.AbstractRecipeManager;
import net.momirealms.craftengine.core.item.recipe.CustomCraftingTableRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomShapedRecipe;
import net.momirealms.craftengine.core.item.recipe.CustomShapelessRecipe;
import net.momirealms.craftengine.core.item.recipe.Ingredient;
import net.momirealms.craftengine.core.item.recipe.IngredientUnlockable;
import net.momirealms.craftengine.core.item.recipe.Recipe;
import net.momirealms.craftengine.core.item.recipe.RecipeManager;
import net.momirealms.craftengine.core.item.recipe.RecipeRegistry;
import net.momirealms.craftengine.core.item.recipe.RecipeSerializers;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.plugin.config.ConfigConstants;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.ConfigValue;
import net.momirealms.craftengine.core.plugin.config.IdSectionConfigParser;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.UniqueKey;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.CraftServerProxy;
import net.momirealms.craftengine.proxy.minecraft.server.players.PlayerListProxy;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Reload-time conditional crafting recipe parser & registrar safe across MC 1.21.1-26.3.
 */
public class ConditionalCraftingRecipes extends IdSectionConfigParser implements Listener, AutoCloseable {
    private record Owned(CustomCraftingTableRecipe recipe, Object holder) { }

    private final Key type;
    private final LoadingStage stage;
    private final MethodHandle register;
    private final MethodHandle byId;
    private final MethodHandle byType;
    private final MethodHandle byResult;
    private final MethodHandle byIngredient;
    private final MethodHandle unlocks;
    private final MethodHandle nativeRecipes;
    private final MethodHandle finalizeRecipes;
    private final RecipeRegistry registry = BukkitRecipeManager.createRecipeRegistry();
    private IngredientSelectors tags;
    private final List<CustomCraftingTableRecipe> pending = new ArrayList<>();
    private volatile List<CustomCraftingTableRecipe> candidates = List.of();
    private final Map<Key, Owned> owned = new LinkedHashMap<>();

    public ConditionalCraftingRecipes(Key type, String stageName) {
        this.type = type;
        this.stage = new LoadingStage(stageName);
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(AbstractRecipeManager.class, MethodHandles.lookup());
            this.register = lookup.findVirtual(AbstractRecipeManager.class, "registerRecipeInternal",
                            MethodType.methodType(void.class, Recipe.class, boolean.class, boolean.class))
                    .asType(MethodType.methodType(void.class, RecipeManager.class, Recipe.class, boolean.class, boolean.class));
            this.byId = lookup.findGetter(AbstractRecipeManager.class, "byId", Map.class)
                    .asType(MethodType.methodType(Map.class, RecipeManager.class));
            this.byType = lookup.findGetter(AbstractRecipeManager.class, "byType", Map.class)
                    .asType(MethodType.methodType(Map.class, RecipeManager.class));
            this.byResult = lookup.findGetter(AbstractRecipeManager.class, "byResult", Map.class)
                    .asType(MethodType.methodType(Map.class, RecipeManager.class));
            this.byIngredient = lookup.findGetter(AbstractRecipeManager.class, "byIngredient", Map.class)
                    .asType(MethodType.methodType(Map.class, RecipeManager.class));
            this.unlocks = lookup.findGetter(AbstractRecipeManager.class, "ingredientUnlockable", Map.class)
                    .asType(MethodType.methodType(Map.class, RecipeManager.class));
            this.nativeRecipes = lookup.findGetter(AbstractRecipeManager.class, "nativeRecipes", List.class)
                    .asType(MethodType.methodType(List.class, RecipeManager.class));
            MethodHandle finalizeHandle = null;
            if (VersionHelper.isOrAbove1_21_2) {
                try {
                    finalizeHandle = MethodHandles.publicLookup()
                            .findVirtual(Class.forName("net.minecraft.world.item.crafting.RecipeManager"),
                                    "finalizeRecipeLoading", MethodType.methodType(void.class))
                            .asType(MethodType.methodType(void.class, Object.class));
                } catch (NoSuchMethodException ignored) {
                    finalizeHandle = null;
                }
            }
            this.finalizeRecipes = finalizeHandle;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("CE conditional recipe registration API changed", error);
        }
    }

    @Override
    public Key type() {
        return this.type;
    }

    @Override
    public String[] sectionId() {
        return new String[] {this.type.asString()};
    }

    @Override
    public LoadingStage loadingStage() {
        return this.stage;
    }

    @Override
    public List<LoadingStage> dependencies() {
        return List.of(LoadingStages.ITEM);
    }

    @Override
    public int count() {
        return this.pending.size();
    }

    @Override
    public boolean silentIfNotExists() {
        return false;
    }

    @Override
    public void preProcess() {
        this.pending.clear();
        this.tags = IngredientSelectors.ce();
        clearIdToPath();
    }

    @Override
    protected void parseSection(Pack pack, Path path, Key id, ConfigSection section) {
        if (!id.namespace().equals(this.type.namespace())) {
            throw new IllegalArgumentException("Conditional crafting must use the addon namespace");
        }
        List<Key> required = section.getList("required-tags", ConfigValue::getAsIdentifier);
        List<Key> requiredItems = section.getList("required-items", ConfigValue::getAsIdentifier);
        if (required.isEmpty() && requiredItems.isEmpty()) {
            throw new IllegalArgumentException("Conditional crafting requires provider tags or items");
        }
        CraftEngine engine = CraftEngine.instance();
        if (!Config.enableRecipeSystem()
                || required.stream().anyMatch(tag -> this.tags.tag(tag.asString()).isEmpty())
                || requiredItems.stream().anyMatch(item -> engine.itemManager().getBuildableItem(item).isEmpty())) {
            return;
        }
        ConfigSection config = section.getNonNullSection("recipe").copy();
        switch (config.getNonEmptyString("type")) {
            case "shaped" -> {
                Map<String, Object> groups = new LinkedHashMap<>();
                ConfigSection ingredients = config.getNonNullSection("ingredients");
                for (String symbol : ingredients.keySet()) {
                    List<String> choices = resolveIngredient(
                            ingredients.getNonNullValue(symbol, ConfigConstants.ARGUMENT_LIST, value -> value));
                    if (choices.isEmpty()) {
                        return;
                    }
                    groups.put(symbol, choices);
                }
                config.put("ingredients", groups);
            }
            case "shapeless" -> {
                List<Object> groups = new ArrayList<>();
                for (ConfigValue group : config.getList("ingredients", value -> value)) {
                    List<String> choices = resolveIngredient(group);
                    if (choices.isEmpty()) {
                        return;
                    }
                    groups.add(choices);
                }
                config.put("ingredients", groups);
            }
            default -> throw new IllegalArgumentException("Conditional crafting requires a standard shaped or shapeless recipe");
        }
        Recipe recipe = RecipeSerializers.fromConfig(id, config);
        if (recipe.getClass() != CustomShapelessRecipe.class && recipe.getClass() != CustomShapedRecipe.class) {
            throw new IllegalArgumentException("Unexpected conditional crafting serializer");
        }
        this.pending.add((CustomCraftingTableRecipe) recipe);
    }

    private List<String> resolveIngredient(ConfigValue group) {
        ItemManager manager = CraftEngine.instance().itemManager();
        Set<String> choices = new LinkedHashSet<>();
        group.forEach(value -> {
            String option = value.getAsString();
            if (option.startsWith("#")) {
                choices.addAll(this.tags.tag(option.substring(1)));
            } else if (manager.getBuildableItem(Key.of(option)).isPresent()) {
                choices.add(option);
            }
        });
        return List.copyOf(choices);
    }

    @Override
    public void postProcess() {
        this.candidates = List.copyOf(this.pending);
        this.tags = null;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reload(CraftEngineReloadEvent event) {
        apply(this.candidates);
    }

    @SuppressWarnings("unchecked")
    private void removeCore(RecipeManager manager, CustomCraftingTableRecipe recipe) throws Throwable {
        Map<Key, Recipe> ids = (Map<Key, Recipe>) this.byId.invokeExact(manager);
        if (ids.get(recipe.id()) != recipe) {
            return;
        }
        ids.remove(recipe.id());
        remove(manager.recipesByType(recipe.type()), recipe);
        remove(manager.recipeByResult(recipe.result().item().id()), recipe);
        Set<Key> keys = new HashSet<>();
        for (Ingredient ingredient : recipe.ingredientsInUse()) {
            for (UniqueKey id : ingredient.items()) {
                keys.add(id.key());
            }
        }
        for (Key key : keys) {
            remove(manager.recipeByIngredient(key), recipe);
            List<IngredientUnlockable> unlockList = ((AbstractRecipeManager) manager).ingredientUnlockablesByChangedItem(key);
            if (!unlockList.isEmpty()) {
                unlockList.removeIf(value -> value.id().equals(recipe.id()));
            }
        }
        remove((List<Recipe>) this.nativeRecipes.invokeExact(manager), recipe);
    }

    private static void remove(List<Recipe> values, Recipe recipe) {
        if (!values.isEmpty()) {
            values.removeIf(value -> value == recipe);
        }
    }

    @SuppressWarnings("unchecked")
    private void isolate(MethodHandle getter, RecipeManager manager, Object key) throws Throwable {
        Map<Object, List<Object>> values = (Map<Object, List<Object>>) getter.invokeExact(manager);
        List<Object> list = values.get(key);
        if (!(list instanceof CopyOnWriteArrayList)) {
            values.put(key, new CopyOnWriteArrayList<>(list == null ? List.of() : list));
        }
    }

    private void isolate(RecipeManager manager, CustomCraftingTableRecipe recipe) throws Throwable {
        isolate(this.byType, manager, recipe.type());
        isolate(this.byResult, manager, recipe.result().item().id());
        for (Ingredient ingredient : recipe.ingredientsInUse()) {
            for (UniqueKey key : ingredient.items()) {
                isolate(this.byIngredient, manager, key.key());
                isolate(this.unlocks, manager, key.key());
            }
        }
    }

    private void apply(List<CustomCraftingTableRecipe> recipes) {
        if (recipes.isEmpty() && this.owned.isEmpty()) {
            return;
        }
        Map<CustomCraftingTableRecipe, Object> built = new LinkedHashMap<>();
        for (CustomCraftingTableRecipe recipe : recipes) {
            Function<Recipe, Object> generator = BukkitRecipeManager.RECIPE_GENERATOR.get(recipe.serializerType());
            if (generator == null) {
                throw new IllegalStateException("Missing CE native recipe generator");
            }
            built.put(recipe, generator.apply(recipe));
        }
        RecipeManager manager = CraftEngine.instance().recipeManager();
        this.registry.prepareRegistration();
        try {
            for (Owned entry : this.owned.values()) {
                isolate(manager, entry.recipe());
                removeCore(manager, entry.recipe());
                if (this.registry.get(entry.recipe().id()) == entry.holder()) {
                    this.registry.unregister(entry.recipe().id());
                }
            }
            this.owned.clear();
            for (Map.Entry<CustomCraftingTableRecipe, Object> entry : built.entrySet()) {
                CustomCraftingTableRecipe recipe = entry.getKey();
                if (manager.recipeById(recipe.id()).isPresent() || this.registry.get(recipe.id()) != null) {
                    throw new IllegalArgumentException("Conditional recipe already registered by another owner: " + recipe.id());
                }
                isolate(manager, recipe);
                this.register.invokeExact(manager, (Recipe) recipe, Config.unlockOnIngredientObtained(), false);
                try {
                    this.registry.register(recipe.id(), entry.getValue());
                    this.owned.put(recipe.id(), new Owned(recipe, this.registry.get(recipe.id())));
                } catch (Throwable error) {
                    removeCore(manager, recipe);
                    throw error;
                }
            }
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot update conditional CE crafting recipes", error);
        } finally {
            RecipeHub.invalidateRecipes();
            this.registry.finalizeRegistration();
            if (this.finalizeRecipes != null) {
                try {
                    this.finalizeRecipes.invokeExact(BukkitRecipeManager.minecraftRecipeManager());
                } catch (Throwable error) {
                    throw new IllegalStateException("Cannot refresh conditional native recipes", error);
                }
            }
            PlayerListProxy.INSTANCE.reloadRecipeData(CraftServerProxy.INSTANCE.getPlayerList(Bukkit.getServer()));
        }
    }

    @Override
    public void close() {
        this.candidates = List.of();
        if (Bukkit.isStopping()) {
            this.owned.clear();
        } else {
            apply(List.of());
        }
    }
}
