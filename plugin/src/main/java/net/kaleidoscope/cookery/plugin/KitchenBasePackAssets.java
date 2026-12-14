package net.kaleidoscope.cookery.plugin;

import ict.minesunshineone.cookery.util.CookeryPackRoot;
import java.nio.file.Path;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import org.bukkit.plugin.java.JavaPlugin;

final class KitchenBasePackAssets {
    private KitchenBasePackAssets() { }

    static void install(JavaPlugin plugin) {
        try {
            Path resources = plugin.getDataFolder().toPath().getParent().resolve("CraftEngine/resources").toAbsolutePath().normalize();
            Path target = CookeryPackRoot.installationRoot(resources, false);
            boolean terrain = plugin.getConfig().getBoolean("rendering.steamer-terrain", false);
            var conflicts = ContentInstaller.install(plugin.getResource("kitchen-base-pack.zip"), target, false,
                    terrain ? SteamerRenderProfile::terrain : ContentInstaller.EntryFilter.ALL);
            if (conflicts.contains("configuration/appliance/steamer.yml")) {
                plugin.getLogger().warning("Preserved local steamer.yml; compare steamer.yml.new before switching rendering profiles.");
            }
        } catch (Exception error) {
            throw new IllegalStateException("Cannot install kitchen base CraftEngine pack", error);
        }
    }
}
