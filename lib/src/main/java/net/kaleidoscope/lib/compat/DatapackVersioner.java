package net.kaleidoscope.lib.compat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Adapts MC 26.3 embedded datapacks for any target MC server version from 1.21.1 through 26.3:
 * 1. Rewrites pack.mcmeta pack_format / min_format / max_format for the running MC version.
 * 2. Rewrites 26.3 data/<ns>/worldgen/feature/*.json -> worldgen/configured_feature/*.json (adding "config": {}) on <26.3.
 * 3. Strips 1.21.2+ minecraft:item_model from advancement display.icon.components on <1.21.2.
 */
public final class DatapackVersioner {
    private static final Pattern ENCHANTMENT = Pattern.compile("data/([a-z0-9_.-]+)/enchantment/([a-z0-9_./-]+)\\.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final System.Logger LOGGER = System.getLogger(DatapackVersioner.class.getName());
    private static volatile boolean warnedVersionFallback;

    private DatapackVersioner() { }

    /**
     * Returns the integer pack_format for a CraftEngine VersionHelper-style integer version
     * (e.g., 12101 for 1.21.1, 12111 for 1.21.11, 260100 for 26.1, 260300 for 26.3).
     */
    public static int packFormatForVersion(int mcVersion) {
        if (mcVersion >= 260400) {
            return 129;
        }
        if (mcVersion >= 260300) {
            return 121;
        }
        if (mcVersion >= 260200) {
            return 107;
        }
        if (mcVersion >= 260100) {
            return 101;
        }
        if (mcVersion >= 12111) {
            return 94;
        }
        if (mcVersion >= 12109) {
            return 88;
        }
        if (mcVersion >= 12107) {
            return 81;
        }
        if (mcVersion >= 12106) {
            return 80;
        }
        if (mcVersion >= 12105) {
            return 71;
        }
        if (mcVersion >= 12104) {
            return 61;
        }
        if (mcVersion >= 12102) {
            return 57;
        }
        return 48;
    }

    public static int[] tupleFormatForVersion(int mcVersion) {
        if (mcVersion >= 260300) {
            return new int[]{packFormatForVersion(mcVersion), 0};
        }
        if (mcVersion >= 260200) {
            return new int[]{107, 0};
        }
        if (mcVersion >= 260100) {
            return new int[]{101, 0};
        }
        if (mcVersion >= 12111) {
            return new int[]{94, 0};
        }
        if (mcVersion >= 12109) {
            return new int[]{88, 0};
        }
        return null;
    }

    public static String transformPackMcmeta(String jsonText, int mcVersion) {
        return transformPackMcmeta(jsonText, mcVersion, -1);
    }

    private static String transformPackMcmeta(String jsonText, int mcVersion, int runtimeMajor) {
        JsonObject root = JsonParser.parseString(jsonText).getAsJsonObject();
        JsonObject pack = root.has("pack") && root.get("pack").isJsonObject()
                ? root.getAsJsonObject("pack")
                : new JsonObject();
        root.add("pack", pack);
        int format = runtimeMajor > 0 ? runtimeMajor : packFormatForVersion(mcVersion);
        int[] tuple = runtimeMajor > 0
                ? (runtimeMajor >= 82 ? new int[]{runtimeMajor, 0} : null)
                : tupleFormatForVersion(mcVersion);
        if (tuple != null) {
            pack.remove("pack_format");
            pack.remove("supported_formats");
            JsonArray min = new JsonArray();
            min.add(tuple[0]);
            min.add(0);
            JsonArray max = new JsonArray();
            max.add(tuple[0]);
            max.add(999);
            pack.add("min_format", min);
            pack.add("max_format", max);
            if (mcVersion < 260100) {
                pack.addProperty("pack_format", format);
            }
        } else {
            pack.remove("min_format");
            pack.remove("max_format");
            pack.remove("supported_formats");
            pack.addProperty("pack_format", format);
        }
        return GSON.toJson(root);
    }

    public static String remapEntryPath(String entryPath, int mcVersion) {
        if (mcVersion < 260300 && entryPath.contains("/worldgen/feature/") && entryPath.endsWith(".json")) {
            return entryPath.replace("/worldgen/feature/", "/worldgen/configured_feature/");
        }
        return entryPath;
    }

    public static byte[] transformEntryContent(String originalPath, byte[] bytes, int mcVersion) {
        return transformEntryContent(originalPath, bytes, mcVersion, -1);
    }

    private static byte[] transformEntryContent(String originalPath, byte[] bytes, int mcVersion, int runtimeMajor) {
        if (originalPath.equals("pack.mcmeta")) {
            String text = new String(bytes, StandardCharsets.UTF_8);
            return transformPackMcmeta(text, mcVersion, runtimeMajor).getBytes(StandardCharsets.UTF_8);
        }
        if (mcVersion < 260300 && originalPath.contains("/worldgen/feature/") && originalPath.endsWith(".json")) {
            JsonObject obj = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!obj.has("config")) {
                obj.add("config", new JsonObject());
            }
            return GSON.toJson(obj).getBytes(StandardCharsets.UTF_8);
        }
        if (mcVersion < 12105 && originalPath.contains("/advancement/") && originalPath.endsWith(".json")) {
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (parsed.isJsonObject()) {
                JsonObject root = parsed.getAsJsonObject();
                boolean modified = false;
                if (mcVersion < 12102 && stripItemModelFromAdvancement(root)) {
                    modified = true;
                }
                if (rewriteLegacyAdvancementBackground(root)) {
                    modified = true;
                }
                if (modified) {
                    return GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
                }
            }
        }
        return bytes;
    }

