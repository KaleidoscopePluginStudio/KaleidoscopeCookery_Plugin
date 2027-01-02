package net.kaleidoscope.lib.fluid;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.kaleidoscope.lib.plugin.IntegrationStatus;
import net.kaleidoscope.lib.plugin.RetainingSectionParser;
import net.kaleidoscope.lib.recipe.AvailableIngredients;
import net.kaleidoscope.lib.recipe.FluidContainers;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.plugin.Plugin;

/** One owner, one CE reload snapshot. The section key is the filled item ID. */
public final class FluidContainerParser extends RetainingSectionParser implements AutoCloseable {
    private final Key type;
    private final LoadingStage stage;
    private final FluidContainers.Provider provider;
    private final List<FluidContainers.Mapping> pending = new ArrayList<>();
    private List<FluidContainers.Mapping> accepted = List.of();
    private volatile int active;

    public FluidContainerParser(Plugin owner, String namespace) {
        type = Key.of(namespace + ":fluid_containers");
        stage = new LoadingStage(namespace + " fluid containers");
        provider = FluidContainers.registerStorage(owner);
        IntegrationStatus.register(owner, "储液容器", () -> active == 0 ? null : active + " 种");
    }

    @Override public Key type() { return type; }
    @Override public String[] sectionId() { return new String[]{type.asString()}; }
    @Override public LoadingStage loadingStage() { return stage; }
    @Override public List<LoadingStage> dependencies() { return List.of(LoadingStages.ITEM); }
    @Override public int count() { return pending.size(); }
    @Override public void preProcess() { pending.clear(); clearIdToPath(); }
    @Override protected void parseSection(Pack pack, Path path, Key id, ConfigSection data) {
        String fluid = data.getNonNullIdentifier("fluid").asString();
        pending.add(new FluidContainers.Mapping(fluid, id.asString(), data.getNonNullIdentifier("empty").asString(),
                data.getInt("amount", 1000), data.getString("label", fluid), data.getInt("rgb", 0x80B8D4)));
    }
    @Override protected void validateSnapshot() { new FluidContainers<>(pending); }
    @Override public void postProcess() {
        if (!loadFailed()) accepted = List.copyOf(pending);
        var items = AvailableIngredients.ce();
        var available = accepted.stream().filter(entry -> entry.available(items)).toList();
        provider.replace(available);
        active = available.size();
    }
    @Override public void close() { provider.close(); }
}
