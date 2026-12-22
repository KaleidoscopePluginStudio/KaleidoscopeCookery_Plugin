package net.kaleidoscope.lib.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** A single startup snapshot shared by datapack discovery, tool hooks and addon mechanics. */
public final class EnchantmentSettings {
    private static final String FILE = "enchantments.yml";
    private static final String HEADER = "# 每行一个森罗附魔 ID。false 停用获取和效果，不删除已有附魔。完整重启生效。\n"
            + "# 总开关位于 config.yml 的 features.custom-enchantments；此文件只追加新 ID。\n";
    private static final Set<String> discovered = new TreeSet<>();
    private static volatile Snapshot current = new Snapshot(true, Set.of());

    private EnchantmentSettings() { }

    private record Snapshot(boolean enabled, Set<String> disabled) { }

    public static synchronized void load(Path directory, Consumer<String> warn) {
        discovered.clear();
        try {
            var main = read(directory.resolve("config.yml"));
            Object master = main.get("features.custom-enchantments", true);
            if (!(master instanceof Boolean)) warn.accept("config.yml: features.custom-enchantments must be boolean; disabled for this start");
            Set<String> disabled = new HashSet<>();
            for (Map.Entry<String, Object> entry : read(directory.resolve(FILE)).getValues(false).entrySet()) {
                if (!(entry.getValue() instanceof Boolean)) {
                    warn.accept(FILE + ": " + entry.getKey() + " must be boolean; disabled for this start");
                }
                if (!Boolean.TRUE.equals(entry.getValue())) disabled.add(entry.getKey());
            }
            current = new Snapshot(Boolean.TRUE.equals(master), Set.copyOf(disabled));
        } catch (IllegalStateException failure) {
            // Never lose the whole registry (including saved item IDs) because of a malformed toggle file.
            current = new Snapshot(false, Set.of());
            warn.accept(failure.getMessage() + "; disabled custom enchantments for this start: " + failure.getCause());
        }
    }

    private static YamlConfiguration read(Path file) {
        var config = new YamlConfiguration();
        if (file.endsWith(FILE)) config.options().pathSeparator('\0');
        if (Files.notExists(file)) return config;
        try {
            config.load(file.toFile());
            return config;
        } catch (IOException | InvalidConfigurationException ex) {
            throw new IllegalStateException("Cannot read enchantment settings from " + file, ex);
        }
    }

    public static boolean enabled() { return current.enabled(); }

    public static boolean enabled(String id) {
        Snapshot snapshot = current;
        return snapshot.enabled() && !snapshot.disabled().contains(id);
    }

    public static synchronized Set<String> discoveredIds() {
        return Set.copyOf(discovered);
    }

    static synchronized void discover(Set<String> ids) {
        discovered.addAll(ids);
    }

    /** All bootstrappers have run before the core is enabled. Never rewrite an operator's file. */
    public static synchronized void appendDefaults(Path directory, Logger log) {
        if (discovered.isEmpty()) return;
        Path file = directory.resolve(FILE);
        try {
            var existing = read(file);
            StringBuilder additions = new StringBuilder();
            for (String id : discovered) {
                if (!existing.contains(id)) additions.append(id).append(": true\n");
            }
            if (additions.isEmpty()) return;
            Files.createDirectories(directory);
            if (Files.notExists(file)) {
                Files.writeString(file, HEADER + additions, StandardOpenOption.CREATE_NEW);
            } else {
                String original = Files.readString(file);
                String suffix = (original.isEmpty() || original.endsWith("\n") ? "" : "\n") + additions;
                // Flow-style maps and documents with an end marker cannot safely be appended to.
                var check = new YamlConfiguration();
                check.options().pathSeparator('\0');
                check.loadFromString(original + suffix);
                Files.writeString(file, suffix, StandardOpenOption.APPEND);
            }
        } catch (IOException | InvalidConfigurationException | IllegalStateException ex) {
            log.warning("Could not append new IDs to " + file + ": " + ex.getMessage());
        }
    }
}
