package ict.minesunshineone.cookery.effect;

import java.nio.file.Path;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import org.bukkit.plugin.java.JavaPlugin;

final class KitchenEffectAssets {
    private KitchenEffectAssets() { }

    static void install(JavaPlugin plugin) {
        try {
            Path resources = plugin.getDataFolder().toPath().getParent().resolve("CraftEngine/resources").toAbsolutePath().normalize();
            Path target = resources.resolve("kaleidoscopecookery_effects");
            ContentInstaller.install(plugin.getResource("kitchen-effects-pack.zip"), target);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot install kitchen effect resources", error);
        }
    }
}
