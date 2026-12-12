package net.kaleidoscope.lib.effect;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import org.bukkit.plugin.Plugin;

/**
 * Installs the shared CraftEngine resource pack ({@code kaleidoscope_hud}) that replaces the
 * unused white BossBar background/progress sprites with transparent 182x5 PNGs so {@link EffectHud}
 * renders clean floating effect icons, localized names, and durations without a visible bar frame
 * on both Java (1.21.1-26.3) and Bedrock (via CraftEngine BedrockBossBars).
 */
public final class EffectHudAssets {
    private static final String PACK_DIR = "kaleidoscope_hud";
    private static final String PNG_RESOURCE = "/net/kaleidoscope/lib/effect/transparent_boss_bar.png";
    private static final byte[] PACK_YML = (
            "namespace: kaleidoscope_hud\n"
            + "version: 1.0.0\n"
            + "author: Kaleidoscope\n"
            + "description: Transparent white BossBar sprites for Kaleidoscope status effect HUDs\n"
    ).getBytes(StandardCharsets.UTF_8);

    private EffectHudAssets() { }

    public static void install(Plugin plugin) {
        if (plugin == null) {
            return;
        }
        Path pluginsDir = plugin.getDataFolder().toPath().getParent();
        if (pluginsDir == null) {
            return;
        }
        Path root = pluginsDir.resolve("CraftEngine/resources/" + PACK_DIR).toAbsolutePath().normalize();
        try {
            installTo(root);
        } catch (IOException error) {
            plugin.getLogger().log(Level.WARNING, "Cannot install shared kaleidoscope_hud BossBar pack", error);
        }
    }

    static void installTo(Path root) throws IOException {
        Path normalized = root.toAbsolutePath().normalize();
        byte[] png = loadTransparentBarPng();
        writeIfAbsent(normalized, normalized.resolve("pack.yml"), PACK_YML);
        Path sprites = normalized.resolve("resourcepack/assets/minecraft/textures/gui/sprites/boss_bar");
        writeIfAbsent(normalized, sprites.resolve("white_background.png"), png);
        writeIfAbsent(normalized, sprites.resolve("white_progress.png"), png);
    }

    static byte[] loadTransparentBarPng() throws IOException {
        try (InputStream stream = EffectHudAssets.class.getResourceAsStream(PNG_RESOURCE)) {
            if (stream == null) {
                throw new IOException("Missing bundled BossBar sprite resource: " + PNG_RESOURCE);
            }
            return stream.readAllBytes();
        }
    }

    private static void writeIfAbsent(Path root, Path target, byte[] bytes) throws IOException {
        if (!target.startsWith(root)) {
            throw new IOException("Unsafe target path: " + target);
        }
        if (Files.exists(target)) {
            return;
        }
        for (Path cursor = target; cursor != null && cursor.startsWith(root); cursor = cursor.getParent()) {
            if (Files.isSymbolicLink(cursor)) {
                throw new IOException("Symbolic link in HUD pack destination: " + cursor);
            }
        }
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".kaleido-hud-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
