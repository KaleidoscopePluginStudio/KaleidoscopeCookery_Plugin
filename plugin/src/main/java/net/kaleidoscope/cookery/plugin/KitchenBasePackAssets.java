package net.kaleidoscope.cookery.plugin;

import java.nio.file.Path;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import org.bukkit.plugin.java.JavaPlugin;

final class KitchenBasePackAssets {
    private KitchenBasePackAssets() { }

    static void install(JavaPlugin plugin) {
        try {
            Path resources = plugin.getDataFolder().toPath().getParent().resolve("CraftEngine/resources").toAbsolutePath().normalize();
            Path target = resources.resolve("kaleidoscopecookery");
            ContentInstaller.install(plugin.getResource("kitchen-base-pack.zip"), target);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot install kitchen base CraftEngine pack", error);
        }
    }
}