    private static boolean rewriteLegacyAdvancementBackground(JsonObject root) {
        if (!root.has("display") || !root.get("display").isJsonObject()) {
            return false;
        }
        JsonObject display = root.getAsJsonObject("display");
        if (!display.has("background") || !display.get("background").isJsonPrimitive()
                || !display.getAsJsonPrimitive("background").isString()) {
            return false;
        }
        String background = display.get("background").getAsString();
        int colon = background.indexOf(':');
        String namespace = colon >= 0 ? background.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? background.substring(colon + 1) : background;
        if (path.isEmpty() || path.startsWith("textures/") || path.endsWith(".png")) {
            return false;
        }
        display.addProperty("background", namespace + ":textures/" + path + ".png");
        return true;
    }

    private static boolean stripItemModelFromAdvancement(JsonObject root) {
        if (!root.has("display") || !root.get("display").isJsonObject()) {
            return false;
        }
        JsonObject display = root.getAsJsonObject("display");
        if (!display.has("icon") || !display.get("icon").isJsonObject()) {
            return false;
        }
        JsonObject icon = display.getAsJsonObject("icon");
        if (!icon.has("components") || !icon.get("components").isJsonObject()) {
            return false;
        }
        JsonObject components = icon.getAsJsonObject("components");
        boolean removed = components.remove("minecraft:item_model") != null;
        if (removed && components.isEmpty()) {
            icon.remove("components");
        }
        return removed;
    }

    // Files under only/<numeric MC version>/ are never installed on any other release.
    private static String selectPath(String name, int version) {
        if (!name.startsWith("only/")) return name;
        String prefix = "only/" + version + "/";
        return name.startsWith(prefix + "data/") ? name.substring(prefix.length()) : null;
    }

    public static byte[] transformZip(byte[] sourceZip, int mcVersion) throws IOException {
        return transformZip(sourceZip, mcVersion, -1, Set.of());
    }

