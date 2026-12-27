package net.kaleidoscope.cookery.plugin;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import net.kaleidoscope.cookery.item.ItemNames;
import net.kaleidoscope.cookery.ui.RecipeMenuConfig;
import net.kaleidoscope.cookery.util.ConsoleMessages;
import net.kaleidoscope.lib.plugin.CropRendering;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.block.BukkitBlockManager;
import net.momirealms.craftengine.core.block.AutoStateGroups;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class CraftEngineRegistryCheckListener implements Listener {
    private static final List<ExpectedBlock> EXPECTED_BLOCKS = List.of(
            block("kaleidoscopecookery:chopping_board", "kaleidoscopecookery/configuration/appliance/chopping_board.yml"),
            block("kaleidoscopecookery:enamel_basin", "kaleidoscopecookery/configuration/appliance/enamel_basin.yml"),
            block("kaleidoscopecookery:kitchenware_racks", "kaleidoscopecookery/configuration/appliance/kitchenware_racks.yml"),
            block("kaleidoscopecookery:pot", "kaleidoscopecookery/configuration/appliance/pot.yml"),
            block("kaleidoscopecookery:shawarma_spit", "kaleidoscopecookery/configuration/appliance/shawarma_spit.yml"),
            block("kaleidoscopecookery:steamer", "kaleidoscopecookery/configuration/appliance/steamer.yml"),
            block("kaleidoscopecookery:stockpot", "kaleidoscopecookery/configuration/appliance/stockpot.yml"),
            block("kaleidoscopecookery:stove", "kaleidoscopecookery/configuration/appliance/stove.yml"),
            block("kaleidoscopecookery:fruit_basket", "kaleidoscopecookery/configuration/furniture/fruit_basket.yml"),
            block("kaleidoscopecookery:teapot", "kaleidoscopecookery/configuration/furniture/teapot.yml"),
            block("kaleidoscopecookery:teacup_coaster", "kaleidoscopecookery/configuration/furniture/teapot.yml")
    );

    private final KaleidoscopeCookeryPlugin plugin;

    public CraftEngineRegistryCheckListener(KaleidoscopeCookeryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onResourceReload(ServerResourcesReloadedEvent event) {
        RecipeHub.invalidateRecipes();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCraftEngineReload(CraftEngineReloadEvent event) {
        RecipeHub.invalidateRecipes();
        plugin.reloadConfig();
        // 物品显示名跟着配置走 重载后必须重算
        ItemNames.clearCache();
        if (!event.isFirstReload()) net.kaleidoscope.cookery.item.ItemIcons.reload();
        GuiIcons.clearNameCache();
        RecipeMenuConfig.load();
        plugin.reloadAdvancements();
        checkLoadedBlocks(event.isFirstReload());
        net.kaleidoscope.lib.block.MiningFeedback.install(plugin, net.kaleidoscope.cookery.item.ItemKeys.NAMESPACE);
        net.kaleidoscope.lib.recipe.GameplaySettings.completeCatalog();
    }

    private void checkLoadedBlocks(boolean firstReload) {
        Map<Key, ?> loadedBlocks = CraftEngineBlocks.loadedBlocks();
        List<ExpectedBlock> missing = new ArrayList<>();
        for (ExpectedBlock expected : EXPECTED_BLOCKS) {
            if (!loadedBlocks.containsKey(expected.key())) {
                missing.add(expected);
            }
        }

        String phase = ConsoleMessages.t(firstReload
                ? "craftengine.registry.phase.first"
                : "craftengine.registry.phase.reload");
        if (missing.isEmpty()) {
            plugin.getLogger().info(ConsoleMessages.t("craftengine.registry.blocks.ok",
                    phase, EXPECTED_BLOCKS.size(), EXPECTED_BLOCKS.size()));
            if (firstReload && !CropRendering.constrainedPools().isEmpty()) reportInactiveCarriers();
            return;
        }

        plugin.getLogger().severe(ConsoleMessages.t("craftengine.registry.blocks.missing",
                phase, missing.size(), EXPECTED_BLOCKS.size()));
        for (ExpectedBlock expected : missing) {
            plugin.getLogger().severe(ConsoleMessages.t("craftengine.registry.blocks.missing.item",
                    expected.key().asString(), expected.configPath()));
        }
        plugin.getLogger().severe(ConsoleMessages.t("craftengine.registry.blocks.hint"));
    }

    // Only CE knows which cached assignments survived actual pack loading. Never modify its caches here.
    private void reportInactiveCarriers() {
        try {
            var manager = BukkitBlockManager.instance();
            var cached = manager.visualBlockStateAllocator().cachedBlockStates().values();
            var unused = new TreeMap<String, Long>();
            for (String pool : CropRendering.constrainedPools()) {
                var group = AutoStateGroups.byId(Key.ce(pool));
                if (group == null) continue;
                long count = cached.stream().distinct().filter(group::test)
                        .filter(state -> manager.appearanceToRealStates(state.registryId()).isEmpty()).count();
                if (count > 0) unused.put(pool, count);
            }
            if (!unused.isEmpty()) plugin.getLogger().info(ConsoleMessages.t("craftengine.crop.inactive", unused));
        } catch (RuntimeException | LinkageError unavailable) {
            plugin.getLogger().log(java.util.logging.Level.FINE, "CE visual cache diagnostics unavailable", unavailable);
        }
    }

    private static ExpectedBlock block(String id, String configPath) {
        return new ExpectedBlock(Key.of(id), configPath);
    }

    private record ExpectedBlock(Key key, String configPath) {
    }
}
