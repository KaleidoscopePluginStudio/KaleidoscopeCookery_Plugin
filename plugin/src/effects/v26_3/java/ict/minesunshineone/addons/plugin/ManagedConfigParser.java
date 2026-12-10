package ict.minesunshineone.addons.plugin;

import net.momirealms.craftengine.core.pack.CachedConfigSection;
import net.momirealms.craftengine.core.plugin.config.*;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.util.Key;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/** CE retains CONFIG_PARSER entries after unregistering a section; retire the delegate without retaining lazy plugin calls. */
public final class ManagedConfigParser extends IdConfigParser {
    private final String owner;
    private final Key type;
    private final String[] sections;
    private final LoadingStage stage;
    private List<LoadingStage> dependencies;
    private ConfigParser delegate;
    private boolean asynchronous;
    public ManagedConfigParser(String owner, ConfigParser parser) {
        this.owner = owner; type = parser.type(); sections = parser.sectionId().clone(); stage = parser.loadingStage(); activate(parser);
    }
    public String binaryParserOwner() { return owner; }
    public synchronized void activate(ConfigParser parser) {
        if (delegate != null || !type.equals(parser.type()) || !Arrays.equals(sections, parser.sectionId())) throw new IllegalStateException("Config parser is active or has incompatible identifiers");
        dependencies = List.copyOf(parser.dependencies()); asynchronous = parser.async(); delegate = parser;
    }
    public synchronized void deactivate() {
        ConfigParser previous = delegate; delegate = null;
        if (previous != null) { previous.clearConfigs(); if (previous instanceof IdConfigParser ids) ids.clearIdToPath(); }
    }
    @Override public Key type() { return type; }
    @Override public String[] sectionId() { return sections.clone(); }
    @Override public LoadingStage loadingStage() { return stage; }
    @Override public synchronized List<LoadingStage> dependencies() { return delegate == null ? List.of() : dependencies; }
    @Override public synchronized boolean async() { return asynchronous; }
    @Override public synchronized boolean silentIfNotExists() { return delegate == null || delegate.silentIfNotExists(); }
    @Override public synchronized int count() { return delegate == null ? 0 : delegate.count(); }
    @Override public synchronized void addConfig(CachedConfigSection section) { if (delegate != null) delegate.addConfig(section); }
    @Override public synchronized void clearConfigs() { if (delegate != null) delegate.clearConfigs(); }
    @Override public synchronized void setErrorHandler(Consumer<ResourceException> handler) { if (delegate != null) delegate.setErrorHandler(handler); }
    @Override public synchronized void preProcess() { if (delegate != null) delegate.preProcess(); }
    @Override public synchronized void loadAll() { if (delegate != null) delegate.loadAll(); }
    @Override public synchronized void postProcess() { if (delegate != null) delegate.postProcess(); }
    @Override public synchronized void clearIdToPath() { if (delegate instanceof IdConfigParser ids) ids.clearIdToPath(); }
    @Override public synchronized boolean supportSearch() { return delegate instanceof IdConfigParser ids && ids.supportSearch(); }
    @Override public synchronized Path pathById(Key id) { return delegate instanceof IdConfigParser ids ? ids.pathById(id) : null; }
    @Override public synchronized Collection<Key> registeredKeys() { return delegate instanceof IdConfigParser ids ? List.copyOf(ids.registeredKeys()) : List.of(); }
}