    private static byte[] transformZip(byte[] sourceZip, int mcVersion, int runtimeMajor, Set<String> disabled) throws IOException {
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream(sourceZip.length);
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(sourceZip));
             ZipOutputStream out = new ZipOutputStream(outBytes)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName().replace('\\', '/');
                name = selectPath(name, mcVersion);
                if (name == null) continue;
                byte[] content = in.readAllBytes();
                if (!disabled.isEmpty() && name.endsWith(".json")) {
                    content = filterEnchantments(name, content, disabled);
                }
                String mappedPath = remapEntryPath(name, mcVersion);
                byte[] transformed = transformEntryContent(name, content, mcVersion, runtimeMajor);
                ZipEntry next = new ZipEntry(mappedPath);
                next.setTime(0L);
                out.putNextEntry(next);
                out.write(transformed);
                out.closeEntry();
            }
        }
        return outBytes.toByteArray();
    }

    public static int parseMcVersion(String version) {
        if (version == null || version.isBlank()) {
            return 260300;
        }
        String clean = version.trim();
        int dash = clean.indexOf('-');
        if (dash >= 0) {
            clean = clean.substring(0, dash);
        }
        int underscore = clean.indexOf('_');
        if (underscore >= 0) {
            clean = clean.substring(0, underscore);
        }
        String[] parts = clean.split("\\.");
        try {
            int first = Integer.parseInt(parts[0]);
            int second = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int third = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
            return first * 10000 + second * 100 + third;
        } catch (NumberFormatException ignored) {
            return 260300;
        }
    }

    public static int detectCurrentMcVersion() {
        try {
            return parseMcVersion(io.papermc.paper.ServerBuildInfo.buildInfo().minecraftVersionId());
        } catch (LinkageError | RuntimeException paperUnavailable) {
            try {
                return parseMcVersion(org.bukkit.Bukkit.getMinecraftVersion());
            } catch (LinkageError | RuntimeException bukkitUnavailable) {
                if (!warnedVersionFallback) {
                    warnedVersionFallback = true;
                    LOGGER.log(System.Logger.Level.WARNING,
                            "Unable to detect running Minecraft version; defaulting datapack target to 26.3",
                            bukkitUnavailable);
                }
                return 260300;
            }
        }
    }

    public static int detectRuntimePackMajor() {
        try {
            Class<?> constants = Class.forName("net.minecraft.SharedConstants");
            for (String fieldName : new String[]{"DATA_PACK_FORMAT_MAJOR", "DATA_PACK_FORMAT"}) {
                try {
                    return constants.getField(fieldName).getInt(null);
                } catch (NoSuchFieldException ignored) {
                    // Try next field
                }
            }
        } catch (ClassNotFoundException | IllegalAccessException | LinkageError | RuntimeException offline) {
            // Running offline or outside server classpath
        }
        return -1;
    }

    public static void prepareZip(byte[] sourceZip, Path targetZip) throws IOException {
        prepareZip(sourceZip, targetZip, id -> true);
    }

    public static Set<String> prepareZip(byte[] sourceZip, Path targetZip, Predicate<String> enabled) throws IOException {
        int version = detectCurrentMcVersion();
        Set<String> owned = new HashSet<>();
        // Tags can precede definitions in the ZIP. Only filter enchantments actually defined by this pack.
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(sourceZip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                String path = selectPath(entry.getName().replace('\\', '/'), version);
                if (path == null) continue;
                var match = ENCHANTMENT.matcher(path);
                if (match.matches() && !match.group(1).equals("minecraft")) {
                    owned.add(match.group(1) + ":" + match.group(2));
                }
            }
        }
        Set<String> disabled = new HashSet<>(owned);
        disabled.removeIf(enabled);
        byte[] adapted = transformZip(sourceZip, version, detectRuntimePackMajor(), disabled);
        Files.createDirectories(targetZip.getParent());
        Files.write(targetZip, adapted);
        return owned;
    }

    private static byte[] filterEnchantments(String path, byte[] original, Set<String> disabled) {
        var definition = ENCHANTMENT.matcher(path);
        boolean blocked = definition.matches() && disabled.contains(definition.group(1) + ":" + definition.group(2));
        if (!blocked && !path.contains("/tags/enchantment/")) return original;
        JsonObject root = JsonParser.parseString(new String(original, StandardCharsets.UTF_8)).getAsJsonObject();
        if (blocked) {
            // Keep the key decodable on existing gear, but don't let an old book enchant new equipment.
            root.add("supported_items", new JsonArray());
            if (root.has("primary_items")) root.add("primary_items", new JsonArray());
        } else {
            var values = root.getAsJsonArray("values");
            if (values == null) return original;
            boolean changed = false;
            for (int i = values.size() - 1; i >= 0; i--) {
                JsonElement value = values.get(i);
                JsonElement id = value.isJsonObject() ? value.getAsJsonObject().get("id") : value;
                if (id != null && id.isJsonPrimitive() && disabled.contains(id.getAsString())) {
                    values.remove(i);
                    changed = true;
                }
            }
            if (!changed) return original;
        }
        return GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
    }

    public static void writeVersionedZip(InputStream sourceZip, Path targetZip, int mcVersion) throws IOException {
        byte[] adapted = transformZip(sourceZip.readAllBytes(), mcVersion);
        Files.createDirectories(targetZip.getParent());
        Files.write(targetZip, adapted);
    }

    public static void copyVersionedDirectory(Path sourceDir, Path targetDir, int mcVersion) throws IOException {
        Files.createDirectories(targetDir);
        try (java.util.stream.Stream<Path> stream = Files.walk(sourceDir)) {
            for (Path source : stream.filter(Files::isRegularFile).toList()) {
                String rel = sourceDir.relativize(source).toString().replace('\\', '/');
                rel = selectPath(rel, mcVersion);
                if (rel == null) continue;
                String mapped = remapEntryPath(rel, mcVersion);
                byte[] transformed = transformEntryContent(rel, Files.readAllBytes(source), mcVersion);
                Path dest = targetDir.resolve(mapped);
                Files.createDirectories(dest.getParent());
                Files.write(dest, transformed);
            }
        }
    }
}
