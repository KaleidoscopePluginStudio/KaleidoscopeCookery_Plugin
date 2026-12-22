package net.kaleidoscope.lib.effect;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.plugin.config.ConfigConstants;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.CommonConditionType;
import net.momirealms.craftengine.core.plugin.context.CommonConditions;
import net.momirealms.craftengine.core.plugin.context.CommonFunctionType;
import net.momirealms.craftengine.core.plugin.context.Condition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.context.SimpleContext;
import net.momirealms.craftengine.core.plugin.context.function.AbstractConditionalFunction;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.plugin.context.selector.PlayerSelector;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.registry.Registries;
import net.momirealms.craftengine.core.registry.WritableRegistry;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.ResourceKey;
import org.bukkit.Bukkit;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Unified shared custom-effect registry & dispatcher across all Kaleidoscope plugins.
 * Eliminates cross-plugin reflection by sharing one classpath-level service and registering
 * CraftEngine functions and conditions once per effect ID.
 */
public final class EffectService {
    private static final EffectService INSTANCE = new EffectService();

    private record Entry(Plugin owner, EffectDefinition definition, EffectHandler handler, LivingEffects backend) { }

    private record InterceptorEntry(Plugin owner, EffectApplyInterceptor interceptor) { }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Set<LivingEffects> backends = ConcurrentHashMap.newKeySet();
    private final CopyOnWriteArrayList<InterceptorEntry> interceptors = new CopyOnWriteArrayList<>();
    private record Reduction(Plugin owner, String id, DamageReduction rule) { }
    private final CopyOnWriteArrayList<Reduction> reductions = new CopyOnWriteArrayList<>();
    private volatile boolean stackReductions;
    private final Set<String> registeredCeKeys = ConcurrentHashMap.newKeySet();

    private EffectService() { }

    public static EffectService instance() {
        return INSTANCE;
    }

