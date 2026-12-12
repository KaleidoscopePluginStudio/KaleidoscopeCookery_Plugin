package net.kaleidoscope.lib.compat;

import io.papermc.paper.datapack.DiscoveredDatapack;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.IOException;
import java.nio.file.Path;
import net.kaleidoscope.lib.plugin.NativeDatapackTitle;

/**
 * Paper 1.21.4+ DATAPACK_DISCOVERY bootstrap adapter isolated in the compat sourceSet.
 */
public final class DatapackBootstrapCompat {
    private DatapackBootstrapCompat() { }

    public static void registerDiscovery(BootstrapContext context, Path target, String name) {
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.DATAPACK_DISCOVERY, event -> {
            try {
                DiscoveredDatapack pack = event.registrar().discoverPack(
                        target, name, config -> config.autoEnableOnServerStart(true));
                if (pack == null) {
                    throw new IOException("Embedded datapack was not discovered: " + name);
                }
                NativeDatapackTitle.prepare(pack);
            } catch (IOException error) {
                throw new IllegalStateException("Cannot discover native datapack " + name, error);
            }
        });
        context.getLifecycleManager().registerEventHandler(
                LifecycleEvents.DATAPACK_DISCOVERY.newHandler(event ->
                        NativeDatapackTitle.prepareAll(event.registrar())).monitor());
    }
}
