package net.kaleidoscope.lib.plugin;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.momirealms.craftengine.core.pack.CachedConfigSection;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.IdSectionConfigParser;
import net.momirealms.craftengine.core.plugin.config.ResourceException;
import net.momirealms.craftengine.core.plugin.config.UnknownResourceException;
import net.momirealms.craftengine.core.plugin.config.yaml.DoubleSensitiveSchema;
import net.momirealms.craftengine.core.plugin.config.yaml.StringKeyConstructor;
import net.momirealms.craftengine.core.util.GsonHelper;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.snakeyaml.engine.v2.api.Load;
import net.momirealms.craftengine.libraries.snakeyaml.engine.v2.api.LoadSettings;

/**
 * CraftEngine section parser that detects malformed/missing prior sources so reloads retain last valid snapshots.
 */
public abstract class RetainingSectionParser extends IdSectionConfigParser {
    private Set<Path> acceptedSources = Set.of();
    private final Set<Path> currentSources = new HashSet<>();
    private Map<Key, Path> acceptedIds = Map.of();
    private volatile boolean loadFailed;

    @Override
    public void setErrorHandler(Consumer<ResourceException> handler) {
        super.setErrorHandler(error -> {
            this.loadFailed = true;
            handler.accept(error);
        });
    }

    @Override
    public void clearConfigs() {
        super.clearConfigs();
        this.currentSources.clear();
    }

    @Override
    public void addConfig(CachedConfigSection section) {
        super.addConfig(section);
        this.currentSources.add(section.path().toAbsolutePath().normalize());
    }

    @Override
    public void loadAll() {
        this.loadFailed = false;
        Set<Path> current = Set.copyOf(this.currentSources);
        if (!this.acceptedSources.isEmpty()) {
            for (ResourceException error : missingSourceErrors(
                    this.acceptedSources, current, CraftEngine.instance().packManager().loadedPacks())) {
                this.errorHandler.accept(error);
            }
        }
        super.loadAll();
        if (this.loadFailed) {
            clearIdToPath();
            if (!this.acceptedIds.isEmpty()) {
                this.idToPath.putAll(this.acceptedIds);
            }
        } else {
            this.acceptedSources = Set.copyOf(current);
            this.acceptedIds = Map.copyOf(this.idToPath);
        }
    }

    static List<ResourceException> missingSourceErrors(Set<Path> previous, Set<Path> current, Collection<Pack> packs) {
        List<Path> enabled = new ArrayList<>();
        for (Pack pack : packs) {
            if (pack.enabled()) {
                for (Path folder : pack.configurationFolders()) {
                    enabled.add(folder.toAbsolutePath().normalize());
                }
            }
        }
        List<ResourceException> errors = new ArrayList<>();
        for (Path source : previous) {
            if (current.contains(source)
                    || enabled.stream().noneMatch(source::startsWith)
                    || Files.notExists(source)
                    || Files.isDirectory(source)) {
                continue;
            }
            try {
                Object data;
                if (source.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")) {
                    try (Reader reader = Files.newBufferedReader(source)) {
                        data = GsonHelper.parseJsonToMap(reader);
                    }
                } else {
                    LoadSettings settings = LoadSettings.builder()
                            .setSchema(DoubleSensitiveSchema.INSTANCE)
                            .setLabel(source.toString())
                            .build();
                    data = new Load(settings, new StringKeyConstructor(settings, source))
                            .loadFromString(Files.readString(source));
                }
                if (data != null && !(data instanceof Map<?, ?>)) {
                    throw new IllegalArgumentException("CE configuration root must be a mapping");
                }
            } catch (IOException | RuntimeException invalid) {
                errors.add(new UnknownResourceException(
                        source, "",
                        new IOException("Previously loaded CE source is unreadable or malformed; retaining prior catalogue", invalid)));
            }
        }
        return errors;
    }
}
