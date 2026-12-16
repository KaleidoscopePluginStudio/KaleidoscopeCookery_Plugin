package net.kaleidoscope.lib.lang;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Stream;
import net.momirealms.craftengine.core.entity.player.Player;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Reusable YAML language bundle shared by {@code kaleidoscope-lib} and all Kaleidoscope plugins.
 * Supports bundled classpath resources, optional disk overrides, per-player client locales ({@code auto}),
 * and fallback chaining ({@code exact -> parent -> zh_cn -> key}).
 */
public final class LanguageBundle {
    public static final String AUTO = "auto";
    public static final String DEFAULT_LOCALE = "zh_cn";
    public static final List<String> CORE_LOCALES = List.of("zh_cn", "en_us", "zh_tw");

    private static volatile String serverLanguage = AUTO;
    private static volatile String consoleLanguage = DEFAULT_LOCALE;

    private final ClassLoader loader;
    private final String resourcePrefix;
    private final Map<String, Map<String, String>> bundled;
    private volatile Map<String, Map<String, String>> overrides = Map.of();

    private LanguageBundle(ClassLoader loader, String prefix, Collection<String> locales) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.resourcePrefix = normalizePrefix(prefix);
        Map<String, Map<String, String>> loaded = new LinkedHashMap<>();
        for (String locale : locales) {
            String code = normalize(locale);
            loaded.put(code, loadResource(loader, resourcePrefix + code + ".yml"));
        }
        this.bundled = Map.copyOf(loaded);
    }

    public static LanguageBundle bundled(ClassLoader loader, String resourcePrefix) {
        return bundled(loader, resourcePrefix, CORE_LOCALES);
    }

    public static LanguageBundle bundled(ClassLoader loader, String resourcePrefix, Collection<String> locales) {
        return new LanguageBundle(loader, resourcePrefix, locales);
    }

    /** Configures the global player/UI language ({@code auto} or an explicit locale code). */
    public static void setServerLanguage(String language) {
        serverLanguage = language == null || language.isBlank() ? AUTO : normalize(language);
    }

    public static String serverLanguage() {
        return serverLanguage;
    }

    /** Configures the global console/logger language (always an explicit locale code). */
    public static void setConsoleLanguage(String language) {
        String normalized = normalize(language);
        consoleLanguage = AUTO.equals(normalized) ? DEFAULT_LOCALE : normalized;
    }

    public static String consoleLocale() {
        return consoleLanguage;
    }

    public static String localeFor(Locale locale) {
        return locale == null ? consoleLanguage : normalize(locale.toLanguageTag());
    }

    public static String localeFor(CommandSender sender) {
        if (sender instanceof org.bukkit.entity.Player player) {
            return localeFor(player);
        }
        return consoleLanguage;
    }

    public static String localeFor(org.bukkit.entity.Player player) {
        String configured = serverLanguage;
        if (!AUTO.equals(configured)) {
            return configured;
        }
        if (player != null) {
            try {
                Locale client = player.locale();
                if (client != null) {
                    return localeFor(client);
                }
            } catch (RuntimeException | LinkageError ignored) {
                // Offline or mocked player without Paper locale support.
            }
        }
        return consoleLanguage;
    }

    public static String localeFor(Player viewer) {
        String configured = serverLanguage;
        if (!AUTO.equals(configured)) {
            return configured;
        }
        if (viewer != null) {
            try {
                Locale selected = viewer.selectedLocale();
                if (selected != null) {
                    return localeFor(selected);
                }
                Locale client = viewer.locale();
                if (client != null) {
                    return localeFor(client);
                }
                if (viewer.platformPlayer() instanceof org.bukkit.entity.Player bukkit) {
                    return localeFor(bukkit);
                }
            } catch (RuntimeException | LinkageError ignored) {
                // Offline or mocked CE player.
            }
        }
        return consoleLanguage;
    }

    /** Normalizes locale aliases (e.g. {@code zh-TW}, {@code en-GB}, {@code traditional}) to canonical codes. */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_LOCALE;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        return switch (value) {
            case "auto", "client", "player" -> AUTO;
            case "zh", "zh_cn", "zh_hans", "zh_hans_cn", "cn", "chinese", "simplified", "simplified_chinese" -> "zh_cn";
            case "zh_tw", "zh_hant", "zh_hant_tw", "tw", "traditional", "traditional_chinese" -> "zh_tw";
            case "zh_hk", "zh_hant_hk", "hk", "hong_kong", "hong_kong_chinese" -> "zh_hk";
            case "zh_mo", "zh_hant_mo", "mo" -> "zh_tw";
            case "lzh", "wenyan", "classical_chinese", "literary_chinese" -> "lzh";
            case "en", "en_us", "english" -> "en_us";
            case "es", "es_es", "spanish" -> "es_es";
            case "ja", "ja_jp", "jp", "japanese" -> "ja_jp";
            case "ko", "ko_kr", "kr", "korean" -> "ko_kr";
            case "fr", "fr_fr", "french" -> "fr_fr";
            case "ru", "ru_ru", "russian" -> "ru_ru";
            case "it", "it_it", "italian" -> "it_it";
            case "de", "de_de", "german" -> "de_de";
            default -> value;
        };
    }

    /** Exact locale, regional fallback (if any), then the shared default. */
    public static String fallbackOf(String code) {
        if (DEFAULT_LOCALE.equals(code)) return null;
        if ("zh_hk".equals(code)) return "zh_tw";
        if (code.startsWith("en_") && !"en_us".equals(code)) return "en_us";
        return DEFAULT_LOCALE;
    }

    /** Copies bundled default language YAML files into {@code targetDir} without overwriting existing files. */
    public void exportDefaults(Path targetDir, Logger log) {
        if (targetDir == null) {
            return;
        }
        try {
            Files.createDirectories(targetDir);
            for (String code : bundled.keySet()) {
                Path out = targetDir.resolve(code + ".yml");
                if (Files.exists(out)) {
                    continue;
                }
                try (InputStream in = this.loader.getResourceAsStream(this.resourcePrefix + code + ".yml")) {
                    if (in != null) {
                        Files.copy(in, out);
                    }
                }
            }
        } catch (IOException error) {
            if (log != null) {
                log.warning("Failed to export default language files to " + targetDir + ": " + error.getMessage());
            }
        }
        reloadOverrides(targetDir);
    }

    private void reloadOverrides(Path dir) {
        Map<String, Map<String, String>> next = new HashMap<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (!Files.isRegularFile(file) || !name.endsWith(".yml")) {
                    continue;
                }
                String code = normalize(name.substring(0, name.length() - 4));
                Map<String, String> parsed = loadFile(file);
                if (!parsed.isEmpty()) {
                    next.put(code, parsed);
                }
            }
        } catch (IOException ignored) {
            // Keep existing overrides empty on unreadable directory.
        }
        this.overrides = Map.copyOf(next);
    }

    public String get(String locale, String key, Object... args) {
        if (key == null) {
            return "";
        }
        String code = normalize(locale);
        if (AUTO.equals(code)) {
            code = consoleLanguage;
        }
        String template = lookup(code, key);
        return format(template != null ? template : key, args);
    }

    public String get(CommandSender sender, String key, Object... args) {
        return get(localeFor(sender), key, args);
    }

    public String get(Player viewer, String key, Object... args) {
        return get(localeFor(viewer), key, args);
    }

    public String console(String key, Object... args) {
        return get(consoleLanguage, key, args);
    }

    public List<String> lines(String locale, String key, Object... args) {
        String text = get(locale, key, args);
        return text.isEmpty() ? List.of() : List.of(text.split("\n", -1));
    }

    public List<String> lines(Player viewer, String key, Object... args) {
        return lines(localeFor(viewer), key, args);
    }

    public Set<String> bundledKeys(String locale) {
        Map<String, String> map = this.bundled.get(normalize(locale));
        return map == null ? Set.of() : map.keySet();
    }

    private String lookup(String locale, String key) {
        for (String code = locale; code != null; code = fallbackOf(code)) {
            String value = findInLocale(code, key);
            if (value != null) return value;
        }
        return null;
    }

    private String findInLocale(String locale, String key) {
        Map<String, String> disk = this.overrides.get(locale);
        if (disk != null) {
            String value = disk.get(key);
            if (value != null) {
                return value;
            }
        }
        Map<String, String> jar = this.bundled.get(locale);
        return jar == null ? null : jar.get(key);
    }

    /** Single-pass {@code {0}}, {@code {1}}, ... substitution (never re-expands argument values). */
    public static String format(String template, Object... args) {
        if (template == null || args == null || args.length == 0 || template.indexOf('{') < 0) {
            return template == null ? "" : template;
        }
        StringBuilder out = new StringBuilder(template.length() + 16);
        int len = template.length();
        for (int i = 0; i < len; i++) {
            char ch = template.charAt(i);
            if (ch == '{') {
                int close = template.indexOf('}', i + 1);
                if (close > i + 1) {
                    int idx = parseIndex(template, i + 1, close);
                    if (idx >= 0 && idx < args.length) {
                        out.append(args[idx]);
                        i = close;
                        continue;
                    }
                }
            }
            out.append(ch);
        }
        return out.toString();
    }

    private static int parseIndex(String text, int start, int end) {
        int value = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            value = value * 10 + (c - '0');
            if (value > 999) {
                return -1;
            }
        }
        return value;
    }

    private static String normalizePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return "";
        }
        String trimmed = prefix.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        return trimmed.endsWith("/") ? trimmed : trimmed + "/";
    }

    private static Map<String, String> loadResource(ClassLoader loader, String path) {
        try (InputStream in = loader.getResourceAsStream(path)) {
            if (in == null) {
                return Map.of();
            }
            return parseYaml(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            return Map.of();
        }
    }

    private static Map<String, String> loadFile(Path file) {
        try {
            return parseYaml(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            return Map.of();
        }
    }

    private static Map<String, String> parseYaml(String content) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\0');
        try {
            yaml.loadFromString(content);
        } catch (InvalidConfigurationException ignored) {
            return Map.of();
        }
        Map<String, String> flat = new HashMap<>();
        flatten("", yaml, flat);
        return Map.copyOf(flat);
    }

    private static void flatten(String prefix, ConfigurationSection section, Map<String, String> out) {
        for (String key : section.getKeys(false)) {
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
            Object raw = section.get(key);
            if (raw instanceof ConfigurationSection child) {
                flatten(fullKey, child, out);
            } else if (raw instanceof List<?> list) {
                List<String> lines = new ArrayList<>(list.size());
                for (Object item : list) {
                    lines.add(item == null ? "" : String.valueOf(item));
                }
                out.put(fullKey, String.join("\n", lines));
            } else if (raw != null) {
                out.put(fullKey, String.valueOf(raw));
            }
        }
    }
}
