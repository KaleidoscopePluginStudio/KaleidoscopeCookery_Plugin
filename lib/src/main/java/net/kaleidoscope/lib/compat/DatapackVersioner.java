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
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private DatapackVersioner() { }

    /**
     * Returns the integer pack_format for a CraftEngine VersionHelper-style integer version
     * (e.g., 12101 for 1.21.1, 12111 for 1.21.11, 260100 for 26.1, 260300 for 26.3).
     */
    public static int packFormatForVersion(int mcVersion) {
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
            return new int[]{121, 0};
        }
        if (mcVersion >= 260200) {
            return new int[]{107, 1};
        }
        if (mcVersion >= 260100) {
            return new int[]{101, 1};
        }
        if (mcVersion >= 12111) {
            return new int[]{94, 1};
        }
        return null;
    }

    public static String transformPackMcmeta(String jsonText, int mcVersion) {
        JsonObject root = JsonParser.parseString(jsonText).getAsJsonObject();
        JsonObject pack = root.has("pack") && root.get("pack").isJsonObject()
                ? root.getAsJsonObject("pack")
                : new JsonObject();
        root.add("pack", pack);
        int format = packFormatForVersion(mcVersion);
        int[] tuple = tupleFormatForVersion(mcVersion);
        if (tuple != null) {
            pack.remove("pack_format");
            pack.remove("supported_formats");
            JsonArray min = new JsonArray();
            min.add(tuple[0]);
            min.add(tuple[1]);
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
        if (originalPath.equals("pack.mcmeta")) {
            String text = new String(bytes, StandardCharsets.UTF_8);
            return transformPackMcmeta(text, mcVersion).getBytes(StandardCharsets.UTF_8);
        }
        if (mcVersion < 260300 && originalPath.contains("/worldgen/feature/") && originalPath.endsWith(".json")) {
            JsonObject obj = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!obj.has("config")) {
                obj.add("config", new JsonObject());
            }
            return GSON.toJson(obj).getBytes(StandardCharsets.UTF_8);
        }
        if (mcVersion < 12102 && originalPath.contains("/advancement/") && originalPath.endsWith(".json")) {
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (parsed.isJsonObject()) {
                JsonObject root = parsed.getAsJsonObject();
                if (stripItemModelFromAdvancement(root)) {
                    return GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
                }
            }
        }
        return bytes;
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

    public static byte[] transformZip(byte[] sourceZip, int mcVersion) throws IOException {
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream(sourceZip.length);
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(sourceZip));
             ZipOutputStream out = new ZipOutputStream(outBytes)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName().replace('\\', '/');
                byte[] content = in.readAllBytes();
                String mappedPath = remapEntryPath(name, mcVersion);
                byte[] transformed = transformEntryContent(name, content, mcVersion);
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
            if (first >= 26) {
                return first * 10000 + second * 100 + third;
            }
            return first * 10000 + second * 100 + third;
        } catch (NumberFormatException ignored) {
            return 260300;
        }
    }

    public static int detectCurrentMcVersion() {
        try {
            return parseMcVersion(io.papermc.paper.ServerBuildInfo.buildInfo().minecraftVersionId());
        } catch (Throwable ignored) {
            try {
                return parseMcVersion(org.bukkit.Bukkit.getMinecraftVersion());
            } catch (Throwable ignored2) {
                return 260300;
            }
        }
    }

    public static void prepareZip(byte[] sourceZip, Path targetZip) throws IOException {
        byte[] adapted = transformZip(sourceZip, detectCurrentMcVersion());
        Files.createDirectories(targetZip.getParent());
        Files.write(targetZip, adapted);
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
                String mapped = remapEntryPath(rel, mcVersion);
                byte[] transformed = transformEntryContent(rel, Files.readAllBytes(source), mcVersion);
                Path dest = targetDir.resolve(mapped);
                Files.createDirectories(dest.getParent());
                Files.write(dest, transformed);
            }
        }
    }
}
