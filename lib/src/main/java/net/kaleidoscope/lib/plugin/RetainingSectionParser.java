package net.kaleidoscope.lib.plugin;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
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

    protected final boolean loadFailed() {
        return this.loadFailed;
    }

    /** Validate derived state after CE has parsed all sections, before committing searchable IDs. */
    protected void validateSnapshot() { }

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
        super.addConfig(enabledEntries(section));
        this.currentSources.add(section.path().toAbsolutePath().normalize());
    }

    // CE 26.11 returns from the entire IdSectionConfigParser batch on a disabled entry.
    // Strip only literal opt-outs. Keep templates, arguments and the shared CE source immutable.
    public static CachedConfigSection enabledEntries(CachedConfigSection section) {
        Map<String, Object> values = section.config().values();
        Map<String, Object> enabled = null;
        for (var entry : values.entrySet()) {
            if (entry.getValue() instanceof Map<?, ?> data && Boolean.FALSE.equals(data.get("enable"))) {
                if (enabled == null) enabled = new LinkedHashMap<>(values);
                enabled.remove(entry.getKey());
            }
        }
        return enabled == null ? section : new CachedConfigSection(section.pack(), section.path(),
                section.config().withSamePath(enabled), section.arguments());
    }

    @Override
    public void loadAll() {
        this.loadFailed = false;
        Set<Path> current = Set.copyOf(this.currentSources);
        if (!current.containsAll(this.acceptedSources)) {
            for (ResourceException error : missingSourceErrors(
                    this.acceptedSources, current, CraftEngine.instance().packManager().loadedPacks())) {
                this.errorHandler.accept(error);
            }
        }
        super.loadAll();
        if (!this.loadFailed) {
            try {
                // A template can also expand to enable:false. Never publish a silently aborted batch.
                if (this.idToPath.size() > this.pendingConfigSections.size()) {
                    throw new IllegalStateException("CE stopped before parsing all entries; check template enable flags");
                }
                validateSnapshot();
            } catch (RuntimeException failure) {
                this.loadFailed = true;
                Path path = current.stream().findFirst().orElse(Path.of("."));
                this.errorHandler.accept(new UnknownResourceException(path, type().asString(), failure));
            }
        }
        if (this.loadFailed) {
            clearIdToPath();
            if (!this.acceptedIds.isEmpty()) {
                this.idToPath.putAll(this.acceptedIds);
            }
        } else {
            this.acceptedSources = current;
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
