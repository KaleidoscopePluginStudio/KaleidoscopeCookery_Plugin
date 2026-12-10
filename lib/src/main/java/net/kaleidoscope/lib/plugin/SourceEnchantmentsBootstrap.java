package net.kaleidoscope.lib.plugin;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;

/**
 * Paper PluginBootstrap preserving the enchantment datapack identity via {@link SourceDataBootstrap}.
 */
public final class SourceEnchantmentsBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        SourceDataBootstrap.register(context, "enchantment-data.zip", "enchantments");
    }
}
