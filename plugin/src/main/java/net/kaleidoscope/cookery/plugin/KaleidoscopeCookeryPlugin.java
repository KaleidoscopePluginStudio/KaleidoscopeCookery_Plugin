package net.kaleidoscope.cookery.plugin;

import net.kaleidoscope.cookery.block.listener.SteamerFallingBlockListener;
import net.kaleidoscope.cookery.block.listener.SteamerTransientBlockListener;
import net.kaleidoscope.cookery.block.listener.CustomBlockPlaceProtectionListener;
import net.kaleidoscope.cookery.block.listener.DisplayTrackingListener;
import net.kaleidoscope.cookery.block.listener.FurnitureSeatListener;
import net.kaleidoscope.cookery.block.listener.MillstoneAnimalListener;
import net.kaleidoscope.cookery.block.listener.MillstoneDamageListener;
import net.kaleidoscope.cookery.block.listener.MillstonePlaceListener;
import net.kaleidoscope.cookery.block.listener.TrashCanLandListener;
import net.kaleidoscope.cookery.block.listener.TrashCanListener;
import net.kaleidoscope.cookery.block.listener.ScarecrowTrampleListener;
import net.kaleidoscope.cookery.block.listener.PaddyTillListener;
import net.kaleidoscope.cookery.block.listener.PotStirListener;
import net.kaleidoscope.cookery.block.listener.TrashCanRespawnListener;
import net.kaleidoscope.cookery.block.behavior.RecipeDisplayBehavior;
import net.kaleidoscope.cookery.block.behavior.SteamerBehavior;
import net.kaleidoscope.cookery.block.entity.FruitBasketController;
import net.kaleidoscope.cookery.block.entity.MillstoneController;
import net.kaleidoscope.cookery.block.entity.ScarecrowController;
import net.kaleidoscope.cookery.block.entity.TrashCanController;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;
import net.kaleidoscope.cookery.hud.CookeryBlockHudProvider;
import net.kaleidoscope.cookery.entity.cat.FruitBasketCatGoal;
import net.kaleidoscope.cookery.entity.cat.FruitBasketCatListener;
import net.kaleidoscope.cookery.item.listener.CaterpillarListener;
import net.kaleidoscope.cookery.item.listener.BaoziThrowListener;
import net.kaleidoscope.cookery.item.listener.DishCarrierListener;
import net.kaleidoscope.cookery.item.listener.CandiedSkewerCombatListener;
import net.kaleidoscope.cookery.item.listener.LunchBagListener;
import ict.minesunshineone.cookery.effect.KitchenEffectRuntime;
import net.kaleidoscope.cookery.api.BlockTags;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.ItemTags;
import net.kaleidoscope.cookery.api.MillstoneAnimals;
import net.kaleidoscope.cookery.recipe.DishCarriers;
import net.kaleidoscope.cookery.recipe.FoodGroups;
import net.kaleidoscope.cookery.recipe.FoodRecipeManager;
import net.kaleidoscope.cookery.ui.RecipeMenuConfig;
import net.kaleidoscope.cookery.ui.RecipeMenus;
import net.kaleidoscope.cookery.ui.input.AnvilTextPrompt;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.cookery.item.ItemIcons;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.ConsoleMessages;
import net.kaleidoscope.cookery.util.FoliaUtil;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.UUIDUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kaleidoscope.lib.effect.EffectHudAssets;
import net.kaleidoscope.lib.hud.BlockHudService;
import net.kaleidoscope.lib.hud.ClientEnhancedHandshake;
import net.kaleidoscope.lib.block.ClientShapes;
import net.kaleidoscope.lib.block.CropRegistry;
import net.kaleidoscope.lib.plugin.KaleidoscopeLibVersion;
import net.kaleidoscope.lib.plugin.KaleidoscopeMetrics;
import net.kaleidoscope.lib.plugin.KaleidoscopeUpdateChecker;
import net.kaleidoscope.lib.plugin.FeatureSwitches;
import net.kaleidoscope.lib.plugin.ManagedConfigParser;
import net.kaleidoscope.lib.plugin.SourceDataBootstrap;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigParser;
import net.kaleidoscope.cookery.util.PlacementGuard;
import net.kaleidoscope.cookery.util.UniverseSpigotUtil;
import net.momirealms.antigrieflib.AntiGriefLib;
import org.bukkit.plugin.java.JavaPlugin;
import net.kaleidoscope.cookery.advancement.AdvancementTracker;
import net.kaleidoscope.cookery.advancement.AdvancementPlacementListener;
import net.kaleidoscope.cookery.advancement.AdvancementGameplayListener;

