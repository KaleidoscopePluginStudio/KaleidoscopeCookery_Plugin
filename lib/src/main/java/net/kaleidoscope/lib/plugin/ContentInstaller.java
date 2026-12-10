package net.kaleidoscope.lib.plugin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Installs and upgrades managed CraftEngine pack defaults while preserving local administrator edits
 * (conflicting updates are written beside user-modified files with a `.new` suffix).
 */
public final class ContentInstaller {
    private static final Map<String, String> KITCHEN_VARIANTS = Map.of(
            "configuration/item/items.yml", "compat/kitchen-items.yml",
            "configuration/recipe/crafting.yml", "compat/kitchen-crafting.yml",
            "configuration/block/kitchen_blocks.yml", "compat/kitchen-blocks.yml",
            "configuration/block/tea_blocks.yml", "compat/tea-blocks.yml",
            "configuration/block/dish_blocks.yml", "compat/dish-blocks.yml"
    );

    private ContentInstaller() { }

    public static void install(InputStream input, Path root) throws IOException {
        install(input, root, false);
    }

    public static void install(InputStream input, Path root, boolean kitchen) throws IOException {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Files.createDirectories(normalizedRoot);
        Path index = normalizedRoot.resolve(".kaleidoscope-managed.properties");
        Path legacyIndex = normalizedRoot.resolve(".binary-addon-managed.properties");
        Properties previous = new Properties();
        Properties current = new Properties();
        Path readIndex = Files.exists(index) ? index : (Files.exists(legacyIndex) ? legacyIndex : null);
        if (readIndex != null) {
            try (InputStream stream = Files.newInputStream(readIndex)) {
                previous.load(stream);
            }
        }
        String compatibility = "configuration/compat/cookery.yml";
        if (!kitchen && previous.containsKey(compatibility)) {
            Path target = normalizedRoot.resolve(compatibility);
            if (Files.exists(target)) {
                if (Files.isSymbolicLink(target) || Files.isSymbolicLink(target.getParent())) {
                    throw new IOException("Symbolic link in kitchen compatibility destination");
                }
                Path backup = normalizedRoot.resolve("compat");
                Files.createDirectories(backup);
                Path saved = Files.createTempFile(backup, "cookery-disabled-", ".yml");
                Files.copy(target, saved, StandardCopyOption.REPLACE_EXISTING);
                Files.delete(target);
            }
            previous.remove(compatibility);
        }
        Map<String, byte[]> variants = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(Objects.requireNonNull(input, "Embedded content pack"))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = kitchen && "compat/cookery.yml".equals(entry.getName())
                        ? compatibility
                        : entry.getName();
                byte[] bytes = zip.readAllBytes();
                if (KITCHEN_VARIANTS.containsKey(name)) {
                    variants.put(name, bytes);
                    continue;
                }
                if (KITCHEN_VARIANTS.containsValue(name)) {
                    variants.put(name, bytes);
                }
                installFile(normalizedRoot, index, previous, current, name, bytes);
            }
        }
        for (Map.Entry<String, String> pair : KITCHEN_VARIANTS.entrySet()) {
            if (variants.containsKey(pair.getKey())) {
                byte[] content = kitchen
                        ? variants.getOrDefault(pair.getValue(), variants.get(pair.getKey()))
                        : variants.get(pair.getKey());
                installFile(normalizedRoot, index, previous, current, pair.getKey(), content);
            }
        }
        previous.forEach(current::putIfAbsent);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        current.store(output, "Managed CE defaults; user changes are retained");
        replace(index, output.toByteArray());
    }

    private static void installFile(Path root, Path index, Properties previous, Properties current,
                                    String name, byte[] bytes) throws IOException {
        Path target = root.resolve(name).normalize();
        if (!target.startsWith(root) || target.equals(index)) {
            throw new IOException("Unsafe content pack entry: " + name);
        }
        for (Path cursor = target; cursor != null && cursor.startsWith(root); cursor = cursor.getParent()) {
            if (Files.isSymbolicLink(cursor)) {
                throw new IOException("Symbolic link in content pack destination: " + cursor);
            }
        }
        String nextHash = hash(bytes);
        String oldHash = previous.getProperty(name);
        if (!Files.exists(target)
                || hash(Files.readAllBytes(target)).equals(nextHash)
                || (oldHash != null && hash(Files.readAllBytes(target)).equals(oldHash))) {
            replace(target, bytes);
            current.setProperty(name, nextHash);
        } else {
            replace(target.resolveSibling(target.getFileName() + ".new"), bytes);
            if (oldHash != null) {
                current.setProperty(name, oldHash);
            }
        }
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static void replace(Path target, byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".addon-", ".tmp");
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
