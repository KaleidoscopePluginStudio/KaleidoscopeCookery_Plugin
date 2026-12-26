package net.kaleidoscope.cookery.recipe;

import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.lib.recipe.CraftingPolicy;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.kaleidoscope.cookery.util.InventoryUtils;
import ict.minesunshineone.cookery.recipe.StockpotVisuals;
import ict.minesunshineone.cookery.recipe.IngredientModels;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// 配方运行期注册表 数据来自 CraftEngine 配置加载
// 外部插件追加注册须在自身 enable 阶段完成 之后配置重载会清空并重新填充
@SuppressWarnings("unused")
public final class FoodRecipeRegistry {
    private record AccurateKey(ApplianceType cook, Key input) {}

    // 必需食材齐全后允许任意杂料 默认不再用相似度阈值拒绝成菜
    private static final double DEFAULT_MIN_FLEX_SCORE = 0.0;

    private static final FoodRecipeRegistry INSTANCE = new FoodRecipeRegistry();
    private final Object publicationLock = new Object();
    private final ThreadLocal<State> writer = new ThreadLocal<>();
    private final ThreadLocal<State> reader = new ThreadLocal<>();
    private volatile State published = new State().freeze();
    private volatile State loading;
    private volatile boolean closed;
    private boolean loadFailed;
    private final List<Runnable> afterLoad = new ArrayList<>();
    private final List<Runnable> loadEdits = new ArrayList<>();
    private long generation;
    private long loadSequence;
    private RawGroupSource groupBackup;

    private record RawGroupSource(Map<Key, Set<String>> tags, List<Key> equivalents, List<Key> seasonings) {
        static RawGroupSource capture() {
            net.kaleidoscope.cookery.api.ItemTags tags = net.kaleidoscope.cookery.api.ItemTags.instance();
            Map<Key, Set<String>> members = new LinkedHashMap<>();
            for (Key key : tags.keys()) members.put(key, tags.members(key));
            return new RawGroupSource(Map.copyOf(members), List.copyOf(FoodGroups.instance().equivalentTags()),
                    List.copyOf(FoodGroups.instance().seasoningTags()));
        }

        void restore() {
            net.kaleidoscope.cookery.api.ItemTags registry = net.kaleidoscope.cookery.api.ItemTags.instance();
            for (Key key : registry.keys()) if (!tags.containsKey(key)) registry.remove(key);
            tags.forEach(registry::register);
            FoodGroups.instance().equivalentTags(equivalents);
            FoodGroups.instance().seasoningTags(seasonings);
        }
    }

    private record TeapotKey(Key fluid, Key input) {}
    private record FlexAnchor(ApplianceType cook, boolean canonical, Key input) {}

    private static final class State {
        boolean frozen;
        List<FlexFoodRecipe> flexRecipes = new ArrayList<>();
        List<ExactFoodRecipe> exactRecipes = new ArrayList<>();
        ExactRecipeIndex exactIndex;
        List<MissingIngredients> missingIngredients = new ArrayList<>();
        List<FlexFoodRecipe> menuFlexRecipes = new ArrayList<>();
        double minFlexScore = DEFAULT_MIN_FLEX_SCORE;
        List<AccurateFoodRecipe> accurateRecipes = new ArrayList<>();
        List<AccurateFoodRecipe> menuAccurateRecipes = new ArrayList<>();
        Map<AccurateKey, AccurateFoodRecipe> accurateIndex = new LinkedHashMap<>();
        List<ChoppingBoardRecipe> choppingRecipes = new ArrayList<>();
        List<ChoppingBoardRecipe> menuChoppingRecipes = new ArrayList<>();
        List<TeapotRecipe> teapotRecipes = new ArrayList<>();
        List<TeapotRecipe> menuTeapotRecipes = new ArrayList<>();
        Map<Key, TeapotLiquid> teapotLiquids = new LinkedHashMap<>();
        TeapotLiquid defaultLiquid;
        Map<Key, TeaCup> teaCups = new LinkedHashMap<>();
        Map<Key, TeaCup> teaCupsByItem = new LinkedHashMap<>();
        Map<ApplianceType, Set<Key>> allowed = new EnumMap<>(ApplianceType.class);
        Map<Key, Key> soupBases = new LinkedHashMap<>();
        Map<Key, StockpotVisuals> stockVisuals = new LinkedHashMap<>();
        Map<IngredientModels, Map<Key, Key>> ingredientModels = new EnumMap<>(IngredientModels.class);
        Map<Key, Key> configuredCarriers = new LinkedHashMap<>();
        List<FlexFoodRecipe> carrierRecipes;
        Map<Key, Key> carriers = Map.of();
        Map<TeapotKey, TeapotRecipe> teapotIndex = Map.of();
        Map<Key, ChoppingBoardRecipe> choppingIndex = Map.of();
        FoodGroupView groups = FoodGroupView.empty();
        Map<FlexFoodRecipe, FlexMatcher.Ideal> compiled = Map.of();
        Map<FlexAnchor, BitSet> flexAnchors = Map.of();

        State copy() {
            State copy = new State();
            copy.flexRecipes.addAll(flexRecipes); copy.menuFlexRecipes.addAll(menuFlexRecipes);
            copy.exactRecipes.addAll(exactRecipes);
            copy.missingIngredients.addAll(missingIngredients);
            copy.accurateRecipes.addAll(accurateRecipes); copy.menuAccurateRecipes.addAll(menuAccurateRecipes);
            copy.accurateIndex.putAll(accurateIndex);
            copy.choppingRecipes.addAll(choppingRecipes); copy.menuChoppingRecipes.addAll(menuChoppingRecipes);
            copy.teapotRecipes.addAll(teapotRecipes); copy.menuTeapotRecipes.addAll(menuTeapotRecipes);
            copy.teapotLiquids.putAll(teapotLiquids); copy.defaultLiquid = defaultLiquid;
            copy.teaCups.putAll(teaCups); copy.teaCupsByItem.putAll(teaCupsByItem);
            allowed.forEach((type, values) -> copy.allowed.put(type, new LinkedHashSet<>(values)));
            copy.soupBases.putAll(soupBases); copy.configuredCarriers.putAll(configuredCarriers);
            copy.stockVisuals.putAll(stockVisuals);
            ingredientModels.forEach((context, values) -> copy.ingredientModels.put(context, new LinkedHashMap<>(values)));
            copy.carrierRecipes = carrierRecipes;
            copy.minFlexScore = minFlexScore;
            return copy;
        }

        State freeze() {
            return freeze(FoodGroupView.capture());
        }

