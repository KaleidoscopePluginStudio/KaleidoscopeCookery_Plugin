package net.kaleidoscope.lib.plugin;

import net.kaleidoscope.lib.effect.SourceFoodEffectProfiles;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Properties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.kaleidoscope.lib.block.FixedBlockShape;
import net.kaleidoscope.lib.block.ItemDisplaySlots;
import net.kaleidoscope.lib.block.NativeShapeUnload;
import net.kaleidoscope.lib.block.StateBlockShape;
import net.kaleidoscope.lib.block.WorkstationBehavior;
import net.kaleidoscope.lib.block.WorkstationController;
import net.kaleidoscope.lib.combat.DamageArmorHooks;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.doll.DollContent;
import net.kaleidoscope.lib.doll.DollPackFilter;
import net.kaleidoscope.lib.effect.EffectHudAssets;
import net.kaleidoscope.lib.effect.EffectProfiles;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.effect.LivingEffects;
import net.kaleidoscope.lib.hud.BlockHudService;
import net.kaleidoscope.lib.hud.ClientEnhancedHandshake;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.item.KnifeSupport;
import net.kaleidoscope.lib.item.NativeItemUses;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.recipe.CraftCatalog;
import net.kaleidoscope.lib.recipe.LootEquipment;
import net.kaleidoscope.lib.recipe.RecipeBook;
import net.kaleidoscope.lib.recipe.RecipeEntry;
import net.kaleidoscope.lib.recipe.RecipeGuide;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.lib.recipe.RecipePermissions;
import net.kaleidoscope.lib.recipe.SourceLoot;
import net.kaleidoscope.lib.recipe.StationRecipe;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.kaleidoscope.lib.ui.input.AnvilTextPrompt;
import net.kaleidoscope.lib.util.CeYaml;
import net.kaleidoscope.lib.util.DeferredItemReturns;
import net.kaleidoscope.lib.util.OwnedEntityCleanup;
import net.kaleidoscope.lib.world.TreasureTargetRegistry;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.plugin.config.ConfigParser;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Unified base plugin class shared by all Kaleidoscope addons.
 * Provides pack installation, managed CraftEngine config parsers, Paper/Bukkit command registration,
 * optional workstation/recipe-book/effect-profile/doll/knife/loot wiring, and automatic service
 * cleanup on plugin disable with zero cross-plugin reflection.
 */
public abstract class AddonPlugin extends JavaPlugin implements TabCompleter, FeatureSwitches.Provider {
    private final FeatureSwitches features = new FeatureSwitches();

    public final FeatureSwitches features() {
        return features;
    }

    @Override
    public void reloadConfig() {
        super.reloadConfig();
        features.reload(getConfig(), getLogger());
    }

    private volatile long activation;
    private volatile long contentGeneration;
    private RecipeBook recipes;
    private EffectProfiles effectProfiles;
    private LootEquipment lootEquipment;
    private KnifeSupport knives;
    private boolean hasDollProfile;
    private boolean dollsEnabled;
    private DollContent dolls;
    private RecipeGuide recipeGuide;
    private final List<ManagedConfigParser> managedParsers = new ArrayList<>();
    private final List<AutoCloseable> managedResources = new ArrayList<>();
    private final List<Runnable> shapeRestores = new ArrayList<>();
    private NativeShapeUnload shapeUnload;
    private boolean acquiredLootEquipment;

    public final long activation() {
        return this.activation;
    }

    public long contentGeneration() {
        return this.contentGeneration;
    }

    /** Startup snapshot shared by the installed pack, runtime listeners and recipe integrations. */
    public final boolean dollsEnabled() {
        return this.dollsEnabled;
    }

    public abstract String namespace();

    public abstract String commandName();

    public LivingEffects effects() {
        return null;
    }

    public WorkstationController createController(BlockEntity entity, String station) {
        return null;
    }

    public RecipeBook recipes() {
        return this.recipes;
    }

    public EffectProfiles effectProfiles() {
        return this.effectProfiles;
    }

    public LootEquipment lootEquipment() {
        return this.lootEquipment;
    }

    public final void refreshEffectHud(Player player) {
        LivingEffects effects = effects();
        if (effects != null) {
            effects.refreshHud(player);
        }
    }

    public final void clearEffectHud(Player player) {
        LivingEffects effects = effects();
        if (effects != null) {
            effects.clearHud(player);
        }
    }

    protected final <T extends AutoCloseable> T manage(T resource) {
        if (resource != null) {
            this.managedResources.add(resource);
        }
        return resource;
    }

