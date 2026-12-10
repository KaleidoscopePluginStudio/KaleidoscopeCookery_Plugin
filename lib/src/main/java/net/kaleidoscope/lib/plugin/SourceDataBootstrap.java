package net.kaleidoscope.lib.plugin;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.kaleidoscope.lib.compat.DatapackVersioner;

/**
 * Paper PluginBootstrap for registering embedded datapacks with automatic multi-version
 * {@link DatapackVersioner} normalization across MC 1.21.1-26.3.
 */
public class SourceDataBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        register(context, "source-data.zip", "source_data");
    }

    public static void register(BootstrapContext context, String resource, String suffix) {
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
        } catch (IOException error) {
            throw new IllegalStateException("Cannot prepare native datapack " + resource, error);
        }
        String name = context.getConfiguration().getName().toLowerCase(Locale.ROOT) + "_" + suffix;
        try {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.compat.DatapackBootstrapCompat");
            Method registerDiscovery = compat.getMethod("registerDiscovery", BootstrapContext.class, Path.class, String.class);
            registerDiscovery.invoke(null, context, target, name);
        } catch (ReflectiveOperationException | LinkageError legacyPaper1211) {
            // Paper 1.21.1 lacks LifecycleEvents.DATAPACK_DISCOVERY; versioned zip remains prepared at target.
            context.getLogger().info("DATAPACK_DISCOVERY unavailable on this Paper build; prepared versioned datapack at " + target);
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