        State freeze(FoodGroupView matchingGroups) {
            flexRecipes = sourceOrdered(flexRecipes); menuFlexRecipes = sourceOrdered(menuFlexRecipes);
            exactRecipes = exactRecipes.stream().sorted(Comparator.comparing(ExactFoodRecipe::distinctInputs).thenComparing(recipe -> recipe.id().asString())).toList();
            exactIndex = new ExactRecipeIndex(exactRecipes);
            missingIngredients = missingIngredients.stream().sorted(Comparator
                    .comparing((MissingIngredients entry) -> entry.recipeId().asString())
                    .thenComparing(MissingIngredients::cook).thenComparing(MissingIngredients::sourceFuzzy)).toList();
            accurateRecipes = sourceOrdered(accurateRecipes); menuAccurateRecipes = sourceOrdered(menuAccurateRecipes);
            choppingRecipes = sourceOrdered(choppingRecipes); menuChoppingRecipes = sourceOrdered(menuChoppingRecipes);
            teapotRecipes = sourceOrdered(teapotRecipes); menuTeapotRecipes = sourceOrdered(menuTeapotRecipes);
            Map<AccurateKey, AccurateFoodRecipe> accurate = new LinkedHashMap<>();
            for (AccurateFoodRecipe recipe : accurateRecipes) accurate.putIfAbsent(new AccurateKey(recipe.cook(), recipe.input()), recipe);
            accurateIndex = Map.copyOf(accurate);
            Map<TeapotKey, TeapotRecipe> teas = new LinkedHashMap<>();
            for (TeapotRecipe recipe : teapotRecipes) teas.putIfAbsent(new TeapotKey(recipe.fluid(), recipe.input()), recipe);
            teapotIndex = Map.copyOf(teas);
            Map<Key, ChoppingBoardRecipe> chopping = new LinkedHashMap<>();
            for (ChoppingBoardRecipe recipe : choppingRecipes) chopping.putIfAbsent(recipe.input(), recipe);
            choppingIndex = Map.copyOf(chopping);
            teapotLiquids = Collections.unmodifiableMap(new LinkedHashMap<>(teapotLiquids));
            teaCups = Map.copyOf(teaCups); teaCupsByItem = Map.copyOf(teaCupsByItem);
            Map<ApplianceType, Set<Key>> allow = new EnumMap<>(ApplianceType.class);
            allowed.forEach((type, values) -> allow.put(type, Set.copyOf(values)));
            allowed = Collections.unmodifiableMap(allow);
            soupBases = Map.copyOf(soupBases); configuredCarriers = Map.copyOf(configuredCarriers);
            stockVisuals = Map.copyOf(stockVisuals);
            Map<IngredientModels, Map<Key, Key>> models = new EnumMap<>(IngredientModels.class);
            ingredientModels.forEach((context, values) -> models.put(context, Map.copyOf(values)));
            ingredientModels = Collections.unmodifiableMap(models);
            Map<Key, Key> carrierMap = new LinkedHashMap<>();
            Map<Key, Optional<Key>> seenCarriers = new LinkedHashMap<>();
            Set<Key> airConflicted = new LinkedHashSet<>();
            for (FlexFoodRecipe recipe : carrierRecipes == null ? flexRecipes : carrierRecipes) {
                recordCarrier(recipe.id(), recipe.result(), recipe.carrier(), carrierMap, seenCarriers, airConflicted);
            }
            for (ExactFoodRecipe recipe : exactRecipes) {
                if (!recipe.syrup()) {
                    recordCarrier(recipe.id(), recipe.result(), recipe.carrier(), carrierMap, seenCarriers, airConflicted);
                }
            }
            for (Key conflicted : airConflicted) {
                carrierMap.remove(conflicted);
            }
            carrierMap.putAll(configuredCarriers); carriers = Map.copyOf(carrierMap);
            groups = matchingGroups;
            Map<FlexFoodRecipe, FlexMatcher.Ideal> ideals = new IdentityHashMap<>();
            Map<FlexAnchor, BitSet> anchors = new HashMap<>();
            for (int index = 0; index < flexRecipes.size(); index++) {
                FlexFoodRecipe recipe = flexRecipes.get(index);
                FlexMatcher.Ideal ideal = FlexMatcher.compile(recipe, groups);
                ideals.put(recipe, ideal);
                boolean canonical = recipe.useEquivalentFoods() && groups.hasEquivalents();
                Key anchor = ideal.weights().keySet().stream().min(Comparator.comparing(Key::asString)).orElse(null);
                if (anchor != null) anchors.computeIfAbsent(new FlexAnchor(recipe.cook(), canonical, anchor), ignored -> new BitSet()).set(index);
            }
            compiled = Collections.unmodifiableMap(ideals); flexAnchors = Map.copyOf(anchors);
            frozen = true;
            return this;
        }

        private static void recordCarrier(Key recipeId, Key result, Key carrier,
                                          Map<Key, Key> carrierMap,
                                          Map<Key, Optional<Key>> seenCarriers,
                                          Set<Key> airConflicted) {
            Optional<Key> current = Optional.ofNullable(carrier);
            Optional<Key> previous = seenCarriers.putIfAbsent(result, current);
            if (previous != null && !previous.equals(current)) {
                var plugin = net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin.instance();
                if (plugin != null) {
                    plugin.getLogger().warning("Conflicting dish carrier for " + result.asString()
                            + " in recipe " + recipeId.asString()
                            + ": existing=" + previous.map(Key::asString).orElse("minecraft:air")
                            + ", incoming=" + current.map(Key::asString).orElse("minecraft:air"));
                }
                if (previous.isEmpty() || current.isEmpty()) {
                    airConflicted.add(result);
                }
            }
            if (carrier != null) {
                carrierMap.putIfAbsent(result, carrier);
            }
        }
    }

    private State state() {
        State editing = writer.get();
        if (editing != null) return editing;
        State reading = reader.get();
        return reading == null ? published : reading;
    }

    /** Pin whitelist and recipe reads to one generation for a complete input operation. */
    public <T> T readSnapshot(java.util.function.Supplier<T> action) {
        if (reader.get() != null || writer.get() != null) return action.get();
        reader.set(published);
        try { return action.get(); }
        finally { reader.remove(); }
    }

    public boolean isConfigurationWriter() { return loading != null && writer.get() == loading; }
    public boolean isConfigurationLoading() { return loading != null; }

    public long generation() { synchronized (publicationLock) { return generation; } }

    /** All related registry mutations become visible in one immutable publication. */
    public void atomicUpdate(Runnable action) { update(() -> { action.run(); return null; }); }

    private <T> T update(java.util.function.Supplier<T> action) {
        if (writer.get() != null) return action.get();
        synchronized (publicationLock) {
            if (closed) throw new IllegalStateException("Cookery recipe registry is closed");
            State next = published.copy();
            writer.set(next);
            try {
                T result = action.get();
                published = loading == null ? next.freeze() : next.freeze(published.groups);
                generation++;
                if (loading != null) loadEdits.add(() -> action.get());
                return result;
            } finally { writer.remove(); }
        }
    }

