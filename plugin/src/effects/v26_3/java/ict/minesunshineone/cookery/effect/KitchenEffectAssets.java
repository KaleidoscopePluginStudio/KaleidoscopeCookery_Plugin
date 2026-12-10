package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.addons.plugin.ContentInstaller;
import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.*;
import java.util.List;
import java.util.Arrays;
import java.security.MessageDigest;
import java.util.HexFormat;

final class KitchenEffectAssets {
    private KitchenEffectAssets() { }
    static void install(JavaPlugin plugin) {
        try {
            Path resources = plugin.getDataFolder().toPath().getParent().resolve("CraftEngine/resources").toAbsolutePath().normalize();
            Path target = resources.resolve("kaleidoscopecookery_effects"), legacy = resources.resolve("kaleidoscope_chinesefood");
            for (String file : List.of("configuration/sound/kitchen_effects.yml", "configuration/lang/kitchen_effects.yml",
                    "resourcepack/assets/kaleidoscopecookery/sounds/entity/fart/fart_0.ogg", "resourcepack/assets/kaleidoscopecookery/sounds/entity/fart/fart_1.ogg",
                    "resourcepack/assets/kaleidoscopecookery/sounds/entity/fart/fart_2.ogg")) {
                Path old = legacy.resolve(file), next = target.resolve(file);
                for (Path path : List.of(old, next)) for (Path cursor = path; cursor != null && cursor.startsWith(resources); cursor = cursor.getParent())
                    if (Files.isSymbolicLink(cursor)) throw new IllegalStateException("Symbolic link in effect content migration: " + cursor);
                if (!Files.isRegularFile(old)) continue;
                byte[] content = Files.readAllBytes(old);
                if (!Files.exists(next)) { Files.createDirectories(next.getParent()); Files.write(next, content, StandardOpenOption.CREATE_NEW); }
                else if (!Arrays.equals(content, Files.readAllBytes(next))) {
                    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
                    Path backup = plugin.getDataFolder().toPath().resolve("legacy-effects-content").resolve(hash + "-" + old.getFileName());
                    if (Files.isSymbolicLink(backup) || Files.isSymbolicLink(backup.getParent())) throw new IllegalStateException("Symbolic link in effect content backup");
                    Files.createDirectories(backup.getParent());
                    if (!Files.exists(backup)) Files.write(backup, content, StandardOpenOption.CREATE_NEW);
                    if (!Arrays.equals(content, Files.readAllBytes(backup))) throw new IllegalStateException("Effect backup conflict: " + backup);
                }
                Files.delete(old);
            }
            ContentInstaller.install(plugin.getResource("kitchen-effects-pack.zip"), target);
        } catch (Exception error) { throw new IllegalStateException("Cannot install kitchen effect resources", error); }
    }
}
