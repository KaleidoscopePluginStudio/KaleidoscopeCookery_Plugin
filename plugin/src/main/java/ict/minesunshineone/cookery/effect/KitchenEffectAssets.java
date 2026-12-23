package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.cookery.util.CookeryPackRoot;
import java.nio.file.Path;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import net.kaleidoscope.lib.plugin.CropRendering;
import org.bukkit.plugin.java.JavaPlugin;

final class KitchenEffectAssets {
    private KitchenEffectAssets() { }

    static void install(JavaPlugin plugin) {
        try {
            Path resources = plugin.getDataFolder().toPath().getParent().resolve("CraftEngine/resources").toAbsolutePath().normalize();
            Path target = CookeryPackRoot.installationRoot(resources, true);
            var stock = new java.util.Properties();
            try (var known = plugin.getResource("effect-defaults.properties")) {
                if (known != null) stock.load(known);
            }
            var conflicts = ContentInstaller.install(plugin.getResource("kitchen-effects-pack.zip"), target,
                    false, CropRendering.wrap(plugin, ContentInstaller.EntryFilter.ALL), stock);
            for (String name : conflicts) if (CropRendering.usesCarrier() && name.startsWith("configuration/block/")) {
                plugin.getLogger().warning("Preserved customized block file; compare " + name + ".new");
            }
            for (String name : stock.stringPropertyNames()) if (conflicts.contains(name)) {
                plugin.getLogger().warning("保留自定义配方，请按需合并：" + name + ".new");
            }
        } catch (Exception error) {
            throw new IllegalStateException("Cannot install kitchen effect resources", error);
        }
    }
}
