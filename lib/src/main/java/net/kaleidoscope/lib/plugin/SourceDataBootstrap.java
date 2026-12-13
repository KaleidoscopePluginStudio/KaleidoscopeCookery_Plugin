package net.kaleidoscope.lib.plugin;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.kaleidoscope.lib.compat.DatapackVersioner;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Paper PluginBootstrap for registering embedded datapacks with automatic multi-version
 * {@link DatapackVersioner} normalization across MC 1.21.1-26.3.
 */
public class SourceDataBootstrap implements PluginBootstrap {
    private static final Map<String, List<Path>> PENDING_MANUAL_DATAPACKS = new ConcurrentHashMap<>();

    @Override
    public void bootstrap(BootstrapContext context) {
        register(context, "source-data.zip", "source_data");
    }

    public static boolean supportsDiscovery() {
        try {
            LifecycleEvents.class.getField("DATAPACK_DISCOVERY");
            return true;
        } catch (NoSuchFieldException legacy) {
            return false;
        }
    }

    public static List<Path> pendingManualDatapacks(String pluginName) {
        if (pluginName == null) {
            return List.of();
        }
        List<Path> list = PENDING_MANUAL_DATAPACKS.get(pluginName.toLowerCase(Locale.ROOT));
        return list == null ? List.of() : List.copyOf(list);
    }

    public static void warnPendingManualDatapacks(JavaPlugin plugin) {
        if (plugin == null || supportsDiscovery()) {
            return;
        }
        List<Path> pending = pendingManualDatapacks(plugin.getName());
        if (pending.isEmpty()) {
            return;
        }
        StringBuilder paths = new StringBuilder();
        for (Path path : pending) {
            if (!paths.isEmpty()) {
                paths.append(", ");
            }
            paths.append(path.toAbsolutePath().normalize());
        }
        plugin.getLogger().warning(
                "========================================================================\n"
                        + "[MC 1.21.1-1.21.3 手动数据包提示] 当前服务端不支持 Paper DATAPACK_DISCOVERY。\n"
                        + "若未手动安装内嵌数据包，本插件的自定义附魔/成就/伤害类型/原版标签/世界生成将不会生效！\n"
                        + "请将以下已适配当前版本的压缩包复制到主世界 <world>/datapacks/ 目录后重启服务器：\n"
                        + "  -> " + paths + "\n"
                        + "========================================================================");
    }

    public static void register(BootstrapContext context, String resource, String suffix) {
        register(context, resource, suffix, ignored -> { });
    }

    @FunctionalInterface
    public interface LegacyAdapter {
        void adapt(Path prepared) throws IOException;
    }

    public static void register(BootstrapContext context, String resource, String suffix, LegacyAdapter adapter) {
        String pluginKey = context.getConfiguration().getName().toLowerCase(Locale.ROOT);
        String name = pluginKey + "_" + suffix;
        Path target = context.getDataDirectory().resolve(".generated/" + resource);
        try {
            byte[] zipBytes = readPluginResource(context.getPluginSource(), resource);
            if (zipBytes == null) {
                try (InputStream fallback = SourceDataBootstrap.class.getResourceAsStream("/" + resource)) {
                    if (fallback == null) {
                        throw new IOException("Missing embedded datapack resource: " + resource);
                    }
                    zipBytes = fallback.readAllBytes();
                }
            }
            DatapackVersioner.prepareZip(zipBytes, target);
            if (!supportsDiscovery()) {
                adapter.adapt(target);
                // Explicit opt-in only: Paper may override the world directory on the command line.
                String world = System.getProperty("kaleidoscope.legacyWorld", "");
                if (!world.isBlank()) {
                    Path installed = LegacyDatapacks.install(Path.of(world), name, target);
                    if (installed != null) {
                        context.getLogger().info("Prepared legacy datapack {}", installed);
                        return;
                    }
                    context.getLogger().warn("Legacy datapack differs or already exists under its original name; preserving it.");
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot prepare native datapack " + resource, error);
        }
        if (!supportsDiscovery()) {
            PENDING_MANUAL_DATAPACKS.computeIfAbsent(pluginKey, ignored -> new CopyOnWriteArrayList<>()).add(target);
            context.getLogger().warn(
                    "Paper 1.21.1-1.21.3 lacks DATAPACK_DISCOVERY. Copy {} into <world>/datapacks/ as {}.zip and restart the server so native enchantments/tags/advancements/worldgen take effect.",
                    target.toAbsolutePath().normalize(), name);
            return;
        }
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.compat.DatapackBootstrapCompat");
            Method registerDiscovery = compat.getMethod("registerDiscovery", BootstrapContext.class, Path.class, String.class);
            registerDiscovery.invoke(null, context, target, name);
        } catch (InvocationTargetException failure) {
            throw new IllegalStateException("Cannot register datapack discovery for " + name, failure.getCause());
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException("Incompatible datapack discovery adapter for " + name, failure);
        }
    }

    private static byte[] readPluginResource(Path pluginSource, String resource) throws IOException {
        if (pluginSource == null || !Files.exists(pluginSource)) {
            return null;
        }
        if (Files.isDirectory(pluginSource)) {
            Path file = pluginSource.resolve(resource);
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        }
        try (ZipFile zip = new ZipFile(pluginSource.toFile())) {
            ZipEntry entry = zip.getEntry(resource);
            if (entry == null) {
                return null;
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }
}
