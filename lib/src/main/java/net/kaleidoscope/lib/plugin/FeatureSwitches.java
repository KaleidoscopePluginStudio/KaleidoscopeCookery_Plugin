package net.kaleidoscope.lib.plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;
import net.kaleidoscope.lib.lang.LibLang;
import org.bukkit.configuration.ConfigurationSection;

/** Per-plugin gameplay switches. Only reload touches Bukkit configuration, never region ticks. */
public final class FeatureSwitches {
    public interface Provider {
        FeatureSwitches features();
    }

    private volatile Map<String, Boolean> values = Map.of();

    /** Existing gameplay stays enabled when an older config lacks the key. */
    public boolean enabled(String key) {
        return enabled(key, true);
    }

    public boolean enabled(String key, boolean fallback) {
        // These registry-backed keys intentionally stay fixed until the next server start.
        if ("custom-enchantments".equals(key)) return EnchantmentSettings.enabled();
        if (key.startsWith("enchantment:")) return EnchantmentSettings.enabled(key.substring("enchantment:".length()));
        return values.getOrDefault(key, fallback);
    }

    /** Bind once when creating a listener or CE behavior; the handle follows future reloads. */
    public BooleanSupplier bind(String key) {
        return () -> enabled(key);
    }

    public void reload(ConfigurationSection config, Logger log) {
        Object raw = config.get("features");
        if (raw == null) {
            values = Map.of();
            return;
        }
        if (!(raw instanceof ConfigurationSection section)) {
            log.warning(LibLang.text("log.features_not_section"));
            return;
        }
        Map<String, Boolean> previous = values;
        Map<String, Boolean> next = new HashMap<>();
        section.getValues(false).forEach((key, value) -> {
            if (value instanceof Boolean flag) {
                next.put(key, flag);
            } else {
                log.warning(LibLang.text("log.features_not_boolean", key));
                if (previous.containsKey(key)) next.put(key, previous.get(key));
            }
        });
        values = Map.copyOf(next);
    }
}
