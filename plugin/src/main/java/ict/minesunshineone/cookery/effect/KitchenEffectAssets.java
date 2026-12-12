package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.cookery.util.CookeryPackRoot;
import java.nio.file.Path;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import org.bukkit.plugin.java.JavaPlugin;

final class KitchenEffectAssets {
    private KitchenEffectAssets() { }

    static void install(JavaPlugin plugin) {
        try {
            Path resources = plugin.getDataFolder().toPath().getParent().resolve("CraftEngine/resources").toAbsolutePath().normalize();
            Path target = CookeryPackRoot.installationRoot(resources, true);
            ContentInstaller.install(plugin.getResource("kitchen-effects-pack.zip"), target);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot install kitchen effect resources", error);
        }
    }
}
