package net.kaleidoscope.lib.plugin;

import java.lang.ref.WeakReference;
import net.momirealms.craftengine.core.plugin.context.CommonConditions;
import net.momirealms.craftengine.core.plugin.context.Condition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/** CE conditions resolve the owner at parse time; loot rolls only consult its live snapshot. */
public final class FeatureCondition implements Condition<Context> {
    private final WeakReference<Plugin> owner;
    private final String key;
    private final boolean fallback;

    private FeatureCondition(Plugin plugin, String key, boolean fallback) {
        this.owner = new WeakReference<>(plugin);
        this.key = key;
        this.fallback = fallback;
    }

    public static void register(String namespace, String pluginName) {
        Key id = Key.of(namespace + ":feature_enabled");
        if (BuiltInRegistries.COMMON_CONDITION_TYPE.getValue(id) != null) return;
        CommonConditions.register(id, section -> new FeatureCondition(
                Bukkit.getPluginManager().getPlugin(pluginName), section.getNonEmptyString("key"),
                section.getBoolean("default", false)));
    }

    @Override public boolean test(Context context) {
        Plugin plugin = owner.get();
        return plugin instanceof FeatureSwitches.Provider provider && plugin.isEnabled()
                && provider.features().enabled(key, fallback);
    }
}
