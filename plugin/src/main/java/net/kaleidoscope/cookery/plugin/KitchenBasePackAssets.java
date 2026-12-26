package net.kaleidoscope.cookery.plugin;

import ict.minesunshineone.cookery.util.CookeryPackRoot;
import java.nio.file.Path;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import net.kaleidoscope.lib.plugin.CropRendering;
import org.bukkit.plugin.java.JavaPlugin;

final class KitchenBasePackAssets {
    private KitchenBasePackAssets() { }

    static void install(JavaPlugin plugin) {
        try {
            Path resources = plugin.getDataFolder().toPath().getParent().resolve("CraftEngine/resources").toAbsolutePath().normalize();
            Path target = CookeryPackRoot.installationRoot(resources, false);
            CropRendering.prepare(plugin);
            boolean terrain = plugin.getConfig().getBoolean("rendering.steamer-terrain", false);
            var stock = ContentInstaller.stockHashes(plugin.getResource("base-defaults.properties"));
            var conflicts = ContentInstaller.install(plugin.getResource("kitchen-base-pack.zip"), target, false,
                    CropRendering.wrap(plugin, terrain ? SteamerRenderProfile::terrain : ContentInstaller.EntryFilter.ALL), stock);
            for (String name : conflicts) if (stock.containsKey(name) || name.startsWith("configuration/crop/")
                    || CropRendering.usesCarrier() && name.startsWith("configuration/")) {
                plugin.getLogger().warning("Preserved customized pack file; compare " + name + ".new");
            }
            if (conflicts.contains("configuration/appliance/steamer.yml")) {
                plugin.getLogger().warning("Preserved local steamer.yml; compare steamer.yml.new before switching rendering profiles.");
            }
        } catch (Exception error) {
            throw new IllegalStateException("Cannot install kitchen base CraftEngine pack", error);
        }
    }
}
