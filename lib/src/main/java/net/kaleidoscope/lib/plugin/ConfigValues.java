package net.kaleidoscope.lib.plugin;

import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;

/** Strict reload-time reads. Missing paths use defaults; malformed values retain the last accepted value. */
public final class ConfigValues {
    private static final Object INVALID = new Object();

    private ConfigValues() { }

    private static Object value(ConfigurationSection config, String path) {
        for (int dot = path.indexOf('.'); dot >= 0; dot = path.indexOf('.', dot + 1)) {
            Object parent = config.get(path.substring(0, dot), null);
            if (parent != null && !(parent instanceof ConfigurationSection)) return INVALID;
        }
        return config.get(path, null);
    }

    public static double number(ConfigurationSection config, Logger log, String key, double fallback,
                                double previous, double min, double max) {
        return number(config, log, key, fallback, previous, min, max, false);
    }

    public static int integer(ConfigurationSection config, Logger log, String key, int fallback,
                              int previous, int min, int max) {
        return (int) number(config, log, key, fallback, previous, min, max, true);
    }

    private static double number(ConfigurationSection config, Logger log, String key, double fallback,
                                 double previous, double min, double max, boolean integral) {
        Object raw = value(config, key);
        if (raw == null) return fallback;
        if (raw instanceof Number number) {
            double v = number.doubleValue();
            if (Double.isFinite(v) && v >= min && v <= max && (!integral || v == Math.rint(v))) return v;
        }
        log.warning("config.yml: invalid " + key + "; keeping " + previous);
        return previous;
    }

    public static boolean flag(ConfigurationSection config, Logger log, String key, boolean fallback, boolean previous) {
        Object raw = value(config, key);
        if (raw == null) return fallback;
        if (raw instanceof Boolean flag) return flag;
        log.warning("config.yml: invalid " + key + "; keeping " + previous);
        return previous;
    }
}
