package net.kaleidoscope.lib.effect;

import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.kaleidoscope.lib.plugin.RetainingSectionParser;
import net.kaleidoscope.lib.recipe.GameplaySettings;
import net.kaleidoscope.lib.plugin.FeatureSwitches;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;

/**
 * CraftEngine configuration section parser for quality-indexed food/drink effect profiles.
 */
public final class EffectProfiles extends RetainingSectionParser implements net.kaleidoscope.lib.recipe.GameplayCatalog.Effects {
    public record Effect(String id, int ticks, int amplifier, double probability) { }

    @FunctionalInterface
    public interface LegacySecondProfile {
        boolean matches(Path path, Key item, ConfigSection profile);
    }

    private final Plugin plugin;
    private final Map<String, FeatureSwitches> providers = new java.util.concurrent.ConcurrentHashMap<>();
    private final String namespace;
    private final LegacySecondProfile legacySeconds;
    private final LoadingStage stage;
    private final Map<String, Map<Integer, List<Effect>>> pending = new LinkedHashMap<>();
    private volatile Map<String, Map<Integer, List<Effect>>> profiles = Map.of();

    public EffectProfiles(Plugin plugin, String namespace) {
        this(plugin, namespace, (path, item, profile) -> false);
    }

    public EffectProfiles(Plugin plugin, String namespace, LegacySecondProfile legacySeconds) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.namespace = Objects.requireNonNull(namespace, "namespace");
        this.legacySeconds = Objects.requireNonNull(legacySeconds, "legacySeconds");
        this.stage = new LoadingStage(namespace + " food effects");
    }

    @Override
    public Key type() {
        return Key.of(this.namespace + ":effects");
    }

    @Override
    public String[] sectionId() {
        return new String[] {this.namespace + ":effects"};
    }

    @Override
    public LoadingStage loadingStage() {
        return this.stage;
    }

    @Override
    public List<LoadingStage> dependencies() {
        return List.of(LoadingStages.ITEM);
    }

    @Override
    public int count() {
        return this.pending.size();
    }

    @Override
    public void preProcess() {
        this.pending.clear();
        clearIdToPath();
    }

    @Override
    protected void parseSection(Pack pack, Path path, Key id, ConfigSection section) {
        String unit = section.getString("duration-unit");
        boolean inTicks;
        if (unit == null && !section.containsKey("duration-unit")) {
            inTicks = false;
        } else if ("ticks".equals(unit)) {
            inTicks = !this.legacySeconds.matches(path, id, section);
        } else if ("seconds".equals(unit)) {
            inTicks = false;
        } else {
            throw new IllegalArgumentException("duration-unit must be ticks or seconds");
        }
        ConfigSection levels = section.getNonNullSection("levels");
        Map<Integer, List<Effect>> parsed = new HashMap<>();
        for (String level : levels.keySet()) {
            int quality = Integer.parseInt(level);
            if (quality < 1 || quality > 6) {
                throw new IllegalArgumentException("Effect quality must be 1..6");
            }
            List<Effect> effects = levels.getList(level, value -> {
                ConfigSection data = value.getAsSection();
                int duration = data.getInt("duration", inTicks ? 600 : 30);
                int multiplier = inTicks ? 1 : 20;
                int amplifier = data.getInt("amplifier", 0);
                double probability = data.getDouble("probability", 1.0);
                if (duration < 0 || duration > EffectClock.MAX_TICKS / multiplier
                        || amplifier < 0 || amplifier > 255
                        || !Double.isFinite(probability) || probability < 0.0 || probability > 1.0) {
                    throw new IllegalArgumentException("Invalid effect duration, amplifier or probability");
                }
                String effect = data.getNonNullIdentifier("effect").asString();
                var tuned = GameplaySettings.tune(id.asString(), effect, quality, Math.max(1, duration * multiplier), amplifier, probability);
                return new Effect(effect, tuned.ticks(), tuned.amplifier(), tuned.probability());
            });
            parsed.put(quality, effects.stream().filter(e -> GameplaySettings.effectAllowed(e.id())).toList());
        }
        this.pending.put(id.asString(), Map.copyOf(parsed));
    }

    @Override
    public void postProcess() {
        if (!loadFailed()) {
            this.profiles = Map.copyOf(this.pending);
        } else {
            this.plugin.getLogger().warning("CE effect profile reload failed; retaining previous profiles.");
        }
    }

    /** An extension may supply items to this parser without inheriting the host's gameplay switch. */
    public AutoCloseable registerFoodSwitches(String itemNamespace, FeatureSwitches switches) {
        if (providers.putIfAbsent(itemNamespace, switches) != null) {
            throw new IllegalArgumentException("Duplicate food switch owner: " + itemNamespace);
        }
        return () -> providers.remove(itemNamespace, switches);
    }

    public boolean foodEffectsEnabled(String item) {
        if (!GameplaySettings.foodEnabled(item)) return false;
        if (!providers.isEmpty()) {
            FeatureSwitches switches = providers.get(Key.ofCached(item).namespace());
            if (switches != null) return switches.enabled("food-effects");
        }
        return !(plugin instanceof FeatureSwitches.Provider owner) || owner.features().enabled("food-effects");
    }

    // Retain the configured recipe data even while granting new effects is disabled.
    public List<Effect> effects(String item, int quality) {
        Map<Integer, List<Effect>> levels = this.profiles.getOrDefault(item, Map.of());
        if (quality < 1 || levels.isEmpty()) {
            return List.of();
        }
        int clamped = Math.min(quality, Collections.max(levels.keySet()));
        return levels.getOrDefault(clamped, levels.getOrDefault(1, List.of()));
    }

    public boolean contains(String item) {
        return this.profiles.containsKey(item);
    }

    public Set<String> items() {
        return this.profiles.keySet();
    }

    public Set<String> unimplemented(Set<String> supported) {
        return unimplemented(supported, Set.of());
    }

    public Set<String> unimplemented(Set<String> supported, Set<String> partial) {
        Set<String> used = new HashSet<>();
        for (Map<Integer, List<Effect>> levels : this.profiles.values()) {
            for (List<Effect> effects : levels.values()) {
                for (Effect effect : effects) {
                    used.add(effect.id());
                }
            }
        }
        return unimplementedIds(used, supported, partial, EffectService.instance()::isRegistered);
    }

    static Set<String> unimplementedIds(Iterable<String> ids, Set<String> supported,
                                        Set<String> partial, Predicate<String> registered) {
        Set<String> result = new TreeSet<>();
        for (String id : ids) {
            if (!id.startsWith("minecraft:") && !supported.contains(id)
                    && (partial.contains(id) || !registered.test(id))) {
                result.add(id);
            }
        }
        return Set.copyOf(result);
    }

    public void apply(LivingEntity entity, String item, int quality, LivingEffects fallback) {
        if (foodEffectsEnabled(item)) applyEffects(entity, effects(item, quality), fallback);
    }

    public void applyEffects(LivingEntity entity, List<Effect> effects, LivingEffects fallback) {
        for (Effect effect : effects) {
            if (!GameplaySettings.effectAllowed(effect.id()) || ThreadLocalRandom.current().nextDouble() >= effect.probability()) {
                continue;
            }
            if (effect.id().startsWith("minecraft:")) {
                PotionEffectType type = PotionEffectType.getByKey(NamespacedKey.fromString(effect.id()));
                if (type != null && type.isInstant()) {
                    InstantEffects.apply(entity, type, effect.amplifier());
                } else {
                    ((net.momirealms.craftengine.core.entity.LivingEntity) BukkitAdaptor.adapt(entity))
                            .addPotionEffect(Key.of(effect.id()), effect.ticks(), effect.amplifier(), false, true, true);
                }
            } else if (!EffectService.instance().apply(entity, effect.id(), effect.ticks(), effect.amplifier())
                    && fallback != null && !EffectService.instance().isRegistered(effect.id())) {
                fallback.apply(entity, effect.id(), effect.ticks(), effect.amplifier());
            }
        }
    }
}