    void beginConfigurationLoad() {
        if (closed) return;
        if (loading != null) {
            // CE serializes resource operations; a new BEGIN means the previous operation ended.
            try { abortConfigurationLoad(configurationLoadToken()); }
            catch (RuntimeException failure) {
                var plugin = net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin.instance();
                if (plugin != null) plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "恢复上次配方加载时有编辑回调失败；继续重新加载。", failure);
            }
        }
        synchronized (publicationLock) {
            if (closed) return;
            if (loading != null) {
                // A previous failed CE load may have skipped END before the recovery poll ran.
                if (groupBackup != null) groupBackup.restore();
                net.kaleidoscope.cookery.recipe.edit.RecipeSourceIndex.instance().finishConfigurationLoad(false);
            }
            net.kaleidoscope.cookery.recipe.edit.RecipeSourceIndex.instance().beginConfigurationLoad();
            groupBackup = RawGroupSource.capture();
            loading = new State(); loading.minFlexScore = published.minFlexScore;
            loadSequence++;
            loadFailed = false; loadEdits.clear();
        }
    }

    public void configurationUpdate(Runnable action) {
        synchronized (publicationLock) {
            if (closed) return;
            if (loading == null) { atomicUpdate(action); return; }
            State previous = writer.get(); writer.set(loading);
            try { action.run(); }
            catch (RuntimeException | Error failure) { loadFailed = true; throw failure; }
            finally { if (previous == null) writer.remove(); else writer.set(previous); }
        }
    }

    void finishConfigurationLoad() {
        finishConfigurationLoad(0, false);
    }

    long configurationLoadToken() {
        synchronized (publicationLock) { return loadSequence; }
    }

    boolean hasConfigurationLoad(long token) {
        synchronized (publicationLock) { return loading != null && loadSequence == token; }
    }

    void abortConfigurationLoad(long token) {
        finishConfigurationLoad(token, true);
    }

    private void finishConfigurationLoad(long token, boolean failed) {
        List<Runnable> callbacks;
        Throwable completionFailure = null;
        synchronized (publicationLock) {
            if (loading == null || token != 0 && token != loadSequence) return;
            loadFailed |= failed;
            State next = loadFailed ? published.copy() : loading;
            writer.set(next);
            try {
                if (loadFailed && groupBackup != null) groupBackup.restore();
                // Failed loads already include live edits in published; replaying appends them twice.
                if (!loadFailed) for (Runnable edit : loadEdits) edit.run();
                State frozen = loadFailed ? next.freeze(published.groups) : next.freeze();
                net.kaleidoscope.cookery.recipe.edit.RecipeSourceIndex.instance().finishConfigurationLoad(!loadFailed);
                net.kaleidoscope.cookery.recipe.edit.RecipeTemplateReplayGuard.finishConfigurationLoad(!loadFailed);
                published = frozen;
                generation++;
            } catch (RuntimeException | Error failure) {
                completionFailure = failure;
                try {
                    if (groupBackup != null) groupBackup.restore();
                    net.kaleidoscope.cookery.recipe.edit.RecipeSourceIndex.instance().finishConfigurationLoad(false);
                    net.kaleidoscope.cookery.recipe.edit.RecipeTemplateReplayGuard.finishConfigurationLoad(false);
                } catch (RuntimeException | Error rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            } finally {
                writer.remove(); loading = null; loadEdits.clear(); groupBackup = null;
                callbacks = List.copyOf(afterLoad); afterLoad.clear();
            }
        }
        try {
            net.kaleidoscope.cookery.recipe.edit.RecipeSourceIndex.instance().finishInterruptedLoads();
        } catch (RuntimeException failure) {
            if (completionFailure == null) completionFailure = failure; else completionFailure.addSuppressed(failure);
        }
        for (Runnable callback : callbacks) {
            try { callback.run(); }
            catch (RuntimeException | Error failure) {
                if (completionFailure == null) completionFailure = failure;
                else completionFailure.addSuppressed(failure);
            }
        }
        if (completionFailure instanceof RuntimeException runtime) throw runtime;
        if (completionFailure instanceof Error error) throw error;
    }

    private record SourcePosition<T>(int position, int ordinal, T recipe) {}

    /** Keep each file's YAML emission order even when CE loads separate factory segments out of order. */
    private static <T> List<T> sourceOrdered(List<T> recipes) {
        var sources = net.kaleidoscope.cookery.recipe.edit.RecipeSourceIndex.instance();
        Map<java.nio.file.Path, List<SourcePosition<T>>> files = new LinkedHashMap<>();
        for (int index = 0; index < recipes.size(); index++) {
            T recipe = recipes.get(index);
            var target = sources.target(recipe);
            if (target == null || target.sourceOrdinal() < 0) continue;
            var file = sources.get(recipe);
            if (file != null) files.computeIfAbsent(file, ignored -> new ArrayList<>())
                    .add(new SourcePosition<>(index, target.sourceOrdinal(), recipe));
        }
        List<T> ordered = new ArrayList<>(recipes);
        for (var positions : files.values()) {
            List<SourcePosition<T>> sorted = new ArrayList<>(positions);
            sorted.sort(Comparator.comparingInt(SourcePosition<T>::ordinal));
            for (int index = 0; index < positions.size(); index++) {
                ordered.set(positions.get(index).position(), sorted.get(index).recipe());
            }
        }
        return List.copyOf(ordered);
    }

    void failConfigurationLoad() {
        synchronized (publicationLock) { if (loading != null) loadFailed = true; }
    }

    public void afterConfigurationLoad(Runnable action) {
        synchronized (publicationLock) {
            if (closed) return;
            if (loading != null) { afterLoad.add(action); return; }
        }
        action.run();
    }

    public void close() {
        synchronized (publicationLock) {
            closed = true;
            if (loading != null) {
                if (groupBackup != null) groupBackup.restore();
                net.kaleidoscope.cookery.recipe.edit.RecipeSourceIndex.instance().finishConfigurationLoad(false);
            }
            net.kaleidoscope.cookery.recipe.edit.RecipeTemplateReplayGuard.finishConfigurationLoad(false);
            loading = null;
            groupBackup = null;
            loadEdits.clear();
            afterLoad.clear();
        }
    }

    public void refreshGroupView() {
        synchronized (publicationLock) { if (closed || loading != null) return; }
        atomicUpdate(() -> {});
    }

    private static FlexMatcher.Match match(State view, ApplianceType type, List<Key> inputs, Key liquid) {
        if (inputs.isEmpty() || view.flexRecipes.isEmpty()) return null;
        if (!view.frozen) return FlexMatcher.bestMatch(view.flexRecipes, view.minFlexScore, type, inputs, liquid,
                FoodGroupView.capture(), Map.of()); // Configuration builder only.
        BitSet candidates = new BitSet();
        for (Key input : inputs) {
            BitSet raw = view.flexAnchors.get(new FlexAnchor(type, false, input));
            if (raw != null) candidates.or(raw);
            BitSet canonical = view.flexAnchors.get(new FlexAnchor(type, true, view.groups.canonical(input)));
            if (canonical != null) candidates.or(canonical);
        }
        List<FlexFoodRecipe> recipes = new ArrayList<>(candidates.cardinality());
        for (int index = candidates.nextSetBit(0); index >= 0; index = candidates.nextSetBit(index + 1)) recipes.add(view.flexRecipes.get(index));
        return FlexMatcher.bestMatch(recipes, view.minFlexScore, type, inputs, liquid, view.groups, view.compiled);
    }

    void registerAllowed(ApplianceType type, Key key) { atomicUpdate(() -> state().allowed.computeIfAbsent(type, ignored -> new LinkedHashSet<>()).add(key)); }
    void unregisterAllowed(ApplianceType type, Key key) { atomicUpdate(() -> { Set<Key> allowed = state().allowed.get(type); if (allowed != null) allowed.remove(key); }); }
    void clearAllowed(ApplianceType type) { atomicUpdate(() -> state().allowed.remove(type)); }
    boolean isAllowed(ApplianceType type, Key key) {
        key = CookeryExtensionRegistry.instance().normalizeIngredient(key);
        State view = state();
        Set<Key> allowed = view.allowed.getOrDefault(type, Set.of());
        if (CraftingPolicy.restricted()) {
            if (!CraftingPolicy.allowed(null, null)) return false;
            // Keep raw registrations for re-enabling and for devices with an explicit input whitelist.
            if (type == ApplianceType.CHOPPING_BOARD && blocked(rawChopping(key))) return false;
            if (type == ApplianceType.TEAPOT) {
                boolean known = false;
                for (TeapotRecipe tea : view.teapotRecipes) {
                    if (!tea.input().equals(key)) continue;
                    known = true;
                    if (DeviceCrafting.allowed(tea)) return allowed.contains(key);
                }
                if (known) return false;
            }
            if (!type.usesFlexRecipes() && blocked(view.accurateIndex.get(new AccurateKey(type, key)))) return false;
        }
        if (allowed.contains(key)) return true;
        FoodGroupView groups = writer.get() == null ? view.groups : FoodGroupView.capture();
        if (!type.usesFlexRecipes()) return false;
        if (groups.isSeasoning(key)) return true;
        Key canonical = groups.canonical(key);
        if (canonical.equals(key)) return false;
        for (Key candidate : allowed) if (canonical.equals(groups.canonical(candidate))) return true;
        return false;
    }
    void registerSoupBase(Key bucket, Key model) { atomicUpdate(() -> state().soupBases.put(bucket, model)); }
    void clearSoupBases() { atomicUpdate(() -> state().soupBases.clear()); }
    void removeSoupBase(Key bucket) { atomicUpdate(() -> state().soupBases.remove(bucket)); }
    Map<Key, Key> soupBases() { return state().soupBases; }
    public void registerStockVisuals(Key id, StockpotVisuals visuals) { atomicUpdate(() -> state().stockVisuals.put(id, visuals)); }
    void clearStockVisuals() { atomicUpdate(() -> state().stockVisuals.clear()); }
    public void registerIngredientModel(IngredientModels context, Key input, Key model) { atomicUpdate(() -> state().ingredientModels.computeIfAbsent(context, ignored -> new LinkedHashMap<>()).put(input, model)); }
    void clearIngredientModels() { atomicUpdate(() -> state().ingredientModels.clear()); }
    public Key ingredientModel(IngredientModels context, Key input) { return state().ingredientModels.getOrDefault(context, Map.of()).get(input); }

    private static CookingPlan stockVisuals(State view, ApplianceType type, CookingPlan plan) {
        if (type != ApplianceType.STOCKPOT) return plan;
        StockpotVisuals visuals = plan.recipeId() == null ? null : view.stockVisuals.get(plan.recipeId());
        if (visuals == null && plan.syrup()) visuals = view.stockVisuals.get(StockpotVisuals.SYRUP_DEFAULT_ID);
        return plan.withStockpotVisuals(visuals == null ? view.stockVisuals.get(StockpotVisuals.DEFAULT_ID) : visuals);
    }
    void registerConfiguredCarrier(Key item, Key carrier) { atomicUpdate(() -> state().configuredCarriers.put(item, carrier)); }
    void clearConfiguredCarriers() { atomicUpdate(() -> state().configuredCarriers.clear()); }
    void rebuildCarriers(Iterable<FlexFoodRecipe> recipes) {
        List<FlexFoodRecipe> supplied = new ArrayList<>();
        recipes.forEach(supplied::add);
        List<FlexFoodRecipe> immutable = List.copyOf(supplied);
        atomicUpdate(() -> state().carrierRecipes = immutable);
    }
    Key carrierOf(Key item) { return item == null ? null : state().carriers.get(item); }
    boolean hasCarriers() { return !state().carriers.isEmpty(); }

    private FoodRecipeRegistry() {
    }

    public static FoodRecipeRegistry instance() {
        return INSTANCE;
    }

    // Resolve the original winner before checking policy. Removing disabled rows from the indexes
    // would turn a denial into a lower-priority match, a failure dish or a mystery tea.
    private static boolean blocked(Object recipe) {
        return recipe != null && !DeviceCrafting.allowed(recipe);
    }

    private static <T> List<T> visible(List<T> recipes) {
        return CraftingPolicy.restricted() ? recipes.stream().filter(DeviceCrafting::allowed).toList() : List.copyOf(recipes);
    }

    private static int visibleCount(List<?> recipes) {
        return CraftingPolicy.restricted() ? (int) recipes.stream().filter(DeviceCrafting::allowed).count() : recipes.size();
    }

    /** Metadata-only lookup; unlike findAccurate it neither rolls output nor creates an Item. */
    public AccurateFoodRecipe findAccurateRecipe(ApplianceType type, Key input) {
        State view = state();
        return DeviceCrafting.admitted(view.accurateIndex.get(new AccurateKey(type, input)));
    }

    public CookingPlan planAccurate(ApplianceType type, Key input, int defaultWork) {
        try {
            AccurateFoodRecipe recipe = state().accurateIndex.get(new AccurateKey(type, input));
            if (blocked(recipe) || (recipe == null && !CraftingPolicy.allowed(null, null))) return CookingPlan.invalid();
            if (recipe == null) return CookingPlan.unmatched(defaultWork);
            int configured = type == ApplianceType.MILLSTONE ? recipe.rotations() : recipe.cookingTime();
            WeightedResult chosen = WeightedPicker.pick(recipe.results(), WeightedResult::weight);
            if (chosen == null) return CookingPlan.invalid();
            return new CookingPlan(true, true, recipe.id(), configured > 0 ? configured : Math.max(1, defaultWork),
                    1, null, List.of(new CookingPlan.Output(chosen.key(), recipe.resultCount(), recipe.lore(), null)), List.of());

        } catch (RuntimeException malformedRecipe) {
            return CookingPlan.invalid();
        }
    }

    public CookingPlan planFlex(ApplianceType type, List<Key> inputs, Key liquid, int defaultWork) {
        return planFlex(type, inputs, liquid, defaultWork, 0);
    }

    public CookingPlan planFlex(ApplianceType type, List<Key> inputs, Key liquid, int defaultWork, long worldSeed) {
        try {
            List<Key> normalizedInputs = CookeryExtensionRegistry.instance().normalizeIngredients(inputs);
            State view = state();
            ExactFoodRecipe exact = cookingCandidate(view, type, normalizedInputs, liquid);
            if (blocked(exact)) return CookingPlan.invalid();
            if (exact != null) return stockVisuals(view, type, exact.plan(defaultWork, normalizedInputs, worldSeed));
            FlexMatcher.Match match = match(view, type, normalizedInputs, liquid);
            if (match == null) return CraftingPolicy.allowed(null, null)
                    ? stockVisuals(view, type, CookingPlan.unmatched(defaultWork)) : CookingPlan.invalid();
            FlexFoodRecipe recipe = match.recipe();
            if (blocked(recipe)) return CookingPlan.invalid();
            int configured = type == ApplianceType.POT ? recipe.stirFryCount() : recipe.cookingTime();
            return stockVisuals(view, type, new CookingPlan(true, true, recipe.id(), configured > 0 ? configured : Math.max(1, defaultWork),
                    1, recipe.carrier(), List.of(CookingPlan.graded(type, recipe.result(), match.portions(), match.quality())), List.of()));

        } catch (RuntimeException malformedRecipe) {
            return CookingPlan.invalid();
        }
    }

    private static ExactFoodRecipe findExact(State view, ApplianceType type, List<Key> inputs, Key liquid) {
        List<Key> normalized = CookeryExtensionRegistry.instance().normalizeIngredients(inputs);
        if (view.frozen) return view.exactIndex.find(type, normalized, liquid);
        // The configuration writer may query definitions before the generation has been frozen.
        for (ExactFoodRecipe recipe : view.exactRecipes) if (recipe.matches(type, normalized, liquid)) return recipe;
        return null;
    }

    private static ExactFoodRecipe cookingCandidate(State view, ApplianceType type, List<Key> inputs, Key liquid) {
        ExactFoodRecipe first = findExact(view, type, inputs, liquid);
        if (first == null || !first.syrup() || !blocked(first)) return first;
        // A shared syrup batch may use another skewer as its preview, but never fall through
        // to a different process. Keep a denied winner if no other carrier remains.
        List<Key> normalized = CookeryExtensionRegistry.instance().normalizeIngredients(inputs);
        for (ExactFoodRecipe other : view.exactRecipes) {
            if (other.syrup() && !Objects.equals(first.carrier(), other.carrier())
                    && other.matches(type, normalized, liquid) && DeviceCrafting.allowed(other)) return other;
        }
        return first;
    }

    public Optional<ExactFoodRecipe> findExactRecipe(ApplianceType type, List<Key> inputs, Key liquid) {
        return Optional.ofNullable(DeviceCrafting.admitted(cookingCandidate(state(), type, inputs, liquid)));
    }

    /** Validate persisted cookbook metadata without admitting a new batch or creating an item. */
    public boolean matchesCookingDefinition(ApplianceType type, List<Key> inputs, Key liquid, String result, int count) {
        List<Key> normalized = CookeryExtensionRegistry.instance().normalizeIngredients(inputs);
        State view = state();
        ExactFoodRecipe exact = findExact(view, type, normalized, liquid);
        if (exact != null) return exact.result().asString().equals(result) && exact.resultCount() == count;
        FlexMatcher.Match match = match(view, type, normalized, liquid);
        return match != null && match.recipe().result().asString().equals(result) && match.portions() == count;
    }

    /** One skipped recipe, with unmet requirements only (not absent alternatives). */
    public record MissingIngredients(Key recipeId, ApplianceType cook, boolean sourceFuzzy, List<String> missing) {
        public MissingIngredients { missing = List.copyOf(missing); }
    }

    /** Immutable diagnostics published and rolled back with the corresponding recipe generation. */
    public List<MissingIngredients> missingIngredients() {
        State view = state();
        return view.frozen ? view.missingIngredients : List.copyOf(view.missingIngredients);
    }

    void recordMissing(MissingIngredients entry) {
        atomicUpdate(() -> state().missingIngredients.add(entry));
    }

    public List<ExactFoodRecipe> exactRecipes(ApplianceType type) {
        return state().exactRecipes.stream().filter(recipe -> recipe.cook() == type && DeviceCrafting.allowed(recipe)).toList();
    }

    /** Deduplicates syrup recipes sharing (result, carrier, liquids) so /kcfood shows one representative entry per skewer. */
    public List<ExactFoodRecipe> menuExactRecipes(ApplianceType type) {
        List<ExactFoodRecipe> all = exactRecipes(type);
        if (type != ApplianceType.STOCKPOT) return all;
        record SyrupGroup(Key result, Key carrier, List<Key> liquids) {}
        Map<SyrupGroup, ExactFoodRecipe> syrupBest = new LinkedHashMap<>();
        List<ExactFoodRecipe> out = new ArrayList<>(all.size());
        for (ExactFoodRecipe recipe : all) {
            if (!recipe.syrup()) {
                out.add(recipe);
                continue;
            }
            SyrupGroup key = new SyrupGroup(recipe.result(), recipe.carrier(), recipe.liquids());
            ExactFoodRecipe prev = syrupBest.get(key);
            if (prev == null || recipe.ingredients().size() < prev.ingredients().size()) {
                syrupBest.put(key, recipe);
            }
        }
        out.addAll(syrupBest.values());
        return List.copyOf(out);
    }

    /** Finds a syrup stockpot recipe whose soup base and carrier match the finished pot and held item. */
    public Optional<ExactFoodRecipe> findSyrupRecipe(Key soupBase, Key carrier) {
        return findSyrupRecipe(soupBase, carrier, List.of());
    }

    public Optional<ExactFoodRecipe> findSyrupRecipe(Key soupBase, Key carrier, List<Key> batchInputs) {
        if (carrier == null) return Optional.empty();
        List<Key> inputs = CraftingPolicy.restricted() && !batchInputs.isEmpty()
                ? CookeryExtensionRegistry.instance().normalizeIngredients(batchInputs) : List.of();
        Key normalizedCarrier = CookeryExtensionRegistry.instance().normalizeIngredient(carrier);
        State view = state();
        for (ExactFoodRecipe recipe : view.exactRecipes) {
            if (recipe.cook() != ApplianceType.STOCKPOT || !recipe.syrup()) continue;
            if (!recipe.liquids().isEmpty() && !recipe.liquids().contains(soupBase)) continue;
            if (recipe.carrier() != null && (recipe.carrier().equals(carrier) || recipe.carrier().equals(normalizedCarrier))) {
                if (!inputs.isEmpty() && !recipe.matches(ApplianceType.STOCKPOT, inputs, soupBase)) continue;
                return Optional.ofNullable(DeviceCrafting.admitted(recipe));
            }
        }
        return Optional.empty();
    }

    public void clearExact(ApplianceType type) {
        atomicUpdate(() -> state().exactRecipes.removeIf(recipe -> recipe.cook() == type));
    }

    void clearSourceFlex() { atomicUpdate(() -> state().exactRecipes.removeIf(ExactFoodRecipe::distinctInputs)); }

    public void registerExact(ExactFoodRecipe recipe) {
        atomicUpdate(() -> {
            State view = state();
            if (view.exactRecipes.stream().anyMatch(existing -> existing.cook() == recipe.cook() && existing.id().equals(recipe.id())))
                throw new IllegalArgumentException("Duplicate exact cooking recipe: " + recipe.id());
            view.exactRecipes.add(recipe);
            for (Set<Key> alternatives : recipe.ingredients()) view.allowed.computeIfAbsent(recipe.cook(), ignored -> new LinkedHashSet<>()).addAll(alternatives);
        });
    }

    public CookingPlan planTeapot(Key fluid, Key input) {
        return planTeapot(teapotCandidate(fluid, input));
    }

    public TeapotRecipe findTeapotForCooking(Key fluid, Key input) {
        return DeviceCrafting.admitted(teapotCandidate(fluid, input));
    }

    private TeapotRecipe teapotCandidate(Key fluid, Key input) {
        TeapotRecipe recipe = rawTeapot(fluid, input);
        Key mystery = Key.of("kaleidoscopecookery:mystery_tea");
        if (recipe == null && fluid != null && input != null && !input.equals(Key.of("minecraft:air")) && getTeaCup(mystery) != null) {
            // The source fallback is four cups after the serializer's 2400-tick default, not a normal 12-cup recipe.
            recipe = new TeapotRecipe(Key.of("kaleidoscopecookery:source_mystery_tea"), fluid, input, 1, mystery, 1, 2400, 4);
        }
        return recipe;
    }

    public CookingPlan planTeapot(TeapotRecipe recipe) {
        try {
            if (blocked(recipe) || (recipe == null && !CraftingPolicy.allowed(null, null))) return CookingPlan.invalid();
            if (recipe == null) return CookingPlan.unmatched(200);
            return new CookingPlan(true, true, recipe.id(), Math.max(1, recipe.time()), recipe.ingredientCount(), null,
                    List.of(new CookingPlan.Output(recipe.result(), recipe.resultCount(), List.of(), null)), List.of());

        } catch (RuntimeException malformedRecipe) {
            return CookingPlan.invalid();
        }
    }

    public CookingPlan planChopping(Key input) {
        try {
            ChoppingBoardRecipe recipe = rawChopping(input);
            if (blocked(recipe) || (recipe == null && !CraftingPolicy.allowed(null, null))) return CookingPlan.invalid();
            if (recipe == null) return CookingPlan.unmatched(1);
            List<CookingPlan.Output> outputs = new ArrayList<>();
            switch (recipe.mode()) {
                case SINGLE -> planChoppingOutput(outputs, WeightedPicker.pick(recipe.results(), ChoppingResult::weight));
                case SINGLE_EXTRA -> {
                    planChoppingOutput(outputs, WeightedPicker.pick(recipe.results(), ChoppingResult::weight));
                    for (ChoppingResult extra : recipe.extras()) if (WeightedPicker.roll(extra.weight())) planChoppingOutput(outputs, extra);
                }
                case MULTI_RANDOM -> {
                    for (ChoppingResult result : recipe.results()) if (WeightedPicker.roll(result.weight())) planChoppingOutput(outputs, result);
                    if (outputs.isEmpty()) planChoppingOutput(outputs, WeightedPicker.pick(recipe.results(), ChoppingResult::weight));
                }
            }
            if (outputs.isEmpty()) return CookingPlan.invalid();
            return new CookingPlan(true, true, recipe.id(), Math.max(1, recipe.stage()), 1, null, outputs, recipe.values());

        } catch (RuntimeException malformedRecipe) {
            return CookingPlan.invalid();
        }
    }

    private static void planChoppingOutput(List<CookingPlan.Output> outputs, ChoppingResult result) {
        if (result != null) outputs.add(new CookingPlan.Output(result.key(), Math.max(1, result.count()), List.of(), null));
    }

    public int totalRecipeCount() {
        return flexRecipeCount() + accurateRecipeCount() + choppingRecipeCount() + teapotRecipeCount();
    }

    public int recipeCount(ApplianceType cook) {
        int count = flexRecipeCount(cook) + accurateRecipeCount(cook);
        for (ExactFoodRecipe recipe : state().exactRecipes) if (recipe.cook() == cook && DeviceCrafting.allowed(recipe)) count++;
        if (cook == ApplianceType.CHOPPING_BOARD) {
            count += choppingRecipeCount();
        } else if (cook == ApplianceType.TEAPOT) {
            count += teapotRecipeCount();
        }
        return count;
    }

    public int flexRecipeCount() {
        State view = state();
        return visibleCount(view.flexRecipes);
    }

    public int flexRecipeCount(ApplianceType cook) {
        State view = state();
        int count = 0;
        for (FlexFoodRecipe recipe : view.flexRecipes) {
            if (recipe.cook() == cook && DeviceCrafting.allowed(recipe)) {
                count++;
            }
        }
        return count;
    }

    public int accurateRecipeCount() {
        State view = state();
        return visibleCount(view.accurateRecipes);
    }

    public int accurateRecipeCount(ApplianceType cook) {
        State view = state();
        int count = 0;
        for (AccurateFoodRecipe recipe : view.accurateRecipes) {
            if (recipe.cook() == cook && DeviceCrafting.allowed(recipe)) {
                count++;
            }
        }
        return count;
    }

    public int choppingRecipeCount() {
        State view = state();
        return visibleCount(view.choppingRecipes);
    }

    public int teapotRecipeCount() {
        State view = state();
        return visibleCount(view.teapotRecipes);
    }

    public int teapotLiquidCount() {
        State view = state();
        return view.teapotLiquids.size();
    }

    public int teaCupCount() {
        State view = state();
        return view.teaCups.size();
    }

    public void minFlexScore(double value) {
        atomicUpdate(() -> {
            State view = state();
            view.minFlexScore = value;

        });
    }

    // 方向相同即余弦恒等 两道菜会永远打平 注册前查重
    public FlexFoodRecipe findSameDirection(FlexFoodRecipe candidate) {
        return findSameDirection(candidate, null);
    }

    public FlexFoodRecipe findSameDirection(FlexFoodRecipe candidate, FlexFoodRecipe excluded) {
        State view = state();
        for (FlexFoodRecipe r : view.flexRecipes) {
            if (r == excluded) {
                continue;
            }
            if (r.cook() != candidate.cook() || r.perfect().size() != candidate.perfect().size()) {
                continue;
            }
            // 汤底不重叠的两条配方在匹配时就被过滤开了 理想配比再像也不会打平
            // 水底饺子和岩浆底生煎馒头就是同一个向量 但永远碰不到一起
            if (!liquidsOverlap(r.liquids(), candidate.liquids())) {
                continue;
            }
            Double scale = null;
            boolean same = true;
            for (Map.Entry<Key, Integer> e : candidate.perfect().entrySet()) {
                Integer other = r.perfect().get(e.getKey());
                if (other == null) {
                    same = false;
                    break;
                }
                double ratio = (double) other / e.getValue();
                if (scale == null) {
                    scale = ratio;
                } else if (Math.abs(scale - ratio) > 1e-6) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return r;
            }
        }
        return null;
    }

    // 任一方不限汤底就一定会相遇 否则要有交集才算相遇
    private static boolean liquidsOverlap(List<Key> a, List<Key> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return true;
        }
        for (Key k : a) {
            if (b.contains(k)) {
                return true;
            }
        }
        return false;
    }

    public void registerFlex(FlexFoodRecipe r) {
        atomicUpdate(() -> {
            State view = state();
            view.flexRecipes.add(r);
            view.carrierRecipes = null;
            // Carrier lookup is rebuilt with the same snapshot.

        });
    }

    public void registerMenuFlex(FlexFoodRecipe r) {
        atomicUpdate(() -> {
            State view = state();
            view.menuFlexRecipes.add(r);

        });
    }

    public void registerAccurate(AccurateFoodRecipe r) {
        atomicUpdate(() -> {
            State view = state();
            view.accurateRecipes.add(r);
            // 精确配方按 器具 加 输入 唯一确定 注册期建好索引 别在热路径上全表扫
            view.accurateIndex.putIfAbsent(new AccurateKey(r.cook(), r.input()), r);

        });
    }

    public void registerMenuAccurate(AccurateFoodRecipe r) {
        atomicUpdate(() -> {
            State view = state();
            view.menuAccurateRecipes.add(r);

        });
    }

    public List<AccurateFoodRecipe> menuAccurateRecipes(ApplianceType cook) {
        State view = state();
        List<AccurateFoodRecipe> out = new ArrayList<>();
        for (AccurateFoodRecipe r : view.menuAccurateRecipes) {
            if (r.cook() == cook && DeviceCrafting.allowed(r)) {
                out.add(r);
            }
        }
        return out;
    }

    public List<FlexFoodRecipe> menuFlexRecipes(ApplianceType cook) {
        State view = state();
        List<FlexFoodRecipe> out = new ArrayList<>();
        for (FlexFoodRecipe r : view.menuFlexRecipes) {
            if (r.cook() == cook && DeviceCrafting.allowed(r)) {
                out.add(r);
            }
        }
        return out;
    }

    // 按器具取该器具下的全部精确配方 快照 供编辑与浏览 UI 分页
    public List<AccurateFoodRecipe> accurateRecipes(ApplianceType cook) {
        State view = state();
        List<AccurateFoodRecipe> out = new ArrayList<>();
        for (AccurateFoodRecipe r : view.accurateRecipes) {
            if (r.cook() == cook && DeviceCrafting.allowed(r)) {
                out.add(r);
            }
        }
        return out;
    }

    public List<FlexFoodRecipe> flexRecipes(ApplianceType cook) {
        State view = state();
        List<FlexFoodRecipe> out = new ArrayList<>();
        for (FlexFoodRecipe r : view.flexRecipes) {
            if (r.cook() == cook && DeviceCrafting.allowed(r)) {
                out.add(r);
            }
        }
        return out;
    }

    // UI 编辑走这两个 删除后整表重建索引 registerAccurate 的 putIfAbsent 只认首个
    public boolean removeAccurate(Key id) {
        return update(() -> {
            State view = state();
            if (!view.accurateRecipes.removeIf(r -> r.id().equals(id))) {
                return false;
            }
            rebuildAccurateIndex();
            return true;

        });
    }

    public boolean removeFlex(ApplianceType cook, Key id) {
        return update(() -> {
            State view = state();
            boolean removed = view.flexRecipes.removeIf(r -> r.cook() == cook && r.id().equals(id));
            if (removed) {
                view.carrierRecipes = null;
            }
            return removed;

        });
    }

    public boolean removeChopping(Key id) {
        return update(() -> {
            State view = state();
            return view.choppingRecipes.removeIf(r -> r.id().equals(id));

        });
    }

    public boolean removeTeapot(Key id) {
        return update(() -> {
            State view = state();
            return view.teapotRecipes.removeIf(r -> r.id().equals(id));

        });
    }

    public List<ChoppingBoardRecipe> choppingRecipes() {
        State view = state();
        return visible(view.choppingRecipes);
    }

    public List<ChoppingBoardRecipe> menuChoppingRecipes() {
        State view = state();
        return visible(view.menuChoppingRecipes);
    }

    public List<TeapotRecipe> teapotRecipes() {
        State view = state();
        return visible(view.teapotRecipes);
    }

    public List<TeapotRecipe> menuTeapotRecipes() {
        State view = state();
        return visible(view.menuTeapotRecipes);
    }

    public void removeMenuAccurate(AccurateFoodRecipe recipe) {
        atomicUpdate(() -> {
            State view = state();
            view.menuAccurateRecipes.removeIf(value -> value == recipe);

        });
    }

    public void removeMenuFlex(FlexFoodRecipe recipe) {
        atomicUpdate(() -> {
            State view = state();
            view.menuFlexRecipes.removeIf(value -> value == recipe);

        });
    }

    public void removeMenuChopping(ChoppingBoardRecipe recipe) {
        atomicUpdate(() -> {
            State view = state();
            view.menuChoppingRecipes.removeIf(value -> value == recipe);

        });
    }

    public void removeMenuTeapot(TeapotRecipe recipe) {
        atomicUpdate(() -> {
            State view = state();
            view.menuTeapotRecipes.removeIf(value -> value == recipe);

        });
    }

    public ChoppingBoardRecipe findChoppingById(Key id) {
        State view = state();
        for (ChoppingBoardRecipe r : view.choppingRecipes) {
            if (r.id().equals(id)) {
                return DeviceCrafting.admitted(r);
            }
        }
        return null;
    }

    public TeapotRecipe findTeapotById(Key id) {
        State view = state();
        for (TeapotRecipe r : view.teapotRecipes) {
            if (r.id().equals(id)) {
                return DeviceCrafting.admitted(r);
            }
        }
        return null;
    }

    /** Editor bookkeeping includes disabled definitions so re-enabling cannot lose their inputs. */
    public boolean hasRegisteredInput(ApplianceType cook, Key input) {
        State view = state();
        return switch (cook) {
            case CHOPPING_BOARD -> view.choppingRecipes.stream().anyMatch(r -> r.input().equals(input));
            case TEAPOT -> view.teapotRecipes.stream().anyMatch(r -> r.input().equals(input));
            default -> view.accurateRecipes.stream().anyMatch(r -> r.cook() == cook && r.input().equals(input));
        };
    }

    private void rebuildAccurateIndex() {
        State view = state();
        view.accurateIndex.clear();
        for (AccurateFoodRecipe r : view.accurateRecipes) {
            view.accurateIndex.putIfAbsent(new AccurateKey(r.cook(), r.input()), r);
        }
    }

    public void registerChopping(ChoppingBoardRecipe r) {
        ChoppingBoardRecipe transformed = CookeryExtensionRegistry.instance().transformChoppingRecipe(r);
        atomicUpdate(() -> {
            State view = state();
            view.choppingRecipes.add(transformed);

        });
    }

    public void registerMenuChopping(ChoppingBoardRecipe r) {
        ChoppingBoardRecipe transformed = CookeryExtensionRegistry.instance().transformChoppingRecipe(r);
        atomicUpdate(() -> {
            State view = state();
            view.menuChoppingRecipes.add(transformed);

        });
    }

    public void clearFlex(ApplianceType cook) {
        atomicUpdate(() -> {
            State view = state();
            view.flexRecipes.removeIf(r -> r.cook() == cook);
            view.menuFlexRecipes.removeIf(r -> r.cook() == cook);
            view.carrierRecipes = null;
            // Carrier lookup is rebuilt with the same snapshot.

        });
    }

    public void clearAccurate() {
        atomicUpdate(() -> {
            State view = state();
            view.accurateRecipes.clear();
            view.menuAccurateRecipes.clear();
            view.accurateIndex.clear();

        });
    }

    public void clearChopping() {
        atomicUpdate(() -> {
            State view = state();
            view.choppingRecipes.clear();
            view.menuChoppingRecipes.clear();

        });
    }

    public void registerTeapot(TeapotRecipe r) {
        atomicUpdate(() -> {
            State view = state();
            view.teapotRecipes.add(r);

        });
    }

    public void registerMenuTeapot(TeapotRecipe r) {
        atomicUpdate(() -> {
            State view = state();
            view.menuTeapotRecipes.add(r);

        });
    }

    public void clearTeapot() {
        atomicUpdate(() -> {
            State view = state();
            view.teapotRecipes.clear();
            view.menuTeapotRecipes.clear();

        });
    }

    public void registerTeapotLiquid(TeapotLiquid l) {
        atomicUpdate(() -> {
            State view = state();
            view.teapotLiquids.put(l.fluid(), l);
            if (view.defaultLiquid == null) {
                view.defaultLiquid = l;
            }

        });
    }

    public void clearTeapotLiquid() {
        atomicUpdate(() -> {
            State view = state();
            view.teapotLiquids.clear();
            view.defaultLiquid = null;

        });
    }

    public TeapotLiquid getTeapotLiquid(Key fluid) {
        State view = state();
        return view.teapotLiquids.get(fluid);
    }

    public TeapotLiquid getTeapotLiquid(String fluid) {
        return getTeapotLiquid(Key.of(fluid));
    }

    // 已登记的液体 按 id 排序 编辑器列按钮用 顺序不定的话每次开菜单都在跳
    public List<Key> teapotLiquidKeys() {
        State view = state();
        List<Key> out = new ArrayList<>(view.teapotLiquids.keySet());
        out.sort(Comparator.comparing(Key::asString));
        return List.copyOf(out);
    }

    public boolean hasTeapotLiquid(Key fluid) {
        State view = state();
        return view.teapotLiquids.containsKey(fluid);
    }

    public boolean hasTeapotLiquid(String fluid) {
        return hasTeapotLiquid(Key.of(fluid));
    }

    // 空壶液体条用首个注册液体的左右空格字形
    public TeapotLiquid defaultTeapotLiquid() {
        State view = state();
        return view.defaultLiquid;
    }

    public void registerTeaCup(TeaCup c) {
        atomicUpdate(() -> {
            State view = state();
            view.teaCups.put(c.tea(), c);
            view.teaCupsByItem.put(c.item(), c);

        });
    }

    public void clearTeaCup() {
        atomicUpdate(() -> {
            State view = state();
            view.teaCups.clear();
            view.teaCupsByItem.clear();

        });
    }

    public boolean hasTeaCup(Key tea) {
        State view = state();
        return view.teaCups.containsKey(tea);
    }

    public boolean hasTeaCup(String tea) {
        return hasTeaCup(Key.of(tea));
    }

    public TeaCup getTeaCup(Key tea) {
        State view = state();
        return view.teaCups.get(tea);
    }

    public TeaCup getTeaCup(String tea) {
        return getTeaCup(Key.of(tea));
    }

    // 按手持物品 id 找茶杯 用于直接放置茶到杯垫
    public TeaCup getTeaCupByItem(Key itemId) {
        State view = state();
        return view.teaCupsByItem.get(itemId);
    }

    public TeaCup getTeaCupByItem(String itemId) {
        return getTeaCupByItem(Key.of(itemId));
    }

    // 茶杯成品随机取一个展示模型 无则返回 null
    public Key pickTeaModel(Key tea) {
        State view = state();
        TeaCup c = view.teaCups.get(tea);
        if (c == null || c.displayModels().isEmpty()) {
            return null;
        }
        List<Key> models = c.displayModels();
        return models.get(ThreadLocalRandom.current().nextInt(models.size()));
    }

    public Key pickTeaModel(String tea) {
        return pickTeaModel(Key.of(tea));
    }

    // 液体类型与原料共同匹配茶壶配方
    public TeapotRecipe findTeapot(Key fluid, Key input) {
        return DeviceCrafting.admitted(rawTeapot(fluid, input));
    }

    private TeapotRecipe rawTeapot(Key fluid, Key input) {
        State view = state();
        if (writer.get() == null) return view.teapotIndex.get(new TeapotKey(fluid, input));
        for (TeapotRecipe r : view.teapotRecipes) {
            if (r.fluid().equals(fluid) && r.input().equals(input)) {
                return r;
            }
        }
        return null;
    }

    public TeapotRecipe findTeapot(String fluid, String input) {
        return findTeapot(Key.of(fluid), Key.of(input));
    }

    public ChoppingBoardRecipe findChoppingByInput(Key input) {
        return DeviceCrafting.admitted(rawChopping(input));
    }

    private ChoppingBoardRecipe rawChopping(Key input) {
        State view = state();
        if (writer.get() == null) return view.choppingIndex.get(input);
        for (ChoppingBoardRecipe r : view.choppingRecipes) {
            if (r.input().equals(input)) {
                return r;
            }
        }
        return null;
    }

    public ChoppingBoardRecipe findChoppingByInput(String input) {
        return findChoppingByInput(Key.of(input));
    }

    // 按配方模式产出成品 切完调用 返回需要掉落的物品列表 空列表表示无产出
    public List<Item> rollChoppingResults(ChoppingBoardRecipe recipe) {
        List<ChoppingResult> results = recipe.results();
        if (results.isEmpty() || !DeviceCrafting.allowed(recipe)) {
            return List.of();
        }
        List<Item> out = new ArrayList<>();
        switch (recipe.mode()) {
            case SINGLE -> addChoppingItem(out, WeightedPicker.pick(results, ChoppingResult::weight));
            case SINGLE_EXTRA -> {
                addChoppingItem(out, WeightedPicker.pick(results, ChoppingResult::weight));
                for (ChoppingResult extra : recipe.extras()) {
                    if (WeightedPicker.roll(extra.weight())) {
                        addChoppingItem(out, extra);
                    }
                }
            }
            case MULTI_RANDOM -> {
                for (ChoppingResult r : results) {
                    if (WeightedPicker.roll(r.weight())) {
                        addChoppingItem(out, r);
                    }
                }
                if (out.isEmpty()) {
                    addChoppingItem(out, WeightedPicker.pick(results, ChoppingResult::weight));
                }
            }
        }
        return out;
    }

    private void addChoppingItem(List<Item> out, ChoppingResult result) {
        Item item = InventoryUtils.createOrEmpty(result.key());
        if (!ItemUtils.isEmpty(item)) {
            out.add(item.copyWithCount(Math.max(1, result.count())));
        }
    }

    public Optional<FoodRecipeResult> findAccurate(ApplianceType type, Key inputItem) {
        AccurateFoodRecipe recipe = findAccurateRecipe(type, inputItem);
        if (recipe == null) {
            return Optional.empty();
        }
        WeightedResult chosen = WeightedPicker.pick(recipe.results(), WeightedResult::weight);
        if (chosen == null) {
            return Optional.empty();
        }
        Item item = InventoryUtils.createOrEmpty(chosen.key());
        if (ItemUtils.isEmpty(item)) {
            return Optional.empty();
        }
        if (!recipe.lore().isEmpty()) {
            item.loreComponent(recipe.lore().stream()
                    .map(l -> AdventureHelper.miniMessage().deserialize("<!i>" + l))
                    .toList());
        }
        return Optional.of(new FoodRecipeResult(item, recipe.resultCount(), null));
    }

    public Optional<FoodRecipeResult> findAccurate(ApplianceType type, String inputItem) {
        return findAccurate(type, Key.of(inputItem));
    }

    // 石磨研磨该输入所需圈数 配方未指定圈数或无对应配方时用传入的默认值
    public int findGrindRotations(Key inputItem, int defaultRotations) {
        AccurateFoodRecipe recipe = findAccurateRecipe(ApplianceType.MILLSTONE, inputItem);
        if (recipe == null || recipe.rotations() <= 0) {
            return defaultRotations;
        }
        return recipe.rotations();
    }

    public int findGrindRotations(String inputItem, int defaultRotations) {
        return findGrindRotations(Key.of(inputItem), defaultRotations);
    }

    // 烹饪一道菜 匹配配方里优先选消耗食材最多的 再依次以 unpreferred 种类数 lore 命中数
    // 最早主料位置打破平局 产出 count 份成品 已套用名称与 lore 多余食材丢弃 无匹配返回空
    public Optional<FoodRecipeResult> cookFlex(ApplianceType type, List<Key> ingredientIds) {
        return cookFlex(type, ingredientIds, null);
    }

    // 同上 但按当前汤底桶 id 过滤 配方声明 liquids 时当前汤底须命中其一 炒锅传 null 即可
    public Optional<FoodRecipeResult> cookFlex(ApplianceType type, List<Key> ingredientIds, Key liquid) {
        List<Key> normalized = CookeryExtensionRegistry.instance().normalizeIngredients(ingredientIds);
        State view = state();
        ExactFoodRecipe exact = cookingCandidate(view, type, normalized, liquid);
        if (blocked(exact)) return Optional.empty();
        if (exact != null) return exact.plan(1, normalized, 0).buildResult();
        FlexMatcher.Match match = match(view, type, normalized, liquid);
        if (match == null || blocked(match.recipe())) {
            return Optional.empty();
        }
        Item dish = InventoryUtils.createOrEmpty(match.recipe().result());
        if (dish.isEmpty()) return Optional.empty();
        int amount = match.quality().portions(match.portions(), type == ApplianceType.STOCKPOT ? 9 : dish.maxStackSize());
        return Optional.of(new FoodRecipeResult(dish, amount, match.recipe().carrier()));
    }

    public Optional<FlexFoodRecipe> findBestFlexRecipe(ApplianceType type, List<Key> ingredientIds) {
        return findBestFlexRecipe(type, ingredientIds, null);
    }

    // 高汤锅的配方几乎都声明了 liquids 不带汤底查会被整条过滤掉 永远匹配不上
    public Optional<FlexFoodRecipe> findBestFlexRecipe(ApplianceType type, List<Key> ingredientIds, Key liquid) {
        List<Key> normalized = CookeryExtensionRegistry.instance().normalizeIngredients(ingredientIds);
        State view = state();
        if (CraftingPolicy.restricted() && blocked(findExact(view, type, normalized, liquid))) return Optional.empty();
        FlexMatcher.Match match = match(view, type, normalized, liquid);
        return Optional.ofNullable(match == null ? null : DeviceCrafting.admitted(match.recipe()));
    }

    public AccurateFoodRecipe findAccurateById(Key id) {
        State view = state();
        for (AccurateFoodRecipe r : view.accurateRecipes) {
            if (r.id().equals(id)) {
                return DeviceCrafting.admitted(r);
            }
        }
        return null;
    }

    public AccurateFoodRecipe findAccurateById(String id) {
        return findAccurateById(Key.of(id));
    }

    public FlexFoodRecipe findFlexById(Key id) {
        State view = state();
        for (FlexFoodRecipe r : view.flexRecipes) {
            if (r.id().equals(id)) {
                return DeviceCrafting.admitted(r);
            }
        }
        return null;
    }

    public FlexFoodRecipe findFlexById(String id) {
        return findFlexById(Key.of(id));
    }
}
