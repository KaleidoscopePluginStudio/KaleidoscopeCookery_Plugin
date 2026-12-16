package net.kaleidoscope.lib.effect;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.plugin.RetainingSectionParser;
import net.kaleidoscope.lib.recipe.GameplaySettings;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Unified CraftEngine {@code <namespace>:food_effects} parser extending {@link RetainingSectionParser}.
 * Replaces duplicated food-effect profile parsers across addons with configurable quality scaling
 * and local-first custom effect dispatch.
 */
public final class SourceFoodEffectProfiles extends RetainingSectionParser implements net.kaleidoscope.lib.recipe.GameplayCatalog.Effects {
    public enum QualityDurationPolicy {
        /** Scales finite positive ticks (clamped >= 1); keeps INFINITE_TICKS (-1) unchanged. */
        SCALE_FINITE,
        /** Strict mode: returns 0 (skips effect) when graded and ticks == INFINITE_TICKS or chance < 1.0. */
        STRICT
    }

    public record Effect(String id, int ticks, int amplifier, double probability) { }

    private record Profile(List<Effect> effects, List<String> declared, boolean sourceQuality) { }

    public static final int INFINITE_TICKS = -1;
    private static final String DISH_QUALITY = "kaleidoscopecookery:dish_quality";
    private static final double[] RATIOS = {1.2, 0.9, 0.6, 0.3};

    private final AddonPlugin plugin;
    private final QualityDurationPolicy qualityPolicy;
    private final boolean preferLocalEffects;
    private final LoadingStage stage;
    private final Map<Key, Profile> pending = new LinkedHashMap<>();
    private volatile Map<Key, Profile> profiles = Map.of();
    private final Set<String> missing = ConcurrentHashMap.newKeySet();

    public SourceFoodEffectProfiles(AddonPlugin plugin) {
        this(plugin, QualityDurationPolicy.SCALE_FINITE, true);
    }

    public SourceFoodEffectProfiles(AddonPlugin plugin, QualityDurationPolicy qualityPolicy) {
        this(plugin, qualityPolicy, true);
    }