    /**
     * Registers a custom effect backed by a {@link LivingEffects} manager.
     */
    public void register(Plugin owner, EffectDefinition definition, LivingEffects backend) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(backend, "backend");
        String id = definition.idString();
        this.entries.put(id, new Entry(owner, definition, EffectHandler.NOOP, backend));
        this.backends.add(backend);
        ensureCraftEngineRegistered(definition.id());
    }

    /**
     * Registers a custom effect definition and handler directly (usable with or without a LivingEffects subclass).
     */
    public void register(Plugin owner, EffectDefinition definition, EffectHandler handler) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(handler, "handler");
        String id = definition.idString();
        this.entries.put(id, new Entry(owner, definition, handler, null));
        ensureCraftEngineRegistered(definition.id());
    }

    /**
     * Registers a definition for offline testing without touching CraftEngine registries.
     */
    public void registerDefinitionOffline(Plugin owner, EffectDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        this.entries.put(definition.idString(), new Entry(owner, definition, EffectHandler.NOOP, null));
    }

    @FunctionalInterface
    public interface DamageReduction {
        /** Fraction of damage retained, or 1 when this source is not covered. */
        float multiplier(DamageSource source);
    }

    public void stackReductions(boolean enabled) {
        this.stackReductions = enabled;
    }

    public void registerReduction(Plugin owner, String id, DamageReduction rule) {
        this.reductions.add(new Reduction(owner, id, rule));
    }

    /** Select exactly one applicable reduction, breaking ties independently of listener order.
     * Only the defensive factor participates; offensive bonuses and absorption stay with the caller. */
    public float reduction(LivingEntity target, DamageSource source, String id, float own) {
        if (this.stackReductions || own >= 1f) return own;
        for (Reduction candidate : this.reductions) {
            if (id.equals(candidate.id()) || !candidate.owner().isEnabled() || !has(target, candidate.id())) continue;
            float other = candidate.rule().multiplier(source);
            if (other < own || (other == own && candidate.id().compareTo(id) < 0)) return 1f;
        }
        return own;
    }

    public void registerInterceptor(Plugin owner, EffectApplyInterceptor interceptor) {
        Objects.requireNonNull(interceptor, "interceptor");
        this.interceptors.add(new InterceptorEntry(owner, interceptor));
    }

    public void unregisterAll(Plugin owner) {
        if (owner == null) {
            return;
        }
        this.entries.entrySet().removeIf(e -> e.getValue().owner() == owner);
        this.backends.removeIf(backend -> backend.plugin() == owner);
        this.interceptors.removeIf(e -> e.owner() == owner);
        this.reductions.removeIf(e -> e.owner() == owner);
    }

    /** Clears all entries (for isolated unit tests). */
    public void resetForTest() {
        this.entries.clear();
        this.backends.clear();
        this.interceptors.clear();
        this.reductions.clear();
        this.stackReductions = false;
    }

    public boolean isRegistered(String id) {
        if (id == null) {
            return false;
        }
        Entry entry = this.entries.get(id);
        if (entry != null) {
            return entry.owner() == null || entry.owner().isEnabled();
        }
        return BuiltInRegistries.COMMON_FUNCTION_TYPE != null
                && BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id)) != null;
    }

    /** Unknown, vanilla and external CE effects have no local opt-out. */
    public boolean effectEnabled(String id) {
        Entry entry = entries.get(id);
        return entry == null || entry.backend() == null || entry.backend().effectEnabled(id);
    }

    public EffectDefinition definition(String id) {
        Entry entry = id == null ? null : this.entries.get(id);
        return entry == null ? null : entry.definition();
    }

    public Set<String> idsByCategory(EffectCategory category) {
        Objects.requireNonNull(category, "category");
        Set<String> result = new TreeSet<>();
        for (Map.Entry<String, Entry> item : this.entries.entrySet()) {
            Entry entry = item.getValue();
            if (entry.definition().category() == category
                    && (entry.owner() == null || entry.owner().isEnabled())) {
                result.add(item.getKey());
            }
        }
        return Set.copyOf(result);
    }

    public Set<String> beneficialIds() {
        return idsByCategory(EffectCategory.BENEFICIAL);
    }

    public boolean allowApply(LivingEntity entity, Key effectId, int ticks, int amplifier) {
        for (InterceptorEntry entry : this.interceptors) {
            if (entry.owner() != null && !entry.owner().isEnabled()) {
                continue;
            }
            if (!entry.interceptor().allowApply(entity, effectId, ticks, amplifier)) {
                return false;
            }
        }
        return true;
    }

    public boolean apply(LivingEntity entity, String id, int ticks, int amplifier) {
        if (entity == null || id == null) {
            return false;
        }
        Entry entry = this.entries.get(id);
        if (entry == null || (entry.owner() != null && !entry.owner().isEnabled())) {
            return applyExternalCeFunction(entity, id, ticks, amplifier);
        }
        return applyEntry(entry, entity, id, ticks, amplifier);
    }

    /** Commands may only dispatch to a live registered effect, never to an external CE function. */
    public boolean applyRegistered(LivingEntity entity, String id, int ticks, int amplifier) {
        Entry entry = id == null ? null : entries.get(id);
        return entity != null && entry != null && (entry.owner() == null || entry.owner().isEnabled())
                && applyEntry(entry, entity, id, ticks, amplifier);
    }

    private boolean applyEntry(Entry entry, LivingEntity entity, String id, int ticks, int amplifier) {
        if (!allowApply(entity, entry.definition().id(), ticks, amplifier)) {
            return false;
        }
        if (entry.backend() != null) {
            return entry.backend().applyInternal(entity, id, ticks, amplifier);
        }
        if (entry.definition().instant()) {
            entry.handler().onInstant(entity, amplifier);
            return true;
        }
        entry.handler().onApply(entity, amplifier, true);
        return true;
    }

    public boolean has(LivingEntity entity, String id) {
        if (entity == null || id == null) {
            return false;
        }
        Entry entry = this.entries.get(id);
        if (entry != null && entry.backend() != null) {
            return entry.backend().has(entity, id);
        }
        return testExternalCeCondition(entity, id);
    }

    public boolean has(UUID uuid, String id) {
        if (uuid == null || id == null) {
            return false;
        }
        Entry entry = this.entries.get(id);
        return entry != null && entry.backend() != null && entry.backend().has(uuid, id);
    }

    public int amplifier(LivingEntity entity, String id) {
        if (entity == null || id == null) {
            return -1;
        }
        Entry entry = this.entries.get(id);
        return entry != null && entry.backend() != null ? entry.backend().amplifier(entity, id) : -1;
    }

    public int remainingTicks(LivingEntity entity, String id) {
        if (entity == null || id == null) {
            return 0;
        }
        Entry entry = this.entries.get(id);
        return entry != null && entry.backend() != null ? entry.backend().remaining(entity, id) : 0;
    }

    public void remove(LivingEntity entity, String id) {
        if (entity == null || id == null) {
            return;
        }
        Entry entry = this.entries.get(id);
        if (entry != null && entry.backend() != null) {
            entry.backend().remove(entity, id);
        }
    }

    public void removeIfHarmful(LivingEntity entity, String id) {
        Entry entry = id == null ? null : this.entries.get(id);
        if (entry != null && entry.definition().category() == EffectCategory.HARMFUL) {
            remove(entity, id);
        }
    }

    public void removeByCategory(LivingEntity entity, EffectCategory category) {
        if (entity == null || category == null) {
            return;
        }
        for (Map.Entry<String, Entry> item : this.entries.entrySet()) {
            Entry entry = item.getValue();
            if (entry.definition().category() == category && entry.backend() != null
                    && entry.backend().has(entity, item.getKey())) {
                entry.backend().remove(entity, item.getKey());
            }
        }
    }

    /** Vanilla command clear, including effects that cannot be cured by milk. */
    public boolean clearByCommand(LivingEntity entity) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            throw new IllegalStateException("Effect removal requires the entity region");
        }
        boolean removed = false;
        for (LivingEffects backend : this.backends) {
            if (backend.plugin().isEnabled()) {
                for (String id : backend.durations(entity).keySet()) {
                    backend.remove(entity, id);
                    removed = true;
                }
            }
        }
        return removed;
    }

    public void cureAll(LivingEntity entity) {
        if (entity == null) {
            return;
        }
        for (LivingEffects backend : this.backends) {
            backend.cure(entity);
        }
    }

    public Map<String, Integer> activeDurations(LivingEntity entity) {
        if (entity == null) {
            return Map.of();
        }
        Map<String, Integer> merged = new LinkedHashMap<>();
        for (LivingEffects backend : this.backends) {
            if (backend.plugin().isEnabled()) {
                merged.putAll(backend.durations(entity));
            }
        }
        return Collections.unmodifiableMap(merged);
    }

    public void boostNewEffects(LivingEntity entity, Map<String, Integer> before) {
        if (entity == null || before == null) {
            return;
        }
        for (LivingEffects backend : this.backends) {
            if (backend.plugin().isEnabled()) {
                backend.boostNew(entity, before);
            }
        }
    }

    public void refreshHud(Player player) {
        if (player == null || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        for (LivingEffects backend : this.backends) {
            if (backend.plugin().isEnabled()) {
                backend.refreshHud(player);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void ensureCraftEngineRegistered(Key key) {
        String id = key.asString();
        if (!this.registeredCeKeys.add(id)) {
            return;
        }
        if (BuiltInRegistries.COMMON_FUNCTION_TYPE == null) {
            return;
        }
        if (BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(key) == null) {
            CommonFunctionType<ApplyFunction> type = new CommonFunctionType<>(key, new ApplyFactory(id));
            ((WritableRegistry<CommonFunctionType<? extends Function<Context>>>) BuiltInRegistries.COMMON_FUNCTION_TYPE)
                    .register(ResourceKey.create(Registries.COMMON_FUNCTION_TYPE.location(), key), type);
        }
        if (BuiltInRegistries.COMMON_CONDITION_TYPE != null
                && BuiltInRegistries.COMMON_CONDITION_TYPE.getValue(key) == null) {
            CommonConditions.register(key, section -> new HasCondition(id));
        }
    }

    private static boolean applyExternalCeFunction(LivingEntity entity, String id, int ticks, int amplifier) {
        if (BuiltInRegistries.COMMON_FUNCTION_TYPE == null) {
            return false;
        }
        CommonFunctionType<?> type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));
        if (type == null || type.factory() instanceof ApplyFactory) {
            return false;
        }
        Map<String, Object> args = new HashMap<>();
        args.put("duration", ticks);
        args.put("amplifier", amplifier);
        Function<Context> function = type.factory().create(ConfigSection.ofRoot(args));
        function.run(contextFor(entity));
        return true;
    }

    private static boolean testExternalCeCondition(LivingEntity entity, String id) {
        if (BuiltInRegistries.COMMON_CONDITION_TYPE == null) {
            return false;
        }
        CommonConditionType<?> type = BuiltInRegistries.COMMON_CONDITION_TYPE.getValue(Key.of(id));
        if (type == null) {
            return false;
        }
        Condition<Context> condition = type.factory().create(ConfigSection.ofRoot(Map.of()));
        if (condition instanceof HasCondition) {
            return false;
        }
        return condition.test(contextFor(entity));
    }

    private static Context contextFor(LivingEntity entity) {
        if (entity instanceof Player player) {
            return PlayerOptionalContext.of(BukkitAdaptor.adapt(player));
        }
        return SimpleContext.of(ContextHolder.builder(DirectContextParameters.ENTITY, BukkitAdaptor.adapt(entity)).build());
    }

    private static final class ApplyFunction extends AbstractConditionalFunction<Context> {
        private final String id;
        private final NumberProvider duration;
        private final NumberProvider amplifier;
        private final PlayerSelector<Context> selector;

        ApplyFunction(List<Condition<Context>> conditions, String id, NumberProvider duration,
                      NumberProvider amplifier, PlayerSelector<Context> selector) {
            super(conditions);
            this.id = id;
            this.duration = duration;
            this.amplifier = amplifier;
            this.selector = selector;
        }

        @Override
        protected void runInternal(Context context) {
            int ticks = this.duration.getInt(context);
            int level = this.amplifier.getInt(context);
            if (this.selector == null) {
                DirectContextParameters.getOptionalLivingEntity(context).ifPresent(target ->
                        EffectService.instance().apply((LivingEntity) target.platformEntity(), this.id, ticks, level));
            } else {
                for (net.momirealms.craftengine.core.entity.player.Player target : this.selector.get(context)) {
                    EffectService.instance().apply((Player) target.platformPlayer(), this.id, ticks, level);
                }
            }
        }
    }

    private static final class HasCondition implements Condition<Context> {
        private final String id;

        HasCondition(String id) {
            this.id = id;
        }

        @Override
        public boolean test(Context context) {
            return DirectContextParameters.getOptionalLivingEntity(context)
                    .map(target -> EffectService.instance().has((LivingEntity) target.platformEntity(), this.id))
                    .orElse(false);
        }
    }

    public static final class ApplyFactory extends AbstractConditionalFunction.AbstractFactory<Context, ApplyFunction> {
        private final String id;

        ApplyFactory(String id) {
            super(CommonConditions::fromConfig);
            this.id = id;
        }

        @Override
        public ApplyFunction create(ConfigSection section) {
            return new ApplyFunction(
                    getPredicates(section),
                    this.id,
                    section.getNumber("duration", ConfigConstants.CONSTANT_TWENTY),
                    section.getNumber("amplifier", ConfigConstants.CONSTANT_ZERO),
                    getPlayerSelector(section)
            );
        }
    }
}
