package net.kaleidoscope.lib.plugin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.kaleidoscope.lib.util.AtomicFiles;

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

    @FunctionalInterface
    public interface EntryFilter {
        EntryFilter ALL = (name, bytes) -> bytes;

        /** Transform bundled defaults only. Null explicitly retires an unmodified managed file. */
        byte[] apply(String name, byte[] bytes) throws IOException;
    }

    public static void install(InputStream input, Path root) throws IOException {
        install(input, root, false);
    }

    public static void install(InputStream input, Path root, boolean kitchen) throws IOException {
        install(input, root, kitchen, EntryFilter.ALL);
    }

    /** Returns paths where local edits prevented an update or explicit retirement. */
    public static Set<String> install(InputStream input, Path root, boolean kitchen, EntryFilter filter) throws IOException {
        return install(input, root, kitchen, filter, new Properties());
    }

    // Optional byte-exact stock fingerprints are supplied by the owning plugin, never by the
    // live CE directory. They allow standalone packs predating the managed index to upgrade.
    public static Set<String> install(InputStream input, Path root, boolean kitchen, EntryFilter filter,
                                      Properties stockHashes) throws IOException {
        Set<String> conflicts = new HashSet<>();
        Set<String> omitted = new HashSet<>();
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
        Properties original = (Properties) previous.clone();
        String compatibility = "configuration/compat/cookery.yml";
        if (!kitchen && previous.containsKey(compatibility)) {
            Path target = normalizedRoot.resolve(compatibility);
            if (Files.exists(target)) {
                checkedPath(normalizedRoot, index, compatibility);
                Path backup = checkedPath(normalizedRoot, index, "compat");
                Files.createDirectories(backup);
                Path saved = Files.createTempFile(backup, "cookery-disabled-", ".yml");
                Files.copy(target, saved, StandardCopyOption.REPLACE_EXISTING);
                Files.delete(target);
            }
            previous.remove(compatibility);
        }
        boolean configurationFound = false;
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
                configurationFound |= name.startsWith("configuration/");
                byte[] bytes = filter.apply(name, zip.readAllBytes());
                if (KITCHEN_VARIANTS.containsKey(name)) {
                    variants.put(name, bytes);
                    continue;
                }
                if (KITCHEN_VARIANTS.containsValue(name)) {
                    variants.put(name, bytes);
                }
                if (bytes == null) {
                    omitted.add(name);
                } else if (!installFile(normalizedRoot, index, previous, current, name, bytes, stockHashes.getProperty(name))) {
                    conflicts.add(name);
                }
            }
        }
        for (Map.Entry<String, String> pair : KITCHEN_VARIANTS.entrySet()) {
            if (variants.containsKey(pair.getKey())) {
                byte[] content = kitchen
                        ? variants.getOrDefault(pair.getValue(), variants.get(pair.getKey()))
                        : variants.get(pair.getKey());
                if (content == null) {
                    omitted.add(pair.getKey());
                } else if (!installFile(normalizedRoot, index, previous, current, pair.getKey(), content, stockHashes.getProperty(pair.getKey()))) {
                    conflicts.add(pair.getKey());
                }
            }
        }
        if (!configurationFound) {
            throw new IOException("Embedded content pack contains no configuration");
        }
        // A slim archive omits textures. Only retire assets explicitly excluded from this archive.
        for (String name : omitted) {
            if (!previous.containsKey(name) && Files.exists(checkedPath(normalizedRoot, index, name))) {
                conflicts.add(name);
            }
        }
        for (String name : previous.stringPropertyNames()) {
            if (current.containsKey(name)) continue;
            boolean configuration = name.startsWith("configuration/") && (name.endsWith(".yml") || name.endsWith(".yaml"))
                    && !name.equals("configuration/font/generated_item_icons.yml");
            if (configuration || omitted.contains(name)) {
                Path target = checkedPath(normalizedRoot, index, name);
                if (!Files.exists(target)) continue;
                if (Files.isRegularFile(target) && hash(Files.readAllBytes(target)).equals(previous.getProperty(name))) {
                    Path backup = checkedPath(normalizedRoot, index, ".retired/" + name + "." + previous.getProperty(name) + ".bak");
                    Files.createDirectories(backup.getParent());
                    AtomicFiles.moveReplace(target, backup);
                    continue;
                }
                if (omitted.contains(name)) conflicts.add(name);
            }
            current.setProperty(name, previous.getProperty(name));
        }
        writeIndex(index, original, current);
        return conflicts;
    }

    /** Apply the same conflict rules to defaults computed after the pack is installed. */
    public static void installGenerated(Path root, String name, byte[] bytes) throws IOException {
        Path normalized = root.toAbsolutePath().normalize();
        Path index = normalized.resolve(".kaleidoscope-managed.properties");
        Properties previous = new Properties();
        if (Files.exists(index)) {
            try (InputStream stream = Files.newInputStream(index)) { previous.load(stream); }
        }
        Properties current = (Properties) previous.clone();
        installFile(normalized, index, previous, current, name, bytes, null);
        writeIndex(index, previous, current);
    }

    private static void writeIndex(Path index, Properties previous, Properties current) throws IOException {
        if (!Files.exists(index) || !current.equals(previous)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            current.store(output, "Managed CE defaults; user changes are retained");
            replace(index, output.toByteArray());
        }
    }

    private static Path checkedPath(Path root, Path index, String name) throws IOException {
        Path target = root.resolve(name).normalize();
        if (!target.startsWith(root) || target.equals(index) || name.contains("\\")
                || !root.relativize(target).toString().replace('\\', '/').equals(name)) {
            throw new IOException("Unsafe content pack entry: " + name);
        }
        for (Path cursor = target; cursor != null && cursor.startsWith(root); cursor = cursor.getParent()) {
            if (Files.isSymbolicLink(cursor)) {
                throw new IOException("Symbolic link in content pack destination: " + cursor);
            }
        }
        return target;
    }

    private static boolean installFile(Path root, Path index, Properties previous, Properties current,
                                       String name, byte[] bytes, String stockHashes) throws IOException {
        Path target = checkedPath(root, index, name);
        String nextHash = hash(bytes);
        String oldHash = previous.getProperty(name);
        if (!Files.exists(target)) {
            replace(target, bytes);
            current.setProperty(name, nextHash);
            return true;
        }
        String diskHash = hash(Files.readAllBytes(target));
        if (diskHash.equals(nextHash)) {
            current.setProperty(name, nextHash);
            return true;
        }
        if (diskHash.equals(oldHash) || (stockHashes != null && java.util.Arrays.asList(stockHashes.split(",")).contains(diskHash))) {
            replace(target, bytes);
            current.setProperty(name, nextHash);
            return true;
        }
        if (oldHash != null) {
            current.setProperty(name, oldHash);
            if (oldHash.equals(nextHash)) {
                return true;
            }
        }
        Path candidate = checkedPath(root, index, name + ".new");
        if (!Files.exists(candidate) || !hash(Files.readAllBytes(candidate)).equals(nextHash)) {
            replace(candidate, bytes);
        }
        return false;
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static void replace(Path target, byte[] bytes) throws IOException {
        AtomicFiles.writeAtomic(target, bytes);
    }
}