    protected final StateBlockShape registerBlockShape(String id,
                                                       Function<ImmutableBlockState, double[][]> boxes,
                                                       boolean collision) {
        StateBlockShape shape = new StateBlockShape(id, boxes, collision);
        getServer().getPluginManager().registerEvents(shape, this);
        shape.bind();
        registerShapeRestore(shape::close);
        return manage(shape);
    }

    protected final <T extends FixedBlockShape> T registerFixedBlockShape(T shape) {
        if (shape != null) {
            getServer().getPluginManager().registerEvents(shape, this);
            shape.bind();
            registerShapeRestore(shape::close);
            manage(shape);
        }
        return shape;
    }

    /**
     * Registers a shape-restore callback invoked right before CraftEngine unloads custom blocks
     * via a single shared {@link NativeShapeUnload} hook owned by this plugin.
     */
    protected final void registerShapeRestore(Runnable restore) {
        if (restore == null) {
            return;
        }
        synchronized (this.shapeRestores) {
            this.shapeRestores.add(restore);
            if (this.shapeUnload == null) {
                this.shapeUnload = new NativeShapeUnload(this::restoreRegisteredShapes);
            }
        }
    }

    private void restoreRegisteredShapes() {
        List<Runnable> snapshot;
        synchronized (this.shapeRestores) {
            snapshot = List.copyOf(this.shapeRestores);
        }
        RuntimeException failure = null;
        for (Runnable restore : snapshot) {
            try {
                restore.run();
            } catch (RuntimeException error) {
                if (failure == null) {
                    failure = new IllegalStateException("Cannot restore registered block shapes");
                }
                failure.addSuppressed(error);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    protected int requiredLibApiLevel() {
        return 1;
    }

    /** bStats Bukkit plugin ID for anonymous metrics; return {@code <= 0} to disable. */
    protected int bstatsPluginId() {
        return -1;
    }

    /** Release metadata for unified async update notifications; return {@code null} to opt out. */
    protected KaleidoscopeUpdateChecker.ReleaseTarget updateCheckTarget() {
        return null;
    }

    /** Non-optional block paths in this addon's namespace; checked after every CE load. */
    protected List<String> requiredBlockPaths() {
        return List.of();
    }

    private void verifyBlockRegistry() {
        List<String> paths = requiredBlockPaths();
        if (paths.isEmpty()) return;
        var loaded = CraftEngineBlocks.loadedBlocks();
        List<String> missing = new ArrayList<>();
        for (String path : paths) {
            String id = namespace() + ":" + path;
            if (!loaded.containsKey(Key.of(id))) missing.add(id);
        }
        if (missing.isEmpty()) {
            getLogger().info(LibLang.text("log.blocks_ok", paths.size(), paths.size()));
        } else {
            getLogger().severe(LibLang.text("log.blocks_missing", String.join(", ", missing)));
        }
    }

    /** Transform bundled defaults before hashing, never files already edited by an administrator. */
    protected ContentInstaller.EntryFilter managedPackFilter(ContentInstaller.EntryFilter base) throws IOException {
        return base;
    }

    protected boolean useManagedContentInstaller() {
        return false;
    }

    protected boolean registerWorkstationSystem() {
        return true;
    }

    protected boolean registerSourceLootSystem() {
        return false;
    }

    protected boolean registerNativeItemUses() {
        return false;
    }

    protected Set<String> halfTimeSmokerBlastFuels() {
        return Set.of();
    }

    protected Set<String> additionalStations() {
        return Set.of();
    }

    protected List<String> additionalRecipeDescriptions(String station) {
        return List.of();
    }

    private SourceFoodEffectProfiles sourceFoodProfiles;

    protected void additionalStatus(CommandSender sender) {
        if (this.sourceFoodProfiles == null) return;
        Set<String> unresolved = this.sourceFoodProfiles.unresolved();
        if (!unresolved.isEmpty()) sender.sendMessage(LibLang.text(sender, "cmd.status_unresolved_providers", String.join(", ", unresolved)));
    }

    /** Native consumption has two phases. Nested food has no separate native completion callback. */
    protected final void registerSourceFoods(SourceFoodEffectProfiles profiles,
                                             BiConsumer<LivingEntity, ItemStack> applied,
                                             BiConsumer<LivingEntity, ItemStack> committed) {
        registerManagedParser(profiles);
        this.sourceFoodProfiles = profiles;
        BiConsumer<LivingEntity, ItemStack> apply = profiles::apply;
        BiConsumer<LivingEntity, ItemStack> finish = profiles::finish;
        if (applied != null) apply = apply.andThen(applied);
        if (committed != null) finish = finish.andThen(committed);
        registerConsumption(apply, apply.andThen(finish));
        ConsumptionService.instance().registerAfter(this, finish);
    }

    protected EffectProfiles.LegacySecondProfile legacySecondProfiles() {
        return (path, item, profile) -> false;
    }

    protected boolean skipBundledPackEntry(Path pack, String entry) throws IOException {
        return false;
    }

    protected void registerConsumption(BiConsumer<LivingEntity, ItemStack> callback) {
        registerConsumption(callback, callback);
    }

    protected void registerConsumption(BiConsumer<LivingEntity, ItemStack> callback,
                                       BiConsumer<LivingEntity, ItemStack> nested) {
        BiConsumer<LivingEntity, ItemStack> wrapped = wrapConsumption(callback);
        BiConsumer<LivingEntity, ItemStack> wrappedNested = wrapConsumption(nested);
        ConsumptionService.instance().registerConsume(this, wrapped);
        ConsumptionService.instance().registerNestedFood(this, wrappedNested);
    }

    private BiConsumer<LivingEntity, ItemStack> wrapConsumption(BiConsumer<LivingEntity, ItemStack> callback) {
        return (actor, food) -> {
            LivingEffects effects = effects();
            if (food.getType() == Material.MILK_BUCKET
                    && effects != null
                    && (!(actor instanceof Player) || !effects.handlesMilkConsume())) {
                effects.cure(actor);
            }
            callback.accept(actor, food);
        };
    }

    protected final void registerManagedParser(ConfigParser parser) {
        ManagedConfigParser.register(this, this.managedParsers, parser);
    }

    private void retireManagedParsers() {
        ManagedConfigParser.retireAll(this.managedParsers);
    }

    protected final void registerRecipeHub(String title, String iconKey, List<RecipeHub.Station> stations) {
        registerRecipeHub(title, iconKey, List.of(), stations);
    }

    protected final void registerRecipeHub(String title, String iconKey, List<String> description,
                                           List<RecipeHub.Station> stations) {
        registerRecipeHub(RecipeHub.AddonEntry.of(this, namespace(), title, iconKey, description, stations));
    }

    protected final void registerRecipeHub(RecipeHub.AddonEntry entry) {
        RecipeHub.registerAddon(entry);
    }

    protected final void registerRecipeBrowser() {
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(commandName() + "recipe", recipeBrowserCommand()));
    }

    private boolean canBrowseRecipes(CommandSender sender) {
        return RecipePermissions.canBrowse(sender, namespace());
    }

    /** Shared by standalone recipe commands and the main command's recipes subcommand. */
    public final BasicCommand recipeBrowserCommand() {
        return new BasicCommand() {
            @Override public boolean canUse(CommandSender sender) { return canBrowseRecipes(sender); }

            @Override
            public void execute(CommandSourceStack source, String[] args) {
                CommandSender sender = source.getSender();
                if (!canUse(sender)) {
                    sender.sendMessage(LibLang.text(sender, "cmd.no_recipe_perm"));
                } else if (sender instanceof Player player) {
                    openBrowser(player, args.length == 0 ? "" : args[0]);
                } else {
                    sender.sendMessage(LibLang.text(sender, "cmd.player_only"));
                }
            }

            @Override
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length > 1 || !canUse(source.getSender())) return List.of();
                return stationSuggestions(args.length == 0 ? "" : args[0]);
            }
        };
    }

