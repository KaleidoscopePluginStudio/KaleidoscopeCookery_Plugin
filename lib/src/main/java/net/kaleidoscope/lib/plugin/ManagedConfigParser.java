package net.kaleidoscope.lib.plugin;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import net.momirealms.craftengine.core.pack.CachedConfigSection;
import net.momirealms.craftengine.core.plugin.config.ConfigParser;
import net.momirealms.craftengine.core.plugin.config.IdConfigParser;
import net.momirealms.craftengine.core.plugin.config.ResourceException;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.util.Key;

/**
 * CraftEngine retains CONFIG_PARSER entries across reloads; this wrapper delegates to an active
 * plugin parser and cleanly retires it on disable without reflection.
 */
public final class ManagedConfigParser extends IdConfigParser {
    private final String owner;
    private final Key type;
    private final String[] sections;
    private final LoadingStage stage;
    private List<LoadingStage> dependencies;
    private ConfigParser delegate;
    private boolean asynchronous;

    public ManagedConfigParser(String owner, ConfigParser parser) {
        this.owner = owner;
        this.type = parser.type();
        this.sections = parser.sectionId().clone();
        this.stage = parser.loadingStage();
        activate(parser);
    }

    public String owner() {
        return this.owner;
    }

    public synchronized void activate(ConfigParser parser) {
        if (this.delegate != null || !this.type.equals(parser.type()) || !Arrays.equals(this.sections, parser.sectionId())) {
            throw new IllegalStateException("Config parser is active or has incompatible identifiers");
        }
        this.dependencies = List.copyOf(parser.dependencies());
        this.asynchronous = parser.async();
        this.delegate = parser;
    }

    public synchronized void deactivate() {
        ConfigParser previous = this.delegate;
        this.delegate = null;
        if (previous != null) {
            previous.clearConfigs();
            if (previous instanceof IdConfigParser ids) {
                ids.clearIdToPath();
            }
        }
    }

    @Override
    public Key type() {
        return this.type;
    }

    @Override
    public String[] sectionId() {
        return this.sections.clone();
    }

    @Override
    public LoadingStage loadingStage() {
        return this.stage;
    }

    @Override
    public synchronized List<LoadingStage> dependencies() {
        return this.delegate == null ? List.of() : this.dependencies;
    }

    @Override
    public synchronized boolean async() {
        return this.asynchronous;
    }

    @Override
    public synchronized boolean silentIfNotExists() {
        return this.delegate == null || this.delegate.silentIfNotExists();
    }

    @Override
    public synchronized int count() {
        return this.delegate == null ? 0 : this.delegate.count();
    }

    @Override
    public synchronized void addConfig(CachedConfigSection section) {
        if (this.delegate != null) {
            this.delegate.addConfig(section);
        }
    }

    @Override
    public synchronized void clearConfigs() {
        if (this.delegate != null) {
            this.delegate.clearConfigs();
        }
    }

    @Override
    public synchronized void setErrorHandler(Consumer<ResourceException> handler) {
        if (this.delegate != null) {
            this.delegate.setErrorHandler(handler);
        }
    }

    @Override
    public synchronized void preProcess() {
        if (this.delegate != null) {
            this.delegate.preProcess();
        }
    }

    @Override
    public synchronized void loadAll() {
        if (this.delegate != null) {
            this.delegate.loadAll();
        }
    }

    @Override
    public synchronized void postProcess() {
        if (this.delegate != null) {
            this.delegate.postProcess();
        }
    }

    @Override
    public synchronized void clearIdToPath() {
        if (this.delegate instanceof IdConfigParser ids) {
            ids.clearIdToPath();
        }
    }

    @Override
    public synchronized boolean supportSearch() {
        return this.delegate instanceof IdConfigParser ids && ids.supportSearch();
    }

    @Override
    public synchronized Path pathById(Key id) {
        return this.delegate instanceof IdConfigParser ids ? ids.pathById(id) : null;
    }

    @Override
    public synchronized Collection<Key> registeredKeys() {
        return this.delegate instanceof IdConfigParser ids ? List.copyOf(ids.registeredKeys()) : List.of();
    }
}
