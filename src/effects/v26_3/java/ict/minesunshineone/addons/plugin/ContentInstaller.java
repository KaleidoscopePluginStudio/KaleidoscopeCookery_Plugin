package ict.minesunshineone.addons.plugin;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Upgrade managed defaults without overwriting local edits; unresolved upgrades are left beside them. */
public final class ContentInstaller {
    private static final Map<String,String> KITCHEN_VARIANTS = Map.of(
            "configuration/item/items.yml", "compat/kitchen-items.yml",
            "configuration/recipe/crafting.yml", "compat/kitchen-crafting.yml",
            "configuration/block/kitchen_blocks.yml", "compat/kitchen-blocks.yml",
            "configuration/block/tea_blocks.yml", "compat/tea-blocks.yml",
            "configuration/block/dish_blocks.yml", "compat/dish-blocks.yml");
    private ContentInstaller() { }
    public static void install(InputStream input, Path root) throws IOException {
        install(input, root, false);
    }
    public static void install(InputStream input, Path root, boolean kitchen) throws IOException {
        root = root.toAbsolutePath().normalize(); Files.createDirectories(root);
        Path index = root.resolve(".binary-addon-managed.properties");
        Properties previous = new Properties(), current = new Properties();
        if (Files.exists(index)) try (var stream = Files.newInputStream(index)) { previous.load(stream); }
        String compatibility = "configuration/compat/cookery.yml";
        if (!kitchen && previous.containsKey(compatibility)) {
            Path target = root.resolve(compatibility);
            if (Files.exists(target)) {
                if (Files.isSymbolicLink(target) || Files.isSymbolicLink(target.getParent())) throw new IOException("Symbolic link in kitchen compatibility destination");
                Path backup = root.resolve("compat"); Files.createDirectories(backup);
                Path saved = Files.createTempFile(backup, "cookery-disabled-", ".yml");
                Files.copy(target, saved, StandardCopyOption.REPLACE_EXISTING); Files.delete(target);
            }
            previous.remove(compatibility);
        }
        Map<String,byte[]> variants = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(Objects.requireNonNull(input, "Embedded content pack"))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = kitchen && entry.getName().equals("compat/cookery.yml") ? "configuration/compat/cookery.yml" : entry.getName();
                byte[] bytes = zip.readAllBytes();
                if (KITCHEN_VARIANTS.containsKey(name)) { variants.put(name, bytes); continue; }
                if (KITCHEN_VARIANTS.containsValue(name)) variants.put(name, bytes);
                installFile(root, index, previous, current, name, bytes);
            }
        }
        // Keep IDs and installed paths stable when dependency availability changes; do not duplicate definitions.
        for (var pair : KITCHEN_VARIANTS.entrySet()) if (variants.containsKey(pair.getKey()))
            installFile(root, index, previous, current, pair.getKey(), kitchen ? variants.getOrDefault(pair.getValue(), variants.get(pair.getKey())) : variants.get(pair.getKey()));
        // Removed upstream files stay on disk until an explicit migration handles their persisted users.
        previous.forEach(current::putIfAbsent);
        var output = new ByteArrayOutputStream(); current.store(output, "Managed CE defaults; user changes are retained"); replace(index, output.toByteArray());
    }
    private static void installFile(Path root, Path index, Properties previous, Properties current, String name, byte[] bytes) throws IOException {
        Path target = root.resolve(name).normalize();
        if (!target.startsWith(root) || target.equals(index)) throw new IOException("Unsafe content pack entry: " + name);
        for (Path cursor = target; cursor != null && cursor.startsWith(root); cursor = cursor.getParent())
            if (Files.isSymbolicLink(cursor)) throw new IOException("Symbolic link in content pack destination: " + cursor);
        String nextHash = hash(bytes), oldHash = previous.getProperty(name);
        if (!Files.exists(target) || hash(Files.readAllBytes(target)).equals(nextHash)
                || oldHash != null && hash(Files.readAllBytes(target)).equals(oldHash)) {
            replace(target, bytes); current.setProperty(name, nextHash);
        } else {
            replace(target.resolveSibling(target.getFileName() + ".new"), bytes);
            if (oldHash != null) current.setProperty(name, oldHash);
        }
    }
    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static void replace(Path target, byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent()); Path temporary = Files.createTempFile(target.getParent(), ".addon-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }
}