    private void openBrowser(Player player, String station) {
        Runnable open = () -> {
            if (!isEnabled() || !player.isOnline() || !canBrowseRecipes(player)) return;
            if ("craft".equalsIgnoreCase(station) || "guide".equalsIgnoreCase(station)) {
                CraftCatalog.openAddonCatalog(player, namespace(), null);
            } else if (!station.isEmpty() && !"all".equalsIgnoreCase(station) && RecipeHub.hasStation(namespace(), station)) {
                RecipeHub.openStation(player, namespace(), station);
            } else {
                RecipeHub.openAddon(player, namespace());
            }
        };
        if (Bukkit.isOwnedByCurrentRegion(player)) open.run();
        else SafeScheduler.runEntity(this, player, open);
    }

    private List<String> stationSuggestions(String input) {
        String prefix = input.toLowerCase(Locale.ROOT);
        Set<String> stations = new TreeSet<>(additionalStations());
        if (this.recipes != null) stations.addAll(this.recipes.stations());
        stations.addAll(RecipeHub.stationIds(namespace()));
        stations.add("craft");
        return stations.stream().filter(id -> id.startsWith(prefix)).toList();
    }

    protected final void registerRecipeGuide(Supplier<List<RecipeGuide.Entry>> recipeSupplier) {
        this.recipeGuide = new RecipeGuide(this);
        String name = commandName() + "recipe";
        if (getPluginMeta() instanceof PluginDescriptionFile) {
            PluginCommand cmd = Objects.requireNonNull(getCommand(name), "Missing command: " + name);
            cmd.setExecutor((sender, command, label, args) -> {
                openRecipeGuide(sender, recipeSupplier);
                return true;
            });
        } else {
            getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                    event.registrar().register(name, new BasicCommand() {
                        @Override
                        public void execute(CommandSourceStack source, String[] args) {
                            openRecipeGuide(source.getSender(), recipeSupplier);
                        }

                        @Override
                        public boolean canUse(CommandSender sender) {
                            return canBrowseRecipes(sender);
                        }
                    }));
        }
    }

    private void openRecipeGuide(CommandSender sender, Supplier<List<RecipeGuide.Entry>> recipeSupplier) {
        if (!canBrowseRecipes(sender)) {
            sender.sendMessage(LibLang.text(sender, "cmd.no_recipe_perm"));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(LibLang.text(sender, "cmd.player_only"));
            return;
        }
        Runnable open = () -> {
            if (isEnabled() && this.recipeGuide != null && player.isOnline() && canBrowseRecipes(player)) {
                this.recipeGuide.open(player, recipeSupplier.get());
            }
        };
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            open.run();
        } else {
            SafeScheduler.runEntity(this, player, open);
        }
    }

    @Override
    public void onLoad() {
        KaleidoscopeLibVersion.requireApiLevel(this, requiredLibApiLevel());
        EffectHudAssets.install(this);
        try (InputStream profile = getResource("dolls.yml")) {
            this.hasDollProfile = profile != null;
            if (this.hasDollProfile) {
                saveDefaultConfig();
                this.dollsEnabled = getConfig().getBoolean("dolls.enabled", false);
                if (!getConfig().contains("dolls.enabled", true)) {
                    getLogger().warning(LibLang.text("log.dolls_legacy_disabled"));
                }
            }
            if (!useManagedContentInstaller()) {
                installPack();
                return;
            }
            Path root = getDataFolder().toPath().getParent().resolve("CraftEngine/resources/" + namespace());
            boolean hasKitchen = getServer().getPluginManager().getPlugin("KaleidoscopeCookeryPlugin") != null;
            ContentInstaller.EntryFilter filter = ContentInstaller.EntryFilter.ALL;
            if (profile != null && !this.dollsEnabled) {
                var defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(profile, StandardCharsets.UTF_8));
                filter = new DollPackFilter(namespace(), defaults.getStringList("extra-assets"));
            }
            Properties stockHashes = ContentInstaller.stockHashes(getResource("managed-defaults.properties"));
            Set<String> retired = Set.of();
            try (InputStream list = getResource("retired-assets.list")) {
                if (list != null) retired = new String(list.readAllBytes(), StandardCharsets.UTF_8).lines()
                        .filter(line -> !line.isBlank()).collect(java.util.stream.Collectors.toUnmodifiableSet());
            }
            Set<String> conflicts = ContentInstaller.install(getResource("pack.zip"), root, hasKitchen, CropRendering.wrap(this, managedPackFilter(filter)), stockHashes, retired);
            for (String path : conflicts) if (path.startsWith("configuration/crop/") || path.equals("configuration/block/kitchen_blocks.yml")
                    || CropRendering.usesCarrier() && path.startsWith("configuration/")) {
                getLogger().warning("Preserved customized block file; compare " + path + ".new");
            }
            for (String name : retired) {
                if (conflicts.contains(name)) getLogger().warning(LibLang.text("log.retired_modified", name));
            }
            for (String path : stockHashes.stringPropertyNames()) {
                if (conflicts.contains(path)) getLogger().warning(LibLang.text("log.managed_customized", path));
            }
            if (this.hasDollProfile && !conflicts.isEmpty()) {
                getLogger().warning(LibLang.text("log.dolls_conflicts", conflicts));
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot install " + namespace() + " CE content", error);
        }
    }

    // The declaration is optional and belongs to the provider, not to the shared library.
    private byte[] clientCapabilities() {
        try (InputStream stream = getResource("META-INF/kaleidoscope/" + getName() + ".channels")) {
            if (stream == null) return null;
            byte[] bytes = stream.readNBytes(4097);
            if (bytes.length == 0 || bytes.length > 4096) throw new IOException("Invalid channel table size");
            return bytes;
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read client capabilities for " + getName(), error);
        }
    }

    @Override
    public void onEnable() {
        if (!KaleidoscopeLibVersion.check(this, requiredLibApiLevel())) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        KaleidoscopeLibVersion.warnIfServerSideBlocksLow(this);
        SourceDataBootstrap.warnPendingManualDatapacks(this);
        this.activation++;
        OwnedEntityCleanup.install(this);
        AnvilTextPrompt.ensureRegistered(this);
        ClientEnhancedHandshake.instance().ensureStarted(this);
        byte[] capabilities = clientCapabilities();
        if (capabilities != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                SafeScheduler.runEntity(this, player, () -> ClientEnhancedHandshake.instance()
                        .sendPayload(player, "capabilities/v1", capabilities));
            }
        }
        if (!this.hasDollProfile) saveDefaultConfig();
        FeatureCondition.register(namespace(), getName());
        manage(net.kaleidoscope.lib.recipe.CraftingPolicy.registerPack(this, namespace()));
        registerManagedParser(manage(new net.kaleidoscope.lib.fluid.FluidContainerParser(this, namespace())));
        int metricsId = bstatsPluginId();
        if (metricsId > 0) {
            if (getConfig().getBoolean("metrics.enabled", true)) {
                manage(KaleidoscopeMetrics.start(this, metricsId));
            } else {
                getLogger().info(LibLang.text("log.metrics_disabled"));
            }
        }
        KaleidoscopeUpdateChecker.ReleaseTarget updateTarget = updateCheckTarget();
        if (updateTarget != null) {
            manage(KaleidoscopeUpdateChecker.register(this, updateTarget));
        }
        getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.LOWEST)
            public void announceCapabilities(PlayerJoinEvent event) {
                // Must precede the ordinary join-time movement offers.
                if (capabilities != null) ClientEnhancedHandshake.instance()
                        .sendPayload(event.getPlayer(), "capabilities/v1", capabilities);
            }

            @EventHandler(priority = EventPriority.MONITOR)
            public void quit(PlayerQuitEvent event) {
                if (AddonPlugin.this.recipeGuide != null) {
                    AddonPlugin.this.recipeGuide.quit(event.getPlayer());
                }
                ItemDisplaySlots.forget(event.getPlayer().getUniqueId(), event.getPlayer());
            }

            @EventHandler(priority = EventPriority.MONITOR)
            public void close(InventoryCloseEvent event) {
                if (AddonPlugin.this.recipeGuide != null && event.getPlayer() instanceof Player player) {
                    AddonPlugin.this.recipeGuide.closed(player, event.getInventory());
                }
            }

            @EventHandler(priority = EventPriority.MONITOR)
            public void reload(CraftEngineReloadEvent event) {
                if (!event.isFirstReload()) AddonPlugin.this.reloadConfig();
                AddonPlugin.this.contentGeneration++;
                AddonPlugin.this.verifyBlockRegistry();
                GuiIcons.clearNameCache();
                CraftCatalog.invalidate();
            }
        }, this);

        if (registerWorkstationSystem()) {
            this.recipes = new RecipeBook(this);
            this.effectProfiles = new EffectProfiles(this, namespace(), legacySecondProfiles());
            registerManagedParser(this.recipes);
            registerManagedParser(this.effectProfiles);
            BlockBehaviors.register(Key.of(namespace() + ":workstation"),
                    (block, section) -> new WorkstationBehavior(block, this, section.getString("station", "")));
        }

        if (registerSourceLootSystem()) {
            this.lootEquipment = LootEquipment.acquire(this);
            this.acquiredLootEquipment = true;
            SourceLoot.register(namespace(), this::isEnabled, this.lootEquipment);
        }

        if (registerNativeItemUses()) {
            getServer().getPluginManager().registerEvents(
                    new NativeItemUses(namespace(), halfTimeSmokerBlastFuels()), this);
        }

        try (InputStream resource = getResource("knife.yml")) {
            if (resource != null) {
                this.knives = new KnifeSupport(this);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read knife profile", error);
        }

        if (this.dollsEnabled) {
            this.dolls = new DollContent(this, namespace());
            manage(net.kaleidoscope.lib.block.ClientShapes.instance().register(this, net.kaleidoscope.lib.doll.DollBehavior.class));
            registerShapeRestore(this.dolls::restoreShapes);
        }

        registerCommands();
    }

    protected void registerCommands() {
        String name = commandName();
        if (name == null || name.isBlank()) {
            return;
        }
        if (getPluginMeta() instanceof PluginDescriptionFile) {
            PluginCommand cmd = getCommand(name);
            if (cmd != null) {
                cmd.setTabCompleter(this);
            }
        } else {
            getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                    event.registrar().register(name, new BasicCommand() {
                        @Override
                        public void execute(CommandSourceStack source, String[] args) {
                            executeCommand(source.getSender(), name, args);
                        }

                        @Override
                        public Collection<String> suggest(CommandSourceStack source, String[] args) {
                            return completeCommand(source.getSender(), args.length == 0 ? new String[] {""} : args);
                        }
                    }));
        }
    }

    @Override
    public void onDisable() {
        Throwable failure = null;
        for (int i = this.managedResources.size() - 1; i >= 0; i--) {
            failure = closeQuietly(this.managedResources.get(i), failure);
        }
        this.managedResources.clear();
        this.sourceFoodProfiles = null;
        try {
            net.kaleidoscope.lib.scheduler.ClientTickService.unregisterAll(this);
        } catch (RuntimeException error) {
            failure = recordFailure(failure, error);
        }
        NativeShapeUnload unloadHook;
        synchronized (this.shapeRestores) {
            unloadHook = this.shapeUnload;
            this.shapeUnload = null;
            this.shapeRestores.clear();
        }
        failure = closeQuietly(unloadHook, failure);
        if (this.acquiredLootEquipment) {
            this.acquiredLootEquipment = false;
            this.lootEquipment = null;
            try {
                LootEquipment.release(this);
            } catch (Throwable error) {
                failure = recordFailure(failure, error);
            }
        } else {
            failure = closeQuietly(this.lootEquipment, failure);
            this.lootEquipment = null;
        }
        failure = closeQuietly(this.recipeGuide, failure);
        failure = closeQuietly(this.dolls, failure);
        failure = closeQuietly(this.knives, failure);
        try {
            DeferredItemReturns.close(this);
        } catch (Throwable error) {
            failure = recordFailure(failure, error);
        }
        try {
            retireManagedParsers();
        } catch (Throwable error) {
            failure = recordFailure(failure, error);
        }
        net.kaleidoscope.lib.block.CropRegistry.unregisterAll(this);
        IntegrationStatus.unregisterAll(this);
        EffectService.instance().unregisterAll(this);
        BlockHudService.instance().unregisterAll(this);
        ClientEnhancedHandshake.instance().unregisterCallbacks(this);
        ClientEnhancedHandshake.instance().stop(this);
        ConsumptionService.instance().unregisterAll(this);
        DamageArmorHooks.instance().unregisterAll(this);
        TreasureTargetRegistry.instance().unregisterAll(this);
        InstantSmeltingPolicy.instance().unregisterAll(this);
        RecipeHub.unregisterOwner(this);
        CraftCatalog.unregisterOwner(this);
        ItemDisplaySlots.close(this);
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error err) {
            throw err;
        }
        if (failure != null) {
            throw new IllegalStateException("Plugin disable failed", failure);
        }
    }

    private static Throwable closeQuietly(AutoCloseable resource, Throwable failure) {
        if (resource == null) {
            return failure;
        }
        try {
            resource.close();
            return failure;
        } catch (Throwable error) {
            return recordFailure(failure, error);
        }
    }

    private static Throwable recordFailure(Throwable existing, Throwable next) {
        if (existing == null) {
            return next;
        }
        existing.addSuppressed(next);
        return existing;
    }

    private void installPack() {
        Path root = getDataFolder().toPath().getParent()
                .resolve("CraftEngine/resources/" + namespace()).toAbsolutePath().normalize();
        Path workstationFile = root.resolve("configuration/recipe/workstations.yml");
        boolean hadWorkstationFile = Files.exists(workstationFile);
        try (InputStream source = getResource("pack.zip")) {
            if (source == null) {
                return;
            }
            try (ZipInputStream zip = new ZipInputStream(source)) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    Path target = root.resolve(entry.getName()).normalize();
                    if (!target.startsWith(root)) {
                        throw new IOException("Invalid content pack path");
                    }
                    if (entry.isDirectory() || skipBundledPackEntry(root, entry.getName())) {
                        continue;
                    }
                    Files.createDirectories(target.getParent());
                    if (!Files.exists(target)) {
                        Files.copy(zip, target);
                    }
                }
            }
            Path legacy = getDataFolder().toPath().resolve("recipes.yml");
            if (!hadWorkstationFile && Files.exists(legacy) && CeYaml.load(Files.readString(legacy)).isConfigurationSection("recipes")) {
                migrateLegacyRecipes(legacy, workstationFile);
            }
            Path compat = root.resolve("compat");
            if (getServer().getPluginManager().getPlugin("KaleidoscopeCookeryPlugin") != null
                    && Files.isDirectory(compat)) {
                Path installedCompat = root.resolve("configuration/compat");
                Files.createDirectories(installedCompat);
                try (Stream<Path> files = Files.list(compat)) {
                    List<Path> ymls = files.filter(Files::isRegularFile)
                            .filter(path -> path.getFileName().toString().endsWith(".yml"))
                            .sorted()
                            .toList();
                    for (Path file : ymls) {
                        Path installed = installedCompat.resolve(file.getFileName());
                        if (!Files.exists(installed)) {
                            Files.copy(file, installed);
                        }
                    }
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot install CraftEngine pack", error);
        }
    }

    private void migrateLegacyRecipes(Path legacy, Path workstationFile) throws IOException {
        try {
            YamlConfiguration old = CeYaml.load(Files.readString(legacy));
            ConfigurationSection entries = Objects.requireNonNull(old.getConfigurationSection("recipes"), "Legacy recipes section");
            YamlConfiguration converted = new YamlConfiguration();
            ConfigurationSection section = converted.createSection(namespace() + ":recipes");
            for (String id : entries.getKeys(false)) {
                ConfigurationSection sub = entries.getConfigurationSection(id);
                if (sub != null) {
                    section.set(id.contains(":") ? id : namespace() + ":" + id, sub.getValues(false));
                }
            }
            Path backup = legacy.resolveSibling("recipes.pre-ce-migration.yml");
            if (!Files.exists(backup)) {
                Files.copy(legacy, backup);
            }
            converted.save(workstationFile.toFile());
            getLogger().info("Migrated legacy recipes into CraftEngine configuration; preserved recipes.pre-ce-migration.yml.");
        } catch (Exception error) {
            Files.deleteIfExists(workstationFile);
            throw new IOException("Legacy recipes could not be migrated; original file preserved", error);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return executeCommand(sender, label, args);
    }

    protected boolean executeCommand(CommandSender sender, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(LibLang.text(sender, "cmd.usage", label));
            return true;
        }
        try {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "recipes" -> {
                    if (!canBrowseRecipes(sender)) {
                        sender.sendMessage(LibLang.text(sender, "cmd.no_recipe_perm"));
                        return true;
                    }
                    String station = args.length > 1 ? args[1] : "all";
                    if (sender instanceof Player player) {
                        if (RecipeHub.hasAddon(namespace())) {
                            openBrowser(player, station);
                            return true;
                        }
                        if (this.recipes != null && !this.recipes.all().isEmpty()) {
                            List<RecipeEntry> entries = new ArrayList<>();
                            for (StationRecipe recipe : this.recipes.all()) {
                                if ("all".equalsIgnoreCase(station) || recipe.station().equalsIgnoreCase(station)) {
                                    entries.add(RecipeEntry.fromStationRecipe(recipe));
                                }
                            }
                            RecipeHub.openStandaloneList(player, LibLang.text(player, "cmd.standalone_recipes", getName()), entries);
                            return true;
                        }
                    }
                    int page = args.length > 2 ? Math.max(1, Integer.parseInt(args[2])) : 1;
                    List<String> list = new ArrayList<>();
                    if (this.recipes != null) {
                        for (StationRecipe recipe : this.recipes.all()) {
                            if ("all".equals(station) || recipe.station().equals(station)) {
                                String ingredientsText = String.join(" + ",
                                        recipe.ingredients().stream().map(group -> String.join("/", group)).toList());
                                list.add(recipe.station() + ": " + ingredientsText + " → " + recipe.result() + " ×" + recipe.count());
                            }
                        }
                    }
                    list.addAll(additionalRecipeDescriptions(station));
                    sender.sendMessage(LibLang.text(sender, "cmd.recipes_page", station, page, Math.max(1, (list.size() + 5) / 6)));
                    list.stream().skip((long) (page - 1) * 6).limit(6).forEach(sender::sendMessage);
                }
                case "status" -> {
                    long items = CraftEngineItems.loadedItems().keySet().stream()
                            .filter(key -> key.namespace().equals(namespace())).count();
                    if (this.recipes != null) {
                        RecipeBook.Status status = this.recipes.status();
                        sender.sendMessage(LibLang.text(sender, "cmd.status_full", getName(), items, status.active(),
                                status.missing().size(), status.inactive().size()));
                        if (!status.missing().isEmpty()) sender.sendMessage(String.join(", ", status.missing()));
                        if (sender.hasPermission(namespace() + ".admin")) {
                            status.inactive().forEach((id, tags) -> sender.sendMessage(
                                    LibLang.text(sender, "cmd.status_missing_ingredients", id, String.join(", ", tags))));
                        }
                    } else {
                        sender.sendMessage(LibLang.text(sender, "cmd.status_basic", getName(), items));
                    }
                    if (this.effectProfiles != null && effects() != null) {
                        Set<String> full = effects().fullySupportedIds();
                        Set<String> partial = new HashSet<>(effects().supportedIds());
                        partial.removeAll(full);
                        Set<String> unsupported = this.effectProfiles.unimplemented(full, partial);
                        sender.sendMessage(LibLang.text(sender, "cmd.status_unsupported_effects", unsupported.size()));
                        if (!unsupported.isEmpty()) {
                            sender.sendMessage(String.join(", ", unsupported));
                        }
                    }
                    additionalStatus(sender);
                }
                case "reload" -> {
                    if (!admin(sender)) {
                        return true;
                    }
                    reloadConfig();
                    sender.sendMessage(LibLang.text(sender, "cmd.reload_done"));
                    if (this.hasDollProfile && getConfig().getBoolean("dolls.enabled", false) != this.dollsEnabled) {
                        sender.sendMessage(LibLang.text(sender, "cmd.reload_dolls_restart"));
                    }
                }
                case "give" -> {
                    if (!admin(sender)) {
                        return true;
                    }
                    if (args.length < 3) {
                        throw new IllegalArgumentException(LibLang.text(sender, "cmd.give_usage"));
                    }
                    Player target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        throw new IllegalArgumentException(LibLang.text(sender, "cmd.player_offline"));
                    }
                    String id = args[2].contains(":") ? args[2] : namespace() + ":" + args[2];
                    int count = args.length > 3 ? Integer.parseInt(args[3]) : 1;
                    if (count < 1 || count > 64) {
                        throw new IllegalArgumentException(LibLang.text(sender, "cmd.give_count_range"));
                    }
                    SafeScheduler.runEntity(this, target, () -> {
                        ItemStack item = Items.create(id, count);
                        if (item == null) {
                            target.sendMessage(LibLang.text(target, "cmd.item_unregistered", id));
                        } else {
                            Items.give(target, item);
                        }
                    });
                    sender.sendMessage(LibLang.text(sender, "cmd.give_submitted", id, count));
                }
                default -> sender.sendMessage(LibLang.text(sender, "cmd.unknown_subcommand"));
            }
        } catch (IllegalArgumentException error) {
            sender.sendMessage(error.getMessage());
        }
        return true;
    }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission(namespace() + ".admin")) {
            return true;
        }
        sender.sendMessage(LibLang.text(sender, "cmd.no_admin_perm"));
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return completeCommand(sender, args);
    }

    protected List<String> completeCommand(CommandSender sender, String[] args) {
        if (args.length == 1) {
            Stream<String> subs = canBrowseRecipes(sender)
                    ? Stream.of("recipes", "status", "give", "reload")
                    : Stream.of("status", "give", "reload");
            return subs.filter(s -> s.startsWith(args[0])).toList();
        }
        if (args.length == 2 && "recipes".equals(args[0])) {
            if (!canBrowseRecipes(sender)) {
                return List.of();
            }
            return stationSuggestions(args[1]);
        }
        if (args.length == 2 && "give".equals(args[0])) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.startsWith(args[1])).toList();
        }
        if (args.length == 3 && "give".equals(args[0])) {
            return CraftEngineItems.loadedItems().keySet().stream()
                    .filter(key -> key.namespace().equals(namespace()))
                    .map(Key::asString)
                    .filter(id -> id.startsWith(args[2]))
                    .sorted()
                    .toList();
        }
        return List.of();
    }
}