public final class KaleidoscopeCookeryPlugin extends JavaPlugin implements FeatureSwitches.Provider {
    private final FeatureSwitches features = new FeatureSwitches();

    public final FeatureSwitches features() {
        return features;
    }

    // bStats 插件 ID：https://bstats.org/plugin/bukkit/KaleidoscopeCookeryLib/36055
    private static final int BSTATS_PLUGIN_ID = 36055;
    private static final String PLACEHOLDER_EXPANSION_CLASS =
            "net.kaleidoscope.cookery.papi.KaleidoscopeCookeryExpansion";

    // 各 region 线程都会读 onEnable 的写入靠 volatile 保证可见
    private static volatile KaleidoscopeCookeryPlugin instance;
    private AntiGriefLib antiGrief;
    private AutoCloseable metrics;
    private AutoCloseable updateChecker;
    private Object placeholderExpansion;
    private volatile AdvancementTracker advancementTracker;
    private BaoziThrowListener baoziThrows;
    private SteamerTransientBlockListener steamerTransients;
    private ict.minesunshineone.cookery.teacup.TeaTrayShapes teaTrayShapes;
    private net.kaleidoscope.lib.block.StateBlockShape steamerShapes;
    private final List<net.kaleidoscope.lib.block.StateBlockShape> blockShapes = new ArrayList<>();
    private net.kaleidoscope.lib.block.NativeShapeUnload shapeUnload;
    private AutoCloseable recipePack;
    private volatile KitchenEffectRuntime effectRuntime;
    private final List<ManagedConfigParser> managedParsers = new ArrayList<>();

    @Override
    public void onLoad() {
        EffectHudAssets.install(this);
        KitchenBasePackAssets.install(this);
        VillageKitchenLifecycle.load(this);
    }

    public KitchenEffectRuntime effectRuntime() {
        return this.effectRuntime;
    }

    @Override
    public void reloadConfig() {
        super.reloadConfig();
        ConsoleMessages.load(this);
        features.reload(getConfig(), getLogger());
        KitchenEffectRuntime runtime = this.effectRuntime;
        if (runtime != null) {
            runtime.reload();
        }
    }