    public SourceFoodEffectProfiles(AddonPlugin plugin, QualityDurationPolicy qualityPolicy, boolean preferLocalEffects) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.qualityPolicy = Objects.requireNonNull(qualityPolicy, "qualityPolicy");
        this.preferLocalEffects = preferLocalEffects;
        this.stage = new LoadingStage(plugin.namespace() + " food effects");
    }

    @Override
    public Key type() {
        return Key.of(this.plugin.namespace() + ":food_effects");
    }

    @Override
    public String[] sectionId() {
        return new String[] {type().asString()};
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
        boolean sourceQuality = section.getBoolean("source_quality", false);
        List<Effect> values = section.getList("effects", entry -> {
            ConfigSection data = entry.getAsSection();
            int ticks = data.getInt("duration", 1);
            int amplifier = data.getInt("amplifier", 0);
            double chance = data.getDouble("probability", 1.0);
            String effect = data.getNonNullIdentifier("id").asString();
            if (!validDuration(ticks, sourceQuality, effect)
                    || amplifier < 0 || amplifier > 255
                    || !Double.isFinite(chance) || chance < 0.0 || chance > 1.0
                    || (effect.startsWith("minecraft:")
                    && (!sourceQuality || resolvePotion(effect) == null))) {
                throw new IllegalArgumentException("Invalid source food effect profile");
            }
            var tuned = GameplaySettings.tune(id.asString(), effect, ticks, amplifier, chance);
            return new Effect(effect, tuned.ticks(), tuned.amplifier(), tuned.probability());
        });
        if (values.size() > 128) {
            throw new IllegalArgumentException("Too many food effects");
        }
        List<String> declared = section.get("declared_effects") == null
                ? values.stream().map(Effect::id).toList()
                : section.getList("declared_effects", entry -> entry.getAsIdentifier().asString());
        if (declared.size() > 128) {
            throw new IllegalArgumentException("Too many declared food effects");
        }
        if (GameplaySettings.foodEnabled(id.asString())) {
            this.pending.put(id, new Profile(values.stream().filter(e -> GameplaySettings.effectAllowed(e.id())).toList(),
                    declared.stream().filter(GameplaySettings::effectAllowed).toList(), sourceQuality));
        }
    }

    @Override
    public void postProcess() {
        if (!loadFailed()) {
            this.profiles = Map.copyOf(this.pending);
            this.missing.clear();
        } else {
            this.plugin.getLogger().warning("Food effects reload failed; retaining previous snapshot.");
        }
    }

    public void apply(LivingEntity actor, ItemStack food) {
        if (!plugin.features().enabled("food-effects")) return;
        Profile profile = this.profiles.get(Items.key(food));
        if (profile == null) {
            return;
        }
        int quality = -1;
        if (profile.sourceQuality()
                && ItemStackUtils.wrap(food).getSparrowTag(DISH_QUALITY) instanceof CompoundTag stamp) {
            quality = stamp.getInt("quality", -1);
        }
        apply(actor, profile, quality);
    }

    public void apply(LivingEntity actor, String foodId) {
        if (!plugin.features().enabled("food-effects")) return;
        Profile profile = this.profiles.get(Key.ofCached(foodId));
        if (profile != null) {
            apply(actor, profile, -1);
        }
    }

    public void finish(LivingEntity actor, ItemStack food) {
        if (!plugin.features().enabled("food-effects")) return;
        Profile profile = this.profiles.get(Items.key(food));
        if (profile != null) {
            FoodPreservation.declaredEffects(actor, food, profile.declared());
        }
    }

    public Set<String> unresolved() {
        LivingEffects ownEffects = this.plugin.effects();
        Set<String> own = ownEffects == null ? Set.of() : ownEffects.supportedIds();
        Set<String> ids = new TreeSet<>();
        for (Profile profile : this.profiles.values()) {
            for (Effect effect : profile.effects()) {
                if (!effect.id().startsWith("minecraft:")
                        && !own.contains(effect.id())
                        && !EffectService.instance().isRegistered(effect.id())) {
                    ids.add(effect.id());
                }
            }
        }
        return Set.copyOf(ids);
    }

    public static boolean validDuration(int ticks, boolean sourceQuality, String effect) {
        return ticks > 0 || (ticks == INFINITE_TICKS && sourceQuality && effect.startsWith("minecraft:"));
    }

    public static int qualityDuration(int ticks, double chance, int quality, QualityDurationPolicy policy) {
        if (quality < 0 || quality >= RATIOS.length) {
            return ticks;
        }
        if (policy == QualityDurationPolicy.STRICT) {
            return ticks == INFINITE_TICKS || chance < 1.0
                    ? 0
                    : (int) Math.min(Integer.MAX_VALUE, Math.round(RATIOS[quality] * ticks));
        }
        if (ticks == INFINITE_TICKS) {
            return ticks;
        }
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, Math.round(RATIOS[quality] * ticks)));
    }

    private static PotionEffectType resolvePotion(String id) {
        NamespacedKey key = NamespacedKey.fromString(id);
        return key == null ? null : Registry.EFFECT.get(key);
    }

    private void apply(LivingEntity actor, Profile profile, int quality) {
        for (Effect effect : profile.effects()) {
            int duration = qualityDuration(effect.ticks(), effect.probability(), quality, this.qualityPolicy);
            if ((duration < 1 && duration != INFINITE_TICKS)
                    || ThreadLocalRandom.current().nextDouble() >= effect.probability()) {
                continue;
            }
            if (effect.id().startsWith("minecraft:")) {
                PotionEffectType type = resolvePotion(effect.id());
                if (type != null) {
                    actor.addPotionEffect(new PotionEffect(type, duration, effect.amplifier()));
                }
                continue;
            }
            LivingEffects local = this.preferLocalEffects ? this.plugin.effects() : null;
            if (local != null && local.supportedIds().contains(effect.id())) {
                local.apply(actor, effect.id(), duration, effect.amplifier());
            } else if (!EffectService.instance().apply(actor, effect.id(), duration, effect.amplifier())
                    && !EffectService.instance().isRegistered(effect.id()) && this.missing.add(effect.id())) {
                this.plugin.getLogger().warning("Custom food effect has no active provider: " + effect.id());
            }
        }
    }
}
