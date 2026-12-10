package ict.minesunshineone.cookery.effect;

import org.bukkit.configuration.ConfigurationSection;

public final class SatiatedShieldRules {
    private SatiatedShieldRules() { }

    public record Settings(boolean enabled, boolean absorbExcess, boolean disableHungry, int minFood,
                           double exhaustionPerDamage, double percent, double maximum, double minimum, double weaknessMultiplier) {
        public Settings {
            if (minFood < 1 || minFood > 20) {
                throw new IllegalArgumentException("satiated-shield.min-food must be 1..20");
            }
            range(exhaustionPerDamage, 0, 40);
            range(percent, 0, 1);
            range(maximum, 0, Integer.MAX_VALUE);
            range(minimum, 0, Integer.MAX_VALUE);
            range(weaknessMultiplier, 1, Integer.MAX_VALUE);
        }

        public boolean eligible(int food, boolean hunger) {
            return this.enabled && food >= this.minFood && !(this.disableHungry && hunger);
        }
    }

    public record Result(float damage, float exhaustion) { }

    public static Settings load(ConfigurationSection config) {
        double food = number(config, "min-food", 4);
        if (food != Math.rint(food)) {
            throw new IllegalArgumentException("satiated-shield.min-food must be an integer");
        }
        return new Settings(
                flag(config, "enabled", true),
                flag(config, "absorb-excess", true),
                flag(config, "disable-when-hungry", true),
                (int) food,
                number(config, "exhaustion-per-damage", 2),
                number(config, "reduction-percent", 1),
                number(config, "max-reduction", 64),
                number(config, "min-damage", 0),
                number(config, "weakness-multiplier", 2));
    }

    private static boolean flag(ConfigurationSection config, String key, boolean fallback) {
        Object value = config.get("satiated-shield." + key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        throw new IllegalArgumentException("satiated-shield." + key + " must be a boolean");
    }

    private static double number(ConfigurationSection config, String key, double fallback) {
        Object value = config.get("satiated-shield." + key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        throw new IllegalArgumentException("satiated-shield." + key + " must be a finite number");
    }

    private static void range(double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException("Satiated shield setting outside " + min + ".." + max);
        }
    }

    public static Result calculate(Settings settings, float original, int food, boolean weakness) {
        if (!Float.isFinite(original) || original <= 0) {
            return new Result(original, 0);
        }
        float reduced = (float) (original * settings.percent);
        if (reduced > settings.maximum) {
            reduced = (float) settings.maximum;
        }
        float result = original - reduced;
        if (original > settings.minimum) {
            result = (float) Math.max(result, settings.minimum);
            reduced = original - result;
        }
        int exhaustion = (int) Math.min(Integer.MAX_VALUE, Math.round(reduced * settings.exhaustionPerDamage));
        if (weakness) {
            exhaustion *= settings.weaknessMultiplier;
        }
        if (!settings.absorbExcess) {
            float capacity = (float) (food * 4 / settings.percent);
            if (weakness) {
                capacity /= settings.weaknessMultiplier;
            }
            result += Math.max(0, reduced - capacity);
        }
        return new Result(result, Math.max(0, exhaustion));
    }
}