    @Override
    public void onEnable() {
        FoliaUtil.reset();
        VillageKitchenLifecycle.enable(this);
        instance = this;
        warmUpShutdownClasses();
        saveDefaultConfig();
        reloadConfig();
        net.kaleidoscope.lib.plugin.EnchantmentSettings.appendDefaults(getDataFolder().toPath(), getLogger());
        KaleidoscopeLibVersion.warnIfServerSideBlocksLow(this);
        SourceDataBootstrap.warnPendingManualDatapacks(this);
        net.kaleidoscope.lib.recipe.GameplaySettings.start(this);
        this.recipePack = net.kaleidoscope.lib.recipe.CraftingPolicy.registerPack(this, "kaleidoscopecookery");
        net.kaleidoscope.lib.recipe.CraftingRecipeGate.install();
        getServer().getPluginManager().registerEvents(new net.kaleidoscope.lib.recipe.ItemPolicyListener(), this);
        this.effectRuntime = new KitchenEffectRuntime(this);
        ClientEnhancedHandshake.instance().ensureStarted(this);
        ClientShapes.instance().start(this);
        ClientShapes.instance().register(this, net.kaleidoscope.cookery.block.behavior.SteamerBehavior.class,
                ict.minesunshineone.cookery.bench.LongBenchBehavior.class,
                net.kaleidoscope.cookery.block.behavior.LanternString.class,
                net.kaleidoscope.cookery.block.behavior.TeapotBehavior.class,
                net.kaleidoscope.cookery.block.behavior.OilPotBehavior.class,
                net.kaleidoscope.cookery.block.behavior.CropHarvestBehavior.class,
                net.kaleidoscope.cookery.block.behavior.RiceCropBehavior.class,
                ict.minesunshineone.cookery.crop.TeaTreeBehavior.class,
                net.kaleidoscope.cookery.block.behavior.CandiedSkewerBlockBehavior.class);
        TrashCanController.startSeatTracking(this);
        BlockHudService.instance().register(this, 0, new CookeryBlockHudProvider());
        RecipeMenuConfig.load();
        ItemIcons.generate();
        this.antiGrief = AntiGriefLib.builder(this)
                .ignoreOP(true)
                .bypassPermission("kaleidoscopecookery.antigrief.bypass")
                .build();
        FoodRecipeManager.registerParsers();
        MillstoneAnimals.registerParser();
        ItemTags.registerParser();
        FoodGroups.registerParser();
        DishCarriers.registerParser();
        BlockTags.registerParser();
        getServer().getPluginManager().registerEvents(new DishCarrierListener(), this);
        getServer().getPluginManager().registerEvents(new CandiedSkewerCombatListener(), this);
        getServer().getPluginManager().registerEvents(new CaterpillarListener(), this);
        baoziThrows = new BaoziThrowListener(this);
        getServer().getPluginManager().registerEvents(baoziThrows, this);
        getServer().getPluginManager().registerEvents(new MillstoneDamageListener(), this);
        getServer().getPluginManager().registerEvents(new MillstoneAnimalListener(), this);
        getServer().getPluginManager().registerEvents(new MillstonePlaceListener(), this);
        getServer().getPluginManager().registerEvents(new FurnitureSeatListener(), this);
        getServer().getPluginManager().registerEvents(new net.kaleidoscope.lib.block.BenchExitListener(this), this);
        getServer().getPluginManager().registerEvents(new SteamerFallingBlockListener(), this);
        steamerTransients = new SteamerTransientBlockListener(this);
        getServer().getPluginManager().registerEvents(new CustomBlockPlaceProtectionListener(), this);
        PlacementGuard.register(this);
        getServer().getPluginManager().registerEvents(new FruitBasketCatListener(this), this);
        getServer().getPluginManager().registerEvents(new TrashCanListener(), this);
        if (UniverseSpigotUtil.isUniverseSpigot()) {
            getServer().getPluginManager().registerEvents(new TrashCanLandListener(), this);
        }
        getServer().getPluginManager().registerEvents(new ScarecrowTrampleListener(), this);
        getServer().getPluginManager().registerEvents(new PaddyTillListener(), this);
        getServer().getPluginManager().registerEvents(new PotStirListener(), this);
        getServer().getPluginManager().registerEvents(new net.kaleidoscope.cookery.block.behavior.KitchenDispenser(), this);
        getServer().getPluginManager().registerEvents(new DisplayTrackingListener(), this);
        getServer().getPluginManager().registerEvents(new net.kaleidoscope.cookery.item.listener.HamBat(), this);
        getServer().getPluginManager().registerEvents(new LunchBagListener(), this);
        getServer().getPluginManager().registerEvents(new net.kaleidoscope.cookery.item.RecipeBinder(), this);
        getServer().getPluginManager().registerEvents(new net.kaleidoscope.cookery.item.CookeryManual(this), this);
        getServer().getPluginManager().registerEvents(new CraftEngineRegistryCheckListener(this), this);
        if (FoliaUtil.isFolia()) {
            TrashCanRespawnListener.registerFoliaPackets(this);
        } else {
            TrashCanRespawnListener.registerBukkitEvents(this);
        }
        AnvilTextPrompt.ensureRegistered(this);
        RecipeMenus.registerInRecipeHub(this);
        LootFormulas.register();
        net.kaleidoscope.lib.plugin.FeatureCondition.register("kaleidoscopecookery", getName());
        Conditions.register();
        BlockBehaviors.register();
        ItemBehaviors.register();
        teaTrayShapes = new ict.minesunshineone.cookery.teacup.TeaTrayShapes();
        getServer().getPluginManager().registerEvents(teaTrayShapes, this);
        teaTrayShapes.bind();
        steamerShapes = net.kaleidoscope.cookery.block.behavior.SteamerShapes.create();
        getServer().getPluginManager().registerEvents(steamerShapes, this);
        steamerShapes.bind();
        for (String crop : List.of("tomato_crop", "lettuce_crop", "chili_crop")) {
            CropRegistry.registerAge(this, "kaleidoscopecookery:" + crop, 7, true, true);
            blockShapes.add(new net.kaleidoscope.lib.block.StateBlockShape("kaleidoscopecookery:" + crop,
                    state -> new double[][]{{0, 0, 0, 16, 2 + state.get(state.<Integer>getProperty("age")), 16}}, false));
        }
        CropRegistry.registerAge(this, "kaleidoscopecookery:tea_tree", 5, false, false);
        CropRegistry.register(this, "kaleidoscopecookery:rice_crop",
                net.kaleidoscope.cookery.block.behavior.RiceCropBehavior::growthAge, 7);
        blockShapes.add(new net.kaleidoscope.lib.block.StateBlockShape("kaleidoscopecookery:rice_crop",
                net.kaleidoscope.cookery.block.behavior.RiceCropBehavior::outline, false));
        // Stock clients walk on the carrier. A taller server collision causes movement rollbacks.
        blockShapes.add(net.kaleidoscope.lib.block.StateBlockShape.outlineOnly("kaleidoscopecookery:teapot",
                new double[][]{{3, 0, 3, 13, 6, 13}, {5, 6, 5, 11, 8, 11}}));
        blockShapes.add(net.kaleidoscope.lib.block.StateBlockShape.outlineOnly("kaleidoscopecookery:oil_pot",
                new double[][]{{5, 0, 5, 11, 10, 11}}));
        for (var shape : blockShapes) {
            getServer().getPluginManager().registerEvents(shape, this);
            shape.bind();
        }
        this.shapeUnload = new net.kaleidoscope.lib.block.NativeShapeUnload(teaTrayShapes::close, steamerShapes::close,
                () -> blockShapes.forEach(net.kaleidoscope.lib.block.StateBlockShape::close));
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.cookery.dish.WideDishBreaks(), this);
        FurnitureBehaviors.register();
        getServer().getPluginManager().registerEvents(new AdvancementPlacementListener(), this);
        getServer().getPluginManager().registerEvents(new AdvancementGameplayListener(), this);
        setupAdvancements();
        setupPlaceholders();
        setupMetrics();
        setupUpdateChecker();
        getLogger().info(ConsoleMessages.t("plugin.enabled"));
    }

    @Override
    public void onDisable() {
        VillageKitchenLifecycle.disable(this);
        ict.minesunshineone.cookery.dish.WideDishBreaks.close();
        if (this.shapeUnload != null) {
            this.shapeUnload.close();
            this.shapeUnload = null;
        }
        if (teaTrayShapes != null) teaTrayShapes.close();
        if (steamerShapes != null) steamerShapes.close();
        blockShapes.forEach(net.kaleidoscope.lib.block.StateBlockShape::close);
        blockShapes.clear();
        KitchenEffectRuntime runtime = this.effectRuntime;
        this.effectRuntime = null;
        if (runtime != null) {
            try {
                runtime.close();
            } catch (RuntimeException error) {
                getLogger().log(java.util.logging.Level.SEVERE, "Cannot close kitchen effects", error);
            }
        }
        retireManagedParsers();
        closeQuietly(this.recipePack);
        this.recipePack = null;
        net.kaleidoscope.lib.recipe.GameplaySettings.stop();
        net.kaleidoscope.cookery.recipe.edit.RecipeTemplateReplayGuard.deactivateTracker();
        CropRegistry.unregisterAll(this);
        net.kaleidoscope.lib.plugin.IntegrationStatus.unregisterAll(this);
        CookeryExtensionRegistry.instance().unregisterAll(this);
        BlockHudService.instance().unregisterAll(this);
        ClientShapes.instance().stop(this);
        ClientEnhancedHandshake.instance().unregisterCallbacks(this);
        ClientEnhancedHandshake.instance().stop(this);
        TrashCanController.stopSeatTracking();
        RecipeDisplayBehavior.RecipeDisplayController.clearAll();
        RecipeHub.unregisterOwner(this);
        net.kaleidoscope.cookery.recipe.edit.RecipeEditService.close();
        net.kaleidoscope.cookery.recipe.RecipeLoadRecovery.close();
        net.kaleidoscope.cookery.recipe.FoodRecipeRegistry.instance().close();
        if (steamerTransients != null) steamerTransients.close();
        if (baoziThrows != null) baoziThrows.close();
        closeAdvancements();
        FoliaUtil.shutdown();
        // 关服时把还在垃圾桶里的玩家放出来 还原模式与头盔
        if (FoliaUtil.isFolia()) {
            TrashCanRespawnListener.uninstallAll();
        }
        TrashCanController.releaseAll();
        ScarecrowController.clearIndex();
        MillstoneController.clearAll();
        SteamerBehavior.clearAll();
        FruitBasketCatGoal.clearAll();
        FruitBasketController.clearIndex();
        ItemDisplaySet.clearAll();
        AnvilTextPrompt.clearAll();
        PlacementGuard.clear();
        unregisterPlaceholders();
        closeQuietly(this.updateChecker);
        this.updateChecker = null;
        closeQuietly(this.metrics);
        this.metrics = null;
        if (instance == this) {
            instance = null;
        }
    }

    private void closeQuietly(AutoCloseable resource) {
        if (resource == null) {
            return;
        }
        try {
            resource.close();
        } catch (Exception ignored) {
        }
    }

    private void warmUpShutdownClasses() {
        UUIDUtils.uuidToIntArray(new UUID(0L, 0L));
        BlockEntityNbt.itemTag(Item.empty());
    }

    // 根据配置决定是否启用 bStats 匿名统计（config.yml 中 metrics.enabled，默认 true）
    private void setupMetrics() {
        if (getConfig().getBoolean("metrics.enabled", true)) {
            this.metrics = KaleidoscopeMetrics.start(this, BSTATS_PLUGIN_ID);
        } else {
            getLogger().info(ConsoleMessages.t("metrics.disabled"));
        }
    }

    private void setupUpdateChecker() {
        this.updateChecker = KaleidoscopeUpdateChecker.register(
                this,
                new KaleidoscopeUpdateChecker.ReleaseTarget(
                        "新一代森罗物语 · 厨房框架",
                        "KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin",
                        "https://www.minebbs.com/resources/kaleidoscope-cookery-craftengine.19361/"));
    }

    private void setupPlaceholders() {
        if (!getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return;
        }
        try {
            Class<?> expansionClass = Class.forName(
                    PLACEHOLDER_EXPANSION_CLASS,
                    true,
                    KaleidoscopeCookeryPlugin.class.getClassLoader());
            Object expansion = expansionClass
                    .getConstructor(KaleidoscopeCookeryPlugin.class)
                    .newInstance(this);
            Object registered = expansionClass.getMethod("register").invoke(expansion);
            if (Boolean.TRUE.equals(registered)) {
                this.placeholderExpansion = expansion;
                getLogger().info("Registered PlaceholderAPI expansion: kaleidoscopecookery");
            } else {
                getLogger().warning("PlaceholderAPI expansion registration returned false.");
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            getLogger().warning("Failed to register PlaceholderAPI expansion: " + e.getMessage());
        }
    }

    private void setupAdvancements() {
        if (advancementTracker != null || !getConfig().getBoolean("advancements.enabled", true)
                || !getServer().getPluginManager().isPluginEnabled("UltimateAdvancementAPI")) return;
        try {
            advancementTracker = (AdvancementTracker) Class.forName(
                    "net.kaleidoscope.cookery.advancement.UltimateAdvancementIntegration", true, getClassLoader())
                    .getConstructor(KaleidoscopeCookeryPlugin.class).newInstance(this);
        } catch (ReflectiveOperationException | LinkageError exception) {
            getLogger().warning("无法接入 UltimateAdvancementAPI：" + exception.getMessage());
        }
    }

    public void reloadAdvancements() {
        if (!getConfig().getBoolean("advancements.enabled", true)) {
            closeAdvancements();
            return;
        }
        setupAdvancements();
        if (advancementTracker != null) {
            try {
                advancementTracker.reload();
            } catch (RuntimeException | LinkageError exception) {
                getLogger().log(java.util.logging.Level.WARNING, "森罗厨房成就注册失败", exception);
                closeAdvancements();
            }
        }
    }

    public void recordAdvancementEvent(org.bukkit.entity.Player player, String event) {
        AdvancementTracker tracker = advancementTracker;
        if (tracker != null) tracker.recordEvent(player, event);
    }

    private void closeAdvancements() {
        AdvancementTracker tracker = advancementTracker;
        advancementTracker = null;
        if (tracker != null) {
            try { tracker.close(); }
            catch (RuntimeException | LinkageError exception) {
                getLogger().warning("关闭成就集成失败：" + exception.getMessage());
            }
        }
    }

    private void unregisterPlaceholders() {
        if (placeholderExpansion == null) {
            return;
        }
        try {
            placeholderExpansion.getClass().getMethod("unregister").invoke(placeholderExpansion);
        } catch (ReflectiveOperationException | LinkageError e) {
            getLogger().warning("Failed to unregister PlaceholderAPI expansion: " + e.getMessage());
        } finally {
            placeholderExpansion = null;
        }
    }

    public synchronized void registerManagedParser(ConfigParser parser) {
        ManagedConfigParser.register(this, this.managedParsers, parser);
    }

    private synchronized void retireManagedParsers() {
        ManagedConfigParser.retireAll(this.managedParsers);
    }

    public static void registerParser(ConfigParser parser) {
        KaleidoscopeCookeryPlugin plugin = instance;
        if (plugin != null) {
            plugin.registerManagedParser(parser);
        } else {
            CraftEngine.instance().packManager().registerConfigSectionParser(parser);
        }
    }

    public static KaleidoscopeCookeryPlugin instance() {
        return instance;
    }

    public static AntiGriefLib antiGrief() {
        KaleidoscopeCookeryPlugin plugin = instance;
        return plugin == null ? null : plugin.antiGrief;
    }
}
